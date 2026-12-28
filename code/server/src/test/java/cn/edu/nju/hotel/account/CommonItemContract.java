package cn.edu.nju.hotel.account;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;

/** The same real HTTP requests exercise PostgreSQL and SQLite, including PATCH. */
abstract class CommonItemContract extends CommonAccountContract {
  private static final HttpClient HTTP = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final String PRICE = "{\"value\":990}";
  @LocalServerPort private int port;

  @AfterEach
  void clearPublicCalendar() {
    database.update("DELETE FROM room_type_day WHERE room_type_id IN "
        + "(SELECT room_type_id FROM public_calendar)");
  }

  private String admin() {
    assertThat(bootstrap(CREDENTIALS).getStatusCode().value()).isEqualTo(201);
    return signIn(CREDENTIALS);
  }

  private JsonNode item(String token, String method, String query, String body, int status)
      throws Exception {
    var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/v1/item" + query))
        .timeout(Duration.ofSeconds(8));
    if (token != null) {
      request.header("Authorization", "Bearer " + token);
    }
    if (body != null) {
      request.header("Content-Type", "application/json; charset=utf-8");
    }
    request.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
        : HttpRequest.BodyPublishers.ofString(body));
    var response = HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
    assertThat(response.statusCode()).as("%s %s %s", method, query, response.body()).isEqualTo(status);
    if (status == 204) {
      assertThat(response.body()).isEmpty();
      return null;
    }
    JsonNode result = JSON.readTree(response.body());
    if (status >= 400) {
      String code = switch (status) {
        case 400 -> "INVALID_JSON";
        case 401 -> "UNAUTHENTICATED";
        case 403 -> "FORBIDDEN";
        case 404 -> "NOT_FOUND";
        default -> "INVALID_REQUEST";
      };
      assertThat(result.path("code").asText()).isEqualTo(code);
      assertThat(result.path("message").asText()).isNotBlank();
    }
    return result;
  }

  @Test
  void ordinaryUserReadsButOnlyAdminCanWrite() throws Exception {
    String root = admin();
    String guest = "{\"username\":\"user_2\",\"password\":\"12345678\"}";
    register(guest);
    String reader = signIn(guest);
    assertThat(item(reader, "GET", "", null, 200).get("items").size()).isZero();
    String first = item(root, "POST", "", PRICE, 201).get("id").asText();
    String second = item(root, "POST", "", "{\"value\":990.0}", 201).get("id").asText();
    assertThat(first).isNotEqualTo(second);
    String query = "?id=" + first;
    assertThat(item(reader, "GET", "", null, 200).get("items").size()).isEqualTo(2);
    item(null, "PATCH", "?wrong=1", "{", 401);
    item(reader, "PATCH", "?wrong=1", "{", 403);
    item(reader, "PATCH", query, "{\"value\":1200}", 403);
    item(reader, "POST", "", PRICE, 403);
    item(reader, "DELETE", query, null, 403);
    assertThat(item(reader, "GET", query, null, 200).get("value").asInt()).isEqualTo(990);
    var changed = item(root, "PATCH", query, "{\"value\":1200}", 200);
    assertThat(changed.get("id").asText()).isEqualTo(first);
    assertThat(changed.get("value").asInt()).isEqualTo(1200);
    assertThat(item(reader, "GET", "?id=" + second, null, 200).get("value").asInt()).isEqualTo(990);
    item(root, "DELETE", "?id=" + second, null, 204);
    item(root, "GET", "?id=" + second, null, 404);
    item(root, "PATCH", "?id=" + second, PRICE, 404);
    item(root, "DELETE", "?id=" + second, null, 404);
    var remaining = item(reader, "GET", "", null, 200).get("items");
    assertThat(remaining.size()).isOne();
    assertThat(remaining.get(0)).isEqualTo(changed);
    assertThat(item(root, "POST", "", PRICE, 201).get("id").asText()).isNotEqualTo(second);
  }

  @Test
  void validatesExactAmountsAndQueriesBeforeChangingState() throws Exception {
    String root = admin();
    String query = "?id=" + item(root, "POST", "", "{\"value\":0}", 201).get("id").asText();
    assertThat(item(root, "GET", query, null, 200).get("value").intValue()).isZero();
    item(root, "PATCH", query, "{\"value\":1e6}", 200);
    for (String value : List.of("true", "null", "\"990\"", "-1", "1000001", "9.9",
        "990.00000000000000001", "[]", "{}")) {
      item(root, "PATCH", query, "{\"value\":" + value + "}", 422);
    }
    item(root, "PATCH", query, "{\"value\":4,\"value\":5}", 400);
    item(root, "POST", "", "{}", 422);
    item(root, "POST", query, PRICE, 422);
    item(root, "PATCH", "", PRICE, 422);
    item(root, "DELETE", "", null, 422);
    item(root, "GET", "?id=unknown", null, 404);
    for (String bad : List.of("?id=", "?other=x", query + "&id=1", query + "&other=1", "?id=a.b")) {
      item(root, "GET", bad, null, 422);
      item(root, "PATCH", bad, PRICE, 422);
      item(root, "DELETE", bad, null, 422);
    }
    var all = item(root, "GET", "", null, 200).get("items");
    assertThat(all.size()).isOne();
    assertThat(all.get(0).path("value").asInt()).isEqualTo(1000000);
  }

  @Test
  void occupiedNightIsPreservedButSalesStopAfterRemoval() throws Exception {
    String root = admin();
    String id = item(root, "POST", "", PRICE, 201).get("id").asText();
    String query = "?id=" + id;
    String calendar = " WHERE room_type_id IN (SELECT room_type_id FROM public_calendar)";
    assertThat(database.update("UPDATE room_type_day SET occupied=1" + calendar)).isOne();
    item(root, "PATCH", query, "{\"value\":1200}", 200);
    item(root, "DELETE", query, null, 204);
    item(root, "GET", query, null, 404);
    assertThat(item(root, "GET", "", null, 200).get("items").size()).isZero();
    assertThat(database.queryForObject("SELECT COUNT(*) FROM room_type_day" + calendar
        + " AND occupied=1 AND stopped=TRUE", Integer.class)).isOne();
  }

  @Test
  void concurrentCreatesAllocateDistinctCalendarDaysAndPreserveInventory() throws Exception {
    String root = admin();
    Callable<String> add = () -> item(root, "POST", "", PRICE, 201).get("id").asText();
    List<String> ids = new ArrayList<>();
    try (var pool = Executors.newFixedThreadPool(4)) {
      for (var result : pool.invokeAll(List.of(add, add, add, add))) {
        ids.add(result.get());
      }
    }
    assertThat(ids).hasSize(4).doesNotHaveDuplicates();
    assertThat(database.queryForObject("SELECT COUNT(DISTINCT stay_date) FROM public_item",
        Integer.class)).isEqualTo(4);
    String sql = "SELECT i.room_type_id, i.stay_date, d.total, d.occupied, d.stopped "
        + "FROM public_item i JOIN room_type_day d USING(room_type_id, stay_date) WHERE i.id=?";
    long key = Long.parseLong(ids.getFirst());
    var before = database.queryForMap(sql, key);
    item(root, "PATCH", "?id=" + key, "{\"value\":2500}", 200);
    assertThat(database.queryForMap(sql, key)).isEqualTo(before);
    assertThat(database.queryForObject("SELECT COUNT(*) FROM public_calendar", Integer.class)).isOne();
  }
}
