package cn.edu.nju.hotel.hotel;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Map;
import org.junit.jupiter.api.Test;

class StayPricingTest {
  private static final LocalDate START = LocalDate.of(2027, 1, 10);

  private static RoomTypeDay day(LocalDate date, String price, int total, int occupied) {
    return new RoomTypeDay(1L, date, new BigDecimal(price), total, occupied, false);
  }

  private static void assertQuote(StayPricing result, String amount, LocalDate... dates) {
    assertThat(result).isInstanceOf(StayPricing.Available.class);
    var quote = (StayPricing.Available) result;
    assertThat(quote.amount()).isEqualByComparingTo(amount);
    assertThat(quote.nights()).extracting(RoomTypeDay::stayDate).containsExactly(dates);
  }

  @Test
  void singleNight() {
    var result = StayPricing.evaluate(START, START.plusDays(1), 1,
        date -> day(date, "129.90", 5, 0));
    assertQuote(result, "129.90", START);
  }

  @Test
  void addsDifferentNightlyPricesToTheCent() {
    var second = START.plusDays(1);
    var calendar = Map.of(START, day(START, "99.99", 5, 0), second, day(second, "0.02", 5, 0));
    var result = StayPricing.evaluate(START, START.plusDays(2), 1, calendar::get);
    assertQuote(result, "100.01", START, second);
  }

  @Test
  void chargesForAllThreeRooms() {
    var second = START.plusDays(1);
    var calendar = Map.of(START, day(START, "100", 5, 0), second, day(second, "200", 5, 0));
    var result = StayPricing.evaluate(START, START.plusDays(2), 3, calendar::get);
    assertQuote(result, "900", START, second);
  }

  @Test
  void crossesMonthEnd() {
    var start = LocalDate.of(2027, 4, 30);
    var result = StayPricing.evaluate(start, LocalDate.of(2027, 5, 2), 1,
        date -> day(date, "80", 5, 0));
    assertQuote(result, "160", start, LocalDate.of(2027, 5, 1));
  }

  @Test
  void crossesYearEnd() {
    var start = LocalDate.of(2027, 12, 31);
    var result = StayPricing.evaluate(start, LocalDate.of(2028, 1, 2), 1,
        date -> day(date, "120", 5, 0));
    assertQuote(result, "240", start, LocalDate.of(2028, 1, 1));
  }

  @Test
  void includesLeapDay() {
    var start = LocalDate.of(2028, 2, 28);
    var result = StayPricing.evaluate(start, LocalDate.of(2028, 3, 1), 1,
        date -> day(date, "75", 5, 0));
    assertQuote(result, "150", start, LocalDate.of(2028, 2, 29));
  }

  @Test
  void neverLooksUpCheckoutDay() {
    var queries = new ArrayList<LocalDate>();
    var result = StayPricing.evaluate(START, START.plusDays(2), 1, date -> {
      queries.add(date);
      return day(date, "50", 5, 0);
    });
    assertThat(queries).containsExactly(START, START.plusDays(1));
    assertQuote(result, "100", START, START.plusDays(1));
  }

  @Test
  void acceptsExactlyEnoughStock() {
    var result = StayPricing.evaluate(START, START.plusDays(1), 2,
        date -> day(date, "75", 5, 3));
    assertQuote(result, "150", START);
  }

  @Test
  void rejectsWhenLastNightIsOneRoomShort() {
    var result = StayPricing.evaluate(START, START.plusDays(2), 2,
        date -> day(date, "75", 5, date.equals(START) ? 0 : 4));
    assertThat(result).isEqualTo(StayPricing.Unavailable.INSUFFICIENT_STOCK);
  }

  @Test
  void rejectsMissingCalendarAfterValidNight() {
    var calendar = Map.of(START, day(START, "75", 5, 0));
    var result = StayPricing.evaluate(START, START.plusDays(2), 1, calendar::get);
    assertThat(result).isEqualTo(StayPricing.Unavailable.MISSING_CALENDAR);
  }

  @Test
  void rejectsStoppedDayEvenWithStock() {
    var result = StayPricing.evaluate(START, START.plusDays(1), 1,
        date -> new RoomTypeDay(1L, date, BigDecimal.TEN, 5, 0, true));
    assertThat(result).isEqualTo(StayPricing.Unavailable.STOP_SELL);
  }

  @Test
  void stopsAtFirstFailureBeforeLaterMissingDay() {
    var queries = new ArrayList<LocalDate>();
    var result = StayPricing.evaluate(START, START.plusDays(2), 1, date -> {
      queries.add(date);
      return date.equals(START) ? day(date, "75", 1, 1) : null;
    });
    assertThat(result).isEqualTo(StayPricing.Unavailable.INSUFFICIENT_STOCK);
    assertThat(queries).containsExactly(START);
  }
}
