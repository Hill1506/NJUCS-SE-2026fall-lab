package cn.edu.nju.hotel.account;

import static org.assertj.core.api.Assertions.assertThat;

import cn.edu.nju.hotel.account.dto.AccountView;
import cn.edu.nju.hotel.account.dto.LoginRequest;
import cn.edu.nju.hotel.account.dto.LoginResponse;
import cn.edu.nju.hotel.account.dto.RegisterRequest;
import java.util.Map;
import java.util.ArrayList;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** End-to-end authentication checks against the isolated hotel_test database. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AccountIntegrationTest {
  @Autowired private TestRestTemplate http;
  @Autowired private JdbcTemplate jdbc;

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry properties) {
    String url = System.getenv("HOTEL_TEST_DB_URL");
    if (url == null || !url.endsWith("/hotel_test")) {
      throw new IllegalStateException("Use verify.ps1 with the isolated hotel_test database");
    }
    properties.add("spring.datasource.url", () -> url);
    properties.add("hotel.auth.seed-admin", () -> "false");
    properties.add("hotel.scheduler.enabled", () -> "false");
  }

  @BeforeEach
  void cleanAccounts() {
    jdbc.update("DELETE FROM request_result");
    jdbc.update("DELETE FROM stay_detail");
    jdbc.update("DELETE FROM night_allocation");
    jdbc.update("DELETE FROM refund");
    jdbc.update("DELETE FROM payment");
    jdbc.update("DELETE FROM booking");
    jdbc.update("DELETE FROM login_session");
    jdbc.update("DELETE FROM audit_log");
    jdbc.update("DELETE FROM account");
  }

  @Test
  void registerAndLoginAndMeAndLogout() {
    ResponseEntity<AccountView> register =
        http.postForEntity(
            "/api/auth/register",
            new RegisterRequest("alice", "secret123", "CUSTOMER", null),
            AccountView.class);
    assertThat(register.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(register.getBody().username()).isEqualTo("alice");
    assertThat(register.getBody().role()).isEqualTo("CUSTOMER");

    ResponseEntity<LoginResponse> login =
        http.postForEntity(
            "/api/auth/login", new LoginRequest("alice", "secret123"), LoginResponse.class);
    assertThat(login.getStatusCode()).isEqualTo(HttpStatus.OK);
    String token = login.getBody().token();
    assertThat(token).isNotBlank();
    assertThat(login.getBody().account().username()).isEqualTo("alice");

    HttpHeaders headers = new HttpHeaders();
    headers.set("Authorization", "Bearer " + token);
    ResponseEntity<AccountView> me =
        http.exchange("/api/auth/me", HttpMethod.GET, new HttpEntity<>(headers), AccountView.class);
    assertThat(me.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(me.getBody().username()).isEqualTo("alice");

    ResponseEntity<Void> logout =
        http.exchange(
            "/api/auth/logout", HttpMethod.POST, new HttpEntity<>(headers), Void.class);
    assertThat(logout.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

    ResponseEntity<Map> afterLogout =
        http.exchange("/api/auth/me", HttpMethod.GET, new HttpEntity<>(headers), Map.class);
    assertThat(afterLogout.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
  }

  @Test
  void rejectsDuplicateUsername() {
    http.postForEntity(
        "/api/auth/register", new RegisterRequest("bob", "secret123", "CUSTOMER", null),
        AccountView.class);
    ResponseEntity<Map> duplicate =
        http.postForEntity(
            "/api/auth/register", new RegisterRequest("bob", "secret123", "CUSTOMER", null),
            Map.class);
    assertThat(duplicate.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(duplicate.getBody().get("error")).isEqualTo("USERNAME_TAKEN");
  }

  @Test
  void rejectsWeakPassword() {
    ResponseEntity<Map> result =
        http.postForEntity(
            "/api/auth/register", new RegisterRequest("carol", "short", "CUSTOMER", null),
            Map.class);
    assertThat(result.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(result.getBody().get("error")).isEqualTo("WEAK_PASSWORD");
  }

  @Test
  void rejectsNonCustomerSelfRegistration() {
    for (String role : new String[] {"FRONTDESK", "MANAGER", "ADMIN"}) {
      ResponseEntity<Map> result =
          http.postForEntity(
              "/api/auth/register", new RegisterRequest("staff_" + role, "secret123", role, null),
              Map.class);
      assertThat(result.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
      assertThat(result.getBody().get("error")).isEqualTo("ROLE_NOT_SELF_ASSIGNABLE");
    }
  }

  @Test
  void locksAccountAfterFiveFailures() {
    http.postForEntity(
        "/api/auth/register", new RegisterRequest("frank", "secret123", "CUSTOMER", null),
        AccountView.class);

    for (int i = 0; i < 5; i++) {
      ResponseEntity<Map> fail =
          http.postForEntity(
              "/api/auth/login", new LoginRequest("frank", "wrong-pass"), Map.class);
      assertThat(fail.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    ResponseEntity<Map> locked =
        http.postForEntity(
            "/api/auth/login", new LoginRequest("frank", "secret123"), Map.class);
    assertThat(locked.getStatusCode()).isEqualTo(HttpStatus.LOCKED);
    assertThat(locked.getBody().get("error")).isEqualTo("LOCKED");
  }

  @Test
  void commitsFailureCountAndResetsItAfterSuccessfulLogin() {
    http.postForEntity("/api/auth/register",
        new RegisterRequest("counter", "secret123", "CUSTOMER", null), AccountView.class);
    var rejected = http.postForEntity("/api/auth/login",
        new LoginRequest("counter", "wrong-pass"), Map.class);
    assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    assertThat(jdbc.queryForObject(
        "SELECT failures FROM account WHERE username='counter'", Integer.class)).isEqualTo(1);
    var accepted = http.postForEntity("/api/auth/login",
        new LoginRequest("counter", "secret123"), LoginResponse.class);
    assertThat(accepted.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(jdbc.queryForObject(
        "SELECT failures FROM account WHERE username='counter'", Integer.class)).isZero();
  }

  @Test
  void concurrentFailuresCannotOverwriteEachOther() throws Exception {
    http.postForEntity("/api/auth/register",
        new RegisterRequest("parallel", "secret123", "CUSTOMER", null), AccountView.class);
    var requests = new ArrayList<Callable<Integer>>();
    for (int i = 0; i < 5; i++) {
      requests.add(() -> http.postForEntity("/api/auth/login",
          new LoginRequest("parallel", "wrong-pass"), Map.class).getStatusCode().value());
    }
    try (var executor = Executors.newFixedThreadPool(5)) {
      for (var result : executor.invokeAll(requests)) {
        assertThat(result.get()).isEqualTo(401);
      }
    }
    var locked = http.postForEntity("/api/auth/login",
        new LoginRequest("parallel", "secret123"), Map.class);
    assertThat(locked.getStatusCode()).isEqualTo(HttpStatus.LOCKED);
  }

  @Test
  void neverLeaksSensitiveFields() {
    http.postForEntity(
        "/api/auth/register", new RegisterRequest("grace", "secret123", "CUSTOMER", null),
        AccountView.class);
    ResponseEntity<String> login =
        http.postForEntity(
            "/api/auth/login", new LoginRequest("grace", "secret123"), String.class);
    assertThat(login.getStatusCode()).isEqualTo(HttpStatus.OK);
    String body = login.getBody();
    assertThat(body).doesNotContain("passwordHash");
    assertThat(body).doesNotContain("password_hash");
    assertThat(body).doesNotContain("failures");
    assertThat(body).doesNotContain("lockedUntil");
    assertThat(body).doesNotContain("$2a$"); // BCrypt prefix
  }

  @Test
  void rejectsUnknownCredentialsWithoutDistinguishingCause() {
    ResponseEntity<Map> unknown =
        http.postForEntity("/api/auth/login", new LoginRequest("nobody", "secret123"), Map.class);
    assertThat(unknown.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    assertThat(unknown.getBody().get("error")).isEqualTo("BAD_CREDENTIALS");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log "
        + "WHERE action='LOGIN_FAILED' AND detail='reason=UNKNOWN_ACCOUNT'", Integer.class))
        .isEqualTo(1);
  }

  @Test
  void rejectsMissingBearerToken() {
    ResponseEntity<Map> me = http.getForEntity("/api/auth/me", Map.class);
    assertThat(me.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
  }

  @Test
  void writesAuditLogOnLoginSuccessAndFailure() {
    http.postForEntity(
        "/api/auth/register", new RegisterRequest("audited", "secret123", "CUSTOMER", null),
        AccountView.class);
    Long accountId = jdbc.queryForObject(
        "SELECT id FROM account WHERE username = 'audited'", Long.class);

    http.postForEntity(
        "/api/auth/login", new LoginRequest("audited", "wrong-pass"), Map.class);
    http.postForEntity(
        "/api/auth/login", new LoginRequest("audited", "secret123"), LoginResponse.class);

    var actions = jdbc.queryForList(
        "SELECT action FROM audit_log WHERE target_id = ? ORDER BY id", String.class, accountId);
    assertThat(actions).containsExactly("LOGIN_FAILED", "LOGIN_SUCCESS");

    // Detail must not contain the password or any session token.
    var details = jdbc.queryForList(
        "SELECT detail FROM audit_log WHERE target_id = ?", String.class, accountId);
    for (String detail : details) {
      assertThat(detail).doesNotContain("secret123");
      assertThat(detail).doesNotContain("wrong-pass");
    }
  }

  @Test
  void lockedAccountCanLoginAfterLockExpires() {
    http.postForEntity(
        "/api/auth/register", new RegisterRequest("lockwait", "secret123", "CUSTOMER", null),
        AccountView.class);
    for (int i = 0; i < 5; i++) {
      http.postForEntity("/api/auth/login", new LoginRequest("lockwait", "wrong-pass"), Map.class);
    }
    ResponseEntity<Map> locked =
        http.postForEntity("/api/auth/login", new LoginRequest("lockwait", "secret123"), Map.class);
    assertThat(locked.getStatusCode()).isEqualTo(HttpStatus.LOCKED);

    assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log "
        + "WHERE action='LOGIN_FAILED' AND detail='reason=LOCKED'", Integer.class)).isEqualTo(1);

    // Manually expire the lock to simulate the passage of time.
    jdbc.update(
        "UPDATE account SET locked_until = NOW() - INTERVAL '1 second' WHERE username = 'lockwait'");

    ResponseEntity<LoginResponse> afterExpiry =
        http.postForEntity(
            "/api/auth/login", new LoginRequest("lockwait", "secret123"), LoginResponse.class);
    assertThat(afterExpiry.getStatusCode()).isEqualTo(HttpStatus.OK);
  }

  @Test
  void expiredSessionIsRejected() {
    http.postForEntity(
        "/api/auth/register", new RegisterRequest("sessionx", "secret123", "CUSTOMER", null),
        AccountView.class);
    ResponseEntity<LoginResponse> login =
        http.postForEntity(
            "/api/auth/login", new LoginRequest("sessionx", "secret123"), LoginResponse.class);
    String token = login.getBody().token();

    // Force every session row to be expired.
    jdbc.update("UPDATE login_session SET expires_at = NOW() - INTERVAL '1 second'");

    HttpHeaders headers = new HttpHeaders();
    headers.set("Authorization", "Bearer " + token);
    ResponseEntity<Map> me =
        http.exchange("/api/auth/me", HttpMethod.GET, new HttpEntity<>(headers), Map.class);
    assertThat(me.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
  }

  @Test
  void concurrentRegistrationsWithSameUsernameYieldExactlyOneSuccess() throws Exception {
    var requests = new ArrayList<Callable<Integer>>();
    for (int i = 0; i < 6; i++) {
      requests.add(() -> http.postForEntity("/api/auth/register",
          new RegisterRequest("raceuser", "secret123", "CUSTOMER", null),
          AccountView.class).getStatusCode().value());
    }
    var statuses = new ArrayList<Integer>();
    try (var executor = Executors.newFixedThreadPool(6)) {
      for (var result : executor.invokeAll(requests)) {
        statuses.add(result.get());
      }
    }
    assertThat(statuses).containsExactlyInAnyOrder(200, 400, 400, 400, 400, 400);
    assertThat(jdbc.queryForObject(
        "SELECT count(*) FROM account WHERE username = 'raceuser'", Integer.class)).isEqualTo(1);
  }
}
