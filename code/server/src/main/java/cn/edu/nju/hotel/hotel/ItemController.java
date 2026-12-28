package cn.edu.nju.hotel.hotel;

import cn.edu.nju.hotel.account.Account;
import cn.edu.nju.hotel.account.ApiJson;
import cn.edu.nju.hotel.account.AuthException;
import cn.edu.nju.hotel.account.PublicId;
import cn.edu.nju.hotel.account.RequireRole;
import cn.edu.nju.hotel.account.RoleInterceptor;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1/item")
@RequireRole(Account.Role.ADMIN)
public class ItemController {
  private final ItemService items;

  public ItemController(ItemService items) {
    this.items = items;
  }

  public record CreatedItem(String id) {}
  public record ItemList(List<ItemService.Item> items) {}

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public CreatedItem create(HttpServletRequest request) {
    int cents = amount(request);
    if (!request.getParameterMap().isEmpty()) {
      throw invalid();
    }
    return new CreatedItem(items.create(RoleInterceptor.currentAccount(request), cents));
  }

  @GetMapping
  @RequireRole({Account.Role.ADMIN, Account.Role.CUSTOMER})
  public Object read(HttpServletRequest request) {
    if (request.getParameterMap().isEmpty()) {
      return new ItemList(items.list());
    }
    return items.detail(requiredId(request));
  }

  @PatchMapping
  public ItemService.Item update(HttpServletRequest request) {
    return items.update(RoleInterceptor.currentAccount(request), requiredId(request), amount(request));
  }

  @DeleteMapping
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void delete(HttpServletRequest request) {
    items.delete(RoleInterceptor.currentAccount(request), requiredId(request));
  }

  private long requiredId(HttpServletRequest request) {
    String[] values = request.getParameterValues("id");
    if (request.getParameterMap().size() != 1 || values == null || values.length != 1) {
      throw invalid();
    }
    return PublicId.parse(values[0]);
  }

  private int amount(HttpServletRequest request) {
    var body = ApiJson.read(request);
    var value = body.path("value");
    if (body.size() != 1 || !value.isNumber()) {
      throw invalid();
    }
    BigDecimal number = value.decimalValue();
    if (number.signum() < 0 || number.compareTo(BigDecimal.valueOf(1_000_000)) > 0
        || number.stripTrailingZeros().scale() > 0) {
      throw invalid();
    }
    return number.intValueExact();
  }

  private AuthException invalid() {
    return new AuthException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_REQUEST");
  }
}
