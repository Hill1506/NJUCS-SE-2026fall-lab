package cn.edu.nju.hotel.hotel;

import cn.edu.nju.hotel.account.AuthException;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class HotelService {
  private final HotelRepository hotels;

  public HotelService(HotelRepository hotels) {
    this.hotels = hotels;
  }

  public List<Hotel> listAll() {
    return hotels.findAll();
  }

  public Hotel requireById(long id) {
    return hotels.findById(id)
        .orElseThrow(() -> new AuthException(HttpStatus.NOT_FOUND, "HOTEL_NOT_FOUND"));
  }

  @Transactional
  public Hotel create(String name, String city, String address) {
    long id = hotels.insert(name, city, address);
    return requireById(id);
  }

  @Transactional
  public Hotel update(long id, String name, String city, String address) {
    requireById(id);
    hotels.update(id, name, city, address);
    return requireById(id);
  }
}
