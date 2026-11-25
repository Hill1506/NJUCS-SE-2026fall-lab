package cn.edu.nju.hotel.booking;

import cn.edu.nju.hotel.account.Account;
import cn.edu.nju.hotel.account.AuditLogRepository;
import cn.edu.nju.hotel.account.AuthException;
import cn.edu.nju.hotel.booking.dto.BookingView;
import cn.edu.nju.hotel.hotel.RoomTypeRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BookingLifecycleService {
  private static final Duration CONFIRMATION_TIMEOUT = Duration.ofMinutes(15);
  private static final String PAYMENT_EXPIRED = "PAYMENT_EXPIRED";
  private static final String CONFIRMATION_EXPIRED = "CONFIRMATION_EXPIRED";

  private final BookingRepository bookings;
  private final LifecycleRepository lifecycle;
  private final RoomTypeRepository roomTypes;
  private final AuditLogRepository auditLog;
  private final Clock clock;

  public BookingLifecycleService(
      BookingRepository bookings, LifecycleRepository lifecycle, RoomTypeRepository roomTypes,
      AuditLogRepository auditLog, Clock clock) {
    this.bookings = bookings;
    this.lifecycle = lifecycle;
    this.roomTypes = roomTypes;
    this.auditLog = auditLog;
    this.clock = clock;
  }

  @Transactional(noRollbackFor = CommittedRejection.class)
  public BookingView pay(Account caller, long bookingId, boolean simulateFailure) {
    if (caller.role() != Account.Role.CUSTOMER) {
      throw new AuthException(HttpStatus.FORBIDDEN, "FORBIDDEN");
    }
    Booking booking = requireLockedBooking(bookingId);
    if (booking.accountId() != caller.id()) {
      throw new AuthException(HttpStatus.FORBIDDEN, "FORBIDDEN");
    }
    if (lifecycle.hasPayment(bookingId)) {
      return BookingView.of(booking);
    }
    requireState(booking, BookingState.PENDING_PAYMENT);
    Instant now = clock.instant();
    if (expireIfDue(booking, now, caller.id())) {
      throw new CommittedRejection(PAYMENT_EXPIRED);
    }
    if (simulateFailure) {
      auditLog.record(caller.id(), "PAYMENT_FAILED", bookingId, "state=PENDING_PAYMENT");
      throw new CommittedRejection("PAYMENT_FAILED");
    }

    lifecycle.insertPayment(booking, now);
    lifecycle.transition(bookingId, BookingState.PENDING_CONFIRM,
        now.plus(CONFIRMATION_TIMEOUT), null);
    auditLog.record(caller.id(), "PAYMENT_SUCCEEDED", bookingId, "state=PENDING_CONFIRM");
    return bookingView(bookingId);
  }

  @Transactional(noRollbackFor = CommittedRejection.class)
  public BookingView decide(Account caller, long bookingId, boolean accept) {
    if (!caller.role().requiresHotel()) {
      throw new AuthException(HttpStatus.FORBIDDEN, "FORBIDDEN");
    }
    Booking booking = requireLockedBooking(bookingId);
    long hotelId = roomTypes.findById(booking.roomTypeId()).orElseThrow().hotelId();
    if (caller.hotelId() == null || caller.hotelId() != hotelId) {
      throw new AuthException(HttpStatus.FORBIDDEN, "FORBIDDEN");
    }
    Boolean previousDecision = lifecycle.hotelDecision(bookingId);
    if (previousDecision != null && previousDecision == accept) {
      return BookingView.of(booking);
    }
    requireState(booking, BookingState.PENDING_CONFIRM);
    Instant now = clock.instant();
    if (expireIfDue(booking, now, caller.id())) {
      throw new CommittedRejection(CONFIRMATION_EXPIRED);
    }

    if (accept) {
      lifecycle.transition(bookingId, BookingState.CONFIRMED, null, true);
      auditLog.record(caller.id(), "BOOKING_CONFIRMED", bookingId, "state=CONFIRMED");
    } else {
      cancel(booking, now, caller.id(), "BOOKING_REJECTED", false);
    }
    return bookingView(bookingId);
  }

  @Transactional
  public BookingView cancelByCustomer(Account caller, long id, boolean refundFailure) {
    Booking booking = requireLockedBooking(id);
    if (caller.role() != Account.Role.CUSTOMER || booking.accountId() != caller.id()) {
      throw new AuthException(HttpStatus.FORBIDDEN, "FORBIDDEN");
    }
    if (booking.state() == BookingState.CANCELLED) {
      return BookingView.of(booking);
    }
    if (booking.state() != BookingState.PENDING_PAYMENT
        && booking.state() != BookingState.PENDING_CONFIRM && booking.state() != BookingState.CONFIRMED) {
      throw new AuthException(HttpStatus.CONFLICT, "INVALID_BOOKING_STATE");
    }
    Instant now = clock.instant();
    if (expireIfDue(booking, now, caller.id())) {
      return bookingView(id);
    }
    java.math.BigDecimal refund = booking.amount();
    if (booking.state() == BookingState.CONFIRMED && now.isAfter(booking.cancelDeadline())) {
      java.math.BigDecimal fee = booking.amount().multiply(
          java.math.BigDecimal.valueOf(booking.penaltyPercent())).divide(
              java.math.BigDecimal.valueOf(100), 2, java.math.RoundingMode.HALF_UP);
      refund = refund.subtract(fee);
    }
    lifecycle.releaseNights(booking);
    lifecycle.transition(id, BookingState.CANCELLED, null, null);
    lifecycle.cancelStayDetails(id);
    auditLog.record(caller.id(), "BOOKING_CANCELLED", id, "previous=" + booking.state());
    if (lifecycle.hasPayment(id)) {
      lifecycle.insertRefund(id, refund, now, refundFailure);
      auditLog.record(caller.id(), refundFailure ? "REFUND_FAILED" : "REFUND_COMPLETED", id,
          "amount=" + refund.toPlainString());
    }
    return bookingView(id);
  }

  @Transactional
  public void retryRefund(Account caller, long id) {
    if (caller.role() != Account.Role.ADMIN) {
      throw new AuthException(HttpStatus.FORBIDDEN, "FORBIDDEN");
    }
    requireLockedBooking(id);
    if (lifecycle.retryRefund(id, clock.instant())) {
      auditLog.record(caller.id(), "REFUND_COMPLETED", id, "reason=ADMIN_RETRY");
    }
  }

  @Transactional
  public void expire(long bookingId) {
    lockBooking(bookingId).ifPresent(booking -> expireIfDue(booking, clock.instant(), null));
  }

  public List<Long> overdueIds() {
    return lifecycle.overdueIds(clock.instant());
  }

  private boolean expireIfDue(Booking booking, Instant now, Long actorId) {
    String action = switch (booking.state()) {
      case PENDING_PAYMENT -> PAYMENT_EXPIRED;
      case PENDING_CONFIRM -> CONFIRMATION_EXPIRED;
      default -> null;
    };
    if (action == null || now.isBefore(booking.deadline())) {
      return false;
    }
    cancel(booking, now, actorId, action, null);
    return true;
  }

  private void cancel(Booking booking, Instant now, Long actorId, String action, Boolean decision) {
    long bookingId = booking.id();
    lifecycle.releaseNights(booking);
    lifecycle.transition(bookingId, BookingState.CANCELLED, null, decision);
    lifecycle.cancelStayDetails(bookingId);
    auditLog.record(actorId, action, bookingId, "state=CANCELLED");
    if (booking.state() == BookingState.PENDING_CONFIRM) {
      lifecycle.insertFullRefund(bookingId, now);
      auditLog.record(actorId, "REFUND_COMPLETED", bookingId, "reason=" + action);
    }
  }

  Booking requireLockedBooking(long bookingId) {
    return lockBooking(bookingId)
        .orElseThrow(() -> new AuthException(HttpStatus.NOT_FOUND, "BOOKING_NOT_FOUND"));
  }

  private Optional<Booking> lockBooking(long bookingId) {
    Optional<Long> owner = bookings.findOwner(bookingId);
    if (owner.isEmpty()) {
      return Optional.empty();
    }
    // Match booking creation's customer-before-calendar lock order, including audit FK locks.
    bookings.lockCustomer(owner.get());
    return bookings.findForUpdate(bookingId);
  }

  BookingView bookingView(long id) {
    return BookingView.of(bookings.findById(id).orElseThrow());
  }

  private static void requireState(Booking booking, BookingState state) {
    if (booking.state() != state) {
      throw new AuthException(HttpStatus.CONFLICT, "INVALID_BOOKING_STATE");
    }
  }

  /** An HTTP conflict that preserves the recorded failure or completed expiration. */
  private static final class CommittedRejection extends AuthException {
    CommittedRejection(String code) {
      super(HttpStatus.CONFLICT, code);
    }
  }
}
