package cn.edu.nju.hotel.hotel;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class RoomTypeDayRepository {
  private final JdbcTemplate jdbc;

  public RoomTypeDayRepository(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public Optional<RoomTypeDay> find(long roomTypeId, LocalDate stayDate) {
    return jdbc.query(
            "SELECT room_type_id, stay_date, price, total, occupied, stopped "
                + "FROM room_type_day WHERE room_type_id = ? AND stay_date = ?",
            mapper(),
            roomTypeId,
            stayDate)
        .stream()
        .findFirst();
  }

  public Optional<RoomTypeDay> findForUpdate(long roomTypeId, LocalDate stayDate) {
    return jdbc.query("SELECT room_type_id, stay_date, price, total, occupied, stopped "
        + "FROM room_type_day WHERE room_type_id = ? AND stay_date = ? FOR UPDATE",
        mapper(), roomTypeId, stayDate).stream().findFirst();
  }

  /** All calendar rows for a hotel's room types over [checkIn, checkOut). */
  public List<RoomTypeDay> findRangeByHotel(long hotelId, LocalDate checkIn, LocalDate checkOut) {
    return jdbc.query(
        "SELECT rtd.room_type_id, rtd.stay_date, rtd.price, rtd.total, rtd.occupied, rtd.stopped "
            + "FROM room_type_day rtd JOIN room_type rt ON rt.id = rtd.room_type_id "
            + "WHERE rt.hotel_id = ? AND rtd.stay_date >= ? AND rtd.stay_date < ?",
        mapper(),
        hotelId,
        checkIn,
        checkOut);
  }

  public RoomTypeDay upsert(long roomTypeId, LocalDate stayDate, java.math.BigDecimal price, int total) {
    return jdbc.queryForObject(
        "INSERT INTO room_type_day(room_type_id, stay_date, price, total) VALUES (?, ?, ?, ?) "
            + "ON CONFLICT (room_type_id, stay_date) "
            + "DO UPDATE SET price = EXCLUDED.price, total = EXCLUDED.total "
            + "RETURNING room_type_id, stay_date, price, total, occupied, stopped",
        mapper(),
        roomTypeId,
        stayDate,
        price,
        total);
  }

  private RowMapper<RoomTypeDay> mapper() {
    return (rs, rowNum) -> new RoomTypeDay(
        rs.getLong("room_type_id"),
        rs.getDate("stay_date").toLocalDate(),
        rs.getBigDecimal("price"),
        rs.getInt("total"),
        rs.getInt("occupied"),
        rs.getBoolean("stopped"));
  }
}
