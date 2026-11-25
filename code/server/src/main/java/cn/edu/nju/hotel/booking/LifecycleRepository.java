package cn.edu.nju.hotel.booking;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class LifecycleRepository {
  private final JdbcTemplate jdbc;

  public LifecycleRepository(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  Boolean hotelDecision(long bookingId) {
    return jdbc.queryForObject("SELECT hotel_accepted FROM booking WHERE id = ?",
        Boolean.class, bookingId);
  }

  void transition(long bookingId, BookingState state, Instant deadline, Boolean hotelAccepted) {
    int updated = jdbc.update(
        "UPDATE booking SET state = ?, deadline = ?, version = version + 1,"
            + " hotel_accepted = COALESCE(?, hotel_accepted) WHERE id = ?",
        state.name(), deadline == null ? null : Timestamp.from(deadline), hotelAccepted, bookingId);
    requireOneRow(updated, "Booking transition did not update one row");
  }

  boolean hasPayment(long bookingId) {
    return Boolean.TRUE.equals(jdbc.queryForObject(
        "SELECT EXISTS (SELECT 1 FROM payment WHERE booking_id = ?)", Boolean.class, bookingId));
  }

  void insertPayment(Booking booking, Instant now) {
    int inserted = jdbc.update("INSERT INTO payment(booking_id, amount, paid_at) VALUES (?, ?, ?)",
        booking.id(), booking.amount(), Timestamp.from(now));
    requireOneRow(inserted, "Payment was not inserted");
  }

  void insertFullRefund(long bookingId, Instant now) {
    int inserted = jdbc.update(
        "INSERT INTO refund(booking_id, amount, state, completed_at)"
            + " SELECT booking_id, amount, 'COMPLETED', ? FROM payment WHERE booking_id = ?",
        Timestamp.from(now), bookingId);
    requireOneRow(inserted, "Full refund requires a payment");
  }

  void insertRefund(long id, java.math.BigDecimal amount, Instant now, boolean fail) {
    int changed = jdbc.update("INSERT INTO refund(booking_id, amount, state, completed_at) "
        + "SELECT booking_id, ?, ?, ? FROM payment WHERE booking_id=? AND amount >= ?",
        amount, fail ? "FAILED" : "COMPLETED", fail ? null : Timestamp.from(now), id, amount);
    requireOneRow(changed, "Refund must not exceed payment");
  }

  boolean retryRefund(long id, Instant now) {
    String state = jdbc.query("SELECT state FROM refund WHERE booking_id=? FOR UPDATE",
        (rs, row) -> rs.getString(1), id).stream().findFirst()
        .orElseThrow(() -> new cn.edu.nju.hotel.account.AuthException(
            org.springframework.http.HttpStatus.NOT_FOUND, "REFUND_NOT_FOUND"));
    if ("COMPLETED".equals(state)) {
      return false;
    }
    requireOneRow(jdbc.update("UPDATE refund SET state='COMPLETED', completed_at=? "
        + "WHERE booking_id=? AND amount <= (SELECT amount FROM payment WHERE booking_id=?)",
        Timestamp.from(now), id, id), "Invalid refund amount");
    return true;
  }

  List<Long> overdueIds(Instant now) {
    return jdbc.queryForList(
        "SELECT id FROM booking WHERE state IN ('PENDING_PAYMENT', 'PENDING_CONFIRM')"
            + " AND deadline <= ? ORDER BY deadline, id",
        Long.class, Timestamp.from(now));
  }

  void releaseNights(Booking booking) {
    List<NightAllocation> nights = jdbc.query(
        "SELECT stay_date, rooms FROM night_allocation"
            + " WHERE booking_id = ? AND released = FALSE ORDER BY stay_date",
        (rs, row) -> new NightAllocation(rs.getObject("stay_date", LocalDate.class),
            rs.getInt("rooms")), booking.id());
    for (NightAllocation night : nights) {
      int released = jdbc.update(
          "UPDATE room_type_day SET occupied = occupied - ?"
              + " WHERE room_type_id = ? AND stay_date = ? AND occupied >= ?",
          night.rooms(), booking.roomTypeId(), night.date(), night.rooms());
      requireOneRow(released, "Reserved inventory is missing");
      int marked = jdbc.update(
          "UPDATE night_allocation SET released = TRUE"
              + " WHERE booking_id = ? AND stay_date = ? AND released = FALSE",
          booking.id(), night.date());
      requireOneRow(marked, "Locked booking allocation changed unexpectedly");
    }
  }

  void cancelStayDetails(long bookingId) {
    jdbc.update("UPDATE stay_detail SET state = 'CANCELLED' WHERE booking_id = ?", bookingId);
  }

  private static void requireOneRow(int changed, String error) {
    if (changed != 1) {
      throw new IllegalStateException(error);
    }
  }

  private record NightAllocation(LocalDate date, int rooms) {}
}
