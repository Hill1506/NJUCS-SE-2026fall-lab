package cn.edu.nju.hotel.account;

import java.time.Clock;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Writes security-relevant audit entries. Never stores passwords or tokens. */
@Repository
public class AuditLogRepository {
  private final JdbcTemplate jdbc;
  private final Clock clock;

  public AuditLogRepository(JdbcTemplate jdbc, Clock clock) {
    this.jdbc = jdbc;
    this.clock = clock;
  }

  public void record(Long actorId, String action, Long targetId, String detail) {
    Instant now = clock.instant();
    jdbc.update(
        "INSERT INTO audit_log(actor_id, action, target_id, detail, occurred_at) "
            + "VALUES (?, ?, ?, ?, ?)",
        actorId,
        action,
        targetId,
        detail,
        java.sql.Timestamp.from(now));
  }
}
