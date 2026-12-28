package cn.edu.nju.hotel.account.dto;

import cn.edu.nju.hotel.account.Account;
import java.util.Locale;

public record PublicAccount(
    String id, String username, String displayName, String role, String status) {
  public static PublicAccount of(Account account) {
    return new PublicAccount(account.id().toString(), account.username(), account.displayName(),
        account.role().name().toLowerCase(Locale.ROOT), account.status());
  }
}
