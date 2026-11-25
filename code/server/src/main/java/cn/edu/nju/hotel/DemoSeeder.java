package cn.edu.nju.hotel;

import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Opt-in local demonstration data; existing records and passwords are preserved. */
@Component
@ConditionalOnProperty(name = "hotel.demo", havingValue = "true")
public class DemoSeeder implements ApplicationRunner {
  private final JdbcTemplate jdbc;
  public DemoSeeder(JdbcTemplate jdbc) { this.jdbc = jdbc; }

  @Override
  @Transactional
  public void run(ApplicationArguments args) {
    Long hotel = jdbc.queryForList("SELECT id FROM hotel WHERE name='泊居演示酒店'", Long.class)
        .stream().findFirst().orElseGet(() -> jdbc.queryForObject(
            "INSERT INTO hotel(name,city,address) VALUES ('泊居演示酒店','南京','演示路1号') RETURNING id", Long.class));
    Long type = jdbc.queryForList("SELECT id FROM room_type WHERE hotel_id=? AND name='标准双人房'",
        Long.class, hotel).stream().findFirst().orElseGet(() -> jdbc.queryForObject(
            "INSERT INTO room_type(hotel_id,name,capacity) VALUES (?,'标准双人房',2) RETURNING id", Long.class, hotel));
    for (int i = 1; i <= 5; i++) {
      jdbc.update("INSERT INTO physical_room(room_type_id,number) VALUES (?,?) ON CONFLICT DO NOTHING",
          type, "10" + i);
    }
    LocalDate today = LocalDate.now(ZoneId.of("Asia/Shanghai"));
    for (int i = 0; i < 60; i++) {
      jdbc.update("INSERT INTO room_type_day(room_type_id,stay_date,price,total) VALUES (?,?,300,5) "
          + "ON CONFLICT DO NOTHING", type, today.plusDays(i));
    }
    String hash = new BCryptPasswordEncoder().encode("Demo12345");
    for (String role : java.util.List.of("CUSTOMER", "FRONTDESK", "MANAGER", "ADMIN")) {
      jdbc.update("INSERT INTO account(username,password_hash,role,hotel_id) VALUES (?,?,?,?) "
          + "ON CONFLICT (username) DO NOTHING", "demo_" + role.toLowerCase(java.util.Locale.ROOT),
          hash, role, role.equals("CUSTOMER") || role.equals("ADMIN") ? null : hotel);
    }
  }
}
