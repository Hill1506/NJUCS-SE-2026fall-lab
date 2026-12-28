package cn.edu.nju.hotel.booking;

import cn.edu.nju.hotel.account.Account;
import cn.edu.nju.hotel.account.RequireRole;
import cn.edu.nju.hotel.account.RoleInterceptor;
import cn.edu.nju.hotel.booking.dto.BookingView;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@org.springframework.context.annotation.Profile("!lab5")
@RestController
@RequestMapping("/api/bookings")
public class BookingLifecycleController {
  private final BookingLifecycleService lifecycle;

  public BookingLifecycleController(BookingLifecycleService lifecycle) {
    this.lifecycle = lifecycle;
  }

  @PostMapping("/{id}/pay")
  @RequireRole(Account.Role.CUSTOMER)
  public BookingView pay(HttpServletRequest request, @PathVariable long id,
      @RequestBody(required = false) PayRequest body) {
    Account caller = RoleInterceptor.currentAccount(request);
    boolean simulateFailure = body != null && Boolean.TRUE.equals(body.simulateFailure());
    return lifecycle.pay(caller, id, simulateFailure);
  }

  @PostMapping("/{id}/decision")
  @RequireRole({Account.Role.FRONTDESK, Account.Role.MANAGER})
  public BookingView decide(HttpServletRequest request, @PathVariable long id,
      @Valid @RequestBody DecisionRequest body) {
    Account caller = RoleInterceptor.currentAccount(request);
    return lifecycle.decide(caller, id, body.accept());
  }

  record PayRequest(Boolean simulateFailure) {}

  record DecisionRequest(@NotNull Boolean accept) {}
}
