package cn.edu.nju.hotel.booking.dto;

import cn.edu.nju.hotel.booking.Booking;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public record BookingView(
    Long id,
    long accountId,
    long roomTypeId,
    LocalDate checkIn,
    LocalDate checkOut,
    int rooms,
    int guests,
    String contactName,
    String phone,
    String guestNames,
    @com.fasterxml.jackson.annotation.JsonFormat(shape = com.fasterxml.jackson.annotation.JsonFormat.Shape.STRING)
    BigDecimal amount,
    String state,
    Instant createdAt,
    Instant deadline,
    Instant cancelDeadline,
    int penaltyPercent,
    String refundState,
    @com.fasterxml.jackson.annotation.JsonFormat(shape = com.fasterxml.jackson.annotation.JsonFormat.Shape.STRING)
    BigDecimal refundAmount) {
  private static String maskPhone(String phone) {
    return phone.length() >= 8 ? phone.substring(0, 3) + "****"
        + phone.substring(phone.length() - 4) : "****";
  }

  public static BookingView of(Booking booking) {
    return of(booking, null, null);
  }

  public static BookingView of(Booking booking, String refundState, BigDecimal refundAmount) {
    return new BookingView(
        booking.id(),
        booking.accountId(),
        booking.roomTypeId(),
        booking.checkIn(),
        booking.checkOut(),
        booking.rooms(),
        booking.guests(),
        booking.contactName(),
        maskPhone(booking.phone()),
        booking.guestNames(),
        booking.amount(),
        booking.state().name(),
        booking.createdAt(),
        booking.deadline(),
        booking.cancelDeadline(),
        booking.penaltyPercent(),
        refundState,
        refundAmount);
  }
}
