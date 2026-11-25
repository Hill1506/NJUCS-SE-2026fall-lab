package cn.edu.nju.hotel.hotel;

import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class HotelRepository {
  private final JdbcTemplate jdbc;

  public HotelRepository(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public List<Hotel> findAll() {
    return jdbc.query("SELECT id, name, city, address FROM hotel ORDER BY id", mapper());
  }

  public Optional<Hotel> findById(long id) {
    return jdbc.query(
            "SELECT id, name, city, address FROM hotel WHERE id = ?", mapper(), id)
        .stream()
        .findFirst();
  }

  public long insert(String name, String city, String address) {
    return jdbc.queryForObject(
        "INSERT INTO hotel(name, city, address) VALUES (?, ?, ?) RETURNING id",
        Long.class,
        name,
        city,
        address);
  }

  public void update(long id, String name, String city, String address) {
    jdbc.update("UPDATE hotel SET name = ?, city = ?, address = ? WHERE id = ?",
        name, city, address, id);
  }

  private RowMapper<Hotel> mapper() {
    return (rs, rowNum) -> new Hotel(
        rs.getLong("id"),
        rs.getString("name"),
        rs.getString("city"),
        rs.getString("address"));
  }
}
