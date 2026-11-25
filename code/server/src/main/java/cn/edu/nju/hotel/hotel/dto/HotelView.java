package cn.edu.nju.hotel.hotel.dto;

import cn.edu.nju.hotel.hotel.Hotel;

public record HotelView(Long id, String name, String city, String address) {
  public static HotelView of(Hotel hotel) {
    return new HotelView(hotel.id(), hotel.name(), hotel.city(), hotel.address());
  }
}
