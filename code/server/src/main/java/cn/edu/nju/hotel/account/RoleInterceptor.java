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

  public RoleInterceptor(SessionService sessions) {
    this.sessions = sessions;
  }

  @Override
  public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
    if (!(handler instanceof HandlerMethod method)) {
      return true;
    }
    RequireRole required = findAnnotation(method);
    if (required == null && request.getRequestURI().startsWith("/v1/")) {
      return true;
    }
    Optional<Account> caller = resolveCaller(request);
    caller.ifPresent(account -> request.setAttribute(ACCOUNT_ATTRIBUTE, account));

    if (required == null) {
      return true;
    }
    if (caller.isEmpty()) {
      throw new AuthException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED");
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
    return bearer(request).flatMap(sessions::authenticate);
  }

  static Optional<String> bearer(HttpServletRequest request) {
    var headers = request.getHeaders("Authorization");
    String authorization = headers.hasMoreElements() ? headers.nextElement() : null;
    if (authorization == null || headers.hasMoreElements()
        || !authorization.regionMatches(true, 0, BEARER, 0, BEARER.length())) {
      return Optional.empty();
    }
    String token = authorization.substring(BEARER.length());
    return Optional.of(token);
  }

  /** Convenience accessor used by controllers to obtain the authenticated caller. */
  public static Account currentAccount(HttpServletRequest request) {
    Account account = (Account) request.getAttribute(ACCOUNT_ATTRIBUTE);
    if (account == null) {
      throw new AuthException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED");
    }
    return account;
  }
}
