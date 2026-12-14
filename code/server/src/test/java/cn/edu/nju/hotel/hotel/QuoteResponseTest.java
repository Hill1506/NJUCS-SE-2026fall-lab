package cn.edu.nju.hotel.hotel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import cn.edu.nju.hotel.hotel.dto.QuoteOffer;
import cn.edu.nju.hotel.hotel.dto.QuoteResponse;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class QuoteResponseTest {
  private final QuoteOffer offer = new QuoteOffer(1, "Standard", 2, 50, 1, BigDecimal.TEN);
  private final List<QuoteOffer> source = new ArrayList<>(List.of(offer));
  private final LocalDate start = LocalDate.of(2027, 1, 1);
  private final QuoteResponse response = new QuoteResponse(1, start, start.plusDays(1), 1, 1, source);

  @Test
  void changingSourceDoesNotChangeQuote() {
    source.clear();
    assertThat(response.offers()).containsExactly(offer);
  }

  @Test
  void callerCannotModifyReturnedOffers() {
    assertThatThrownBy(() -> response.offers().clear())
        .isInstanceOf(UnsupportedOperationException.class);
    assertThat(response.offers()).containsExactly(offer);
  }
}
