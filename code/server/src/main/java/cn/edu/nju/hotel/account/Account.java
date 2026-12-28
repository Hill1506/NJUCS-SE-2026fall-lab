package cn.edu.nju.hotel.account;

import java.time.Instant;

/** Persistent account row. Sensitive fields stay on this type and never leak to API DTOs. */
public record Account(
    Long id,
    String username,
    String displayName,
    String status,
    String passwordHash,
    Role role,
    Long hotelId,
    int failures,
    Instant lockedUntil) {

  public enum Role {
    CUSTOMER,
    FRONTDESK,
    MANAGER,
    ADMIN;

    public boolean requiresHotel() {
      return this == FRONTDESK || this == MANAGER;
    }
  }

  public boolean isLocked(Instant now) {
    return lockedUntil != null && lockedUntil.isAfter(now);
  }
}
