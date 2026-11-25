package cn.edu.nju.hotel.booking;

import cn.edu.nju.hotel.account.Account;
import cn.edu.nju.hotel.account.AuditLogRepository;
import cn.edu.nju.hotel.account.AuthException;
import cn.edu.nju.hotel.booking.dto.BookingView;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StayService {
  private final JdbcTemplate jdbc;
  private final BookingLifecycleService lifecycle;
  private final AuditLogRepository audit;
  private final Clock clock;

  public StayService(JdbcTemplate jdbc, BookingLifecycleService lifecycle,
      AuditLogRepository audit, Clock clock) {
    this.jdbc = jdbc;
    this.lifecycle = lifecycle;
    this.audit = audit;
    this.clock = clock;
  }

  public record Room(long id, String number, String state) {}

  public List<Room> rooms(Account caller, long type) {
    requireHotel(caller, type);
    return jdbc.query("SELECT id, number, state FROM physical_room WHERE room_type_id=? ORDER BY id",
        (rs, row) -> new Room(rs.getLong(1), rs.getString(2), rs.getString(3)), type);
  }

  @Transactional
  public BookingView checkIn(Account caller, long id, List<Long> roomIds, boolean identityChecked) {
    Booking b = lifecycle.requireLockedBooking(id);
    requireHotel(caller, b.roomTypeId());
    if (!identityChecked || roomIds == null || roomIds.size() != b.rooms()
        || roomIds.stream().anyMatch(java.util.Objects::isNull) || roomIds.stream().distinct().count() != b.rooms()) {
      throw new AuthException(HttpStatus.BAD_REQUEST, "CHECKIN_DETAILS_REQUIRED");
    }
    List<Long> sorted = roomIds.stream().sorted().toList();
    if (b.state() == BookingState.CHECKED_IN) {
      List<Long> assigned = jdbc.queryForList(
          "SELECT room_id FROM stay_detail WHERE booking_id=? ORDER BY room_id", Long.class, id);
      if (!assigned.equals(sorted)) {
        throw new AuthException(HttpStatus.CONFLICT, "ROOM_ASSIGNMENT_MISMATCH");
      }
      return BookingView.of(b);
    }
    LocalDate today = clock.instant().atZone(ZoneId.of("Asia/Shanghai")).toLocalDate();
    if (b.state() != BookingState.CONFIRMED || today.isBefore(b.checkIn())
        || !today.isBefore(b.checkOut())) {
      throw new AuthException(HttpStatus.CONFLICT, "CHECKIN_NOT_ALLOWED");
    }
    // Validate every selected physical room under lock before assigning any room.
    for (long room : sorted) {
      List<String> state = jdbc.queryForList("SELECT state FROM physical_room "
          + "WHERE id=? AND room_type_id=? FOR UPDATE", String.class, room, b.roomTypeId());
      if (state.size() != 1 || !"CLEAN".equals(state.get(0))) {
        throw new AuthException(HttpStatus.CONFLICT, "ROOM_NOT_READY");
      }
    }
    for (int i = 0; i < sorted.size(); i++) {
      jdbc.update("UPDATE physical_room SET state='OCCUPIED' WHERE id=?", sorted.get(i));
      int changed = jdbc.update("UPDATE stay_detail SET room_id=?, state='CHECKED_IN' "
          + "WHERE booking_id=? AND ordinal=?", sorted.get(i), id, i + 1);
      if (changed != 1) {
        throw new IllegalStateException("Missing stay detail");
      }
    }
    jdbc.update("UPDATE booking SET state='CHECKED_IN', version=version+1 WHERE id=?", id);
    audit.record(caller.id(), "CHECKED_IN", id, "identityChecked=true; rooms=" + sorted);
    return lifecycle.bookingView(id);
  }

  @Transactional
  public BookingView checkOut(Account caller, long id) {
    Booking b = lifecycle.requireLockedBooking(id);
    requireHotel(caller, b.roomTypeId());
    if (b.state() == BookingState.COMPLETED) {
      return BookingView.of(b);
    }
    LocalDate today = clock.instant().atZone(ZoneId.of("Asia/Shanghai")).toLocalDate();
    if (b.state() != BookingState.CHECKED_IN || today.isBefore(b.checkOut())) {
      throw new AuthException(HttpStatus.CONFLICT, "CHECKOUT_NOT_ALLOWED");
    }
    List<Long> assigned = jdbc.queryForList("SELECT room_id FROM stay_detail "
        + "WHERE booking_id=? AND state='CHECKED_IN' ORDER BY room_id", Long.class, id);
    if (assigned.size() != b.rooms()) {
      throw new IllegalStateException("Incomplete room assignment");
    }
    for (long room : assigned) {
      int changed = jdbc.update("UPDATE physical_room SET state='DIRTY' WHERE id=? AND state='OCCUPIED'", room);
      if (changed != 1) {
        throw new IllegalStateException("Room is not occupied");
      }
    }
    jdbc.update("UPDATE stay_detail SET state='COMPLETED' WHERE booking_id=?", id);
    jdbc.update("UPDATE booking SET state='COMPLETED', version=version+1 WHERE id=?", id);
    audit.record(caller.id(), "CHECKED_OUT", id, "rooms=DIRTY");
    return lifecycle.bookingView(id);
  }

  @Transactional
  public void clean(Account caller, long room) {
    Long type = jdbc.queryForList("SELECT room_type_id FROM physical_room WHERE id=?",
        Long.class, room).stream().findFirst().orElseThrow(() ->
            new AuthException(HttpStatus.NOT_FOUND, "ROOM_NOT_FOUND"));
    requireHotel(caller, type);
    String state = jdbc.queryForObject("SELECT state FROM physical_room WHERE id=? FOR UPDATE", String.class, room);
    if ("OCCUPIED".equals(state)) {
      throw new AuthException(HttpStatus.CONFLICT, "ROOM_OCCUPIED");
    }
    if ("DIRTY".equals(state)) {
      jdbc.update("UPDATE physical_room SET state='CLEAN' WHERE id=?", room);
      audit.record(caller.id(), "ROOM_CLEANED", room, "previous=DIRTY");
    }
  }

  private void requireHotel(Account caller, long type) {
    Long hotel = jdbc.queryForList("SELECT hotel_id FROM room_type WHERE id=?", Long.class, type)
        .stream().findFirst().orElse(null);
    if (caller.role() != Account.Role.FRONTDESK || caller.hotelId() == null
        || !caller.hotelId().equals(hotel)) {
      throw new AuthException(HttpStatus.FORBIDDEN, "FORBIDDEN");
    }
  }
}
