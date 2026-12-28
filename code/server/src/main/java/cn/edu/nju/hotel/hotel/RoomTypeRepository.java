package cn.edu.nju.hotel.hotel;

import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class RoomTypeRepository {
  private final JdbcTemplate jdbc;
  private final boolean sqlite;

  public RoomTypeRepository(JdbcTemplate jdbc, @Value("${spring.datasource.url}") String url) {
    this.jdbc = jdbc;
    sqlite = url.startsWith("jdbc:sqlite:");
  }

  public List<RoomType> findByHotel(long hotelId) {
    return jdbc.query(
        "SELECT id, hotel_id, name, capacity, penalty_percent FROM room_type "
            + "WHERE hotel_id = ? ORDER BY id",
        mapper(),
        hotelId);
  }

  public Optional<RoomType> findById(long id) {
    return findById(id, false);
  }

  // Serialize calendar writers even when a day does not yet exist to lock.
  Optional<RoomType> lockForCalendar(long id) {
    return findById(id, true);
  }

  private Optional<RoomType> findById(long id, boolean lock) {
    return jdbc.query(
            "SELECT id, hotel_id, name, capacity, penalty_percent FROM room_type WHERE id = ?"
                + (lock && !sqlite ? " FOR NO KEY UPDATE" : ""),
            mapper(),
            id)
        .stream()
        .findFirst();
  }

  public long insert(long hotelId, String name, int capacity, int penaltyPercent) {
    return jdbc.queryForObject(
        "INSERT INTO room_type(hotel_id, name, capacity, penalty_percent) "
            + "VALUES (?, ?, ?, ?) RETURNING id",
        Long.class,
        hotelId,
        name,
        capacity,
        penaltyPercent);
  }

  public void update(long id, String name, int capacity, int penaltyPercent) {
    jdbc.update("UPDATE room_type SET name = ?, capacity = ?, penalty_percent = ? WHERE id = ?",
        name, capacity, penaltyPercent, id);
  }

  private RowMapper<RoomType> mapper() {
    return (rs, rowNum) -> new RoomType(
        rs.getLong("id"),
        rs.getLong("hotel_id"),
        rs.getString("name"),
        rs.getInt("capacity"),
        rs.getInt("penalty_percent"));
  }
}
