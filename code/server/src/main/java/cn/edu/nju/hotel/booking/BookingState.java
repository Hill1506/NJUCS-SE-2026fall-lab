package cn.edu.nju.hotel.booking;

/** Order lifecycle states (CR-005). */
public enum BookingState {
  PENDING_PAYMENT,
  PENDING_CONFIRM,
  CONFIRMED,
  CHECKED_IN,
  CANCELLED,
  COMPLETED,
  NO_SHOW;

  public boolean isTerminal() {
    return this == CANCELLED || this == COMPLETED || this == NO_SHOW;
  }
}
