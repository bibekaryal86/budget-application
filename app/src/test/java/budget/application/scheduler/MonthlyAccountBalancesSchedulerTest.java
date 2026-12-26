package budget.application.scheduler;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import budget.application.service.domain.AccountBalancesService;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

public class MonthlyAccountBalancesSchedulerTest extends SchedulerTestSupport {
  private AccountBalancesService accountBalancesService;
  private ScheduledExecutorService executor;
  private ScheduledFuture<?> future;
  private MonthlyAccountBalancesScheduler scheduler;

  @BeforeEach
  void setup() {
    accountBalancesService = mock(AccountBalancesService.class);
    executor = mock(ScheduledExecutorService.class);
    future = mock(ScheduledFuture.class);
    doReturn(future).when(executor).schedule(any(Runnable.class), anyLong(), any());
    scheduler = new MonthlyAccountBalancesScheduler(accountBalancesService, executor);
  }

  @Test
  void testRunsAtEndOfCurrentMonth() {
    assertNextRun(LocalDateTime.of(2026, 1, 10, 8, 30), LocalDateTime.of(2026, 1, 31, 23, 45));
    assertNextRun(LocalDateTime.of(2026, 12, 31, 23, 44), LocalDateTime.of(2026, 12, 31, 23, 45));
  }

  @Test
  void testRunsAtEndOfNextMonthWhenRunTimeHasPassed() {
    assertNextRun(LocalDateTime.of(2026, 5, 31, 23, 46), LocalDateTime.of(2026, 6, 30, 23, 45));
    // next month is in the next year
    assertNextRun(LocalDateTime.of(2026, 12, 31, 23, 50), LocalDateTime.of(2027, 1, 31, 23, 45));
    // next month is shorter, with and without a leap day
    assertNextRun(LocalDateTime.of(2027, 1, 31, 23, 50), LocalDateTime.of(2027, 2, 28, 23, 45));
    assertNextRun(LocalDateTime.of(2028, 1, 31, 23, 50), LocalDateTime.of(2028, 2, 29, 23, 45));
  }

  @Test
  void testRunTimeIsNotAffectedByDaylightSavingTime() {
    // starts on 2027-03-14 and ends on 2027-11-07
    assertNextRun(LocalDateTime.of(2027, 2, 28, 23, 46), LocalDateTime.of(2027, 3, 31, 23, 45));
    assertNextRun(LocalDateTime.of(2027, 10, 31, 23, 46), LocalDateTime.of(2027, 11, 30, 23, 45));
  }

  @Test
  void testStartDoesNotSaveBalances() {
    scheduler.start();
    verifyNoInteractions(accountBalancesService);
  }

  @Test
  void testJobSavesBalancesAndSchedulesNextRun() throws Exception {
    scheduler.start();
    captureJob().run();
    verify(accountBalancesService).createAccountBalances();
    verify(executor, times(2)).schedule(any(Runnable.class), anyLong(), any());
  }

  @Test
  void testJobSchedulesNextRunAfterFailure() throws Exception {
    doThrow(new SQLException("test")).when(accountBalancesService).createAccountBalances();
    scheduler.start();
    Runnable job = captureJob();
    Assertions.assertDoesNotThrow(job::run);
    verify(executor, times(2)).schedule(any(Runnable.class), anyLong(), any());
  }

  @Test
  void testGetNextRunTime() {
    Assertions.assertNull(scheduler.getNextRunTime());

    scheduler.start();
    when(future.getDelay(TimeUnit.MILLISECONDS)).thenReturn(Duration.ofHours(1).toMillis());
    LocalDateTime expected = LocalDateTime.now().plusHours(1);
    Duration difference = Duration.between(expected, scheduler.getNextRunTime());
    Assertions.assertTrue(difference.abs().compareTo(Duration.ofSeconds(5)) < 0);

    when(future.isCancelled()).thenReturn(true);
    Assertions.assertNull(scheduler.getNextRunTime());
  }

  private void assertNextRun(LocalDateTime now, LocalDateTime expected) {
    ScheduledExecutorService mockExecutor = mock(ScheduledExecutorService.class);
    runAt(
        now,
        () -> new MonthlyAccountBalancesScheduler(accountBalancesService, mockExecutor).start());
    ArgumentCaptor<Long> delay = ArgumentCaptor.forClass(Long.class);
    verify(mockExecutor).schedule(any(Runnable.class), delay.capture(), eq(TimeUnit.MILLISECONDS));
    Assertions.assertEquals(
        expected.atZone(ZONE).toInstant(),
        now.atZone(ZONE).toInstant().plusMillis(delay.getValue()));
  }

  private Runnable captureJob() {
    ArgumentCaptor<Runnable> job = ArgumentCaptor.forClass(Runnable.class);
    verify(executor).schedule(job.capture(), anyLong(), any());
    return job.getValue();
  }
}
