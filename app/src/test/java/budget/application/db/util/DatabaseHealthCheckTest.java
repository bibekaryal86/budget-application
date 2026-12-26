package budget.application.db.util;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import budget.application.IntegrationBaseTest;
import budget.application.model.utils.DbHealthStatus;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class DatabaseHealthCheckTest extends IntegrationBaseTest {

  @Test
  void testHealthy() {
    DbHealthStatus status = new DatabaseHealthCheck(testDataSource).check();
    Assertions.assertTrue(status.dbHealthy());
    Assertions.assertEquals("OK", status.dbMessage());
  }

  @Test
  void testUnhealthy() throws Exception {
    DataSource dataSource = mock(DataSource.class);
    when(dataSource.getConnection()).thenThrow(new SQLException("no connection"));
    DbHealthStatus status = new DatabaseHealthCheck(dataSource).check();
    Assertions.assertFalse(status.dbHealthy());
    Assertions.assertEquals("DB_ERROR: no connection", status.dbMessage());
  }
}
