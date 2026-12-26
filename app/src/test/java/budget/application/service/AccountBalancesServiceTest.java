package budget.application.service;

import budget.application.IntegrationBaseTest;
import budget.application.db.dao.AccountBalancesDao;
import budget.application.db.dao.AccountDao;
import budget.application.service.domain.AccountBalancesService;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

public class AccountBalancesServiceTest extends IntegrationBaseTest {
  private static final LocalDate THIS_MONTH = LocalDate.now().withDayOfMonth(1);

  private AccountBalancesService service;
  private UUID accountId;

  @BeforeEach
  void setup() throws SQLException {
    service = new AccountBalancesService(testDataSource, AccountBalancesDao::new, AccountDao::new);
    accountId = UUID.randomUUID();
    testDataHelper.insertAccount(accountId, "CHECKING", "BALANCES SERVICE ACCOUNT");
    // the job saves a balance for every account, so make sure there are none this month
    execute("DELETE FROM account_balances WHERE year_month = '" + THIS_MONTH + "'");
  }

  @AfterEach
  void cleanup() throws SQLException {
    execute("DELETE FROM account_balances WHERE year_month = '" + THIS_MONTH + "'");
    testDataHelper.deleteAccount(List.of(TEST_ID));
  }

  // this is what the monthly scheduler runs
  @Test
  void testCreateAccountBalancesSavesCurrentBalanceOfAllAccounts() throws Exception {
    service.createAccountBalances();
    Assertions.assertEquals(
        Map.of(THIS_MONTH, new BigDecimal("1000.00")), readSavedBalances(accountId));
    Assertions.assertTrue(readSavedBalances(TEST_ID).containsKey(THIS_MONTH));
  }

  @Test
  void testCreateAccountBalancesTwiceKeepsFirstBalance() throws Exception {
    service.createAccountBalances();
    execute("UPDATE account SET account_balance = 5.00 WHERE id = '" + accountId + "'");
    Assertions.assertThrows(Exception.class, () -> service.createAccountBalances());
    Assertions.assertEquals(
        Map.of(THIS_MONTH, new BigDecimal("1000.00")), readSavedBalances(accountId));
  }

  @Test
  void testAdjustAccountBalances() throws Exception {
    for (int monthsAgo = 1; monthsAgo <= 3; monthsAgo++) {
      testDataHelper.insertAccountBalance(
          UUID.randomUUID(), accountId, THIS_MONTH.minusMonths(monthsAgo), "100.00");
    }
    Map<LocalDate, BigDecimal> otherAccountBefore = readSavedBalances(TEST_ID);

    service.adjustAccountBalances(
        THIS_MONTH.minusMonths(2), "note", Map.of(accountId, new BigDecimal("-25.50")));

    Assertions.assertEquals(
        Map.of(
            THIS_MONTH.minusMonths(3), new BigDecimal("100.00"),
            THIS_MONTH.minusMonths(2), new BigDecimal("74.50"),
            THIS_MONTH.minusMonths(1), new BigDecimal("74.50")),
        readSavedBalances(accountId));
    Assertions.assertEquals(otherAccountBefore, readSavedBalances(TEST_ID));
  }

  @Test
  void testCheckAccountBalanceExists() throws Exception {
    Assertions.assertEquals(
        Map.of(accountId, false), service.checkAccountBalanceExists(List.of(accountId)));
    testDataHelper.insertAccountBalance(UUID.randomUUID(), accountId, THIS_MONTH, "100.00");
    Assertions.assertEquals(
        Map.of(accountId, true), service.checkAccountBalanceExists(List.of(accountId)));
  }

  private void execute(String sql) throws SQLException {
    try (Connection connection = testDataSource.getConnection();
        PreparedStatement stmt = connection.prepareStatement(sql)) {
      stmt.executeUpdate();
    }
  }

  private Map<LocalDate, BigDecimal> readSavedBalances(UUID id) throws SQLException {
    Map<LocalDate, BigDecimal> balances = new TreeMap<>();
    try (Connection connection = testDataSource.getConnection();
        PreparedStatement stmt =
            connection.prepareStatement(
                "SELECT year_month, account_balance FROM account_balances WHERE account_id = ?")) {
      stmt.setObject(1, id);
      try (ResultSet resultSet = stmt.executeQuery()) {
        while (resultSet.next()) {
          balances.put(resultSet.getObject(1, LocalDate.class), resultSet.getBigDecimal(2));
        }
      }
    }
    return balances;
  }
}
