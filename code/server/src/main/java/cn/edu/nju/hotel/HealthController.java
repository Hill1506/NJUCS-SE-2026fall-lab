package cn.edu.nju.hotel;

import java.time.Clock;
import java.time.Instant;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Readiness checks the actual database; it never returns connection credentials. */
@RestController
public class HealthController {
  private final JdbcTemplate jdbc;
  private final Clock clock;

  public HealthController(JdbcTemplate jdbc, Clock clock) {
    this.jdbc = jdbc;
    this.clock = clock;
  }

  @GetMapping("/api/health")
  public ResponseEntity<Health> health() {
    try {
      jdbc.queryForObject("SELECT 1", Integer.class);
      String version = jdbc.queryForObject(
          "SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank DESC LIMIT 1",
          String.class);
      return ResponseEntity.ok(new Health("UP", "UP", version, clock.instant()));
    } catch (DataAccessException exception) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(new Health("DOWN", "UNAVAILABLE", null, clock.instant()));
    }
  }

  public record Health(String service, String database, String schemaVersion, Instant checkedAt) {}
}
