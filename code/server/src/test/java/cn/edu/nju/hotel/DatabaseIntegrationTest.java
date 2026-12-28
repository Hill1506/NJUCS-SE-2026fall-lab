package cn.edu.nju.hotel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

/** Runs against a separate real PostgreSQL database, never an in-memory substitute. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DatabaseIntegrationTest {
  @Autowired private JdbcTemplate jdbc;
  @Autowired private TransactionTemplate transaction;
  @Autowired private TestRestTemplate http;

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry properties) {
    String url = System.getenv("HOTEL_TEST_DB_URL");
    if (url == null || !url.endsWith("/hotel_test")) {
      throw new IllegalStateException("Use verify.ps1 with the isolated hotel_test database");
    }
    properties.add("spring.datasource.url", () -> url);
    properties.add("hotel.scheduler.enabled", () -> "false");
  }

  @Test
  void reportsMigratedDatabaseReadiness() {
    var response = http.getForEntity("/v1/ready", HealthController.Ready.class);
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(response.getBody().ready()).isTrue();
    assertThat(response.getBody().project()).isEqualTo("hotel");
    assertThat(jdbc.queryForObject("SELECT version FROM flyway_schema_history "
        + "WHERE success ORDER BY installed_rank DESC LIMIT 1", String.class)).isEqualTo("5");
  }

  @Test
  void rejectsOversellingAndRollsBackWholeTransaction() {
    Long[] roomType = new Long[1];
    assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
      long hotel = jdbc.queryForObject(
          "INSERT INTO hotel(name,city,address) VALUES ('test','test','test') RETURNING id", Long.class);
      roomType[0] = jdbc.queryForObject(
          "INSERT INTO room_type(hotel_id,name,capacity) VALUES (?,'test',2) RETURNING id", Long.class, hotel);
      jdbc.update("INSERT INTO room_type_day(room_type_id,stay_date,price,total,occupied) VALUES (?,?,100,1,2)",
          roomType[0], LocalDate.of(2027, 1, 1));
    })).isInstanceOf(DataIntegrityViolationException.class);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM room_type WHERE id=?", Integer.class, roomType[0]))
        .isZero();
  }

  @Test
  void enforcesUniqueRoomTypeDate() {
    assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
      long hotel = jdbc.queryForObject(
          "INSERT INTO hotel(name,city,address) VALUES ('test','test','test') RETURNING id", Long.class);
      long type = jdbc.queryForObject(
          "INSERT INTO room_type(hotel_id,name,capacity) VALUES (?,'test',2) RETURNING id", Long.class, hotel);
      String insert = "INSERT INTO room_type_day(room_type_id,stay_date,price,total) VALUES (?,DATE '2027-01-01',100,2)";
      jdbc.update(insert, type);
      jdbc.update(insert, type);
    })).isInstanceOf(DataIntegrityViolationException.class);
  }
}
