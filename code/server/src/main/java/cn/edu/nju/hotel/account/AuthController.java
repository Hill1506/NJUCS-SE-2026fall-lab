package cn.edu.nju.hotel.account;

import cn.edu.nju.hotel.account.dto.AccountView;
import cn.edu.nju.hotel.account.dto.CreateStaffRequest;
import cn.edu.nju.hotel.account.dto.LoginRequest;
import cn.edu.nju.hotel.account.dto.LoginResponse;
import cn.edu.nju.hotel.account.dto.RegisterRequest;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class AuthController {
  private static final String BEARER = "Bearer ";

  private final AccountService accounts;
  private final SessionService sessions;

  public AuthController(AccountService accounts, SessionService sessions) {
    this.accounts = accounts;
    this.sessions = sessions;
  }

  /** Public registration: customers only. Staff and admins must go through protected channels. */
  @PostMapping("/auth/register")
  public AccountView register(@Valid @RequestBody RegisterRequest request) {
    Account.Role requested = parseRole(request.role());
    if (requested != Account.Role.CUSTOMER) {
      throw new AuthException(HttpStatus.FORBIDDEN, "ROLE_NOT_SELF_ASSIGNABLE");
    }
    Account account =
        accounts.register(request.username(), request.password(), Account.Role.CUSTOMER, null);
    return AccountView.of(account);
  }

  @PostMapping("/auth/login")
  public LoginResponse login(@Valid @RequestBody LoginRequest request) {
    AccountService.LoginOutcome outcome = accounts.login(request.username(), request.password());
    return new LoginResponse(
        outcome.token(), outcome.expiresAt(), AccountView.of(outcome.account()));
  }

  @PostMapping("/auth/logout")
  public ResponseEntity<Void> logout(
      @RequestHeader(value = "Authorization", required = false) String authorization) {
    sessions.revoke(extractToken(authorization));
    return ResponseEntity.noContent().build();
  }

  @GetMapping("/auth/me")
  public AccountView me(
      @RequestHeader(value = "Authorization", required = false) String authorization) {
    Account self = authenticate(authorization);
    return AccountView.of(self);
  }

  /** MANAGER or ADMIN creates a staff account (FRONTDESK / MANAGER) for a specific hotel. */
  @PostMapping("/admin/staff")
  public AccountView createStaff(
      @RequestHeader(value = "Authorization", required = false) String authorization,
      @Valid @RequestBody CreateStaffRequest request) {
    Account self = authenticate(authorization);
    if (self.role() != Account.Role.MANAGER && self.role() != Account.Role.ADMIN) {
      throw new AuthException(HttpStatus.FORBIDDEN, "FORBIDDEN");
    }
    Account.Role target = parseRole(request.role());
    if (target != Account.Role.FRONTDESK && target != Account.Role.MANAGER) {
      throw new AuthException(HttpStatus.BAD_REQUEST, "INVALID_ROLE");
    }
    // A manager can only onboard staff for their own hotel; admin can choose any hotel.
    if (self.role() == Account.Role.MANAGER && !self.hotelId().equals(request.hotelId())) {
      throw new AuthException(HttpStatus.FORBIDDEN, "FORBIDDEN");
    }
    Account account =
        accounts.register(request.username(), request.password(), target, request.hotelId());
    return AccountView.of(account);
  }

  @ExceptionHandler(AuthException.class)
  public ResponseEntity<Map<String, Object>> handleAuthException(AuthException exception) {
    return ResponseEntity.status(exception.status()).body(Map.of("error", exception.code()));
  }

  private Account authenticate(String authorization) {
    String token = extractToken(authorization);
    Long accountId =
        sessions
            .authenticate(token)
            .orElseThrow(() -> new AuthException(HttpStatus.UNAUTHORIZED, "BAD_CREDENTIALS"));
    return accounts.requireAccount(accountId);
  }

  private Account.Role parseRole(String value) {
    try {
      return Account.Role.valueOf(value);
    } catch (IllegalArgumentException e) {
      throw new AuthException(HttpStatus.BAD_REQUEST, "INVALID_ROLE");
    }
  }

  private String extractToken(String authorization) {
    if (authorization == null || !authorization.startsWith(BEARER)) {
      throw new AuthException(HttpStatus.UNAUTHORIZED, "BAD_CREDENTIALS");
    }
    return authorization.substring(BEARER.length());
  }
}
