package cn.edu.nju.hotel;

import cn.edu.nju.hotel.account.AccountStore;
import cn.edu.nju.hotel.account.AuthException;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HealthController {
  private final AccountStore accounts;

  public HealthController(AccountStore accounts) {
    this.accounts = accounts;
  }

  @GetMapping("/v1/ready")
  public Ready ready() {
    try {
      return new Ready(true, "common-v1", "hotel", accounts.initialized());
    } catch (DataAccessException exception) {
      throw new AuthException(HttpStatus.SERVICE_UNAVAILABLE, "NOT_READY");
    }
  }

  public record Ready(boolean ready, String contract, String project, boolean initialized) {}
}
