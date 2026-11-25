package cn.edu.nju.hotel.hotel;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** Checks an already validated stay range using a lookup that returns null for a missing day. */
public sealed interface StayPricing {
  record Available(List<RoomTypeDay> nights, BigDecimal amount) implements StayPricing {}

  enum Unavailable implements StayPricing {
    MISSING_CALENDAR, STOP_SELL, INSUFFICIENT_STOCK
  }

  static StayPricing evaluate(
      LocalDate checkIn, LocalDate checkOut, int rooms, Function<LocalDate, RoomTypeDay> lookup) {
    List<RoomTypeDay> nights = new ArrayList<>();
    BigDecimal sum = BigDecimal.ZERO;
    for (LocalDate date = checkIn; date.isBefore(checkOut); date = date.plusDays(1)) {
      RoomTypeDay day = lookup.apply(date);
      if (day == null) {
        return Unavailable.MISSING_CALENDAR;
      }
      if (day.stopped()) {
        return Unavailable.STOP_SELL;
      }
      if (day.available() < rooms) {
        return Unavailable.INSUFFICIENT_STOCK;
      }
      nights.add(day);
      sum = sum.add(day.price());
    }
    return new Available(List.copyOf(nights), sum.multiply(BigDecimal.valueOf(rooms)));
  }
}
