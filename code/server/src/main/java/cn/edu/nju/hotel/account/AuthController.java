package cn.edu.nju.hotel.account;

import cn.edu.nju.hotel.account.dto.AccessUpdate;
import cn.edu.nju.hotel.account.dto.RegisterRequest;
import cn.edu.nju.hotel.account.dto.LoginRequest;
import cn.edu.nju.hotel.account.dto.LoginResponse;
import cn.edu.nju.hotel.account.dto.PublicAccount;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1")
public class AuthController {
  private final AccountService accounts;
  private final byte[] bootstrapToken;

  public AuthController(AccountService accounts, @Value("${COURSE_BOOTSTRAP_TOKEN:}") String token) {
    this.accounts = accounts;
    this.bootstrapToken = token.isBlank() ? new byte[0] : token.getBytes(StandardCharsets.UTF_8);
  }

  @PostMapping("/bootstrap")
  @ResponseStatus(HttpStatus.CREATED)
  public PublicAccount bootstrap(HttpServletRequest request) {
    byte[] supplied = RoleInterceptor.bearer(request).orElse("").getBytes(StandardCharsets.UTF_8);
    if (bootstrapToken.length == 0 || !MessageDigest.isEqual(bootstrapToken, supplied)) {
      throw new AuthException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED");
    }
    LoginRequest credentials = LoginRequest.from(ApiJson.read(request));
    return PublicAccount.of(accounts.bootstrap(credentials.username(), credentials.password()));
  }

  @PostMapping("/accounts")
  @ResponseStatus(HttpStatus.CREATED)
  public PublicAccount register(HttpServletRequest request) {
    var input = RegisterRequest.from(ApiJson.read(request));
    return PublicAccount.of(accounts.register(input.username(), input.password(), input.displayName()));
  }

  @PostMapping("/auth/logout")
  @RequireRole({Account.Role.ADMIN, Account.Role.CUSTOMER, Account.Role.MANAGER, Account.Role.FRONTDESK})
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void logout(HttpServletRequest request) {
    accounts.logout(RoleInterceptor.bearer(request).orElseThrow());
  }

  @GetMapping("/accounts")
  @RequireRole(Account.Role.ADMIN)
  public AccountList list() {
    return new AccountList(accounts.listAccounts().stream().map(PublicAccount::of).toList());
  }

  public record AccountList(List<PublicAccount> items) {}

  @PutMapping("/accounts/{accountId}/access")
  @RequireRole(Account.Role.ADMIN)
  public PublicAccount access(HttpServletRequest request, @PathVariable String accountId) {
    var caller = RoleInterceptor.currentAccount(request);
    var update = AccessUpdate.from(ApiJson.read(request));
    return PublicAccount.of(accounts.updateAccess(caller.id(), PublicId.parse(accountId),
        update.role(), update.status()));
  }

  @PostMapping("/auth/login")
  public LoginResponse login(HttpServletRequest request) {
    LoginRequest credentials = LoginRequest.from(ApiJson.read(request));
    var outcome = accounts.login(credentials.username(), credentials.password());
    return new LoginResponse(outcome.token(), "Bearer", PublicAccount.of(outcome.account()));
  }

  @GetMapping("/me")
  @RequireRole({Account.Role.ADMIN, Account.Role.CUSTOMER, Account.Role.MANAGER, Account.Role.FRONTDESK})
  public PublicAccount me(HttpServletRequest request) {
    return PublicAccount.of(RoleInterceptor.currentAccount(request));
  }
}
