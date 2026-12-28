package cn.edu.nju.hotel.hotel;

import cn.edu.nju.hotel.account.Account;
import cn.edu.nju.hotel.account.AuditLogRepository;
import cn.edu.nju.hotel.account.AuthException;
import cn.edu.nju.hotel.hotel.dto.RoomTypeDayRequest;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** A public item identifies one real room type and night, not a second copy of its price. */
@Service
public class ItemService {
  private final HotelRepository hotels;
  private final RoomTypeRepository types;
  private final RoomTypeDayRepository days;
  private final RoomTypeDayService calendar;
  private final AuditLogRepository audit;
  private final Clock clock;

  public ItemService(HotelRepository hotels, RoomTypeRepository types, RoomTypeDayRepository days,
      RoomTypeDayService calendar, AuditLogRepository audit, Clock clock) {
    this.hotels = hotels;
    this.types = types;
    this.days = days;
    this.calendar = calendar;
    this.audit = audit;
    this.clock = clock;
  }

  public record Item(String id, int value) {
    static Item of(long id, RoomTypeDay day) {
      return new Item(Long.toString(id), day.price().movePointRight(2).intValueExact());
    }
  }

  private long prepareCalendar() {
    long hotel = hotels.insert("泊居酒店", "南京", "中山路 1 号");
    long type = types.insert(hotel, "标准大床房", 2, 50);
    days.bindCalendar(type);
    return type;
  }

  @Transactional
  public String create(Account caller, int cents) {
    long type = days.lockPublicCalendar().orElseGet(this::prepareCalendar);
    types.lockForCalendar(type).orElseThrow();
    LocalDate today = LocalDate.now(clock.withZone(ZoneId.of("Asia/Shanghai")));
    LocalDate night = days.lastDate(type).filter(last -> !last.isBefore(today))
        .map(last -> last.plusDays(1)).orElse(today);
    var request = new RoomTypeDayRequest(night, BigDecimal.valueOf(cents, 2), 10);
    return Long.toString(days.publish(calendar.saveDay(caller, type, request)));
  }

  public List<Item> list() {
    return days.published().stream().map(row -> Item.of(row.id(), row.day())).toList();
  }

  private RoomTypeDay lookup(long id, boolean lock) {
    return days.published(id, lock)
        .orElseThrow(() -> new AuthException(HttpStatus.NOT_FOUND, "NOT_FOUND"));
  }

  public Item detail(long id) {
    return Item.of(id, lookup(id, false));
  }

  @Transactional
  public Item update(Account caller, long id, int cents) {
    RoomTypeDay before = lookup(id, true);
    var request = new RoomTypeDayRequest(before.stayDate(), BigDecimal.valueOf(cents, 2),
        before.total(), "管理员调整每日房价");
    return Item.of(id, calendar.saveDay(caller, before.roomTypeId(), request));
  }

  @Transactional
  public void delete(Account caller, long id) {
    RoomTypeDay day = lookup(id, true);
    days.unpublish(id, day);
    audit.record(caller.id(), "ROOM_DAY_REMOVED", day.roomTypeId(), "date=" + day.stayDate());
  }
}
