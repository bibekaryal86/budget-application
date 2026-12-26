package budget.application.scheduler;

import budget.application.common.Constants;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.Mockito;

abstract class SchedulerTestSupport {
  protected static final ZoneId ZONE = ZoneId.of("America/Denver");
  private String originalTimeZone;

  // integration tests in the same JVM set an invalid time zone
  @BeforeEach
  void setTimeZone() {
    originalTimeZone = System.getProperty(Constants.ENV_TIME_ZONE);
    System.setProperty(Constants.ENV_TIME_ZONE, ZONE.getId());
  }

  @AfterEach
  void restoreTimeZone() {
    if (originalTimeZone == null) {
      System.clearProperty(Constants.ENV_TIME_ZONE);
    } else {
      System.setProperty(Constants.ENV_TIME_ZONE, originalTimeZone);
    }
  }

  /** Runs the action as if the current time in the configured time zone is the given one. */
  protected static void runAt(LocalDateTime dateTime, Runnable action) {
    ZonedDateTime now = dateTime.atZone(ZONE);
    try (var mocked = Mockito.mockStatic(ZonedDateTime.class, Mockito.CALLS_REAL_METHODS)) {
      mocked.when(() -> ZonedDateTime.now(ZONE)).thenReturn(now);
      action.run();
    }
  }
}
