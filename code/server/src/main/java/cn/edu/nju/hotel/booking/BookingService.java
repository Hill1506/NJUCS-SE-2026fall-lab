package cn.edu.nju.hotel.booking;

import cn.edu.nju.hotel.account.Account;
import cn.edu.nju.hotel.account.AuditLogRepository;
import cn.edu.nju.hotel.account.AuthException;
import cn.edu.nju.hotel.booking.dto.BookingView;
import cn.edu.nju.hotel.booking.dto.CreateBookingRequest;
import cn.edu.nju.hotel.hotel.Hotel;
import cn.edu.nju.hotel.hotel.HotelService;
import cn.edu.nju.hotel.hotel.RoomType;
import cn.edu.nju.hotel.hotel.RoomTypeDay;
import cn.edu.nju.hotel.hotel.RoomTypeDayRepository;
import cn.edu.nju.hotel.hotel.RoomTypeRepository;
import cn.edu.nju.hotel.hotel.StayPricing;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BookingService {
  private static final Duration PAYMENT_TIMEOUT = Duration.ofMinutes(15);
  private static final Duration CANCEL_FREE_WINDOW = Duration.ofHours(24);

  private final BookingRepository bookings;
  private final HotelService hotels;
  private final RoomTypeRepository roomTypes;
  private final RoomTypeDayRepository days;
  private final Clock clock;
  private final ObjectMapper json;
  private final AuditLogRepository auditLog;

  public BookingService(
      BookingRepository bookings,
      HotelService hotels,
      RoomTypeRepository roomTypes,
      RoomTypeDayRepository days,
      Clock clock,
      ObjectMapper json,
      AuditLogRepository auditLog) {
    this.bookings = bookings;
    this.hotels = hotels;
    this.roomTypes = roomTypes;
    this.days = days;
    this.clock = clock;
    this.json = json;
    this.auditLog = auditLog;
  }

  @Transactional(noRollbackFor = BusinessRejected.class)
  public BookingView create(Account caller, String idempotencyKey, CreateBookingRequest req) {
    if (caller.role() != Account.Role.CUSTOMER) {
      throw new AuthException(HttpStatus.FORBIDDEN, "FORBIDDEN");
    }
    if (idempotencyKey == null || idempotencyKey.isBlank()) {
      throw new AuthException(HttpStatus.BAD_REQUEST, "MISSING_IDEMPOTENCY_KEY");
    }
    UUID requestId;
    try {
      requestId = UUID.fromString(idempotencyKey);
      if (!requestId.toString().equalsIgnoreCase(idempotencyKey)) {
        throw new IllegalArgumentException();
      }
    } catch (IllegalArgumentException e) {
      throw new AuthException(HttpStatus.BAD_REQUEST, "INVALID_IDEMPOTENCY_KEY");
    }
    if (req.checkIn() == null || req.checkOut() == null
        || !req.checkOut().isAfter(req.checkIn())) {
      throw new AuthException(HttpStatus.BAD_REQUEST, "INVALID_DATE_RANGE");
    }
    if (req.rooms() < 1 || req.rooms() > 3) {
      throw new AuthException(HttpStatus.BAD_REQUEST, "INVALID_ROOMS");
    }

    String fingerprint = fingerprint(req);
    bookings.lockCustomer(caller.id());

    // Idempotency replay: same key + same fingerprint → return cached result.
    Optional<BookingRepository.RequestResult> previous =
        bookings.findIdempotentResult(caller.id(), requestId);
    if (previous.isPresent()) {
      BookingRepository.RequestResult cached = previous.get();
      if (!cached.fingerprint().equals(fingerprint)) {
        throw new AuthException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_MISMATCH");
      }
      return replay(cached.body());
    }

    RoomType roomType = roomTypes.findById(req.roomTypeId())
        .orElseThrow(() -> new AuthException(HttpStatus.NOT_FOUND, "ROOM_TYPE_NOT_FOUND"));

    if (roomType.capacity() * req.rooms() < req.guests()) {
      throw new AuthException(HttpStatus.BAD_REQUEST, "CAPACITY_EXCEEDED");
    }

    // Detect similar active bookings before doing any work.
    if (!Boolean.TRUE.equals(req.confirmSimilar())) {
      List<Booking> similar = bookings.findActiveOverlapping(
          caller.id(), req.roomTypeId(), req.checkIn(), req.checkOut());
      if (!similar.isEmpty()) {
        List<BookingView> existing = similar.stream().map(bookings::view).toList();
        throw reject(caller, requestId, fingerprint, Map.of(
            "error", "SIMILAR_EXISTS", "existingBookings", existing));
      }
    }

    // Lock & validate every night, then reserve atomically.
    StayPricing.Available price = switch (StayPricing.evaluate(
        req.checkIn(), req.checkOut(), req.rooms(),
        date -> days.findForUpdate(roomType.id(), date).orElse(null))) {
      case StayPricing.Available available -> available;
      case StayPricing.Unavailable unavailable ->
          throw reject(caller, requestId, fingerprint, Map.of("error", unavailable.name()));
    };
    List<RoomTypeDay> nightRows = price.nights();
    BigDecimal amount = price.amount();
    if (req.confirmedAmount() == null || req.confirmedAmount().compareTo(amount) != 0) {
      throw reject(caller, requestId, fingerprint,
          Map.of("error", "PRICE_CHANGED", "currentAmount", amount.toPlainString()));
    }
    // All business rejections precede mutation; unexpected failures roll back everything.
    for (RoomTypeDay day : nightRows) {
      if (!bookings.reserveNight(req.roomTypeId(), day.stayDate(), req.rooms())) {
        throw new IllegalStateException("Locked inventory changed unexpectedly");
      }
    }
    Instant now = clock.instant();
    Instant deadline = now.plus(PAYMENT_TIMEOUT);
    Instant cancelDeadline = req.checkIn().atStartOfDay(ZoneId.of("Asia/Shanghai"))
        .toInstant().minus(CANCEL_FREE_WINDOW);

    // Snapshot the price composition so we never have to recompute from mutable calendar.
    String snapshot = buildSnapshot(roomType, nightRows, req, amount);

    long bookingId = bookings.insert(
        caller.id(), req.roomTypeId(), req.checkIn(), req.checkOut(),
        req.rooms(), req.guests(), req.contactName(), req.phone(), req.guestNames(),
        amount, snapshot, BookingState.PENDING_PAYMENT,
        now, deadline, cancelDeadline, roomType.penaltyPercent());

    for (RoomTypeDay day : nightRows) {
      bookings.insertNightAllocation(bookingId, day.stayDate(), req.rooms());
    }
    for (int ordinal = 1; ordinal <= req.rooms(); ordinal++) {
      bookings.insertStayDetail(bookingId, ordinal);
    }

    Booking booking = bookings.findById(bookingId).orElseThrow();
    BookingView view = bookings.view(booking);
    bookings.saveIdempotentResult(
        caller.id(), requestId, fingerprint, writeJson(view), now);
    auditLog.record(caller.id(), "BOOKING_CREATED", bookingId, "state=PENDING_PAYMENT");
    return view;
  }

  public List<BookingView> listMine(Account caller) {
    return (caller.role().requiresHotel() ? bookings.findForHotel(caller.hotelId())
        : bookings.findByAccount(caller.id())).stream().map(bookings::view).toList();
  }

  public BookingView getById(Account caller, long bookingId) {
    Booking booking = bookings.findById(bookingId)
        .orElseThrow(() -> new AuthException(HttpStatus.NOT_FOUND, "BOOKING_NOT_FOUND"));
    if (!canRead(caller, booking)) {
      throw new AuthException(HttpStatus.FORBIDDEN, "FORBIDDEN");
    }
    return bookings.view(booking);
  }

  private boolean canRead(Account caller, Booking booking) {
    return switch (caller.role()) {
      case ADMIN -> true;
      case CUSTOMER -> booking.accountId() == caller.id();
      case FRONTDESK, MANAGER -> {
        RoomType rt = roomTypes.findById(booking.roomTypeId()).orElse(null);
        yield rt != null && caller.hotelId() != null && rt.hotelId() == caller.hotelId();
      }
    };
  }

  private String fingerprint(CreateBookingRequest req) {
    String canonical = writeJson(java.util.Arrays.asList(req.roomTypeId(), req.checkIn(),
        req.checkOut(), req.rooms(), req.guests(), req.contactName(), req.phone(), req.guestNames(),
        Boolean.TRUE.equals(req.confirmSimilar()), req.confirmedAmount() == null ? null
            : req.confirmedAmount().stripTrailingZeros().toPlainString()));
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(digest.digest(canonical.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private String buildSnapshot(
      RoomType roomType, List<RoomTypeDay> nights, CreateBookingRequest req, BigDecimal amount) {
    Hotel hotel = hotels.requireById(roomType.hotelId());
    return writeJson(Map.of(
        "hotelName", hotel.name(),
        "hotelAddress", hotel.address(),
        "roomTypeName", roomType.name(),
        "capacity", roomType.capacity(),
        "penaltyPercent", roomType.penaltyPercent(),
        "rooms", req.rooms(),
        "guests", req.guests(),
        "amount", amount,
        "nights", nights.stream()
            .map(day -> Map.of("date", day.stayDate().toString(), "price", day.price()))
            .toList()));
  }

  private String writeJson(Object value) {
    try {
      return json.writeValueAsString(value);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private BookingView replay(String body) {
    try {
      JsonNode stored = json.readTree(body);
      if (stored.has("error")) {
        throw new BusinessRejected(body);
      }
      return json.treeToValue(stored, BookingView.class);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException(e);
    }
  }

  private BusinessRejected reject(Account caller, UUID requestId, String fingerprint,
      Map<String, Object> result) {
    String body = writeJson(result);
    bookings.saveIdempotentResult(caller.id(), requestId, fingerprint, body, clock.instant());
    return new BusinessRejected(body);
  }

  /** A persisted business outcome; only thrown before inventory is mutated. */
  public static class BusinessRejected extends RuntimeException {
    private final String body;

    public BusinessRejected(String body) {
      super("BOOKING_REJECTED");
      this.body = body;
    }

    public String body() {
      return body;
    }
  }
}
