package cn.edu.nju.hotel.booking;

import cn.edu.nju.hotel.booking.dto.BookingView;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class BookingRepository {
  private final JdbcTemplate jdbc;

  public BookingRepository(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** Attach the persisted refund outcome to current cancelled-order views. */
  public BookingView view(Booking booking) {
    if (booking.state() != BookingState.CANCELLED) {
      return BookingView.of(booking);
    }
    return jdbc.query("SELECT state, amount FROM refund WHERE booking_id = ?",
        (rs, row) -> BookingView.of(booking, rs.getString("state"), rs.getBigDecimal("amount")),
        booking.id()).stream().findFirst().orElseGet(() -> BookingView.of(booking));
  }

  public void lockCustomer(long accountId) {
    jdbc.queryForObject("SELECT id FROM account WHERE id = ? FOR UPDATE", Long.class, accountId);
  }

  public Optional<Booking> findById(long id) {
    return jdbc.query(selectBase() + " WHERE id = ?", mapper(), id).stream().findFirst();
  }

  Optional<Long> findOwner(long id) {
    return jdbc.queryForList("SELECT account_id FROM booking WHERE id = ?", Long.class, id)
        .stream().findFirst();
  }

  Optional<Booking> findForUpdate(long id) {
    return jdbc.query(selectBase() + " WHERE id = ? FOR UPDATE", mapper(), id)
        .stream().findFirst();
  }

  public List<Booking> findForHotel(Long hotelId) {
    return jdbc.query(selectBase() + " WHERE room_type_id IN "
        + "(SELECT id FROM room_type WHERE hotel_id=?) ORDER BY id DESC", mapper(), hotelId);
  }

  public List<Booking> findByAccount(long accountId) {
    return jdbc.query(selectBase() + " WHERE account_id = ? ORDER BY id DESC", mapper(), accountId);
  }

  /** Find active (non-terminal) bookings for the same customer + room_type + overlapping dates. */
  public List<Booking> findActiveOverlapping(
      long accountId, long roomTypeId, LocalDate checkIn, LocalDate checkOut) {
    return jdbc.query(selectBase()
            + " WHERE account_id = ? AND room_type_id = ?"
            + "   AND state NOT IN ('CANCELLED','COMPLETED','NO_SHOW')"
            + "   AND check_in < ? AND check_out > ?",
        mapper(),
        accountId, roomTypeId, checkOut, checkIn);
  }

  public long insert(
      long accountId,
      long roomTypeId,
      LocalDate checkIn,
      LocalDate checkOut,
      int rooms,
      int guests,
      String contactName,
      String phone,
      String guestNames,
      BigDecimal amount,
      String snapshot,
      BookingState state,
      Instant createdAt,
      Instant deadline,
      Instant cancelDeadline,
      int penaltyPercent) {
    org.postgresql.util.PGobject jsonb = new org.postgresql.util.PGobject();
    jsonb.setType("jsonb");
    try {
      jsonb.setValue(snapshot);
    } catch (java.sql.SQLException e) {
      throw new IllegalStateException(e);
    }
    return jdbc.queryForObject(
        "INSERT INTO booking(account_id, room_type_id, check_in, check_out, rooms, guests,"
            + " contact_name, phone, guest_names, amount, snapshot, state, created_at,"
            + " deadline, cancel_deadline, penalty_percent)"
            + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) RETURNING id",
        Long.class,
        accountId, roomTypeId, checkIn, checkOut, rooms, guests,
        contactName, phone, guestNames, amount, jsonb, state.name(),
        Timestamp.from(createdAt), Timestamp.from(deadline),
        Timestamp.from(cancelDeadline), penaltyPercent);
  }

  /** Atomically reserve `rooms` for one night. Returns true iff the row was updated. */
  public boolean reserveNight(long roomTypeId, LocalDate stayDate, int rooms) {
    int updated = jdbc.update(
        "UPDATE room_type_day SET occupied = occupied + ? "
            + "WHERE room_type_id = ? AND stay_date = ? "
            + "  AND stopped = FALSE AND total - occupied >= ?",
        rooms, roomTypeId, stayDate, rooms);
    return updated == 1;
  }

  public void insertNightAllocation(long bookingId, LocalDate stayDate, int rooms) {
    jdbc.update(
        "INSERT INTO night_allocation(booking_id, stay_date, rooms) VALUES (?, ?, ?)",
        bookingId, stayDate, rooms);
  }

  public void insertStayDetail(long bookingId, int ordinal) {
    jdbc.update("INSERT INTO stay_detail(booking_id, ordinal) VALUES (?, ?)",
        bookingId, ordinal);
  }

  record RequestResult(String fingerprint, String body) {}

  Optional<RequestResult> findIdempotentResult(long accountId, UUID requestId) {
    return jdbc.query(
            "SELECT fingerprint, result::text FROM request_result WHERE account_id = ? AND request_id = ?",
            (rs, rn) -> new RequestResult(rs.getString(1), rs.getString(2)),
            accountId, requestId)
        .stream().findFirst();
  }

  void saveIdempotentResult(
      long accountId, UUID requestId, String fingerprint, String resultJson, Instant now) {
    jdbc.update(
        "INSERT INTO request_result(account_id, request_id, fingerprint, result, created_at)"
            + " VALUES (?, ?, ?, ?::jsonb, ?)",
        accountId, requestId, fingerprint, resultJson, Timestamp.from(now));
  }

  private String selectBase() {
    return "SELECT id, account_id, room_type_id, check_in, check_out, rooms, guests,"
        + " contact_name, phone, guest_names, amount, snapshot::text AS snapshot,"
        + " state, version, created_at, deadline, cancel_deadline, penalty_percent"
        + " FROM booking";
  }

  private RowMapper<Booking> mapper() {
    return (rs, rn) -> new Booking(
        rs.getLong("id"),
        rs.getLong("account_id"),
        rs.getLong("room_type_id"),
        rs.getDate("check_in").toLocalDate(),
        rs.getDate("check_out").toLocalDate(),
        rs.getInt("rooms"),
        rs.getInt("guests"),
        rs.getString("contact_name"),
        rs.getString("phone"),
        rs.getString("guest_names"),
        rs.getBigDecimal("amount"),
        rs.getString("snapshot"),
        BookingState.valueOf(rs.getString("state")),
        rs.getInt("version"),
        rs.getTimestamp("created_at").toInstant(),
        rs.getTimestamp("deadline") == null ? null : rs.getTimestamp("deadline").toInstant(),
        rs.getTimestamp("cancel_deadline").toInstant(),
        rs.getInt("penalty_percent"));
  }
}
