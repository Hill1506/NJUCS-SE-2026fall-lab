package cn.edu.nju.hotel.account.dto;

import cn.edu.nju.hotel.account.AuthException;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;

public record RegisterRequest(String username, String password, String displayName) {
  public static RegisterRequest from(JsonNode body) {
    boolean named = body.has("displayName");
    LoginRequest credentials = LoginRequest.credentials(body, named ? 3 : 2);
    String name = named ? body.get("displayName").textValue() : credentials.username();
    if (name == null || name.codePointCount(0, name.length()) > 80
        || name.codePoints().allMatch(c -> c == ' ')
        || name.codePoints().anyMatch(c -> c < 32 || c == 127 || (c >= 0xd800 && c <= 0xdfff))) {
      throw new AuthException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_REQUEST");
    }
    return new RegisterRequest(credentials.username(), credentials.password(), name);
  }
}
