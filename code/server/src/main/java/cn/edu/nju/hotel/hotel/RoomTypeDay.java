package cn.edu.nju.hotel.hotel;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Per-day price and inventory for a room type. */
public record RoomTypeDay(
    long roomTypeId,
    LocalDate stayDate,
    BigDecimal price,
    int total,
    int occupied,
    boolean stopped) {

  public int available() {
    return total - occupied;
  }
}
