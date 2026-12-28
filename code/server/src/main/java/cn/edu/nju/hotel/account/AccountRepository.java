package cn.edu.nju.hotel.account;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class AccountRepository implements AccountStore {
  private static final String SELECT =
      "SELECT id, username, COALESCE(display_name, username) AS display_name, status, "
          + "password_hash, role, hotel_id, failures, locked_until FROM account ";
  private static final RowMapper<Account> MAPPER = (rs, row) -> {
    long hotelId = rs.getLong("hotel_id");
    Long hotel = rs.wasNull() ? null : hotelId;
    Timestamp locked = rs.getTimestamp("locked_until");
    return new Account(rs.getLong("id"), rs.getString("username"), rs.getString("display_name"),
        rs.getString("status"), rs.getString("password_hash"), Account.Role.valueOf(rs.getString("role")),
        hotel, rs.getInt("failures"), locked == null ? null : locked.toInstant());
  };

  private final JdbcTemplate jdbc;
  private final String lockSuffix;

  public AccountRepository(JdbcTemplate jdbc, @Value("${spring.datasource.url}") String url) {
    this.jdbc = jdbc;
    // The SQLite profile serializes transactions on one connection.
    lockSuffix = url.startsWith("jdbc:sqlite:") ? "" : " FOR UPDATE";
  }

  public boolean initialized() {
    return Boolean.TRUE.equals(jdbc.queryForObject(
        "SELECT initial_admin_id IS NOT NULL FROM system_state WHERE singleton=1", Boolean.class));
  }

  public boolean claimBootstrap() {
    // First statement in the transaction acquires a write lock, even for an empty account table.
    int claimed = jdbc.update("UPDATE system_state SET initial_admin_id=NULL "
        + "WHERE singleton=1 AND initial_admin_id IS NULL");
    return claimed == 1 && jdbc.queryForObject("SELECT COUNT(*) FROM account", Long.class) == 0;
  }

  public void markInitialized(long adminId) {
    if (jdbc.update("UPDATE system_state SET initial_admin_id=? "
        + "WHERE singleton=1 AND initial_admin_id IS NULL", adminId) != 1) {
      throw new IllegalStateException("Missing initialization state");
    }
  }

  public Optional<Account> findByUsername(String username) {
    return jdbc.query(SELECT + "WHERE username=?", MAPPER, username).stream().findFirst();
  }

  public Optional<Account> findById(long id) {
    return jdbc.query(SELECT + "WHERE id=?", MAPPER, id).stream().findFirst();
  }

  // Resolve the session and its role in one snapshot, including during concurrent access changes.
  public Optional<Account> findBySession(String tokenHash, Instant now) {
    return jdbc.query(SELECT + "WHERE status='active' AND id=(SELECT account_id FROM login_session "
        + "WHERE token_hash=? AND expires_at>?)", MAPPER, tokenHash, Timestamp.from(now))
        .stream().findFirst();
  }

  public Optional<Account> findByUsernameForUpdate(String username) {
    return jdbc.query(SELECT + "WHERE username=?" + lockSuffix, MAPPER, username).stream().findFirst();
  }

  public long insert(String username, String hash, Account.Role role, Long hotelId) {
    return insert(username, hash, role, hotelId, username);
  }

  public long insert(String username, String hash, Account.Role role, Long hotelId, String displayName) {
    return jdbc.queryForObject(
        "INSERT INTO account(username, password_hash, role, hotel_id, display_name) "
            + "VALUES (?, ?, ?, ?, ?) RETURNING id",
        Long.class, username, hash, role.name(), hotelId, displayName);
  }

  public List<Account> findAll() {
    return jdbc.query(SELECT, MAPPER);
  }

  public Optional<Account> findByIdForUpdate(long id) {
    return jdbc.query(SELECT + "WHERE id=?" + lockSuffix, MAPPER, id).stream().findFirst();
  }

  public boolean isInitialAdmin(long id) {
    return jdbc.queryForObject("SELECT COUNT(*) FROM system_state WHERE initial_admin_id=?",
        Long.class, id) == 1L;
  }

  public void setAccess(long id, Account.Role role, String status) {
    jdbc.update("UPDATE account SET role=?, status=?, hotel_id=NULL WHERE id=?", role.name(), status, id);
  }

  public boolean hotelExists(long hotelId) {
    return jdbc.queryForObject("SELECT count(*) FROM hotel WHERE id = ?", Integer.class, hotelId) > 0;
  }

  public void resetFailures(long id) {
    jdbc.update("UPDATE account SET failures = 0, locked_until = NULL WHERE id = ?", id);
  }

  public void recordFailure(long id, int newFailures, Instant lockedUntil) {
    jdbc.update("UPDATE account SET failures = ?, locked_until = ? WHERE id = ?", newFailures,
        lockedUntil == null ? null : Timestamp.from(lockedUntil), id);
  }
}
