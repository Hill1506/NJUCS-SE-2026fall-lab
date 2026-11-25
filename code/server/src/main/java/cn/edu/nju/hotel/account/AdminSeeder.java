package cn.edu.nju.hotel.account;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Ensures at least one ADMIN exists at startup. Credentials come from environment;
 * defaults are intentionally weak-friendly and must be changed in any shared environment.
 * Disabled when {@code hotel.auth.seed-admin=false} (e.g. integration tests).
 */
@Component
@ConditionalOnProperty(name = "hotel.auth.seed-admin", havingValue = "true", matchIfMissing = true)
public class AdminSeeder implements CommandLineRunner {
  private static final Logger log = LoggerFactory.getLogger(AdminSeeder.class);

  private final JdbcTemplate jdbc;
  private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
  private final String adminUsername;
  private final String adminPassword;

  public AdminSeeder(
      JdbcTemplate jdbc,
      @Value("${hotel.auth.admin-username:admin}") String adminUsername,
      @Value("${hotel.auth.admin-password:admin123}") String adminPassword) {
    this.jdbc = jdbc;
    this.adminUsername = adminUsername;
    this.adminPassword = adminPassword;
  }

  @Override
  public void run(String... args) {
    Integer adminCount =
        jdbc.queryForObject(
            "SELECT count(*) FROM account WHERE role = 'ADMIN'", Integer.class);
    if (adminCount != null && adminCount > 0) {
      return;
    }
    Integer existing =
        jdbc.queryForObject(
            "SELECT count(*) FROM account WHERE username = ?", Integer.class, adminUsername);
    if (existing != null && existing > 0) {
      log.warn(
          "Admin username '{}' is already taken by a non-admin account; skipping seed.",
          adminUsername);
      return;
    }
    jdbc.update(
        "INSERT INTO account(username, password_hash, role, hotel_id) VALUES (?, ?, 'ADMIN', NULL)",
        adminUsername,
        passwordEncoder.encode(adminPassword));
    log.info("Seeded initial ADMIN account '{}'. Change the default password.", adminUsername);
  }
}
