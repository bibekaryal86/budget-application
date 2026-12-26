package budget.application.db.util;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

public class TransactionManagerTest {
  private DataSource dataSource;
  private Connection connection;
  private TransactionManager transactionManager;

  @BeforeEach
  void setup() throws SQLException {
    dataSource = mock(DataSource.class);
    connection = mock(Connection.class);
    when(dataSource.getConnection()).thenReturn(connection);
    transactionManager = new TransactionManager(dataSource);
  }

  @Test
  void testCommitsAndClosesOnSuccess() throws Exception {
    Assertions.assertEquals("result", transactionManager.execute(_ -> "result"));

    InOrder inOrder = inOrder(connection);
    inOrder.verify(connection).setAutoCommit(false);
    inOrder.verify(connection).commit();
    inOrder.verify(connection).setAutoCommit(true);
    inOrder.verify(connection).close();
    verify(connection, never()).rollback();
  }

  @Test
  void testRollsBackAndClosesOnFailure() throws Exception {
    Assertions.assertThrows(
        IllegalStateException.class,
        () ->
            transactionManager.executeVoid(_ -> {
              throw new IllegalStateException("test");
            }));

    InOrder inOrder = inOrder(connection);
    inOrder.verify(connection).rollback();
    inOrder.verify(connection).close();
    verify(connection, never()).commit();
  }

  @Test
  void testNoConnection() throws Exception {
    when(dataSource.getConnection()).thenThrow(new SQLException("test"));
    Assertions.assertThrows(RuntimeException.class, () -> transactionManager.execute(_ -> null));
  }
}
