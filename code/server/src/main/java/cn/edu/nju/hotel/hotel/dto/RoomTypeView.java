package cn.edu.nju.hotel.hotel.dto;

import cn.edu.nju.hotel.hotel.RoomType;

public record RoomTypeView(
    Long id,
    long hotelId,
    String name,
    int capacity,
    int penaltyPercent) {
  public static RoomTypeView of(RoomType roomType) {
    return new RoomTypeView(
        roomType.id(),
        roomType.hotelId(),
        roomType.name(),
        roomType.capacity(),
        roomType.penaltyPercent());
  }
}
