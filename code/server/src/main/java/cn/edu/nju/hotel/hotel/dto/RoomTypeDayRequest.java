package cn.edu.nju.hotel.hotel.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDate;

public record RoomTypeDayRequest(
    @NotNull LocalDate stayDate,
    @NotNull BigDecimal price,
    @Min(0) int total,
    String reason) {
  public RoomTypeDayRequest(LocalDate stayDate, BigDecimal price, int total) {
    this(stayDate, price, total, null);
  }
}
