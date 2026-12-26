package budget.application.scheduler;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import budget.application.service.domain.AccountBalancesService;
import budget.application.service.domain.TransactionService;
import java.time.Duration;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class ScheduleManagerTest extends SchedulerTestSupport {

  @Test
  void testStartAndShutdown() throws Exception {
    DataSource dataSource = mock(DataSource.class);
    ScheduleManager scheduleManager =
        new ScheduleManager(
            dataSource, mock(TransactionService.class), mock(AccountBalancesService.class));
    try {
      Map<String, Object> status = scheduleManager.getSchedulerStatus();
      Assertions.assertNull(status.get("DailyTransactionReconNextRunTime"));
      Assertions.assertNull(status.get("MonthlyAccountBalancesNextRunTime"));

      scheduleManager.start();
      status = scheduleManager.getSchedulerStatus();
      Assertions.assertNotNull(status.get("DailyTransactionReconNextRunTime"));
      Assertions.assertNotNull(status.get("MonthlyAccountBalancesNextRunTime"));
      Assertions.assertEquals(false, status.get("SchedulerStatusIsShutdown"));
      // health check runs immediately
      verify(dataSource, timeout(5000)).getConnection();
    } finally {
      // pending jobs should not delay the shutdown
      Assertions.assertTimeout(Duration.ofSeconds(5), scheduleManager::shutdown);
    }

    Map<String, Object> status = scheduleManager.getSchedulerStatus();
    Assertions.assertEquals(true, status.get("SchedulerStatusIsShutdown"));
    Assertions.assertEquals(true, status.get("SchedulerStatusIsTerminated"));
  }
}
