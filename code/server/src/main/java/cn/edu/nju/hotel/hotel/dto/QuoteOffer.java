package cn.edu.nju.hotel.hotel.dto;

import java.math.BigDecimal;

/** A quotable room type for a stay range. */
public record QuoteOffer(
    long roomTypeId,
    String name,
    int capacity,
    int penaltyPercent,
    int nights,
    @com.fasterxml.jackson.annotation.JsonFormat(shape = com.fasterxml.jackson.annotation.JsonFormat.Shape.STRING)
    BigDecimal totalAmount) {}
