package cn.edu.nju.hotel.account;

import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;

/** Public IDs are opaque. Only canonical positive decimal IDs are issued by this service. */
public final class PublicId {
  private static final Pattern VALID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_-]{0,63}");

  private PublicId() {}

  public static long parse(String id) {
    if (!VALID.matcher(id).matches()) {
      throw new AuthException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_REQUEST");
    }
    try {
      long key = Long.parseLong(id);
      if (key > 0 && Long.toString(key).equals(id)) {
        return key;
      }
    } catch (NumberFormatException ignored) {
      // Contract-valid IDs from a different namespace cannot be present here.
    }
    throw new AuthException(HttpStatus.NOT_FOUND, "NOT_FOUND");
  }
}
