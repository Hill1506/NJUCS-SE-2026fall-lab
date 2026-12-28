package cn.edu.nju.hotel.booking;

import cn.edu.nju.hotel.account.Account;
import cn.edu.nju.hotel.account.RequireRole;
import cn.edu.nju.hotel.account.RoleInterceptor;
import cn.edu.nju.hotel.booking.dto.BookingView;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@org.springframework.context.annotation.Profile("!lab5")
@RestController
public class StayController {
  private final StayService stays;
  private final BookingLifecycleService lifecycle;
  private final JdbcTemplate jdbc;

  public StayController(StayService stays, BookingLifecycleService lifecycle, JdbcTemplate jdbc) {
    this.stays = stays;
    this.lifecycle = lifecycle;
    this.jdbc = jdbc;
  }

  @PostMapping("/api/bookings/{id}/cancel")
  @RequireRole(Account.Role.CUSTOMER)
  public BookingView cancel(HttpServletRequest request, @PathVariable long id,
      @RequestBody(required = false) CancelRequest body) {
    return lifecycle.cancelByCustomer(RoleInterceptor.currentAccount(request), id,
        body != null && body.simulateRefundFailure());
  }

  @GetMapping("/api/stay/rooms")
  @RequireRole(Account.Role.FRONTDESK)
  public List<StayService.Room> rooms(HttpServletRequest request, @RequestParam long roomTypeId) {
    return stays.rooms(RoleInterceptor.currentAccount(request), roomTypeId);
  }

  @PostMapping("/api/bookings/{id}/check-in")
  @RequireRole(Account.Role.FRONTDESK)
  public BookingView checkIn(HttpServletRequest request, @PathVariable long id, @RequestBody CheckIn body) {
    return stays.checkIn(RoleInterceptor.currentAccount(request), id, body.roomIds(), body.identityChecked());
  }

  @PostMapping("/api/bookings/{id}/check-out")
  @RequireRole(Account.Role.FRONTDESK)
  public BookingView checkOut(HttpServletRequest request, @PathVariable long id) {
    return stays.checkOut(RoleInterceptor.currentAccount(request), id);
  }

  @PostMapping("/api/stay/rooms/{id}/clean")
  @RequireRole(Account.Role.FRONTDESK)
  public void clean(HttpServletRequest request, @PathVariable long id) {
    stays.clean(RoleInterceptor.currentAccount(request), id);
  }

  @GetMapping("/api/admin/refunds")
  @RequireRole(Account.Role.ADMIN)
  public List<Map<String, Object>> refunds() {
    return jdbc.queryForList("SELECT booking_id, amount::text, state FROM refund ORDER BY id DESC");
  }

  @PostMapping("/api/admin/refunds/{id}/retry")
  @RequireRole(Account.Role.ADMIN)
  public void retry(HttpServletRequest request, @PathVariable long id) {
    lifecycle.retryRefund(RoleInterceptor.currentAccount(request), id);
  }

  record CancelRequest(boolean simulateRefundFailure) {}
  record CheckIn(List<Long> roomIds, boolean identityChecked) {}
}
