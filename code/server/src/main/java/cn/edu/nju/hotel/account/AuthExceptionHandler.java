package cn.edu.nju.hotel.account;

import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Maps AuthException (including those thrown from interceptors) to a consistent error body. */
@RestControllerAdvice
public class AuthExceptionHandler {
  @ExceptionHandler(AuthException.class)
  public ResponseEntity<Map<String, Object>> handle(AuthException exception) {
    return ResponseEntity.status(exception.status()).body(Map.of("error", exception.code()));
  }
}
