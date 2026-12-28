package cn.edu.nju.hotel.account;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

abstract class CommonAccountContract {
  static final String TOKEN = "test-environment-only";
  static final String CREDENTIALS = "{\"username\":\"hotel.admin-1\",\"password\":\""
      + "旅".repeat(127) + "🛎\"}";
  @Autowired TestRestTemplate client;
  @Autowired JdbcTemplate database;

  @AfterEach
  void clearBootstrapReference() {
    database.update("UPDATE system_state SET initial_admin_id=NULL");
  }

  ResponseEntity<JsonNode> send(String path, String body, String token, MediaType type) {
    HttpHeaders headers = new HttpHeaders();
    if (type != null) {
      headers.setContentType(type);
    }
    if (token != null) {
      headers.setBearerAuth(token);
    }
    return client.postForEntity(path, new HttpEntity<>(body, headers), JsonNode.class);
  }

  ResponseEntity<JsonNode> bootstrap(String body) {
    return send("/v1/bootstrap", body, TOKEN, MediaType.APPLICATION_JSON);
  }

  ResponseEntity<JsonNode> login(String body) {
    return send("/v1/auth/login", body, null, MediaType.APPLICATION_JSON);
  }

  ResponseEntity<JsonNode> me(String token) {
    return client.exchange("/v1/me", HttpMethod.GET,
            new HttpEntity<>(headers(token)), JsonNode.class);
  }

  private HttpHeaders headers(String token) {
    var headers = new HttpHeaders();
    headers.setBearerAuth(token);
    return headers;
  }

  void error(ResponseEntity<JsonNode> response, int status, String code) {
    assertThat(response.getStatusCode().value()).isEqualTo(status);
    assertThat(response.getBody().size()).isEqualTo(2);
    assertThat(response.getBody().path("code").asText()).isEqualTo(code);
    assertThat(response.getBody().path("message").asText()).isNotBlank();
    if (status == 401) {
      String challenge = response.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE);
      assertThat(challenge).isNotBlank();
      if ("UNAUTHENTICATED".equals(code)) {
        assertThat(challenge).isEqualTo("Bearer");
      }
    }
  }

  void ready(boolean initialized) {
    var response = client.getForEntity("/v1/ready", JsonNode.class);
    assertThat(response.getStatusCode().value()).isEqualTo(200);
    var data = response.getBody();
    assertThat(data.size()).isEqualTo(4);
    assertThat(data.path("ready").booleanValue()).isTrue();
    assertThat(data.path("project").asText()).isEqualTo("hotel");
    assertThat(data.path("contract").asText()).isEqualTo("common-v1");
    assertThat(data.path("initialized").isBoolean()).isTrue();
    assertThat(data.path("initialized").booleanValue()).isEqualTo(initialized);
  }

  @Test
  void initializesOnceAndIssuesIndependentSessions() {
    ready(false);
    var created = bootstrap(CREDENTIALS);
    assertThat(created.getStatusCode().value()).isEqualTo(201);
    var user = created.getBody();
    assertThat(user.size()).isEqualTo(5);
    assertThat(user.path("id").isTextual()).isTrue();
    assertThat(user.path("id").asText()).matches("[A-Za-z0-9][A-Za-z0-9_-]{0,63}");
    assertThat(user.path("username").asText()).isEqualTo("hotel.admin-1");
    assertThat(user.path("displayName").asText()).isEqualTo("课程业务管理员");
    assertThat(user.path("role").asText()).isEqualTo("admin");
    assertThat(user.path("status").asText()).isEqualTo("active");
    ready(true);
    error(bootstrap(CREDENTIALS), 409, "ALREADY_INITIALIZED");
    error(me(TOKEN), 401, "UNAUTHENTICATED");
    error(login(CREDENTIALS.replace("🛎", "房")), 401, "INVALID_CREDENTIALS");
    var first = login(CREDENTIALS);
    assertThat(first.getStatusCode().value()).isEqualTo(200);
    JsonNode result = first.getBody();
    assertThat(result.size()).isEqualTo(3);
    assertThat(result.path("user")).isEqualTo(user);
    assertThat(result.path("tokenType").asText()).isEqualTo("Bearer");
    String token = result.path("accessToken").asText();
    assertThat(token).matches("[A-Za-z0-9._~-]{16,512}");
    String second = login(CREDENTIALS).getBody().path("accessToken").asText();
    assertThat(second).isNotEqualTo(token);
    assertThat(me(token).getBody()).isEqualTo(user);
    assertThat(me(second).getBody()).isEqualTo(user);
    error(send("/v1/bootstrap", CREDENTIALS, token, MediaType.APPLICATION_JSON), 401, "UNAUTHENTICATED");
    database.update("UPDATE account SET status='disabled'");
    error(me(token), 401, "UNAUTHENTICATED");
    error(login(CREDENTIALS), 401, "INVALID_CREDENTIALS");
  }

  @Test
  void authenticatesBeforeParsingAndRejectsInvalidCredentials() {
    error(send("/v1/bootstrap", "{", null, MediaType.TEXT_PLAIN), 401, "UNAUTHENTICATED");
    error(send("/v1/bootstrap", "{", "wrong", MediaType.APPLICATION_JSON), 401, "UNAUTHENTICATED");
    error(send("/v1/bootstrap", CREDENTIALS, TOKEN, MediaType.TEXT_PLAIN), 415, "UNSUPPORTED_MEDIA_TYPE");
    error(client.getForEntity("/v1/me", JsonNode.class), 401, "UNAUTHENTICATED");
    error(login(CREDENTIALS), 401, "INVALID_CREDENTIALS");
    for (String body : List.of("{", "{\"a\":1,\"a\":2}", "{} {}")) {
      error(bootstrap(body), 400, "INVALID_JSON");
      error(login(body), 400, "INVALID_JSON");
    }
    for (String body : List.of("{}", "null", "[]", CREDENTIALS.replace("hotel.", "Hotel."),
        CREDENTIALS.replace("🛎", "xx"), CREDENTIALS.replace("\"password\"", "\"other\""),
        CREDENTIALS.replace("{", "{\"role\":\"admin\","),
        "{\"username\":\"abc\",\"password\":12345678}",
        "{\"username\":\"abc\",\"password\":\"1234567\"}")) {
      error(bootstrap(body), 422, "INVALID_REQUEST");
      error(login(body), 422, "INVALID_REQUEST");
    }
    ready(false);
  }

  @Test
  void concurrentBootstrapHasOneWinner() throws Exception {
    var requests = new ArrayList<Callable<Integer>>();
    for (int i = 0; i < 5; i++) {
      String body = CREDENTIALS.replace("admin-1", "admin-" + i);
      requests.add(() -> bootstrap(body).getStatusCode().value());
    }
    var codes = new ArrayList<Integer>();
    try (var executor = Executors.newFixedThreadPool(5)) {
      for (var task : executor.invokeAll(requests)) {
        codes.add(task.get());
      }
    }
    assertThat(codes).containsExactlyInAnyOrder(201, 409, 409, 409, 409);
    assertThat(database.queryForObject("SELECT count(*) FROM account", Integer.class)).isOne();
    ready(true);
  }

  @Test
  void refusesPopulatedDatabaseWithoutMarker() {
    database.update("INSERT INTO account(username,password_hash,role) VALUES ('existing','unused','CUSTOMER')");
    error(bootstrap(CREDENTIALS), 409, "ALREADY_INITIALIZED");
    ready(false);
  }

  private static final String GUEST = "{\"username\":\"guest.1\",\"password\":\"12345678\"}";

  String signIn(String body) {
    var result = login(body);
    assertThat(result.getStatusCode().value()).isEqualTo(200);
    return result.getBody().get("accessToken").asText();
  }

  ResponseEntity<JsonNode> register(String body) {
    return send("/v1/accounts", body, null, MediaType.APPLICATION_JSON);
  }

  ResponseEntity<JsonNode> list(String token) {
    return client.exchange("/v1/accounts", HttpMethod.GET, new HttpEntity<>(headers(token)), JsonNode.class);
  }

  ResponseEntity<JsonNode> access(String token, String id, String body) {
    var auth = headers(token);
    auth.setContentType(MediaType.APPLICATION_JSON);
    return client.exchange("/v1/accounts/" + id + "/access", HttpMethod.PUT,
        new HttpEntity<>(body, auth), JsonNode.class);
  }

  @Test
  void registrationValidatesFieldsAndUsesStableUniqueNames() throws Exception {
    error(register(GUEST), 409, "NOT_INITIALIZED");
    bootstrap(CREDENTIALS);
    for (String extra : List.of("\"role\":\"admin\"", "\"status\":\"active\"",
        "\"displayName\":null", "\"displayName\":\"   \"", "\"displayName\":\"\\t\"",
        "\"displayName\":\"" + "旅".repeat(81) + "\"", "\"extra\":false")) {
      error(register(GUEST.replace("{", "{" + extra + ",")), 422, "INVALID_REQUEST");
    }
    error(register(GUEST.replace("{", "{\"password\":\"12345678\",")), 400, "INVALID_JSON");
    String body = GUEST.replace("{", "{\"displayName\":\"" + "🛎".repeat(80) + "\",");
    Callable<Integer> attempt = () -> register(body).getStatusCode().value();
    try (var pool = Executors.newFixedThreadPool(2)) {
      var codes = pool.invokeAll(List.of(attempt, attempt));
      assertThat(List.of(codes.get(0).get(), codes.get(1).get())).containsExactlyInAnyOrder(201, 409);
    }
    assertThat(me(signIn(GUEST)).getBody().get("displayName").asText()).isEqualTo("🛎".repeat(80));
  }

  @Test
  void logoutRevokesOnlyCurrentSession() {
    bootstrap(CREDENTIALS);
    register(GUEST);
    String first = signIn(GUEST);
    String other = signIn(GUEST);
    var result = send("/v1/auth/logout", null, first, null);
    assertThat(result.getStatusCode().value()).isEqualTo(204);
    assertThat(result.getBody()).isNull();
    error(send("/v1/auth/logout", null, first, null), 401, "UNAUTHENTICATED");
    error(me(first), 401, "UNAUTHENTICATED");
    assertThat(me(other).getStatusCode().value()).isEqualTo(200);
  }

  @Test
  void changesAccessAtomicallyAndProtectsInitialAdmin() {
    String original = bootstrap(CREDENTIALS).getBody().get("id").asText();
    String root = signIn(CREDENTIALS);
    var guest = register(GUEST).getBody();
    assertThat(guest.path("role").asText()).isEqualTo("customer");
    assertThat(guest.path("displayName").asText()).isEqualTo("guest.1");
    String id = guest.get("id").asText();
    String first = signIn(GUEST);
    String second = signIn(GUEST);
    String active = "{\"role\":\"customer\",\"status\":\"active\"}";
    String promote = active.replace("customer", "admin");
    String disable = active.replace("active", "disabled");
    error(list(first), 403, "FORBIDDEN");
    error(access(first, id, "{"), 403, "FORBIDDEN");
    error(access("invalid", id, "{"), 401, "UNAUTHENTICATED");
    error(access(root, original, active), 403, "FORBIDDEN");
    error(access(root, "missing", active), 404, "NOT_FOUND");
    for (String bad : List.of("{}", active.replace("customer", "manager"),
        active.replace("active", "stopped"), active.replace("{", "{\"id\":\"1\","))) {
      error(access(root, id, bad), 422, "INVALID_REQUEST");
    }
    assertThat(access(root, id, active).getBody()).isEqualTo(guest);
    assertThat(me(first).getBody()).isEqualTo(guest);
    assertThat(me(second).getBody()).isEqualTo(guest);
    assertThat(access(root, id, promote).getBody().path("role").asText()).isEqualTo("admin");
    error(me(first), 401, "UNAUTHENTICATED");
    error(me(second), 401, "UNAUTHENTICATED");
    String elevated = signIn(GUEST);
    error(access(elevated, original, active), 403, "FORBIDDEN");
    error(access(elevated, id, active), 403, "FORBIDDEN");
    assertThat(list(elevated).getStatusCode().value()).isEqualTo(200);
    var disabled = access(root, id, disable).getBody();
    assertThat(disabled.path("status").asText()).isEqualTo("disabled");
    assertThat(disabled.path("role").asText()).isEqualTo("customer");
    error(me(elevated), 401, "UNAUTHENTICATED");
    error(login(GUEST), 401, "INVALID_CREDENTIALS");
    error(register(GUEST), 409, "USERNAME_TAKEN");
    var listing = list(root).getBody().get("items");
    assertThat(listing.size()).isEqualTo(2);
    assertThat(listing.toString()).contains(disabled.toString());
    assertThat(access(root, id, active).getBody()).isEqualTo(guest);
    error(me(elevated), 401, "UNAUTHENTICATED");
    assertThat(me(signIn(GUEST)).getBody()).isEqualTo(guest);
  }

  @Test
  void listUsesStringOrderAndPublicFieldsOnly() {
    bootstrap(CREDENTIALS);
    for (int i = 0; i < 12; i++) {
      database.update("INSERT INTO account(username,password_hash,role) VALUES (?, 'unused', 'CUSTOMER')",
          "guest" + i);
    }
    List<String> ids = new ArrayList<>();
    for (var item : list(signIn(CREDENTIALS)).getBody().get("items")) {
      assertThat(item.size()).isEqualTo(5);
      ids.add(item.get("id").asText());
    }
    assertThat(ids).hasSize(13).isSorted().doesNotHaveDuplicates();
  }
}
