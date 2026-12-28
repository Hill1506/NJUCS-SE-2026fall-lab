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
    var response = ResponseEntity.status(exception.status());
    if (request.getRequestURI().startsWith("/v1/")) {
      if (exception.status().value() == 401) {
        response.header("WWW-Authenticate", "INVALID_CREDENTIALS".equals(exception.code())
            ? "CourseLogin realm=\"common-v1\"" : "Bearer");
      }
      String message = switch (exception.code()) {
        case "NOT_READY" -> "服务存储尚未就绪";
        case "ALREADY_INITIALIZED" -> "服务已初始化或已有账号";
        case "UNAUTHENTICATED" -> "请提供有效的 Bearer 令牌";
        case "INVALID_CREDENTIALS" -> "账号或密码无效";
        case "INVALID_JSON" -> "JSON 解析失败或字段重复";
        case "UNSUPPORTED_MEDIA_TYPE" -> "请使用 UTF-8 application/json";
        case "FORBIDDEN" -> "无权执行此操作";
        case "NOT_FOUND" -> "目标记录不存在";
        case "NOT_INITIALIZED" -> "请先初始化管理员";
        case "USERNAME_TAKEN" -> "用户名已被占用";
        case "LOCKED" -> "账号暂时锁定";
        default -> "请求字段或取值不符合要求";
      };
      return response.body(Map.of("code", exception.code(), "message", message));
    }
    return response.body(Map.of("error", exception.code()));
  }
}
