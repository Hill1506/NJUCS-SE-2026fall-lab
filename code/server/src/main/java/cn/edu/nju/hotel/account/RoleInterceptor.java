package cn.edu.nju.hotel.account;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/** Resolves the caller from Authorization and enforces @RequireRole annotations. */
@Component
public class RoleInterceptor implements HandlerInterceptor {
  public static final String ACCOUNT_ATTRIBUTE = "hotel.account";

  private static final String BEARER = "Bearer ";

  private final SessionService sessions;
  private final AccountService accounts;

  public RoleInterceptor(SessionService sessions, AccountService accounts) {
    this.sessions = sessions;
    this.accounts = accounts;
  }

  @Override
  public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
    if (!(handler instanceof HandlerMethod method)) {
      return true;
    }
    RequireRole required = findAnnotation(method);
    Optional<Account> caller = resolveCaller(request);
    caller.ifPresent(account -> request.setAttribute(ACCOUNT_ATTRIBUTE, account));

    if (required == null) {
      return true;
    }
    if (caller.isEmpty()) {
      throw new AuthException(HttpStatus.UNAUTHORIZED, "BAD_CREDENTIALS");
    }
    Account account = caller.get();
    for (Account.Role role : required.value()) {
      if (account.role() == role) {
        return true;
      }
    }
    throw new AuthException(HttpStatus.FORBIDDEN, "FORBIDDEN");
  }

  private RequireRole findAnnotation(HandlerMethod method) {
    RequireRole onMethod = method.getMethodAnnotation(RequireRole.class);
    if (onMethod != null) {
      return onMethod;
    }
    return method.getBeanType().getAnnotation(RequireRole.class);
  }

  private Optional<Account> resolveCaller(HttpServletRequest request) {
    String authorization = request.getHeader("Authorization");
    if (authorization == null || !authorization.startsWith(BEARER)) {
      return Optional.empty();
    }
    String token = authorization.substring(BEARER.length());
    return sessions.authenticate(token).map(accounts::requireAccount);
  }

  /** Convenience accessor used by controllers to obtain the authenticated caller. */
  public static Account currentAccount(HttpServletRequest request) {
    Account account = (Account) request.getAttribute(ACCOUNT_ATTRIBUTE);
    if (account == null) {
      throw new AuthException(HttpStatus.UNAUTHORIZED, "BAD_CREDENTIALS");
    }
    return account;
  }
}
