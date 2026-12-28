package cn.edu.nju.hotel.hotel;

import cn.edu.nju.hotel.hotel.dto.QuoteResponse;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@org.springframework.context.annotation.Profile("!lab5")
@RestController
@RequestMapping("/api/hotels")
public class QuoteController {
  private final QuoteService quotes;

  public QuoteController(QuoteService quotes) {
    this.quotes = quotes;
  }

  /** Public stay quote: per-room-type total price, filtered by capacity, stock, stop-sell. */
  @GetMapping("/{id}/quote")
  public QuoteResponse quote(
      @PathVariable long id,
      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate checkIn,
      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate checkOut,
      @RequestParam(defaultValue = "1") int rooms,
      @RequestParam(defaultValue = "1") int guests) {
    return quotes.quote(id, checkIn, checkOut, rooms, guests);
  }
}
