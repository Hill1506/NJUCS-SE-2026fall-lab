package cn.edu.nju.hotel.account;

import cn.edu.nju.hotel.account.dto.AccountView;
import cn.edu.nju.hotel.account.dto.CreateStaffRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@Profile("!lab5")
@RestController
public class DesktopAccountController {
  private final AccountService accounts;

  public DesktopAccountController(AccountService accounts) {
    this.accounts = accounts;
  }

  @PostMapping("/api/admin/staff")
  @RequireRole({Account.Role.MANAGER, Account.Role.ADMIN})
  public AccountView createStaff(HttpServletRequest http, @Valid @RequestBody CreateStaffRequest request) {
    Account self = RoleInterceptor.currentAccount(http);
    if (self.role() == Account.Role.MANAGER && !self.hotelId().equals(request.hotelId())) {
      throw new AuthException(HttpStatus.FORBIDDEN, "FORBIDDEN");
    }
    Account.Role target = switch (request.role()) {
      case "FRONTDESK" -> Account.Role.FRONTDESK;
      case "MANAGER" -> Account.Role.MANAGER;
      default -> throw new AuthException(HttpStatus.BAD_REQUEST, "INVALID_ROLE");
    };
    return AccountView.of(accounts.createStaff(request.username(), request.password(), target, request.hotelId()));
  }
}
