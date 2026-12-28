package cn.edu.nju.hotel.account.dto;

import cn.edu.nju.hotel.account.Account;
import cn.edu.nju.hotel.account.AuthException;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;

public record AccessUpdate(Account.Role role, String status) {
  public static AccessUpdate from(JsonNode body) {
    String role = body.path("role").textValue();
    String status = body.path("status").textValue();
    if (body.size() != 2 || !("admin".equals(role) || "customer".equals(role))
        || !("active".equals(status) || "disabled".equals(status))) {
      throw new AuthException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_REQUEST");
    }
    return new AccessUpdate("admin".equals(role) ? Account.Role.ADMIN : Account.Role.CUSTOMER, status);
  }
}
