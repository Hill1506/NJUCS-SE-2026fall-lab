package cn.edu.nju.hotel.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@ActiveProfiles("lab5")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {"spring.datasource.url=jdbc:sqlite::memory:", "COURSE_BOOTSTRAP_TOKEN=" + CommonAccountContract.TOKEN})
class SqliteAccountIntegrationTest extends CommonItemContract {
  @Autowired private AccountService accounts;

  @Test
  void missingServerTokenNeverAuthorizesBootstrap() {
    var request = new org.springframework.mock.web.MockHttpServletRequest();
    request.addHeader("Authorization", "Bearer " + TOKEN);
    assertThatThrownBy(() -> new AuthController(accounts, "").bootstrap(request))
        .isInstanceOfSatisfying(AuthException.class, ex -> {
          assertThat(ex.status().value()).isEqualTo(401);
          assertThat(ex.code()).isEqualTo("UNAUTHENTICATED");
        });
    ready(false);
  }

  @Test
  void rollsBackAccountWhenStateCannotBeWritten() {
    database.execute("CREATE TRIGGER reject_marker BEFORE UPDATE OF initial_admin_id ON system_state "
        + "WHEN NEW.initial_admin_id IS NOT NULL BEGIN SELECT RAISE(ABORT, 'injected failure'); END");
    try {
      assertThatThrownBy(() -> accounts.bootstrap("rollback", "sample-password"))
          .isInstanceOf(DataAccessException.class);
      assertThat(database.queryForObject("SELECT COUNT(*) FROM account", Integer.class)).isZero();
      ready(false);
    } finally {
      database.execute("DROP TRIGGER reject_marker");
    }
    assertThat(bootstrap(CREDENTIALS).getStatusCode().value()).isEqualTo(201);
  }

  @Test
  void missingStateRowReturnsUnavailable() {
    database.update("DELETE FROM system_state");
    try {
      error(client.getForEntity("/v1/ready", com.fasterxml.jackson.databind.JsonNode.class),
          503, "NOT_READY");
    } finally {
      database.update("INSERT INTO system_state(singleton) VALUES (1)");
    }
  }

  @BeforeEach
  void clear() {
    database.update("DELETE FROM login_session");
    database.update("DELETE FROM audit_log");
    database.update("DELETE FROM account");
  }

  @Test
  void validLoginStillWorksAfterRepeatedMistakes() {
    assertThat(bootstrap(CREDENTIALS).getStatusCode().value()).isEqualTo(201);
    for (int i = 0; i < 6; i++) {
      error(login(CREDENTIALS.replace("🛎", "房")), 401, "INVALID_CREDENTIALS");
    }
    assertThat(login(CREDENTIALS).getStatusCode().value()).isEqualTo(200);
  }
}
