package cn.edu.nju.hotel.hotel;

import cn.edu.nju.hotel.account.Account;
import cn.edu.nju.hotel.account.RequireRole;
import cn.edu.nju.hotel.hotel.dto.HotelRequest;
import cn.edu.nju.hotel.hotel.dto.HotelView;
import cn.edu.nju.hotel.hotel.dto.RoomTypeView;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@org.springframework.context.annotation.Profile("!lab5")
@RestController
@RequestMapping("/api")
public class HotelController {
  private final HotelService hotels;
  private final RoomTypeService roomTypes;

  public HotelController(HotelService hotels, RoomTypeService roomTypes) {
    this.hotels = hotels;
    this.roomTypes = roomTypes;
  }

  /** Public: list every hotel. */
  @GetMapping("/hotels")
  public List<HotelView> list() {
    return hotels.listAll().stream().map(HotelView::of).toList();
  }

  @GetMapping("/hotels/{id}")
  public HotelView get(@PathVariable long id) {
    return HotelView.of(hotels.requireById(id));
  }

  @GetMapping("/hotels/{id}/room-types")
  public List<RoomTypeView> roomTypesOfHotel(@PathVariable long id) {
    return roomTypes.listByHotel(id).stream().map(RoomTypeView::of).toList();
  }

  /** Admin-only hotel write endpoints. */
  @PostMapping("/admin/hotels")
  @RequireRole(Account.Role.ADMIN)
  public HotelView create(@Valid @RequestBody HotelRequest request) {
    return HotelView.of(hotels.create(request.name(), request.city(), request.address()));
  }

  @PutMapping("/admin/hotels/{id}")
  @RequireRole(Account.Role.ADMIN)
  public HotelView update(@PathVariable long id, @Valid @RequestBody HotelRequest request) {
    return HotelView.of(hotels.update(id, request.name(), request.city(), request.address()));
  }
}
