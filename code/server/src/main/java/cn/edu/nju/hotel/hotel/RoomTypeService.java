package cn.edu.nju.hotel.hotel;

import cn.edu.nju.hotel.account.Account;
import cn.edu.nju.hotel.account.AuthException;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RoomTypeService {
  private final RoomTypeRepository roomTypes;
  private final HotelRepository hotels;

  public RoomTypeService(RoomTypeRepository roomTypes, HotelRepository hotels) {
    this.roomTypes = roomTypes;
    this.hotels = hotels;
  }

  public List<RoomType> listByHotel(long hotelId) {
    requireHotel(hotelId);
    return roomTypes.findByHotel(hotelId);
  }

  public RoomType requireById(long id) {
    return roomTypes.findById(id)
        .orElseThrow(() -> new AuthException(HttpStatus.NOT_FOUND, "ROOM_TYPE_NOT_FOUND"));
  }

  @Transactional
  public RoomType create(Account caller, String name, int capacity, int penaltyPercent) {
    long hotelId = callerHotelId(caller);
    long id = roomTypes.insert(hotelId, name, capacity, penaltyPercent);
    return requireById(id);
  }

  @Transactional
  public RoomType update(Account caller, long id, String name, int capacity, int penaltyPercent) {
    RoomType existing = requireById(id);
    if (existing.hotelId() != callerHotelId(caller)) {
      throw new AuthException(HttpStatus.FORBIDDEN, "FORBIDDEN");
    }
    roomTypes.update(id, name, capacity, penaltyPercent);
    return requireById(id);
  }

  public List<RoomType> listOwn(Account caller) {
    return listByHotel(callerHotelId(caller));
  }

  private long callerHotelId(Account caller) {
    if (caller.hotelId() == null) {
      throw new AuthException(HttpStatus.FORBIDDEN, "FORBIDDEN");
    }
    return caller.hotelId();
  }

  private void requireHotel(long hotelId) {
    if (hotels.findById(hotelId).isEmpty()) {
      throw new AuthException(HttpStatus.NOT_FOUND, "HOTEL_NOT_FOUND");
    }
  }
}
