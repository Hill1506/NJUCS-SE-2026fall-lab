package cn.edu.nju.hotel.account;

import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Maps AuthException (including those thrown from interceptors) to a consistent error body. */
@RestControllerAdvice
public class AuthExceptionHandler {
  private final AuditLogRepository auditLog;

  public AuthExceptionHandler(AuditLogRepository auditLog) {
    this.auditLog = auditLog;
  }

  @ExceptionHandler(AuthException.class)
  public ResponseEntity<Map<String, Object>> handle(AuthException exception,
      jakarta.servlet.http.HttpServletRequest request) {
    if (exception.status() == org.springframework.http.HttpStatus.FORBIDDEN) {
      Account caller = (Account) request.getAttribute(RoleInterceptor.ACCOUNT_ATTRIBUTE);
      auditLog.record(caller == null ? null : caller.id(), "ACCESS_DENIED", null,
          request.getMethod() + " " + request.getRequestURI().substring(0,
              Math.min(200, request.getRequestURI().length())) + " reason=" + exception.code());
    }
    return ResponseEntity.status(exception.status()).body(Map.of("error", exception.code()));
  }
}
