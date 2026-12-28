package cn.edu.nju.hotel.account;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Issues and validates opaque session tokens. Only SHA-256 hashes hit the database. */
@Service
public class SessionService {
  private static final SecureRandom RANDOM = new SecureRandom();
  private static final int TOKEN_BYTES = 32;

  private final JdbcTemplate jdbc;
  private final AccountStore accounts;
  private final Clock clock;
  private final Duration ttl;

  public SessionService(
      JdbcTemplate jdbc,
      AccountStore accounts,
      Clock clock,
      @Value("${hotel.auth.session-ttl-hours:24}") long ttlHours) {
    this.jdbc = jdbc;
    this.accounts = accounts;
    this.clock = clock;
    this.ttl = Duration.ofHours(ttlHours);
  }

  public IssuedSession issue(long accountId) {
    byte[] raw = new byte[TOKEN_BYTES];
    RANDOM.nextBytes(raw);
    String token = HexFormat.of().formatHex(raw);
    String hash = sha256(token);
    Instant expiresAt = clock.instant().plus(ttl);
    jdbc.update(
        "INSERT INTO login_session(token_hash, account_id, expires_at) VALUES (?, ?, ?)",
        hash,
        accountId,
        java.sql.Timestamp.from(expiresAt));
    return new IssuedSession(token, expiresAt);
  }

  public Optional<Account> authenticate(String rawToken) {
    if (rawToken == null || rawToken.isBlank()) {
      return Optional.empty();
    }
    return accounts.findBySession(sha256(rawToken), clock.instant());
  }

  public boolean revoke(String rawToken) {
    if (rawToken == null || rawToken.isBlank()) {
      return false;
    }
    return jdbc.update("DELETE FROM login_session WHERE token_hash = ?", sha256(rawToken)) == 1;
  }

  public void revokeAll(long accountId) {
    jdbc.update("DELETE FROM login_session WHERE account_id = ?", accountId);
  }

  private String sha256(String value) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 unavailable", e);
    }
  }

  public record IssuedSession(String token, Instant expiresAt) {}
}
