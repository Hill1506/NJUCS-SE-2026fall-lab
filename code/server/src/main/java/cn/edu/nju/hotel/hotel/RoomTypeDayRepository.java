package cn.edu.nju.hotel.hotel;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class RoomTypeDayRepository {
  private static final String COLUMNS = "room_type_id, stay_date, price, total, occupied, stopped";
  private static final String PUBLIC_DAYS =
      "SELECT i.id, d.room_type_id, d.stay_date, d.price, d.total, d.occupied, d.stopped "
          + "FROM public_item i JOIN room_type_day d USING(room_type_id, stay_date)";
  private final JdbcTemplate jdbc;
  private final boolean sqlite;
  private final String lock;

  public RoomTypeDayRepository(JdbcTemplate jdbc, @Value("${spring.datasource.url}") String url) {
    this.jdbc = jdbc;
    sqlite = url.startsWith("jdbc:sqlite:");
    lock = sqlite ? "" : " FOR UPDATE";
  }

  private Object date(LocalDate day) {
    return sqlite ? day.toString() : day;
  }

  private RoomTypeDay mapDay(ResultSet rs, int row) throws SQLException {
    return new RoomTypeDay(rs.getLong("room_type_id"),
        LocalDate.parse(rs.getString("stay_date")),
        sqlite ? BigDecimal.valueOf(rs.getLong("price"), 2) : rs.getBigDecimal("price"),
        rs.getInt("total"), rs.getInt("occupied"), rs.getBoolean("stopped"));
  }

  public Optional<RoomTypeDay> find(long roomTypeId, LocalDate stayDate) {
    return find(roomTypeId, stayDate, false);
  }

  public Optional<RoomTypeDay> findForUpdate(long roomTypeId, LocalDate stayDate) {
    return find(roomTypeId, stayDate, true);
  }

  private Optional<RoomTypeDay> find(long roomTypeId, LocalDate stayDate, boolean forUpdate) {
    return jdbc.query("SELECT " + COLUMNS + " FROM room_type_day WHERE room_type_id=? AND stay_date=?"
        + (forUpdate ? lock : ""), this::mapDay, roomTypeId, date(stayDate)).stream().findFirst();
  }

  public List<RoomTypeDay> findRangeByHotel(long hotelId, LocalDate checkIn, LocalDate checkOut) {
    return jdbc.query(
        "SELECT d.room_type_id, d.stay_date, d.price, d.total, d.occupied, d.stopped "
            + "FROM room_type_day d JOIN room_type rt ON rt.id=d.room_type_id "
            + "WHERE rt.hotel_id=? AND d.stay_date>=? AND d.stay_date<?",
        this::mapDay, hotelId, date(checkIn), date(checkOut));
  }

  public RoomTypeDay upsert(long roomTypeId, LocalDate stayDate, BigDecimal price, int total) {
    Object storedPrice = sqlite ? price.movePointRight(2).longValueExact() : price;
    return jdbc.queryForObject(
        "INSERT INTO room_type_day(room_type_id, stay_date, price, total) VALUES (?, ?, ?, ?) "
            + "ON CONFLICT (room_type_id, stay_date) "
            + "DO UPDATE SET price = EXCLUDED.price, total = EXCLUDED.total RETURNING " + COLUMNS,
        this::mapDay, roomTypeId, date(stayDate), storedPrice, total);
  }

  // Even the first allocation must be serialized, before a default room type exists.
  Optional<Long> lockPublicCalendar() {
    jdbc.queryForObject("SELECT singleton FROM system_state WHERE singleton=1" + lock, Integer.class);
    return jdbc.queryForList("SELECT room_type_id FROM public_calendar WHERE singleton=1", Long.class)
        .stream().findFirst();
  }

  void bindCalendar(long roomTypeId) {
    jdbc.update("INSERT INTO public_calendar(singleton, room_type_id) VALUES(1,?)", roomTypeId);
  }

  Optional<LocalDate> lastDate(long roomTypeId) {
    return jdbc.queryForList("SELECT stay_date FROM room_type_day WHERE room_type_id=? "
        + "ORDER BY stay_date DESC LIMIT 1", String.class, roomTypeId)
        .stream().findFirst().map(LocalDate::parse);
  }

  long publish(RoomTypeDay day) {
    return jdbc.queryForObject("INSERT INTO public_item(room_type_id, stay_date) VALUES (?,?) RETURNING id",
        Long.class, day.roomTypeId(), date(day.stayDate()));
  }

  record PublishedDay(long id, RoomTypeDay day) {}

  List<PublishedDay> published() {
    return jdbc.query(PUBLIC_DAYS + " ORDER BY i.id",
        (rs, row) -> new PublishedDay(rs.getLong("id"), mapDay(rs, row)));
  }

  Optional<RoomTypeDay> published(long id, boolean forUpdate) {
    return jdbc.query(PUBLIC_DAYS + " WHERE i.id=?" + (forUpdate ? lock : ""), this::mapDay, id)
        .stream().findFirst();
  }

  void unpublish(long id, RoomTypeDay day) {
    jdbc.update("DELETE FROM public_item WHERE id=?", id);
    // A PostgreSQL booking may still need its inventory row for cancellation.
    if (day.occupied() == 0) {
      jdbc.update("DELETE FROM room_type_day WHERE room_type_id=? AND stay_date=?",
          day.roomTypeId(), date(day.stayDate()));
    } else {
      jdbc.update("UPDATE room_type_day SET stopped=TRUE WHERE room_type_id=? AND stay_date=?",
          day.roomTypeId(), date(day.stayDate()));
    }
  }
}
