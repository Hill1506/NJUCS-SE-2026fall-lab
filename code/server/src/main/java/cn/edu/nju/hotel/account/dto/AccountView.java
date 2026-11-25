package cn.edu.nju.hotel.account.dto;

import cn.edu.nju.hotel.account.Account;

/** Public view of an account. Never exposes passwordHash, failures, or lockedUntil. */
public record AccountView(Long id, String username, String role, Long hotelId) {
  public static AccountView of(Account account) {
    return new AccountView(
        account.id(), account.username(), account.role().name(), account.hotelId());
  }
}
