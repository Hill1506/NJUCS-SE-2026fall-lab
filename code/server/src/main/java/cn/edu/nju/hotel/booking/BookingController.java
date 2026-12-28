package cn.edu.nju.hotel.booking;

import cn.edu.nju.hotel.account.Account;
import cn.edu.nju.hotel.account.RequireRole;
import cn.edu.nju.hotel.account.RoleInterceptor;
import cn.edu.nju.hotel.booking.dto.BookingView;
import cn.edu.nju.hotel.booking.dto.CreateBookingRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@org.springframework.context.annotation.Profile("!lab5")
@RestController
@RequestMapping("/api/bookings")
@RequireRole({Account.Role.CUSTOMER, Account.Role.FRONTDESK, Account.Role.MANAGER, Account.Role.ADMIN})
public class BookingController {
  private final BookingService bookings;

  public BookingController(BookingService bookings) {
    this.bookings = bookings;
  }

  @PostMapping
  @RequireRole(Account.Role.CUSTOMER)
  public BookingView create(
      HttpServletRequest request,
      @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
      @Valid @RequestBody CreateBookingRequest body) {
    Account caller = RoleInterceptor.currentAccount(request);
    return bookings.create(caller, idempotencyKey, body);
  }

  @GetMapping("/mine")
  @RequireRole({Account.Role.CUSTOMER, Account.Role.FRONTDESK, Account.Role.MANAGER})
  public List<BookingView> mine(HttpServletRequest request) {
    Account caller = RoleInterceptor.currentAccount(request);
    return bookings.listMine(caller);
  }

  @GetMapping("/{id}")
  public BookingView getById(HttpServletRequest request, @PathVariable long id) {
    Account caller = RoleInterceptor.currentAccount(request);
    return bookings.getById(caller, id);
  }

  @ExceptionHandler(BookingService.BusinessRejected.class)
  public ResponseEntity<String> onSimilarConflict(BookingService.BusinessRejected e) {
    return ResponseEntity.status(409).contentType(MediaType.APPLICATION_JSON).body(e.body());
  }
}
