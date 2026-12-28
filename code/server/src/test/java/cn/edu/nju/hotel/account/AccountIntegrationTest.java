package cn.edu.nju.hotel.account;

import static org.assertj.core.api.Assertions.assertThat;

import cn.edu.nju.hotel.account.dto.PublicAccount;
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
class AccountIntegrationTest extends CommonItemContract {
  @Autowired private TestRestTemplate http;
  @Autowired private JdbcTemplate jdbc;

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry properties) {
    String url = System.getenv("HOTEL_TEST_DB_URL");
    if (url == null || !url.endsWith("/hotel_test")) {
      throw new IllegalStateException("Use verify.ps1 with the isolated hotel_test database");
    }
    properties.add("COURSE_BOOTSTRAP_TOKEN", () -> TOKEN);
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
    assertThat(bootstrap(CREDENTIALS).getStatusCode().value()).isEqualTo(201);
    ResponseEntity<PublicAccount> register =
        http.postForEntity(
            "/v1/accounts",
            new RegisterRequest("alice", "secret123", "顾客"),
            PublicAccount.class);
    assertThat(register.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    assertThat(register.getBody().username()).isEqualTo("alice");
    assertThat(register.getBody().role()).isEqualTo("customer");

    ResponseEntity<LoginResponse> login =
        http.postForEntity(
            "/v1/auth/login", new LoginRequest("alice", "secret123"), LoginResponse.class);
    assertThat(login.getStatusCode()).isEqualTo(HttpStatus.OK);
    String token = login.getBody().accessToken();
    assertThat(token).isNotBlank();
    assertThat(login.getBody().user().username()).isEqualTo("alice");

    HttpHeaders headers = new HttpHeaders();
    headers.set("Authorization", "Bearer " + token);
    ResponseEntity<PublicAccount> me =
        http.exchange("/v1/me", HttpMethod.GET, new HttpEntity<>(headers), PublicAccount.class);
    assertThat(me.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(me.getBody().username()).isEqualTo("alice");

    ResponseEntity<Void> logout =
        http.exchange(
            "/v1/auth/logout", HttpMethod.POST, new HttpEntity<>(headers), Void.class);
    assertThat(logout.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

    ResponseEntity<Map> afterLogout =
        http.exchange("/v1/me", HttpMethod.GET, new HttpEntity<>(headers), Map.class);
    assertThat(afterLogout.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
  }

  @Test
  void rejectsDuplicateUsername() {
    assertThat(bootstrap(CREDENTIALS).getStatusCode().value()).isEqualTo(201);
    http.postForEntity(
        "/v1/accounts", new RegisterRequest("bob", "secret123", "顾客"),
        PublicAccount.class);
    ResponseEntity<Map> duplicate =
        http.postForEntity(
            "/v1/accounts", new RegisterRequest("bob", "secret123", "顾客"),
            Map.class);
    assertThat(duplicate.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(duplicate.getBody().get("code")).isEqualTo("USERNAME_TAKEN");
  }

  @Test
  void rejectsWeakPassword() {
    assertThat(bootstrap(CREDENTIALS).getStatusCode().value()).isEqualTo(201);
    ResponseEntity<Map> result =
        http.postForEntity(
            "/v1/accounts", new RegisterRequest("carol", "short", "顾客"),
            Map.class);
    assertThat(result.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
    assertThat(result.getBody().get("code")).isEqualTo("INVALID_REQUEST");
  }

  @Test
  void rejectsNonCustomerSelfRegistration() {
    assertThat(bootstrap(CREDENTIALS).getStatusCode().value()).isEqualTo(201);
    for (String role : new String[] {"FRONTDESK", "MANAGER", "ADMIN"}) {
      ResponseEntity<Map> result =
          http.postForEntity(
              "/v1/accounts", Map.of("username", "staff_x", "password", "secret123", "role", role),
              Map.class);
      assertThat(result.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
      assertThat(result.getBody().get("code")).isEqualTo("INVALID_REQUEST");
    }
  }

  @Test
  void locksAccountAfterFiveFailures() {
    assertThat(bootstrap(CREDENTIALS).getStatusCode().value()).isEqualTo(201);
    http.postForEntity(
        "/v1/accounts", new RegisterRequest("frank", "secret123", "顾客"),
        PublicAccount.class);

    for (int i = 0; i < 5; i++) {
      ResponseEntity<Map> fail =
          http.postForEntity(
              "/v1/auth/login", new LoginRequest("frank", "wrong-pass"), Map.class);
      assertThat(fail.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    ResponseEntity<Map> locked =
        http.postForEntity(
            "/v1/auth/login", new LoginRequest("frank", "secret123"), Map.class);
    assertThat(locked.getStatusCode()).isEqualTo(HttpStatus.LOCKED);
    assertThat(locked.getBody().get("code")).isEqualTo("LOCKED");
  }

  @Test
  void commitsFailureCountAndResetsItAfterSuccessfulLogin() {
    assertThat(bootstrap(CREDENTIALS).getStatusCode().value()).isEqualTo(201);
    http.postForEntity("/v1/accounts",
        new RegisterRequest("counter", "secret123", "顾客"), PublicAccount.class);
    var rejected = http.postForEntity("/v1/auth/login",
        new LoginRequest("counter", "wrong-pass"), Map.class);
    assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    assertThat(jdbc.queryForObject(
        "SELECT failures FROM account WHERE username='counter'", Integer.class)).isEqualTo(1);
    var accepted = http.postForEntity("/v1/auth/login",
        new LoginRequest("counter", "secret123"), LoginResponse.class);
    assertThat(accepted.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(jdbc.queryForObject(
        "SELECT failures FROM account WHERE username='counter'", Integer.class)).isZero();
  }

  @Test
  void concurrentFailuresCannotOverwriteEachOther() throws Exception {
    assertThat(bootstrap(CREDENTIALS).getStatusCode().value()).isEqualTo(201);
    http.postForEntity("/v1/accounts",
        new RegisterRequest("parallel", "secret123", "顾客"), PublicAccount.class);
    var requests = new ArrayList<Callable<Integer>>();
    for (int i = 0; i < 5; i++) {
      requests.add(() -> http.postForEntity("/v1/auth/login",
          new LoginRequest("parallel", "wrong-pass"), Map.class).getStatusCode().value());
    }
    try (var executor = Executors.newFixedThreadPool(5)) {
      for (var result : executor.invokeAll(requests)) {
        assertThat(result.get()).isEqualTo(401);
      }
    }
    var locked = http.postForEntity("/v1/auth/login",
        new LoginRequest("parallel", "secret123"), Map.class);
    assertThat(locked.getStatusCode()).isEqualTo(HttpStatus.LOCKED);
  }

  @Test
  void neverLeaksSensitiveFields() {
    assertThat(bootstrap(CREDENTIALS).getStatusCode().value()).isEqualTo(201);
    http.postForEntity(
        "/v1/accounts", new RegisterRequest("grace", "secret123", "顾客"),
        PublicAccount.class);
    ResponseEntity<String> login =
        http.postForEntity(
            "/v1/auth/login", new LoginRequest("grace", "secret123"), String.class);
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
        http.postForEntity("/v1/auth/login", new LoginRequest("nobody", "secret123"), Map.class);
    assertThat(unknown.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    assertThat(unknown.getBody().get("code")).isEqualTo("INVALID_CREDENTIALS");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log "
        + "WHERE action='LOGIN_FAILED' AND detail='reason=UNKNOWN_ACCOUNT'", Integer.class))
        .isEqualTo(1);
  }

  @Test
  void rejectsMissingBearerToken() {
    ResponseEntity<Map> me = http.getForEntity("/v1/me", Map.class);
    assertThat(me.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
  }

  @Test
  void writesAuditLogOnLoginSuccessAndFailure() {
    assertThat(bootstrap(CREDENTIALS).getStatusCode().value()).isEqualTo(201);
    http.postForEntity(
        "/v1/accounts", new RegisterRequest("audited", "secret123", "顾客"),
        PublicAccount.class);
    Long accountId = jdbc.queryForObject(
        "SELECT id FROM account WHERE username = 'audited'", Long.class);

    http.postForEntity(
        "/v1/auth/login", new LoginRequest("audited", "wrong-pass"), Map.class);
    http.postForEntity(
        "/v1/auth/login", new LoginRequest("audited", "secret123"), LoginResponse.class);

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
    assertThat(bootstrap(CREDENTIALS).getStatusCode().value()).isEqualTo(201);
    http.postForEntity(
        "/v1/accounts", new RegisterRequest("lockwait", "secret123", "顾客"),
        PublicAccount.class);
    for (int i = 0; i < 5; i++) {
      http.postForEntity("/v1/auth/login", new LoginRequest("lockwait", "wrong-pass"), Map.class);
    }
    ResponseEntity<Map> locked =
        http.postForEntity("/v1/auth/login", new LoginRequest("lockwait", "secret123"), Map.class);
    assertThat(locked.getStatusCode()).isEqualTo(HttpStatus.LOCKED);

    assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log "
        + "WHERE action='LOGIN_FAILED' AND detail='reason=LOCKED'", Integer.class)).isEqualTo(1);

    // Manually expire the lock to simulate the passage of time.
    jdbc.update(
        "UPDATE account SET locked_until = NOW() - INTERVAL '1 second' WHERE username = 'lockwait'");

    ResponseEntity<LoginResponse> afterExpiry =
        http.postForEntity(
            "/v1/auth/login", new LoginRequest("lockwait", "secret123"), LoginResponse.class);
    assertThat(afterExpiry.getStatusCode()).isEqualTo(HttpStatus.OK);
  }

  @Test
  void expiredSessionIsRejected() {
    assertThat(bootstrap(CREDENTIALS).getStatusCode().value()).isEqualTo(201);
    http.postForEntity(
        "/v1/accounts", new RegisterRequest("sessionx", "secret123", "顾客"),
        PublicAccount.class);
    ResponseEntity<LoginResponse> login =
        http.postForEntity(
            "/v1/auth/login", new LoginRequest("sessionx", "secret123"), LoginResponse.class);
    String token = login.getBody().accessToken();

    // Force every session row to be expired.
    jdbc.update("UPDATE login_session SET expires_at = NOW() - INTERVAL '1 second'");

    HttpHeaders headers = new HttpHeaders();
    headers.set("Authorization", "Bearer " + token);
    ResponseEntity<Map> me =
        http.exchange("/v1/me", HttpMethod.GET, new HttpEntity<>(headers), Map.class);
    assertThat(me.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
  }

  @Test
  void concurrentRegistrationsWithSameUsernameYieldExactlyOneSuccess() throws Exception {
    assertThat(bootstrap(CREDENTIALS).getStatusCode().value()).isEqualTo(201);
    var requests = new ArrayList<Callable<Integer>>();
    for (int i = 0; i < 6; i++) {
      requests.add(() -> http.postForEntity("/v1/accounts",
          new RegisterRequest("raceuser", "secret123", "顾客"),
          PublicAccount.class).getStatusCode().value());
    }
    var statuses = new ArrayList<Integer>();
    try (var executor = Executors.newFixedThreadPool(6)) {
      for (var result : executor.invokeAll(requests)) {
        statuses.add(result.get());
      }
    }
    assertThat(statuses).containsExactlyInAnyOrder(201, 409, 409, 409, 409, 409);
    assertThat(jdbc.queryForObject(
        "SELECT count(*) FROM account WHERE username = 'raceuser'", Integer.class)).isEqualTo(1);
  }
}
