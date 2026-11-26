package cn.edu.nju.hotel.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import cn.edu.nju.hotel.account.Account.Role;
import cn.edu.nju.hotel.account.AccountRepository;
import cn.edu.nju.hotel.account.SessionService;
import cn.edu.nju.hotel.booking.dto.BookingView;
import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** Exercises the lifecycle and its locking rules against the isolated PostgreSQL database. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BookingLifecycleIntegrationTest {
  private static final Instant CREATED_AT = Instant.parse("2026-12-01T02:00:00Z");
  private static final Duration TIME_LIMIT = Duration.ofMinutes(15);
  private static final Instant PAYMENT_DEADLINE = CREATED_AT.plus(TIME_LIMIT);
  private static final Instant BEFORE_PAYMENT_DEADLINE = PAYMENT_DEADLINE.minusSeconds(1);
  private static final LocalDate CHECK_IN = LocalDate.of(2027, 1, 1);
  private static final LocalDate CHECK_OUT = CHECK_IN.plusDays(2);
  private static final Instant CANCEL_DEADLINE = Instant.parse("2026-12-30T16:00:00Z");
  private static final BigDecimal AMOUNT = new BigDecimal("700.00");

  @Autowired private TestRestTemplate http;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private DataSource dataSource;
  @Autowired private AccountRepository accounts;
  @Autowired private SessionService sessions;
  @Autowired private BookingRepository bookings;
  @Autowired private BookingLifecycleService lifecycle;
  @Autowired private StayService stays;
  @MockitoBean private Clock clock;
  @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
  private LifecycleRepository persistence;

  private final AtomicReference<Instant> now = new AtomicReference<>();

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry properties) {
    String url = System.getenv("HOTEL_TEST_DB_URL");
    if (url == null || !url.endsWith("/hotel_test")) {
      throw new IllegalStateException("Use verify.ps1 with the isolated hotel_test database");
    }
    properties.add("spring.datasource.url", () -> url);
    properties.add("hotel.auth.seed-admin", () -> "false");
    properties.add("hotel.scheduler.enabled", () -> "false");
  }

  @BeforeEach
  void cleanState() {
    now.set(CREATED_AT);
    when(clock.instant()).thenAnswer(invocation -> now.get());
    jdbc.update("DELETE FROM request_result");
    jdbc.update("DELETE FROM stay_detail");
    jdbc.update("DELETE FROM night_allocation");
    jdbc.update("DELETE FROM refund");
    jdbc.update("DELETE FROM payment");
    jdbc.update("DELETE FROM booking");
    jdbc.update("DELETE FROM login_session");
    jdbc.update("DELETE FROM audit_log");
    jdbc.update("DELETE FROM physical_room");
    jdbc.update("DELETE FROM room_type_day");
    jdbc.update("DELETE FROM room_type");
    jdbc.update("DELETE FROM account");
    jdbc.update("DELETE FROM hotel");
  }

  @Test
  void paysAndConfirmsBeforeEachDeadlineWithSafeReplays() {
    Fixture fixture = seedBooking("alice");
    Actor manager = actor("manager", Role.MANAGER, fixture.hotelId());
    now.set(BEFORE_PAYMENT_DEADLINE);

    var paid = post(fixture, "pay", fixture.owner(), null, BookingView.class);
    assertState(paid, "PENDING_CONFIRM");
    Instant confirmationDeadline = BEFORE_PAYMENT_DEADLINE.plus(TIME_LIMIT);
    assertThat(paid.getBody().deadline()).isEqualTo(confirmationDeadline);
    assertThat(booking(fixture).deadline()).isEqualTo(confirmationDeadline);
    assertPayment(fixture, BEFORE_PAYMENT_DEADLINE);

    now.set(PAYMENT_DEADLINE);
    var payReplay = post(fixture, "pay", fixture.owner(), Map.of(), BookingView.class);
    assertState(payReplay, "PENDING_CONFIRM");
    assertThat(payReplay.getBody().deadline()).isEqualTo(confirmationDeadline);

    now.set(confirmationDeadline.minusSeconds(1));
    var confirmed = post(fixture, "decision", manager, Map.of("accept", true), BookingView.class);
    assertState(confirmed, "CONFIRMED");

    now.set(confirmationDeadline.plusSeconds(1));
    var confirmReplay = post(fixture, "decision", manager, Map.of("accept", true), BookingView.class);
    assertState(confirmReplay, "CONFIRMED");
    assertState(post(fixture, "pay", fixture.owner(), Map.of(), BookingView.class), "CONFIRMED");
    assertError(post(fixture, "decision", manager, Map.of("accept", false), JsonNode.class),
        "INVALID_BOOKING_STATE");

    assertThat(booking(fixture).state()).isEqualTo(BookingState.CONFIRMED);
    assertInventory(fixture, 2, false);
    assertPayment(fixture, BEFORE_PAYMENT_DEADLINE);
    assertThat(refundCount(fixture)).isZero();
    assertAudit(fixture, "PAYMENT_SUCCEEDED", "BOOKING_CONFIRMED");
  }

  @Test
  void failedPaymentCanBeRetriedWithoutExtendingTheOriginalWindow() {
    Fixture fixture = seedBooking("alice");
    now.set(PAYMENT_DEADLINE.minusSeconds(60));

    assertError(post(fixture, "pay", fixture.owner(), Map.of("simulateFailure", true), JsonNode.class),
        "PAYMENT_FAILED");
    assertThat(booking(fixture).state()).isEqualTo(BookingState.PENDING_PAYMENT);
    assertThat(booking(fixture).deadline()).isEqualTo(PAYMENT_DEADLINE);
    assertThat(paymentCount(fixture)).isZero();
    assertThat(refundCount(fixture)).isZero();
    assertInventory(fixture, 2, false);
    assertAudit(fixture, "PAYMENT_FAILED");

    now.set(BEFORE_PAYMENT_DEADLINE);
    assertState(post(fixture, "pay", fixture.owner(), Map.of("simulateFailure", false),
        BookingView.class), "PENDING_CONFIRM");
    assertPayment(fixture, BEFORE_PAYMENT_DEADLINE);
    assertAudit(fixture, "PAYMENT_FAILED", "PAYMENT_SUCCEEDED");
  }

  @ParameterizedTest
  @ValueSource(longs = {0, 1})
  void paymentAtOrAfterDeadlineCommitsCancellationDespiteConflict(long secondsAfter) {
    Fixture fixture = seedBooking("alice");
    now.set(PAYMENT_DEADLINE.plusSeconds(secondsAfter));

    assertError(post(fixture, "pay", fixture.owner(), Map.of(), JsonNode.class), "PAYMENT_EXPIRED");
    assertError(post(fixture, "pay", fixture.owner(), Map.of(), JsonNode.class),
        "INVALID_BOOKING_STATE");
    lifecycle.expire(fixture.bookingId());

    assertUnpaidCancellation(fixture);
  }

  @ParameterizedTest
  @ValueSource(longs = {0, 1})
  void confirmationAtOrAfterDeadlineCommitsCancellationAndRefund(long secondsAfter) {
    Fixture fixture = seedBooking("alice");
    Actor frontDesk = actor("frontdesk", Role.FRONTDESK, fixture.hotelId());
    Instant confirmationDeadline = pay(fixture).deadline();
    now.set(confirmationDeadline.plusSeconds(secondsAfter));

    assertError(post(fixture, "decision", frontDesk, Map.of("accept", true), JsonNode.class),
        "CONFIRMATION_EXPIRED");
    assertError(post(fixture, "decision", frontDesk, Map.of("accept", true), JsonNode.class),
        "INVALID_BOOKING_STATE");
    lifecycle.expire(fixture.bookingId());

    assertRefundedCancellation(fixture, "CONFIRMATION_EXPIRED");
  }

  @Test
  void rejectingTwiceRefundsAndReleasesInventoryOnce() {
    Fixture fixture = seedBooking("alice");
    Actor frontDesk = actor("frontdesk", Role.FRONTDESK, fixture.hotelId());
    Instant confirmationDeadline = pay(fixture).deadline();
    now.set(confirmationDeadline.minusSeconds(1));

    var rejected = post(fixture, "decision", frontDesk, Map.of("accept", false), BookingView.class);
    assertState(rejected, "CANCELLED");
    now.set(confirmationDeadline);
    var replay = post(fixture, "decision", frontDesk, Map.of("accept", false), BookingView.class);
    assertState(replay, "CANCELLED");
    assertError(post(fixture, "decision", frontDesk, Map.of("accept", true), JsonNode.class),
        "INVALID_BOOKING_STATE");
    assertState(post(fixture, "pay", fixture.owner(), Map.of(), BookingView.class), "CANCELLED");
    lifecycle.expire(fixture.bookingId());

    assertRefundedCancellation(fixture, "BOOKING_REJECTED");
  }

  @Test
  void deniesCrossCustomerAndCrossHotelActionsWithoutChangingOrders() {
    Fixture unpaid = seedBooking("alice");
    Fixture paid = seedBooking("bob");
    Actor otherHotelStaff = actor("other-frontdesk", Role.FRONTDESK, unpaid.hotelId());
    Instant confirmationDeadline = pay(paid).deadline();
    now.set(confirmationDeadline);

    assertThat(post(unpaid, "pay", paid.owner(), Map.of(), JsonNode.class).getStatusCode())
        .isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(post(paid, "decision", otherHotelStaff, Map.of("accept", true), JsonNode.class)
        .getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

    assertThat(booking(unpaid).state()).isEqualTo(BookingState.PENDING_PAYMENT);
    assertThat(booking(unpaid).deadline()).isEqualTo(PAYMENT_DEADLINE);
    assertInventory(unpaid, 2, false);
    assertThat(paymentCount(unpaid)).isZero();
    assertThat(refundCount(unpaid)).isZero();
    assertThat(booking(paid).state()).isEqualTo(BookingState.PENDING_CONFIRM);
    assertThat(booking(paid).deadline()).isEqualTo(confirmationDeadline);
    assertInventory(paid, 2, false);
    assertPayment(paid, CREATED_AT);
    assertThat(refundCount(paid)).isZero();
    assertThat(jdbc.queryForList(
        "SELECT actor_id FROM audit_log WHERE action = 'ACCESS_DENIED' ORDER BY id", Long.class))
        .containsExactly(paid.owner().id(), otherHotelStaff.id());
  }

  @Test
  void staffCannotDecideAnUnpaidBookingOrOmitTheDecision() {
    Fixture fixture = seedBooking("alice");
    Actor manager = actor("manager", Role.MANAGER, fixture.hotelId());

    assertThat(post(fixture, "decision", manager, Map.of(), JsonNode.class).getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    assertError(post(fixture, "decision", manager, Map.of("accept", true), JsonNode.class),
        "INVALID_BOOKING_STATE");

    assertThat(booking(fixture).state()).isEqualTo(BookingState.PENDING_PAYMENT);
    assertInventory(fixture, 2, false);
    assertThat(paymentCount(fixture)).isZero();
    assertThat(refundCount(fixture)).isZero();
  }

  @Test
  void overdueScanSelectsBothPendingStatesAtTheDeadlineAndExpiresThemOnce() {
    Fixture unpaid = seedBooking("alice");
    Fixture paid = seedBooking("bob");
    Fixture future = seedBooking("carol");
    pay(paid);
    jdbc.update("UPDATE booking SET deadline = ? WHERE id = ?",
        Timestamp.from(PAYMENT_DEADLINE.plusSeconds(1)), future.bookingId());

    now.set(BEFORE_PAYMENT_DEADLINE);
    assertThat(lifecycle.overdueIds()).isEmpty();
    lifecycle.expire(unpaid.bookingId());
    lifecycle.expire(paid.bookingId());
    assertThat(booking(unpaid).state()).isEqualTo(BookingState.PENDING_PAYMENT);
    assertThat(booking(paid).state()).isEqualTo(BookingState.PENDING_CONFIRM);

    now.set(PAYMENT_DEADLINE);
    assertThat(lifecycle.overdueIds()).containsExactlyInAnyOrder(unpaid.bookingId(), paid.bookingId());
    for (long bookingId : lifecycle.overdueIds()) {
      lifecycle.expire(bookingId);
      lifecycle.expire(bookingId);
    }
    lifecycle.expire(future.bookingId());

    assertUnpaidCancellation(unpaid);
    assertRefundedCancellation(paid, "CONFIRMATION_EXPIRED");
    assertThat(booking(future).state()).isEqualTo(BookingState.PENDING_PAYMENT);
    assertInventory(future, 2, false);
    assertThat(lifecycle.overdueIds()).isEmpty();
  }

  @Test
  void paymentAndExpiryRaceAtTheDeadlineWithOnlyOneCancellation() throws Exception {
    Fixture fixture = seedBooking("alice");
    now.set(PAYMENT_DEADLINE);

    var start = new CyclicBarrier(2);
    try (var workers = Executors.newFixedThreadPool(2)) {
      var payment = workers.submit(() -> {
        start.await(10, TimeUnit.SECONDS);
        return post(fixture, "pay", fixture.owner(), Map.of(), JsonNode.class);
      });
      var timeout = workers.submit(() -> {
        start.await(10, TimeUnit.SECONDS);
        lifecycle.expire(fixture.bookingId());
        return null;
      });

      var response = payment.get(20, TimeUnit.SECONDS);
      timeout.get(20, TimeUnit.SECONDS);
      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
      assertThat(response.getBody().path("error").asText())
          .isIn("PAYMENT_EXPIRED", "INVALID_BOOKING_STATE");
    }
    assertUnpaidCancellation(fixture);
  }

  @Test
  void readsPaymentTimeAfterWaitingForTheBookingLock() throws Exception {
    Fixture fixture = seedBooking("alice");
    now.set(BEFORE_PAYMENT_DEADLINE);

    try (var worker = Executors.newSingleThreadExecutor();
        var lockConnection = dataSource.getConnection();
        var lock = lockConnection.prepareStatement(
            "SELECT pg_backend_pid() FROM booking WHERE id = ? FOR UPDATE")) {
      lockConnection.setAutoCommit(false);
      lock.setLong(1, fixture.bookingId());
      int lockHolder;
      try (var row = lock.executeQuery()) {
        assertThat(row.next()).isTrue();
        lockHolder = row.getInt(1);
      }

      var payment = worker.submit(() -> post(fixture, "pay", fixture.owner(), Map.of(), JsonNode.class));
      try {
        awaitBlockedBy(lockHolder);
        now.set(PAYMENT_DEADLINE);
      } finally {
        lockConnection.rollback();
      }
      assertError(payment.get(20, TimeUnit.SECONDS), "PAYMENT_EXPIRED");
    }
    assertUnpaidCancellation(fixture);
  }

  @Test
  void refundPersistenceFailureRollsBackCancellationAndCanRetry() {
    Fixture fixture = seedBooking("alice");
    Actor manager = actor("manager", Role.MANAGER, fixture.hotelId());
    pay(fixture);
    org.mockito.Mockito.doThrow(new IllegalStateException("injected refund failure"))
        .doCallRealMethod().when(persistence).insertFullRefund(
            org.mockito.ArgumentMatchers.eq(fixture.bookingId()),
            org.mockito.ArgumentMatchers.any(Instant.class));
    assertThat(post(fixture, "decision", manager, Map.of("accept", false), JsonNode.class)
        .getStatusCode().value()).isEqualTo(500);
    assertThat(booking(fixture).state()).isEqualTo(BookingState.PENDING_CONFIRM);
    assertInventory(fixture, 2, false);
    assertThat(refundCount(fixture)).isZero();
    assertAudit(fixture, "PAYMENT_SUCCEEDED");
    assertState(post(fixture, "decision", manager, Map.of("accept", false), BookingView.class),
        "CANCELLED");
    assertRefundedCancellation(fixture, "BOOKING_REJECTED");
  }

  @Test
  void concurrentPaymentsCreateOneCharge() throws Exception {
    Fixture fixture = seedBooking("alice");
    var barrier = new CyclicBarrier(2);
    try (var workers = Executors.newFixedThreadPool(2)) {
      java.util.concurrent.Callable<ResponseEntity<BookingView>> action = () -> {
        barrier.await(10, TimeUnit.SECONDS);
        return post(fixture, "pay", fixture.owner(), Map.of(), BookingView.class);
      };
      var first = workers.submit(action);
      var second = workers.submit(action);
      assertState(first.get(20, TimeUnit.SECONDS), "PENDING_CONFIRM");
      assertState(second.get(20, TimeUnit.SECONDS), "PENDING_CONFIRM");
    }
    assertPayment(fixture, CREATED_AT);
    assertAudit(fixture, "PAYMENT_SUCCEEDED");
    assertInventory(fixture, 2, false);
  }

  @ParameterizedTest
  @ValueSource(longs = {-1, 0, 1})
  void customerCancellationUsesSnapshotAndInclusiveFreeDeadline(long offset) {
    Fixture f = seedBooking("alice");
    Actor manager = actor("manager", Role.MANAGER, f.hotelId());
    pay(f);
    lifecycle.decide(accounts.findById(manager.id()).orElseThrow(), f.bookingId(), true);
    now.set(CANCEL_DEADLINE.plusSeconds(offset));
    var customer = accounts.findById(f.owner().id()).orElseThrow();
    assertThat(lifecycle.cancelByCustomer(customer, f.bookingId(), false).state()).isEqualTo("CANCELLED");
    lifecycle.cancelByCustomer(customer, f.bookingId(), false);
    BigDecimal expected = offset <= 0 ? AMOUNT : new BigDecimal("350.00");
    assertThat(jdbc.queryForObject("SELECT amount FROM refund WHERE booking_id=?", BigDecimal.class,
        f.bookingId())).isEqualByComparingTo(expected);
    assertInventory(f, 0, true);
    assertThat(refundCount(f)).isEqualTo(1);
  }

  @Test
  void refundFailureKeepsCancellationAndAdminRetriesOriginalAmountOnce() {
    Fixture f = seedBooking("alice");
    pay(f);
    var customer = accounts.findById(f.owner().id()).orElseThrow();
    var cancelled = post(f, "cancel", f.owner(), Map.of("simulateRefundFailure", true), BookingView.class);
    assertState(cancelled, "CANCELLED");
    assertThat(cancelled.getBody().refundState()).isEqualTo("FAILED");
    assertThat(cancelled.getBody().refundAmount()).isEqualByComparingTo(AMOUNT);
    HttpHeaders customerHeaders = new HttpHeaders();
    customerHeaders.setBearerAuth(f.owner().token());
    var detail = http.exchange("/api/bookings/" + f.bookingId(), org.springframework.http.HttpMethod.GET,
        new HttpEntity<>(customerHeaders), BookingView.class);
    assertThat(detail.getBody().refundState()).isEqualTo("FAILED");
    var list = http.exchange("/api/bookings/mine", org.springframework.http.HttpMethod.GET,
        new HttpEntity<>(customerHeaders), BookingView[].class);
    assertThat(list.getBody()).anySatisfy(view -> {
      assertThat(view.id()).isEqualTo(f.bookingId());
      assertThat(view.refundState()).isEqualTo("FAILED");
    });
    assertThat(jdbc.queryForObject("SELECT state FROM refund WHERE booking_id=?", String.class,
        f.bookingId())).isEqualTo("FAILED");
    assertInventory(f, 0, true);
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> lifecycle.retryRefund(customer, f.bookingId()))
        .isInstanceOf(cn.edu.nju.hotel.account.AuthException.class);
    Actor admin = actor("admin", Role.ADMIN, null);
    lifecycle.retryRefund(accounts.findById(admin.id()).orElseThrow(), f.bookingId());
    lifecycle.retryRefund(accounts.findById(admin.id()).orElseThrow(), f.bookingId());
    assertThat(jdbc.queryForObject("SELECT state FROM refund WHERE booking_id=?", String.class,
        f.bookingId())).isEqualTo("COMPLETED");
    var refreshed = http.exchange("/api/bookings/" + f.bookingId(), org.springframework.http.HttpMethod.GET,
        new HttpEntity<>(customerHeaders), BookingView.class);
    assertThat(refreshed.getBody().refundState()).isEqualTo("COMPLETED");
    assertThat(refreshed.getBody().refundAmount()).isEqualByComparingTo(AMOUNT);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action='REFUND_COMPLETED'",
        Integer.class)).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action='REFUND_FAILED'",
        Integer.class)).isEqualTo(1);
  }

  @Test
  void wholeStayValidatesEveryRoomAndReturnsRoomsToCleaning() {
    Fixture f = seedBooking("alice");
    Actor front = actor("front", Role.FRONTDESK, f.hotelId());
    var staff = accounts.findById(front.id()).orElseThrow();
    pay(f); lifecycle.decide(staff, f.bookingId(), true);
    long first = room(f, "101", "CLEAN");
    long second = room(f, "102", "DIRTY");
    now.set(CHECK_IN.atStartOfDay(java.time.ZoneId.of("Asia/Shanghai")).toInstant());
    org.assertj.core.api.Assertions.assertThatThrownBy(() ->
        stays.checkIn(staff, f.bookingId(), java.util.List.of(first, second), true))
        .isInstanceOf(cn.edu.nju.hotel.account.AuthException.class);
    assertThat(booking(f).state()).isEqualTo(BookingState.CONFIRMED);
    assertThat(jdbc.queryForObject("SELECT state FROM physical_room WHERE id=?", String.class, first))
        .isEqualTo("CLEAN");
    stays.clean(staff, second);
    assertThat(stays.checkIn(staff, f.bookingId(), java.util.List.of(first, second), true).state())
        .isEqualTo("CHECKED_IN");
    stays.checkIn(staff, f.bookingId(), java.util.List.of(second, first), true);
    assertInventory(f, 2, false);
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> stays.clean(staff, first))
        .isInstanceOf(cn.edu.nju.hotel.account.AuthException.class);
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> stays.checkOut(staff, f.bookingId()))
        .isInstanceOf(cn.edu.nju.hotel.account.AuthException.class);
    now.set(CHECK_OUT.atStartOfDay(java.time.ZoneId.of("Asia/Shanghai")).toInstant());
    assertThat(stays.checkOut(staff, f.bookingId()).state()).isEqualTo("COMPLETED");
    stays.checkOut(staff, f.bookingId());
    assertThat(stays.rooms(staff, f.roomTypeId())).allSatisfy(r -> assertThat(r.state()).isEqualTo("DIRTY"));
    stays.clean(staff, first); stays.clean(staff, first);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action='CHECKED_OUT'",
        Integer.class)).isEqualTo(1);
  }

  @Test
  void wrongHotelAndUnverifiedIdentityCannotCheckIn() {
    Fixture f = seedBooking("alice");
    Fixture other = seedBooking("bob");
    var stranger = accounts.findById(actor("otherfront", Role.FRONTDESK, other.hotelId()).id()).orElseThrow();
    var staff = accounts.findById(actor("front", Role.FRONTDESK, f.hotelId()).id()).orElseThrow();
    pay(f); lifecycle.decide(staff, f.bookingId(), true);
    var rooms = java.util.List.of(room(f, "101", "CLEAN"), room(f, "102", "CLEAN"));
    now.set(CHECK_IN.atStartOfDay(java.time.ZoneId.of("Asia/Shanghai")).toInstant());
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> stays.checkIn(stranger, f.bookingId(), rooms, true))
        .isInstanceOf(cn.edu.nju.hotel.account.AuthException.class);
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> stays.checkIn(staff, f.bookingId(), rooms, false))
        .isInstanceOf(cn.edu.nju.hotel.account.AuthException.class);
    assertThat(booking(f).state()).isEqualTo(BookingState.CONFIRMED);
  }

  @Test
  void competingWholeStaysCannotAssignTheSamePhysicalRooms() throws Exception {
    Fixture first = seedBooking("alice");
    Fixture second = seedBooking("bob");
    var staff = accounts.findById(actor("front", Role.FRONTDESK, first.hotelId()).id()).orElseThrow();
    jdbc.update("UPDATE booking SET room_type_id=?, state='CONFIRMED', deadline=NULL WHERE id IN (?,?)",
        first.roomTypeId(), first.bookingId(), second.bookingId());
    jdbc.update("UPDATE room_type_day SET occupied=4 WHERE room_type_id=?", first.roomTypeId());
    var selected = java.util.List.of(room(first, "101", "CLEAN"), room(first, "102", "CLEAN"));
    now.set(CHECK_IN.atStartOfDay(java.time.ZoneId.of("Asia/Shanghai")).toInstant());
    var barrier = new CyclicBarrier(2);
    try (var workers = Executors.newFixedThreadPool(2)) {
      java.util.function.LongFunction<Integer> attempt = id -> {
        try { stays.checkIn(staff, id, selected, true); return 200; }
        catch (cn.edu.nju.hotel.account.AuthException error) { return error.status().value(); }
      };
      var one = workers.submit(() -> { barrier.await(); return attempt.apply(first.bookingId()); });
      var two = workers.submit(() -> { barrier.await(); return attempt.apply(second.bookingId()); });
      assertThat(java.util.List.of(one.get(20, TimeUnit.SECONDS), two.get(20, TimeUnit.SECONDS)))
          .containsExactlyInAnyOrder(200, 409);
    }
    assertThat(jdbc.queryForObject("SELECT count(*) FROM stay_detail WHERE state='CHECKED_IN'",
        Integer.class)).isEqualTo(2);
  }

  private long room(Fixture f, String number, String state) {
    return jdbc.queryForObject("INSERT INTO physical_room(room_type_id,number,state) VALUES (?,?,?) RETURNING id",
        Long.class, f.roomTypeId(), number, state);
  }

  private void awaitBlockedBy(int lockHolder) {
    // Observe the actual PostgreSQL lock wait before advancing the business clock.
    long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
    while (System.nanoTime() < end) {
      Boolean blocked = jdbc.queryForObject("""
          SELECT EXISTS (
            SELECT 1 FROM pg_stat_activity
            WHERE datname = current_database() AND wait_event_type = 'Lock'
              AND ? = ANY(pg_blocking_pids(pid))
          )
          """, Boolean.class, lockHolder);
      if (Boolean.TRUE.equals(blocked)) {
        return;
      }
    }
    throw new AssertionError("Payment did not wait on the held PostgreSQL booking lock");
  }

  private Fixture seedBooking(String username) {
    long hotelId = jdbc.queryForObject("INSERT INTO hotel(name, city, address)"
        + " VALUES (?, 'Nanjing', '1 Test Road') RETURNING id", Long.class, username + " hotel");
    long roomTypeId = jdbc.queryForObject("INSERT INTO room_type(hotel_id, name, capacity)"
        + " VALUES (?, 'Twin', 2) RETURNING id", Long.class, hotelId);
    Actor owner = actor(username, Role.CUSTOMER, null);
    long bookingId = bookings.insert(
        owner.id(), roomTypeId, CHECK_IN, CHECK_OUT, 2, 2, "Alice", "13800000000", "Alice,Bob",
        AMOUNT, "{}", BookingState.PENDING_PAYMENT, CREATED_AT, PAYMENT_DEADLINE, CANCEL_DEADLINE, 50);
    for (LocalDate date : CHECK_IN.datesUntil(CHECK_OUT).toList()) {
      jdbc.update("INSERT INTO room_type_day(room_type_id, stay_date, price, total, occupied)"
          + " VALUES (?, ?, 175.00, 5, 2)", roomTypeId, date);
      bookings.insertNightAllocation(bookingId, date, 2);
    }
    bookings.insertStayDetail(bookingId, 1);
    bookings.insertStayDetail(bookingId, 2);
    return new Fixture(bookingId, roomTypeId, hotelId, owner);
  }

  private Actor actor(String username, Role role, Long hotelId) {
    long id = accounts.insert(username, "unused", role, hotelId);
    return new Actor(id, sessions.issue(id).token());
  }

  private <T> ResponseEntity<T> post(
      Fixture fixture, String action, Actor actor, Object request, Class<T> responseType) {
    HttpHeaders headers = new HttpHeaders();
    headers.setBearerAuth(actor.token());
    return http.postForEntity("/api/bookings/" + fixture.bookingId() + "/" + action,
        new HttpEntity<>(request, headers), responseType);
  }

  private BookingView pay(Fixture fixture) {
    var response = post(fixture, "pay", fixture.owner(), Map.of(), BookingView.class);
    assertState(response, "PENDING_CONFIRM");
    return response.getBody();
  }

  private Booking booking(Fixture fixture) {
    return bookings.findById(fixture.bookingId()).orElseThrow();
  }

  private void assertState(ResponseEntity<BookingView> response, String state) {
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(response.getBody()).isNotNull();
    assertThat(response.getBody().state()).isEqualTo(state);
  }

  private void assertError(ResponseEntity<JsonNode> response, String error) {
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(response.getBody()).isNotNull();
    assertThat(response.getBody().path("error").asText()).isEqualTo(error);
  }

  private void assertUnpaidCancellation(Fixture fixture) {
    assertThat(booking(fixture).state()).isEqualTo(BookingState.CANCELLED);
    assertInventory(fixture, 0, true);
    assertThat(jdbc.queryForList("SELECT state FROM stay_detail WHERE booking_id=?",
        String.class, fixture.bookingId())).containsExactly("CANCELLED", "CANCELLED");
    assertThat(paymentCount(fixture)).isZero();
    assertThat(refundCount(fixture)).isZero();
    assertAudit(fixture, "PAYMENT_EXPIRED");
  }

  private void assertRefundedCancellation(Fixture fixture, String reason) {
    assertThat(booking(fixture).state()).isEqualTo(BookingState.CANCELLED);
    assertInventory(fixture, 0, true);
    assertThat(jdbc.queryForList("SELECT state FROM stay_detail WHERE booking_id=?",
        String.class, fixture.bookingId())).containsExactly("CANCELLED", "CANCELLED");
    assertThat(paymentCount(fixture)).isEqualTo(1);
    assertThat(refundCount(fixture)).isEqualTo(1);
    var refund = jdbc.queryForMap(
        "SELECT amount, state, completed_at FROM refund WHERE booking_id = ?", fixture.bookingId());
    assertThat(refund).containsEntry("amount", AMOUNT).containsEntry("state", "COMPLETED");
    assertThat(refund.get("completed_at")).isNotNull();
    assertAudit(fixture, "PAYMENT_SUCCEEDED", reason, "REFUND_COMPLETED");
  }

  private void assertInventory(Fixture fixture, int occupied, boolean released) {
    assertThat(jdbc.queryForList(
        "SELECT occupied FROM room_type_day WHERE room_type_id = ? ORDER BY stay_date",
        Integer.class, fixture.roomTypeId())).containsExactly(occupied, occupied);
    assertThat(jdbc.queryForList(
        "SELECT released FROM night_allocation WHERE booking_id = ? ORDER BY stay_date",
        Boolean.class, fixture.bookingId())).containsExactly(released, released);
  }

  private int paymentCount(Fixture fixture) {
    return jdbc.queryForObject("SELECT count(*) FROM payment WHERE booking_id = ?",
        Integer.class, fixture.bookingId());
  }

  private int refundCount(Fixture fixture) {
    return jdbc.queryForObject("SELECT count(*) FROM refund WHERE booking_id = ?",
        Integer.class, fixture.bookingId());
  }

  private void assertPayment(Fixture fixture, Instant paidAt) {
    assertThat(paymentCount(fixture)).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT amount FROM payment WHERE booking_id = ?",
        BigDecimal.class, fixture.bookingId())).isEqualByComparingTo(AMOUNT);
    assertThat(jdbc.queryForObject("SELECT paid_at FROM payment WHERE booking_id = ?",
        Timestamp.class, fixture.bookingId()).toInstant()).isEqualTo(paidAt);
  }

  private void assertAudit(Fixture fixture, String... actions) {
    assertThat(jdbc.queryForList(
        "SELECT action FROM audit_log WHERE target_id = ?", String.class, fixture.bookingId()))
        .containsExactlyInAnyOrder(actions);
  }

  private record Actor(long id, String token) {}

  private record Fixture(long bookingId, long roomTypeId, long hotelId, Actor owner) {}
}
