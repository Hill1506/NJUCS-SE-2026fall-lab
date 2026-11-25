package cn.edu.nju.hotel.hotel;

import cn.edu.nju.hotel.account.Account;
import cn.edu.nju.hotel.account.AuthException;
import cn.edu.nju.hotel.hotel.dto.RoomTypeDayRequest;
import java.util.List;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Manager writes per-day price/total for room types of their own hotel. */
@Service
public class RoomTypeDayService {
  private final RoomTypeDayRepository days;
  private final RoomTypeRepository roomTypes;

  public RoomTypeDayService(RoomTypeDayRepository days, RoomTypeRepository roomTypes) {
    this.days = days;
    this.roomTypes = roomTypes;
  }

  @Transactional
  public void upsertDays(Account caller, long roomTypeId, List<RoomTypeDayRequest> entries) {
    RoomType roomType = roomTypes.findById(roomTypeId)
        .orElseThrow(() -> new AuthException(HttpStatus.NOT_FOUND, "ROOM_TYPE_NOT_FOUND"));
    if (caller.hotelId() == null || caller.hotelId() != roomType.hotelId()) {
      throw new AuthException(HttpStatus.FORBIDDEN, "FORBIDDEN");
    }
    if (entries == null || entries.isEmpty()) {
      throw new AuthException(HttpStatus.BAD_REQUEST, "EMPTY_BATCH");
    }
    for (RoomTypeDayRequest entry : entries.stream()
        .sorted(java.util.Comparator.comparing(RoomTypeDayRequest::stayDate,
            java.util.Comparator.nullsFirst(java.util.Comparator.naturalOrder()))).toList()) {
      if (entry.stayDate() == null || entry.price() == null
          || entry.price().signum() < 0 || entry.total() < 0) {
        throw new AuthException(HttpStatus.BAD_REQUEST, "INVALID_DAY");
      }
      Optional<RoomTypeDay> existing = days.findForUpdate(roomTypeId, entry.stayDate());
      if (existing.isPresent() && entry.total() < existing.get().occupied()) {
        throw new AuthException(HttpStatus.BAD_REQUEST, "TOTAL_BELOW_OCCUPIED");
      }
      days.upsert(roomTypeId, entry.stayDate(), entry.price(), entry.total());
    }
  }
}
