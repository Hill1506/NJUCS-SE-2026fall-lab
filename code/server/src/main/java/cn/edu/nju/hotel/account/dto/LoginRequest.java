package cn.edu.nju.hotel.account.dto;

import cn.edu.nju.hotel.account.AuthException;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;

public record LoginRequest(String username, String password) {
  private static final Pattern USERNAME = Pattern.compile("[a-z][a-z0-9_.-]{2,31}");

  public static LoginRequest from(JsonNode body) {
    return credentials(body, 2);
  }

  static LoginRequest credentials(JsonNode body, int fields) {
    String username = body.path("username").textValue();
    String password = body.path("password").textValue();
    if (body.size() != fields || username == null || !USERNAME.matcher(username).matches()
        || password == null || password.codePointCount(0, password.length()) < 8
        || password.codePointCount(0, password.length()) > 128
        || password.codePoints().anyMatch(c -> c >= 0xd800 && c <= 0xdfff)) {
      throw new AuthException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_REQUEST");
    }
    return new LoginRequest(username, password);
  }
}
