package cn.edu.nju.hotel.booking;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.jupiter.api.Test;

class BookingExpirySchedulerTest {
  @Test
  void continuesAfterOneOrderFailsAndRetriesOnNextScan() {
    BookingLifecycleService service = mock(BookingLifecycleService.class);
    when(service.overdueIds()).thenReturn(List.of(1L, 2L));
    doThrow(new IllegalStateException("injected failure")).doNothing().when(service).expire(1L);
    BookingExpiryScheduler scheduler = new BookingExpiryScheduler(service);
    scheduler.scan();
    verify(service).expire(2L);
    scheduler.scan();
    verify(service, org.mockito.Mockito.times(2)).expire(1L);
    verify(service, org.mockito.Mockito.times(2)).expire(2L);
  }
}
