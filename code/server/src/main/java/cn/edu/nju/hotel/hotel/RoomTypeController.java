package cn.edu.nju.hotel.hotel;

import cn.edu.nju.hotel.account.Account;
import cn.edu.nju.hotel.account.RequireRole;
import cn.edu.nju.hotel.account.RoleInterceptor;
import cn.edu.nju.hotel.hotel.dto.RoomTypeRequest;
import cn.edu.nju.hotel.hotel.dto.RoomTypeView;
import jakarta.servlet.http.HttpServletRequest;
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
@RequestMapping("/api/manager/room-types")
@RequireRole(Account.Role.MANAGER)
public class RoomTypeController {
  private final RoomTypeService roomTypes;

  public RoomTypeController(RoomTypeService roomTypes) {
    this.roomTypes = roomTypes;
  }

  @GetMapping
  public List<RoomTypeView> listOwn(HttpServletRequest request) {
    Account caller = RoleInterceptor.currentAccount(request);
    return roomTypes.listOwn(caller).stream().map(RoomTypeView::of).toList();
  }

  @PostMapping
  public RoomTypeView create(HttpServletRequest request, @Valid @RequestBody RoomTypeRequest body) {
    Account caller = RoleInterceptor.currentAccount(request);
    return RoomTypeView.of(
        roomTypes.create(caller, body.name(), body.capacity(), body.penaltyPercent()));
  }

  @PutMapping("/{id}")
  public RoomTypeView update(
      HttpServletRequest request,
      @PathVariable long id,
      @Valid @RequestBody RoomTypeRequest body) {
    Account caller = RoleInterceptor.currentAccount(request);
    return RoomTypeView.of(
        roomTypes.update(caller, id, body.name(), body.capacity(), body.penaltyPercent()));
  }
}
