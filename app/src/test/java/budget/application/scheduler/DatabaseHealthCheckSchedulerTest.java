package budget.application.scheduler;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

public class DatabaseHealthCheckSchedulerTest {

  @Test
  void testChecksDatabaseNowAndEveryFifteenMinutes() throws Exception {
    DataSource dataSource = mock(DataSource.class);
    ScheduledExecutorService executor = mock(ScheduledExecutorService.class);
    new DatabaseHealthCheckScheduler(dataSource, executor).start();

    ArgumentCaptor<Runnable> job = ArgumentCaptor.forClass(Runnable.class);
    verify(executor)
        .scheduleAtFixedRate(
            job.capture(),
            eq(0L),
            eq(Duration.ofMinutes(15).toMillis()),
            eq(TimeUnit.MILLISECONDS));

    // an exception would stop all the later runs
    when(dataSource.getConnection()).thenThrow(new IllegalStateException("test"));
    Assertions.assertDoesNotThrow(() -> job.getValue().run());
    verify(dataSource).getConnection();
  }
}
