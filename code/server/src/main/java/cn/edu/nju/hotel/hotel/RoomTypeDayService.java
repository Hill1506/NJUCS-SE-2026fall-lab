package cn.edu.nju.hotel.hotel;

import cn.edu.nju.hotel.account.Account;
import cn.edu.nju.hotel.account.AuditLogRepository;
import cn.edu.nju.hotel.account.AuthException;
import cn.edu.nju.hotel.hotel.dto.RoomTypeDayRequest;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Shared calendar validation, persistence and audit for manager and public price changes. */
@Service
public class RoomTypeDayService {
  private final RoomTypeDayRepository days;
  private final RoomTypeRepository roomTypes;
  private final AuditLogRepository audit;

  public RoomTypeDayService(RoomTypeDayRepository days, RoomTypeRepository roomTypes,
      AuditLogRepository audit) {
    this.days = days;
    this.roomTypes = roomTypes;
    this.audit = audit;
  }

  @Transactional
  public void upsertDays(Account caller, long roomTypeId, List<RoomTypeDayRequest> entries) {
    RoomType roomType = roomTypes.lockForCalendar(roomTypeId)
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
      saveDay(caller, roomTypeId, entry);
    }
  }

  // Both callers already hold a transaction and have checked their own authorization rules.
  RoomTypeDay saveDay(Account caller, long roomTypeId, RoomTypeDayRequest entry) {
    if (entry.stayDate() == null || entry.price() == null
        || entry.price().signum() < 0 || entry.total() < 0) {
      throw new AuthException(HttpStatus.BAD_REQUEST, "INVALID_DAY");
    }
    Optional<RoomTypeDay> existing = days.findForUpdate(roomTypeId, entry.stayDate());
    if (existing.isPresent() && entry.total() < existing.get().occupied()) {
      throw new AuthException(HttpStatus.BAD_REQUEST, "TOTAL_BELOW_OCCUPIED");
    }
    RoomTypeDay saved = days.upsert(roomTypeId, entry.stayDate(), entry.price(), entry.total());
    recordChange(caller, existing, saved, entry.reason());
    return saved;
  }

  private void recordChange(Account caller, Optional<RoomTypeDay> before, RoomTypeDay after,
      String reason) {
    if (before.filter(after::equals).isPresent()) {
      return;
    }
    if (reason == null || reason.isBlank()) {
      if (before.isPresent()) {
        throw new AuthException(HttpStatus.BAD_REQUEST, "MISSING_ADJUSTMENT_REASON");
      }
      reason = "首次建档";
    }
    ObjectNode detail = JsonNodeFactory.instance.objectNode();
    detail.put("date", after.stayDate().toString());
    detail.put("reason", reason.strip());
    detail.set("before", before.map(this::values).orElse(null));
    detail.set("after", values(after));
    String json = detail.toString();
    // audit_log.detail is VARCHAR(300). Reject rather than truncate the reason.
    if (json.codePointCount(0, json.length()) > 300) {
      throw new AuthException(HttpStatus.BAD_REQUEST, "ADJUSTMENT_REASON_TOO_LONG");
    }
    audit.record(caller.id(), before.isPresent() ? "ROOM_DAY_UPDATED" : "ROOM_DAY_CREATED",
        after.roomTypeId(), json);
  }

  private ObjectNode values(RoomTypeDay day) {
    return JsonNodeFactory.instance.objectNode().put("price", day.price()).put("total", day.total());
  }
}
