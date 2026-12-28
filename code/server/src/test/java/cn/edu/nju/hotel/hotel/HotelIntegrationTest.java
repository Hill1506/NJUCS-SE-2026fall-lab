package cn.edu.nju.hotel.hotel;

import static org.assertj.core.api.Assertions.assertThat;

import cn.edu.nju.hotel.account.dto.AccountView;
import cn.edu.nju.hotel.account.dto.CreateStaffRequest;
import cn.edu.nju.hotel.account.dto.LoginRequest;
import cn.edu.nju.hotel.account.dto.LoginResponse;
import cn.edu.nju.hotel.account.dto.RegisterRequest;
import cn.edu.nju.hotel.hotel.dto.HotelRequest;
import cn.edu.nju.hotel.hotel.dto.HotelView;
import cn.edu.nju.hotel.hotel.dto.RoomTypeRequest;
import cn.edu.nju.hotel.hotel.dto.RoomTypeView;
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

/** End-to-end checks for hotel and room-type management. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class HotelIntegrationTest {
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
  void adminCanCreateAndUpdateHotel() {
    String adminToken = seedAdminAndLogin("root");

    ResponseEntity<HotelView> created =
        postWithToken("/api/admin/hotels", adminToken,
            new HotelRequest("泊居·新街口", "南京", "中山路 1 号"), HotelView.class);
    assertThat(created.getStatusCode()).isEqualTo(HttpStatus.OK);
    Long id = created.getBody().id();
    assertThat(created.getBody().name()).isEqualTo("泊居·新街口");

    ResponseEntity<HotelView> updated =
        putWithToken("/api/admin/hotels/" + id, adminToken,
            new HotelRequest("泊居·新街口旗舰店", "南京", "中山路 1 号 5F"), HotelView.class);
    assertThat(updated.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(updated.getBody().name()).isEqualTo("泊居·新街口旗舰店");
  }

  @Test
  void publicCanListHotelsWithoutLogin() {
    String adminToken = seedAdminAndLogin("root");
    postWithToken("/api/admin/hotels", adminToken,
        new HotelRequest("泊居·新街口", "南京", "中山路 1 号"), HotelView.class);
    postWithToken("/api/admin/hotels", adminToken,
        new HotelRequest("泊居·鼓楼", "南京", "北京西路 2 号"), HotelView.class);

    ResponseEntity<HotelView[]> list = http.getForEntity("/api/hotels", HotelView[].class);
    assertThat(list.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(list.getBody()).hasSize(2);
  }

  @Test
  void customerCannotWriteHotels() {
    seedAdminAndLogin("root");
    http.postForEntity("/v1/accounts",
        new RegisterRequest("alice", "secret123", "顾客"), cn.edu.nju.hotel.account.dto.PublicAccount.class);
    String customerToken = login("alice", "secret123");

    ResponseEntity<Map> denied = postWithToken("/api/admin/hotels", customerToken,
        new HotelRequest("黑客大酒店", "x", "y"), Map.class);
    assertThat(denied.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
  }

  @Test
  void managerCanManageOwnHotelRoomTypes() {
    String adminToken = seedAdminAndLogin("root");
    Long hotelA = createHotel(adminToken, "酒店A").id();
    Long hotelB = createHotel(adminToken, "酒店B").id();

    String managerToken = seedStaffAndLogin(adminToken, "manager_a", "MANAGER", hotelA);

    // Manager can create a room type for their own hotel.
    ResponseEntity<RoomTypeView> created = postWithToken("/api/manager/room-types", managerToken,
        new RoomTypeRequest("大床房", 2, 50), RoomTypeView.class);
    assertThat(created.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(created.getBody().hotelId()).isEqualTo(hotelA);
    Long roomTypeId = created.getBody().id();

    // Public can list hotel A's room types.
    ResponseEntity<RoomTypeView[]> publicList =
        http.getForEntity("/api/hotels/" + hotelA + "/room-types", RoomTypeView[].class);
    assertThat(publicList.getBody()).hasSize(1);

    // Manager can update own hotel's room type.
    ResponseEntity<RoomTypeView> updated = putWithToken(
        "/api/manager/room-types/" + roomTypeId, managerToken,
        new RoomTypeRequest("豪华大床房", 3, 60), RoomTypeView.class);
    assertThat(updated.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(updated.getBody().capacity()).isEqualTo(3);

    // Hotel B has no room types yet.
    ResponseEntity<RoomTypeView[]> otherHotel =
        http.getForEntity("/api/hotels/" + hotelB + "/room-types", RoomTypeView[].class);
    assertThat(otherHotel.getBody()).isEmpty();
  }

  @Test
  void managerCannotTouchOtherHotelRoomType() {
    String adminToken = seedAdminAndLogin("root");
    Long hotelA = createHotel(adminToken, "酒店A").id();
    Long hotelB = createHotel(adminToken, "酒店B").id();
    String managerA = seedStaffAndLogin(adminToken, "manager_a", "MANAGER", hotelA);
    String managerB = seedStaffAndLogin(adminToken, "manager_b", "MANAGER", hotelB);

    // Manager A creates a room type in hotel A.
    RoomTypeView roomType = postWithToken("/api/manager/room-types", managerA,
        new RoomTypeRequest("大床房", 2, 50), RoomTypeView.class).getBody();

    // Manager B tries to update A's room type -> forbidden.
    ResponseEntity<Map> denied = putWithToken(
        "/api/manager/room-types/" + roomType.id(), managerB,
        new RoomTypeRequest("恶意改名", 1, 0), Map.class);
    assertThat(denied.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
  }

  @Test
  void rejectsInvalidInput() {
    String adminToken = seedAdminAndLogin("root");
    Long hotel = createHotel(adminToken, "测试酒店").id();
    String managerToken = seedStaffAndLogin(adminToken, "manager_a", "MANAGER", hotel);

    ResponseEntity<Map> zeroCapacity = postWithToken("/api/manager/room-types", managerToken,
        new RoomTypeRequest("空房", 0, 50), Map.class);
    assertThat(zeroCapacity.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

    ResponseEntity<Map> badPenalty = postWithToken("/api/manager/room-types", managerToken,
        new RoomTypeRequest("空房", 2, 200), Map.class);
    assertThat(badPenalty.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
  }

  // ----- helpers -----

  @org.junit.jupiter.api.AfterEach
  void clearAdminReference() {
    jdbc.update("UPDATE system_state SET initial_admin_id=NULL");
  }

  private String seedAdminAndLogin(String username) {
    jdbc.update("INSERT INTO account(username, password_hash, role, hotel_id) "
            + "VALUES (?, ?, 'ADMIN', NULL)",
        username, new BCryptPasswordEncoder().encode("admin123"));
    jdbc.update("UPDATE system_state SET initial_admin_id=(SELECT id FROM account WHERE username=?)",
        username);
    return login(username, "admin123");
  }

  private String seedStaffAndLogin(String adminToken, String username, String role, long hotelId) {
    postWithToken("/api/admin/staff", adminToken,
        new CreateStaffRequest(username, "secret123", role, hotelId), AccountView.class);
    return login(username, "secret123");
  }

  private HotelView createHotel(String adminToken, String name) {
    return postWithToken("/api/admin/hotels", adminToken,
        new HotelRequest(name, "南京", "中山路"), HotelView.class).getBody();
  }

  private String login(String username, String password) {
    ResponseEntity<LoginResponse> response = http.postForEntity("/v1/auth/login",
        new LoginRequest(username, password), LoginResponse.class);
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    return response.getBody().accessToken();
  }

  private <T> ResponseEntity<T> postWithToken(
      String path, String token, Object body, Class<T> responseType) {
    HttpHeaders headers = new HttpHeaders();
    headers.set("Authorization", "Bearer " + token);
    return http.exchange(path, HttpMethod.POST, new HttpEntity<>(body, headers), responseType);
  }

  private <T> ResponseEntity<T> putWithToken(
      String path, String token, Object body, Class<T> responseType) {
    HttpHeaders headers = new HttpHeaders();
    headers.set("Authorization", "Bearer " + token);
    return http.exchange(path, HttpMethod.PUT, new HttpEntity<>(body, headers), responseType);
  }
}
