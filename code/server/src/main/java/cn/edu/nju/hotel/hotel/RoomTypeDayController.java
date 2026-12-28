package cn.edu.nju.hotel.hotel;

import cn.edu.nju.hotel.account.Account;
import cn.edu.nju.hotel.account.RequireRole;
import cn.edu.nju.hotel.account.RoleInterceptor;
import cn.edu.nju.hotel.hotel.dto.RoomTypeDayRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@org.springframework.context.annotation.Profile("!lab5")
@RestController
@RequestMapping("/api/manager/room-types")
@RequireRole(Account.Role.MANAGER)
public class RoomTypeDayController {
  private final RoomTypeDayService days;

  public RoomTypeDayController(RoomTypeDayService days) {
    this.days = days;
  }

  /** Bulk upsert price/total for a room type owned by the caller's hotel. */
  @PostMapping("/{id}/days")
  public void upsertDays(
      HttpServletRequest request,
      @PathVariable long id,
      @Valid @RequestBody List<RoomTypeDayRequest> entries) {
    Account caller = RoleInterceptor.currentAccount(request);
    days.upsertDays(caller, id, entries);
  }
}
