package cn.edu.nju.hotel.hotel;

import static org.assertj.core.api.Assertions.assertThat;

import cn.edu.nju.hotel.account.dto.AccountView;
import cn.edu.nju.hotel.account.dto.CreateStaffRequest;
import cn.edu.nju.hotel.account.dto.LoginRequest;
import cn.edu.nju.hotel.account.dto.LoginResponse;
import cn.edu.nju.hotel.hotel.dto.HotelRequest;
import cn.edu.nju.hotel.hotel.dto.HotelView;
import cn.edu.nju.hotel.hotel.dto.QuoteResponse;
import cn.edu.nju.hotel.hotel.dto.RoomTypeDayRequest;
import cn.edu.nju.hotel.hotel.dto.RoomTypeRequest;
import cn.edu.nju.hotel.hotel.dto.RoomTypeView;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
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

/** Validates quote filtering and manager-side day calendar upserts. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class QuoteIntegrationTest {
  private static final LocalDate CHECK_IN = LocalDate.of(2027, 1, 1);
  private static final LocalDate CHECK_OUT = LocalDate.of(2027, 1, 3);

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
  void quoteSumsNightlyPricesAndFiltersByCapacityAndStock() {
    String adminToken = seedAdminAndLogin("root");
    long hotel = createHotel(adminToken, "测试酒店").id();
    String managerToken = seedStaffAndLogin(adminToken, "manager_a", "MANAGER", hotel);

    long bigRoom = createRoomType(managerToken, "大床房", 2, 50).id();
    long smallRoom = createRoomType(managerToken, "单人房", 1, 30).id();
    long noStockRoom = createRoomType(managerToken, "套房", 4, 50).id();
    long stoppedRoom = createRoomType(managerToken, "停售房", 2, 50).id();

    upsertDay(managerToken, bigRoom, CHECK_IN, "300.00", 5);
    upsertDay(managerToken, bigRoom, CHECK_IN.plusDays(1), "400.00", 5);
    upsertDay(managerToken, smallRoom, CHECK_IN, "100.00", 3);
    upsertDay(managerToken, smallRoom, CHECK_IN.plusDays(1), "100.00", 3);
    upsertDay(managerToken, noStockRoom, CHECK_IN, "500.00", 0);
    upsertDay(managerToken, noStockRoom, CHECK_IN.plusDays(1), "500.00", 0);
    upsertDay(managerToken, stoppedRoom, CHECK_IN, "200.00", 5);
    upsertDay(managerToken, stoppedRoom, CHECK_IN.plusDays(1), "200.00", 5);
    jdbc.update("UPDATE room_type_day SET stopped = TRUE WHERE room_type_id = ? AND stay_date = ?",
        stoppedRoom, CHECK_IN.plusDays(1));

    // 2 rooms, 3 guests: smallRoom capacity 1*2=2 < 3 -> excluded.
    QuoteResponse response = http.getForEntity(
        "/api/hotels/" + hotel + "/quote?checkIn=" + CHECK_IN + "&checkOut=" + CHECK_OUT
            + "&rooms=2&guests=3",
        QuoteResponse.class).getBody();

    assertThat(response.offers()).hasSize(1);
    var offer = response.offers().get(0);
    assertThat(offer.roomTypeId()).isEqualTo(bigRoom);
    assertThat(offer.totalAmount()).isEqualByComparingTo("1400.00"); // (300+400)*2
    assertThat(offer.nights()).isEqualTo(2);
  }

  @Test
  void quoteExcludesWhenAnyNightMissing() {
    String adminToken = seedAdminAndLogin("root");
    long hotel = createHotel(adminToken, "测试酒店").id();
    String managerToken = seedStaffAndLogin(adminToken, "manager_a", "MANAGER", hotel);
    long roomType = createRoomType(managerToken, "大床房", 2, 50).id();

    // Only first night has data -> excluded.
    upsertDay(managerToken, roomType, CHECK_IN, "300.00", 5);

    QuoteResponse response = http.getForEntity(
        "/api/hotels/" + hotel + "/quote?checkIn=" + CHECK_IN + "&checkOut=" + CHECK_OUT,
        QuoteResponse.class).getBody();
    assertThat(response.offers()).isEmpty();
  }

  @Test
  void quoteRejectsInvalidInputs() {
    String adminToken = seedAdminAndLogin("root");
    long hotel = createHotel(adminToken, "测试酒店").id();

    ResponseEntity<Map> badRange = http.getForEntity(
        "/api/hotels/" + hotel + "/quote?checkIn=2027-01-03&checkOut=2027-01-01",
        Map.class);
    assertThat(badRange.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

    ResponseEntity<Map> badRooms = http.getForEntity(
        "/api/hotels/" + hotel + "/quote?checkIn=2027-01-01&checkOut=2027-01-02&rooms=5",
        Map.class);
    assertThat(badRooms.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
  }

  @Test
  void managerCannotWriteOtherHotelCalendar() {
    String adminToken = seedAdminAndLogin("root");
    long hotelA = createHotel(adminToken, "酒店A").id();
    long hotelB = createHotel(adminToken, "酒店B").id();
    String managerA = seedStaffAndLogin(adminToken, "manager_a", "MANAGER", hotelA);
    String managerB = seedStaffAndLogin(adminToken, "manager_b", "MANAGER", hotelB);
    long roomType = createRoomType(managerA, "大床房", 2, 50).id();

    ResponseEntity<Map> denied = http.exchange(
        "/api/manager/room-types/" + roomType + "/days",
        HttpMethod.POST,
        new HttpEntity<>(
            List.of(new RoomTypeDayRequest(CHECK_IN, new BigDecimal("100.00"), 5)),
            bearerHeaders(managerB)),
        Map.class);
    assertThat(denied.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
  }

  @Test
  void upsertRejectsTotalBelowOccupied() {
    String adminToken = seedAdminAndLogin("root");
    long hotel = createHotel(adminToken, "测试酒店").id();
    String managerToken = seedStaffAndLogin(adminToken, "manager_a", "MANAGER", hotel);
    long roomType = createRoomType(managerToken, "大床房", 2, 50).id();
    upsertDay(managerToken, roomType, CHECK_IN, "300.00", 5);
    jdbc.update("UPDATE room_type_day SET occupied = 3 WHERE room_type_id = ? AND stay_date = ?",
        roomType, CHECK_IN);

    ResponseEntity<Map> result = http.exchange(
        "/api/manager/room-types/" + roomType + "/days",
        HttpMethod.POST,
        new HttpEntity<>(
            List.of(new RoomTypeDayRequest(CHECK_IN, new BigDecimal("300.00"), 2)),
            bearerHeaders(managerToken)),
        Map.class);
    assertThat(result.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(result.getBody().get("error")).isEqualTo("TOTAL_BELOW_OCCUPIED");
  }

  // ----- helpers -----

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

  private String login(String username, String password) {
    ResponseEntity<LoginResponse> response = http.postForEntity("/v1/auth/login",
        new LoginRequest(username, password), LoginResponse.class);
    return response.getBody().accessToken();
  }

  private HttpHeaders bearerHeaders(String token) {
    HttpHeaders headers = new HttpHeaders();
    headers.set("Authorization", "Bearer " + token);
    return headers;
  }
}
