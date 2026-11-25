package cn.edu.nju.hotel.account;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class AccountRepository {
  private final JdbcTemplate jdbc;

  public AccountRepository(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public Optional<Account> findByUsername(String username) {
    return jdbc.query(
            "SELECT id, username, password_hash, role, hotel_id, failures, locked_until "
                + "FROM account WHERE username = ?",
            mapper(),
            username)
        .stream()
        .findFirst();
  }

  public Optional<Account> findById(long id) {
    return jdbc.query(
            "SELECT id, username, password_hash, role, hotel_id, failures, locked_until "
                + "FROM account WHERE id = ?",
            mapper(),
            id)
        .stream()
        .findFirst();
  }

  /** Serialize password checks and counters for the same account within the login transaction. */
  public Optional<Account> findByUsernameForUpdate(String username) {
    return jdbc.query(
            "SELECT id, username, password_hash, role, hotel_id, failures, locked_until "
                + "FROM account WHERE username = ? FOR UPDATE",
            mapper(), username)
        .stream()
        .findFirst();
  }

  public long insert(String username, String passwordHash, Account.Role role, Long hotelId) {
    return jdbc.queryForObject(
        "INSERT INTO account(username, password_hash, role, hotel_id) "
            + "VALUES (?, ?, ?, ?) RETURNING id",
        Long.class,
        username,
        passwordHash,
        role.name(),
        hotelId);
  }

  public boolean hotelExists(long hotelId) {
    Integer count =
        jdbc.queryForObject("SELECT count(*) FROM hotel WHERE id = ?", Integer.class, hotelId);
    return count != null && count > 0;
  }

  public void resetFailures(long id) {
    jdbc.update("UPDATE account SET failures = 0, locked_until = NULL WHERE id = ?", id);
  }

  public void recordFailure(long id, int newFailures, Instant lockedUntil) {
    jdbc.update(
        "UPDATE account SET failures = ?, locked_until = ? WHERE id = ?",
        newFailures,
        lockedUntil == null ? null : Timestamp.from(lockedUntil),
        id);
  }

  private RowMapper<Account> mapper() {
    return (rs, rowNum) -> mapRow(rs);
  }

  private Account mapRow(ResultSet rs) throws SQLException {
    Long hotelId = rs.getObject("hotel_id", Long.class);
    Timestamp locked = rs.getTimestamp("locked_until");
    return new Account(
        rs.getLong("id"),
        rs.getString("username"),
        rs.getString("password_hash"),
        Account.Role.valueOf(rs.getString("role")),
        hotelId,
        rs.getInt("failures"),
        locked == null ? null : locked.toInstant());
  }
}
