package cn.edu.nju.hotel.account;

import org.springframework.http.HttpStatus;

/** Domain failures that map to a fixed HTTP status and a short, client-safe code. */
public class AuthException extends RuntimeException {
  private final HttpStatus status;
  private final String code;

  public AuthException(HttpStatus status, String code) {
    super(code);
    this.status = status;
    this.code = code;
  }

  public HttpStatus status() {
    return status;
  }

  public String code() {
    return code;
  }
}
