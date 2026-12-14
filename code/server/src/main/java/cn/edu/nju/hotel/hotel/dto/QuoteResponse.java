package cn.edu.nju.hotel.hotel.dto;

import java.time.LocalDate;
import java.util.List;

public record QuoteResponse(
    long hotelId,
    LocalDate checkIn,
    LocalDate checkOut,
    int rooms,
    int guests,
    List<QuoteOffer> offers) {
  public QuoteResponse {
    offers = List.copyOf(offers);
  }
}
