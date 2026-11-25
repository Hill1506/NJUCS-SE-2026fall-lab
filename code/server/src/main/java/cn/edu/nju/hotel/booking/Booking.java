package cn.edu.nju.hotel.booking;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** Persistent booking row. */
public record Booking(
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
    BigDecimal amount,
    String snapshot,
    BookingState state,
    int version,
    Instant createdAt,
    Instant deadline,
    Instant cancelDeadline,
    int penaltyPercent) {}
