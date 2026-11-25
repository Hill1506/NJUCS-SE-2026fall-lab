package cn.edu.nju.hotel.booking;

import static org.assertj.core.api.Assertions.assertThat;

import cn.edu.nju.hotel.account.dto.AccountView;
import cn.edu.nju.hotel.account.dto.CreateStaffRequest;
import cn.edu.nju.hotel.account.dto.LoginRequest;
import cn.edu.nju.hotel.account.dto.LoginResponse;
import cn.edu.nju.hotel.account.dto.RegisterRequest;
import cn.edu.nju.hotel.booking.dto.BookingView;
import cn.edu.nju.hotel.booking.dto.CreateBookingRequest;
import cn.edu.nju.hotel.hotel.dto.HotelRequest;
import cn.edu.nju.hotel.hotel.dto.HotelView;
import cn.edu.nju.hotel.hotel.dto.RoomTypeDayRequest;
import cn.edu.nju.hotel.hotel.dto.RoomTypeRequest;
import cn.edu.nju.hotel.hotel.dto.RoomTypeView;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Validates booking creation, atomicity, idempotency, similar-order detection, and access. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BookingIntegrationTest {
  private static final LocalDate CHECK_IN = LocalDate.of(2027, 1, 1);
  private static final LocalDate CHECK_OUT = LocalDate.of(2027, 1, 3);

  @Autowired private TestRestTemplate http;
  @Autowired private JdbcTemplate jdbc;
  @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
  private BookingRepository repository;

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
  void cleanState() {
    jdbc.update("DELETE FROM request_result");
    jdbc.update("DELETE FROM stay_detail");
    jdbc.update("DELETE FROM night_allocation");
    jdbc.update("DELETE FROM refund");
    jdbc.update("DELETE FROM payment");
    jdbc.update("DELETE FROM booking");
    jdbc.update("DELETE FROM login_session");
    jdbc.update("DELETE FROM audit_log");
    jdbc.update("DELETE FROM physical_room");
    jdbc.update("DELETE FROM room_type_day");
    jdbc.update("DELETE FROM room_type");
    jdbc.update("DELETE FROM account");
    jdbc.update("DELETE FROM hotel");
  }

  @Test
  void createsBookingAndReservesInventoryAtomically() {
    Fixture fixture = seedFixture();
    String token = loginCustomer("alice");

    CreateBookingRequest request = new CreateBookingRequest(
        fixture.roomTypeId, CHECK_IN, CHECK_OUT, 2, 3,
        "张三", "13800000000", "张三,李四,王五", null, new BigDecimal("1400.00"));

    ResponseEntity<BookingView> response = http.exchange(
        "/api/bookings", HttpMethod.POST,
        new HttpEntity<>(request, authHeaders(token, UUID.randomUUID().toString())),
        BookingView.class);
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    BookingView booking = response.getBody();
    assertThat(booking.state()).isEqualTo("PENDING_PAYMENT");
    assertThat(booking.amount()).isEqualByComparingTo("1400.00"); // (300+400)*2
    assertThat(booking.penaltyPercent()).isEqualTo(50);

    // Two nights × 2 rooms reserved.
    assertThat(jdbc.queryForObject(
        "SELECT occupied FROM room_type_day WHERE room_type_id = ? AND stay_date = ?",
        Integer.class, fixture.roomTypeId, CHECK_IN)).isEqualTo(2);
    assertThat(jdbc.queryForObject(
        "SELECT occupied FROM room_type_day WHERE room_type_id = ? AND stay_date = ?",
        Integer.class, fixture.roomTypeId, CHECK_IN.plusDays(1))).isEqualTo(2);

    // Night allocations and stay details persisted.
    assertThat(jdbc.queryForObject(
        "SELECT count(*) FROM night_allocation WHERE booking_id = ?",
        Integer.class, booking.id())).isEqualTo(2);
    assertThat(jdbc.queryForObject(
        "SELECT count(*) FROM stay_detail WHERE booking_id = ?",
        Integer.class, booking.id())).isEqualTo(2);

    // Snapshot captured nightly prices.
    String snapshot = jdbc.queryForObject(
        "SELECT snapshot::text FROM booking WHERE id = ?", String.class, booking.id());
    assertThat(snapshot).contains("300.00").contains("400.00");
  }

  @Test
  void rollsBackInventoryIfAnyNightInsufficient() {
    Fixture fixture = seedFixture();
    String token = loginCustomer("alice");

    // Second night has only 1 left.
    jdbc.update("UPDATE room_type_day SET total = 1 WHERE room_type_id = ? AND stay_date = ?",
        fixture.roomTypeId, CHECK_IN.plusDays(1));

    CreateBookingRequest request = new CreateBookingRequest(
        fixture.roomTypeId, CHECK_IN, CHECK_OUT, 2, 3,
        "张三", "13800000000", "张三,李四,王五", null, new BigDecimal("1400.00"));

    ResponseEntity<Map> response = http.exchange(
        "/api/bookings", HttpMethod.POST,
        new HttpEntity<>(request, authHeaders(token, UUID.randomUUID().toString())),
        Map.class);
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(response.getBody().get("error")).isEqualTo("INSUFFICIENT_STOCK");

    // First night reservation must be rolled back.
    assertThat(jdbc.queryForObject(
        "SELECT occupied FROM room_type_day WHERE room_type_id = ? AND stay_date = ?",
        Integer.class, fixture.roomTypeId, CHECK_IN)).isZero();
    assertThat(jdbc.queryForObject(
        "SELECT count(*) FROM booking", Integer.class)).isZero();
  }

  @Test
  void replaysIdempotentRequestWithoutCreatingDuplicate() {
    Fixture fixture = seedFixture();
    String token = loginCustomer("alice");
    String idempotencyKey = UUID.randomUUID().toString();
    CreateBookingRequest request = new CreateBookingRequest(
        fixture.roomTypeId, CHECK_IN, CHECK_OUT, 1, 2,
        "张三", "13800000000", "张三,李四", null, new BigDecimal("700.00"));

    ResponseEntity<BookingView> first = http.exchange(
        "/api/bookings", HttpMethod.POST,
        new HttpEntity<>(request, authHeaders(token, idempotencyKey)),
        BookingView.class);
    ResponseEntity<BookingView> replay = http.exchange(
        "/api/bookings", HttpMethod.POST,
        new HttpEntity<>(request, authHeaders(token, idempotencyKey)),
        BookingView.class);

    assertThat(first.getBody().id()).isEqualTo(replay.getBody().id());
    assertThat(jdbc.queryForObject("SELECT count(*) FROM booking", Integer.class)).isEqualTo(1);
    // Inventory not double-booked on replay.
    assertThat(jdbc.queryForObject(
        "SELECT occupied FROM room_type_day WHERE room_type_id = ? AND stay_date = ?",
        Integer.class, fixture.roomTypeId, CHECK_IN)).isEqualTo(1);
  }

  @Test
  void rejectsIdempotencyKeyWithDifferentPayload() {
    Fixture fixture = seedFixture();
    String token = loginCustomer("alice");
    String idempotencyKey = UUID.randomUUID().toString();

    CreateBookingRequest first = new CreateBookingRequest(
        fixture.roomTypeId, CHECK_IN, CHECK_OUT, 1, 2,
        "张三", "13800000000", "张三,李四", null, new BigDecimal("700.00"));
    http.exchange("/api/bookings", HttpMethod.POST,
        new HttpEntity<>(first, authHeaders(token, idempotencyKey)),
        BookingView.class);

    CreateBookingRequest different = new CreateBookingRequest(
        fixture.roomTypeId, CHECK_IN, CHECK_OUT, 2, 3,
        "张三", "13800000000", "张三,李四,王五", null, new BigDecimal("1400.00"));
    ResponseEntity<Map> response = http.exchange(
        "/api/bookings", HttpMethod.POST,
        new HttpEntity<>(different, authHeaders(token, idempotencyKey)),
        Map.class);
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(response.getBody().get("error")).isEqualTo("IDEMPOTENCY_KEY_MISMATCH");
  }

  @Test
  void returnsConflictOnSimilarActiveBooking() {
    Fixture fixture = seedFixture();
    String token = loginCustomer("alice");

    upsertDay(fixture.managerToken, fixture.roomTypeId, CHECK_IN.plusDays(2), "300.00", 5);

    // First booking succeeds.
    CreateBookingRequest first = new CreateBookingRequest(
        fixture.roomTypeId, CHECK_IN, CHECK_OUT, 1, 2,
        "张三", "13800000000", "张三,李四", null, new BigDecimal("700.00"));
    http.exchange("/api/bookings", HttpMethod.POST,
        new HttpEntity<>(first, authHeaders(token, UUID.randomUUID().toString())),
        BookingView.class);

    // Second booking with overlapping dates on same room_type -> 409 SIMILAR_EXISTS.
    CreateBookingRequest similar = new CreateBookingRequest(
        fixture.roomTypeId, CHECK_IN.plusDays(1), CHECK_OUT.plusDays(1), 1, 2,
        "张三", "13800000000", "张三,李四", null, new BigDecimal("700.00"));
    ResponseEntity<String> response = http.exchange(
        "/api/bookings", HttpMethod.POST,
        new HttpEntity<>(similar, authHeaders(token, UUID.randomUUID().toString())),
        String.class);
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(response.getBody()).contains("SIMILAR_EXISTS");

    // Retrying with confirmSimilar=true bypasses the warning.
    CreateBookingRequest forced = new CreateBookingRequest(
        fixture.roomTypeId, CHECK_IN.plusDays(1), CHECK_OUT.plusDays(1), 1, 2,
        "张三", "13800000000", "张三,李四", true, new BigDecimal("700.00"));
    ResponseEntity<BookingView> forcedResponse = http.exchange(
        "/api/bookings", HttpMethod.POST,
        new HttpEntity<>(forced, authHeaders(token, UUID.randomUUID().toString())),
        BookingView.class);
    assertThat(forcedResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
  }

  @Test
  void customerCannotReadOtherCustomersBooking() {
    Fixture fixture = seedFixture();
    String alice = loginCustomer("alice");
    String bob = loginCustomer("bob");

    CreateBookingRequest request = new CreateBookingRequest(
        fixture.roomTypeId, CHECK_IN, CHECK_OUT, 1, 2,
        "张三", "13800000000", "张三,李四", null, new BigDecimal("700.00"));
    Long bookingId = http.exchange("/api/bookings", HttpMethod.POST,
        new HttpEntity<>(request, authHeaders(alice, UUID.randomUUID().toString())),
        BookingView.class).getBody().id();

    ResponseEntity<Map> response = http.exchange(
        "/api/bookings/" + bookingId, HttpMethod.GET,
        new HttpEntity<>(bearerHeaders(bob)), Map.class);
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action='ACCESS_DENIED'",
        Integer.class)).isEqualTo(1);
  }

  @Test
  void managerCanReadOwnHotelBooking() {
    Fixture fixture = seedFixture();
    String token = loginCustomer("alice");

    CreateBookingRequest request = new CreateBookingRequest(
        fixture.roomTypeId, CHECK_IN, CHECK_OUT, 1, 2,
        "张三", "13800000000", "张三,李四", null, new BigDecimal("700.00"));
    Long bookingId = http.exchange("/api/bookings", HttpMethod.POST,
        new HttpEntity<>(request, authHeaders(token, UUID.randomUUID().toString())),
        BookingView.class).getBody().id();

    ResponseEntity<BookingView> response = http.exchange(
        "/api/bookings/" + bookingId, HttpMethod.GET,
        new HttpEntity<>(bearerHeaders(fixture.managerToken)), BookingView.class);
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(response.getBody().id()).isEqualTo(bookingId);
  }


  private CreateBookingRequest request(Fixture f, Boolean confirm, String amount) {
    return new CreateBookingRequest(f.roomTypeId, CHECK_IN, CHECK_OUT, 1, 2,
        "Guest", "13800000000", "Guest,Other", confirm, new BigDecimal(amount));
  }

  private ResponseEntity<String> post(String token, String key, CreateBookingRequest request) {
    return http.exchange("/api/bookings", HttpMethod.POST,
        new HttpEntity<>(request, authHeaders(token, key)), String.class);
  }

  @Test
  void replaysStockFailureEvenAfterInventoryIsRestored() throws Exception {
    Fixture f = seedFixture();
    String token = loginCustomer("alice");
    String key = UUID.randomUUID().toString();
    jdbc.update("UPDATE room_type_day SET total=0 WHERE room_type_id=?", f.roomTypeId);
    var first = post(token, key, request(f, false, "700"));
    assertThat(first.getStatusCode().value()).isEqualTo(409);
    jdbc.update("UPDATE room_type_day SET total=5 WHERE room_type_id=?", f.roomTypeId);
    var replay = post(token, key, request(f, false, "700.00"));
    assertThat(replay.getStatusCode().value()).isEqualTo(409);
    var json = new com.fasterxml.jackson.databind.ObjectMapper();
    assertThat(json.readTree(replay.getBody())).isEqualTo(json.readTree(first.getBody()));
    assertThat(post(token, UUID.randomUUID().toString(), request(f, false, "700"))
        .getStatusCode().value()).isEqualTo(200);
  }

  @Test
  void priceChangeRequiresNewKeyAndConfirmationWithoutReservingStock() {
    Fixture f = seedFixture();
    String token = loginCustomer("alice");
    String key = UUID.randomUUID().toString();
    var changed = post(token, key, request(f, false, "600"));
    assertThat(changed.getStatusCode().value()).isEqualTo(409);
    assertThat(changed.getBody()).contains("PRICE_CHANGED", "700");
    assertThat(jdbc.queryForObject("SELECT sum(occupied) FROM room_type_day", Integer.class)).isZero();
    assertThat(post(token, key, request(f, false, "700")).getBody())
        .contains("IDEMPOTENCY_KEY_MISMATCH");
    var accepted = post(token, UUID.randomUUID().toString(), request(f, false, "700"));
    assertThat(accepted.getStatusCode().value()).isEqualTo(200);
    assertThat(accepted.getBody()).contains("138****0000").doesNotContain("13800000000");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action='BOOKING_CREATED'",
        Integer.class)).isEqualTo(1);
  }

  @Test
  void missingCalendarIsPersistedAndLeavesAllInventoryUntouched() {
    Fixture f = seedFixture();
    String token = loginCustomer("alice");
    jdbc.update("DELETE FROM room_type_day WHERE room_type_id=? AND stay_date=?",
        f.roomTypeId, CHECK_IN.plusDays(1));
    var response = post(token, UUID.randomUUID().toString(), request(f, false, "700"));
    assertThat(response.getStatusCode().value()).isEqualTo(409);
    assertThat(response.getBody()).contains("MISSING_CALENDAR");
    assertThat(jdbc.queryForObject("SELECT sum(occupied) FROM room_type_day", Integer.class)).isZero();
  }

  @Test
  void validatesKeyAndIncludesConfirmationAndTextBoundariesInFingerprint() {
    Fixture f = seedFixture();
    String token = loginCustomer("alice");
    assertThat(post(token, "invalid", request(f, false, "700")).getStatusCode().value()).isEqualTo(400);
    String key = UUID.randomUUID().toString();
    var first = new CreateBookingRequest(f.roomTypeId, CHECK_IN, CHECK_OUT, 1, 2,
        "A|B", "C", "D", false, new BigDecimal("700"));
    assertThat(post(token, key, first).getStatusCode().value()).isEqualTo(200);
    var different = new CreateBookingRequest(f.roomTypeId, CHECK_IN, CHECK_OUT, 1, 2,
        "A", "B|C", "D", false, new BigDecimal("700"));
    assertThat(post(token, key, different).getBody()).contains("IDEMPOTENCY_KEY_MISMATCH");
    var confirmed = new CreateBookingRequest(f.roomTypeId, CHECK_IN, CHECK_OUT, 1, 2,
        "A|B", "C", "D", true, new BigDecimal("700"));
    assertThat(post(token, key, confirmed).getBody()).contains("IDEMPOTENCY_KEY_MISMATCH");
  }

  private List<ResponseEntity<String>> race(java.util.concurrent.Callable<ResponseEntity<String>> a,
      java.util.concurrent.Callable<ResponseEntity<String>> b) throws Exception {
    var start = new java.util.concurrent.CyclicBarrier(2);
    try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
      var one = pool.submit(() -> { start.await(); return a.call(); });
      var two = pool.submit(() -> { start.await(); return b.call(); });
      return List.of(one.get(20, java.util.concurrent.TimeUnit.SECONDS),
          two.get(20, java.util.concurrent.TimeUnit.SECONDS));
    }
  }

  @Test
  void concurrentSameKeyReplaysOneBooking() throws Exception {
    Fixture f = seedFixture();
    String token = loginCustomer("alice");
    String key = UUID.randomUUID().toString();
    var results = race(() -> post(token, key, request(f, false, "700")),
        () -> post(token, key, request(f, false, "700")));
    assertThat(results).allSatisfy(r -> assertThat(r.getStatusCode().value()).isEqualTo(200));
    // JSONB may reorder object keys: compare parsed trees.
    var json = new com.fasterxml.jackson.databind.ObjectMapper();
    assertThat(json.readTree(results.get(0).getBody())).isEqualTo(json.readTree(results.get(1).getBody()));
    assertThat(jdbc.queryForObject("SELECT count(*) FROM booking", Integer.class)).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT sum(occupied) FROM room_type_day", Integer.class)).isEqualTo(2);
  }

  @Test
  void concurrentDifferentKeysRequireSimilarConfirmation() throws Exception {
    Fixture f = seedFixture();
    String token = loginCustomer("alice");
    var results = race(() -> post(token, UUID.randomUUID().toString(), request(f, false, "700")),
        () -> post(token, UUID.randomUUID().toString(), request(f, false, "700")));
    assertThat(results.stream().map(r -> r.getStatusCode().value()).toList())
        .containsExactlyInAnyOrder(200, 409);
    assertThat(results.stream().filter(r -> r.getStatusCode().value()==409).findFirst().orElseThrow()
        .getBody()).contains("SIMILAR_EXISTS");
  }

  @Test
  void twoCustomersCompeteForLastRoomWithoutOverselling() throws Exception {
    Fixture f = seedFixture();
    String alice = loginCustomer("alice");
    String bob = loginCustomer("bob");
    jdbc.update("UPDATE room_type_day SET total=1 WHERE room_type_id=?", f.roomTypeId);
    var results = race(() -> post(alice, UUID.randomUUID().toString(), request(f, false, "700")),
        () -> post(bob, UUID.randomUUID().toString(), request(f, false, "700")));
    assertThat(results.stream().map(r -> r.getStatusCode().value()).toList())
        .containsExactlyInAnyOrder(200, 409);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM booking", Integer.class)).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT sum(occupied) FROM room_type_day", Integer.class)).isEqualTo(2);
  }


  @Test
  void technicalFailureRollsBackAndOriginalKeyCanRetry() {
    Fixture f = seedFixture();
    String token = loginCustomer("alice");
    String key = UUID.randomUUID().toString();
    org.mockito.Mockito.doThrow(new IllegalStateException("injected persistence failure"))
        .doCallRealMethod().when(repository).insertStayDetail(org.mockito.ArgumentMatchers.anyLong(),
            org.mockito.ArgumentMatchers.anyInt());
    assertThat(post(token, key, request(f, false, "700")).getStatusCode().value()).isEqualTo(500);
    assertThat(jdbc.queryForObject("SELECT sum(occupied) FROM room_type_day", Integer.class)).isZero();
    for (String table : List.of("booking", "night_allocation", "stay_detail", "request_result")) {
      assertThat(jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class)).isZero();
    }
    assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action='BOOKING_CREATED'",
        Integer.class)).isZero();
    assertThat(post(token, key, request(f, false, "700")).getStatusCode().value()).isEqualTo(200);
  }

  // ----- fixture -----

  private Fixture seedFixture() {
    String adminToken = seedAdminAndLogin("root");
    long hotelId = createHotel(adminToken, "测试酒店").id();
    String managerToken = seedStaffAndLogin(adminToken, "managerA", "MANAGER", hotelId);
    long roomTypeId = createRoomType(managerToken, "大床房", 2, 50).id();
    upsertDay(managerToken, roomTypeId, CHECK_IN, "300.00", 5);
    upsertDay(managerToken, roomTypeId, CHECK_IN.plusDays(1), "400.00", 5);
    registerCustomer("alice");
    registerCustomer("bob");
    return new Fixture(hotelId, roomTypeId, managerToken);
  }

  private record Fixture(long hotelId, long roomTypeId, String managerToken) {}

  private String seedAdminAndLogin(String username) {
    jdbc.update("INSERT INTO account(username, password_hash, role, hotel_id) "
            + "VALUES (?, ?, 'ADMIN', NULL)",
        username, new BCryptPasswordEncoder().encode("admin123"));
    return login(username, "admin123");
  }

  private String seedStaffAndLogin(String adminToken, String username, String role, long hotelId) {
    http.exchange("/api/admin/staff", HttpMethod.POST,
        new HttpEntity<>(new CreateStaffRequest(username, "secret123", role, hotelId),
            bearerHeaders(adminToken)),
        AccountView.class);
    return login(username, "secret123");
  }

  private HotelView createHotel(String adminToken, String name) {
    return http.exchange("/api/admin/hotels", HttpMethod.POST,
        new HttpEntity<>(new HotelRequest(name, "南京", "中山路"), bearerHeaders(adminToken)),
        HotelView.class).getBody();
  }

  private RoomTypeView createRoomType(
      String managerToken, String name, int capacity, int penalty) {
    return http.exchange("/api/manager/room-types", HttpMethod.POST,
        new HttpEntity<>(new RoomTypeRequest(name, capacity, penalty),
            bearerHeaders(managerToken)),
        RoomTypeView.class).getBody();
  }

  private void upsertDay(
      String managerToken, long roomTypeId, LocalDate date, String price, int total) {
    http.exchange("/api/manager/room-types/" + roomTypeId + "/days",
        HttpMethod.POST,
        new HttpEntity<>(
            List.of(new RoomTypeDayRequest(date, new BigDecimal(price), total)),
            bearerHeaders(managerToken)),
        Void.class);
  }

  private void registerCustomer(String username) {
    http.postForEntity("/api/auth/register",
        new RegisterRequest(username, "secret123", "CUSTOMER", null), AccountView.class);
  }

  private String loginCustomer(String username) {
    return login(username, "secret123");
  }

  private String login(String username, String password) {
    ResponseEntity<LoginResponse> response = http.postForEntity("/api/auth/login",
        new LoginRequest(username, password), LoginResponse.class);
    return response.getBody().token();
  }

  private HttpHeaders bearerHeaders(String token) {
    HttpHeaders headers = new HttpHeaders();
    headers.set("Authorization", "Bearer " + token);
    return headers;
  }

  private HttpHeaders authHeaders(String token, String idempotencyKey) {
    HttpHeaders headers = bearerHeaders(token);
    headers.set("Idempotency-Key", idempotencyKey);
    return headers;
  }
}
