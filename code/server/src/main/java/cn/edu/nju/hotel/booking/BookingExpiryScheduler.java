package cn.edu.nju.hotel.booking;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "hotel.scheduler.enabled", havingValue = "true", matchIfMissing = true)
public class BookingExpiryScheduler {
  private static final Logger log = LoggerFactory.getLogger(BookingExpiryScheduler.class);
  private final BookingLifecycleService lifecycle;

  public BookingExpiryScheduler(BookingLifecycleService lifecycle) {
    this.lifecycle = lifecycle;
  }

  @Scheduled(fixedDelayString = "${hotel.scheduler.fixed-delay-ms:30000}")
  public void scan() {
    for (long bookingId : lifecycle.overdueIds()) {
      try {
        lifecycle.expire(bookingId);
      } catch (RuntimeException exception) {
        log.warn("Failed to expire booking {}", bookingId, exception);
      }
    }
  }
}
