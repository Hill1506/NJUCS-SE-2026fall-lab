package cn.edu.nju.hotel.hotel;

import cn.edu.nju.hotel.account.AuthException;
import cn.edu.nju.hotel.hotel.dto.QuoteOffer;
import cn.edu.nju.hotel.hotel.dto.QuoteResponse;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** Computes stay quotes for a hotel: per-room-type total price with availability filtering. */
@Service
public class QuoteService {
  private final HotelRepository hotels;
  private final RoomTypeRepository roomTypes;
  private final RoomTypeDayRepository days;

  public QuoteService(
      HotelRepository hotels, RoomTypeRepository roomTypes, RoomTypeDayRepository days) {
    this.hotels = hotels;
    this.roomTypes = roomTypes;
    this.days = days;
  }

  public QuoteResponse quote(long hotelId, LocalDate checkIn, LocalDate checkOut, int rooms, int guests) {
    if (checkIn == null || checkOut == null || !checkOut.isAfter(checkIn)) {
      throw new AuthException(HttpStatus.BAD_REQUEST, "INVALID_DATE_RANGE");
    }
    if (rooms < 1 || rooms > 3) {
      throw new AuthException(HttpStatus.BAD_REQUEST, "INVALID_ROOMS");
    }
    if (guests < 1) {
      throw new AuthException(HttpStatus.BAD_REQUEST, "INVALID_GUESTS");
    }
    hotels.findById(hotelId)
        .orElseThrow(() -> new AuthException(HttpStatus.NOT_FOUND, "HOTEL_NOT_FOUND"));

    List<RoomType> candidates = roomTypes.findByHotel(hotelId);
    List<RoomTypeDay> calendar = days.findRangeByHotel(hotelId, checkIn, checkOut);

    // Group calendar rows by room type for fast lookup.
    Map<Long, Map<LocalDate, RoomTypeDay>> byRoomType = new HashMap<>();
    for (RoomTypeDay row : calendar) {
      byRoomType.computeIfAbsent(row.roomTypeId(), k -> new HashMap<>())
          .put(row.stayDate(), row);
    }

    List<QuoteOffer> offers = new ArrayList<>();
    for (RoomType rt : candidates) {
      if (rt.capacity() * rooms < guests) {
        continue;
      }
      Map<LocalDate, RoomTypeDay> dayMap = byRoomType.getOrDefault(rt.id(), Map.of());
      if (StayPricing.evaluate(checkIn, checkOut, rooms, dayMap::get)
          instanceof StayPricing.Available price) {
        offers.add(new QuoteOffer(
            rt.id(), rt.name(), rt.capacity(), rt.penaltyPercent(),
            price.nights().size(), price.amount()));
      }
    }
    return new QuoteResponse(hotelId, checkIn, checkOut, rooms, guests, offers);
  }
}
