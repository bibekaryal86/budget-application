package budget.application.scheduler;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import budget.application.service.domain.TransactionService;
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

public class DailyTransactionReconSchedulerTest extends SchedulerTestSupport {
  private TransactionService transactionService;
  private ScheduledExecutorService executor;
  private ScheduledFuture<?> future;
  private DailyTransactionReconScheduler scheduler;

  @BeforeEach
  void setup() {
    transactionService = mock(TransactionService.class);
    executor = mock(ScheduledExecutorService.class);
    future = mock(ScheduledFuture.class);
    doReturn(future)
        .when(executor)
        .scheduleAtFixedRate(any(Runnable.class), anyLong(), anyLong(), any());
    scheduler = new DailyTransactionReconScheduler(transactionService, executor);
  }

  @Test
  void testFirstRunIsNextTwoAmThenDaily() {
    assertInitialDelay(LocalDateTime.of(2026, 1, 10, 1, 30), Duration.ofMinutes(30));
    assertInitialDelay(LocalDateTime.of(2026, 1, 10, 2, 0), Duration.ZERO);
    assertInitialDelay(LocalDateTime.of(2026, 1, 10, 3, 0), Duration.ofHours(23));
    assertInitialDelay(LocalDateTime.of(2026, 12, 31, 23, 0), Duration.ofHours(3));
  }

  @Test
  void testJobReconcilesTransactions() throws Exception {
    scheduler.start();
    verifyNoInteractions(transactionService);
    captureJob().run();
    verify(transactionService).reconcileAll();
  }

  @Test
  void testJobDoesNotThrowOnFailure() throws Exception {
    // an exception would stop all the later runs
    doThrow(new SQLException("test")).when(transactionService).reconcileAll();
    scheduler.start();
    Runnable job = captureJob();
    Assertions.assertDoesNotThrow(job::run);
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

  private void assertInitialDelay(LocalDateTime now, Duration expected) {
    ScheduledExecutorService mockExecutor = mock(ScheduledExecutorService.class);
    runAt(now, () -> new DailyTransactionReconScheduler(transactionService, mockExecutor).start());
    verify(mockExecutor)
        .scheduleAtFixedRate(
            any(Runnable.class),
            eq(expected.toMillis()),
            eq(Duration.ofDays(1).toMillis()),
            eq(TimeUnit.MILLISECONDS));
  }

  private Runnable captureJob() {
    ArgumentCaptor<Runnable> job = ArgumentCaptor.forClass(Runnable.class);
    verify(executor).scheduleAtFixedRate(job.capture(), anyLong(), anyLong(), any());
    return job.getValue();
  }
}
