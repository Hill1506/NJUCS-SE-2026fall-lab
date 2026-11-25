package cn.edu.nju.hotel.hotel;

/** Persistent room_type row. price_calendar/stopped are managed separately. */
public record RoomType(
    Long id,
    long hotelId,
    String name,
    int capacity,
    int penaltyPercent) {}
