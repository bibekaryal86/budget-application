package budget.application.event;

import budget.application.IntegrationBaseTest;
import budget.application.model.dto.TransactionItemRequest;
import budget.application.model.dto.TransactionRequest;
import budget.application.model.dto.TransactionResponse;
import budget.application.server.util.ApiPaths;
import budget.application.server.util.JsonUtils;
import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

public class AccountBalanceSubscriberTest extends IntegrationBaseTest {
  private static final LocalDate THIS_MONTH = LocalDate.now().withDayOfMonth(1);

  private UUID checkingId;
  private UUID creditId;

  @BeforeEach
  void setup() throws SQLException {
    checkingId = UUID.randomUUID();
    creditId = UUID.randomUUID();
    testDataHelper.insertAccount(checkingId, "CHECKING", "BACKDATED CHECKING");
    testDataHelper.insertAccount(creditId, "CREDIT", "BACKDATED CREDIT");
    // saved balances differ from the current balance (1000.00)
    for (int monthsAgo : List.of(12, 3, 2, 1)) {
      LocalDate yearMonth = THIS_MONTH.minusMonths(monthsAgo);
      testDataHelper.insertAccountBalance(UUID.randomUUID(), checkingId, yearMonth, "500.00");
      testDataHelper.insertAccountBalance(UUID.randomUUID(), creditId, yearMonth, "200.00");
    }
  }

  @AfterEach
  void cleanup() throws SQLException {
    testDataHelper.deleteTransactionItem(List.of(TEST_ID));
    testDataHelper.deleteTransaction(List.of(TEST_ID));
    testDataHelper.deleteAccountBalance(List.of(TEST_ID));
    testDataHelper.deleteAccount(List.of(TEST_ID));
  }

  @Test
  void testBackdatedTransactionAdjustsSavedBalances() throws Exception {
    // months are ordered: 12, 3, 2 and 1 months ago
    HttpResponse<String> resp =
        httpPost(ApiPaths.TRANSACTIONS_V1, request(2, "50.00", "20.00"), Boolean.TRUE);
    Assertions.assertEquals(201, resp.statusCode());
    UUID id =
        JsonUtils.fromJson(resp.body(), TransactionResponse.class)
            .data()
            .transactions()
            .getFirst()
            .id();
    assertSavedBalances(checkingId, "500.00", "500.00", "450.00", "450.00");
    assertSavedBalances(creditId, "200.00", "200.00", "220.00", "220.00");

    // change both the month and the amounts
    resp = httpPut(ApiPaths.TRANSACTIONS_V1 + "/" + id, request(1, "30.00", "10.00"), Boolean.TRUE);
    Assertions.assertEquals(200, resp.statusCode());
    assertSavedBalances(checkingId, "500.00", "500.00", "500.00", "470.00");
    assertSavedBalances(creditId, "200.00", "200.00", "200.00", "210.00");

    resp = httpDelete(ApiPaths.TRANSACTIONS_V1 + "/" + id, Boolean.TRUE);
    Assertions.assertEquals(200, resp.statusCode());
    assertSavedBalances(checkingId, "500.00", "500.00", "500.00", "500.00");
    assertSavedBalances(creditId, "200.00", "200.00", "200.00", "200.00");
  }

  @Test
  void testSameMonthOfPreviousYearAdjustsSavedBalances() throws Exception {
    HttpResponse<String> resp =
        httpPost(ApiPaths.TRANSACTIONS_V1, request(12, "50.00", "20.00"), Boolean.TRUE);
    Assertions.assertEquals(201, resp.statusCode());
    assertSavedBalances(checkingId, "450.00", "450.00", "450.00", "450.00");
    assertSavedBalances(creditId, "220.00", "220.00", "220.00", "220.00");
  }

  private String request(int monthsAgo, String checkingAmount, String creditAmount)
      throws Exception {
    BigDecimal checking = new BigDecimal(checkingAmount);
    BigDecimal credit = new BigDecimal(creditAmount);
    return JsonUtils.toJson(
        new TransactionRequest(
            THIS_MONTH.minusMonths(monthsAgo).withDayOfMonth(15).atTime(10, 0),
            "Backdated Merchant",
            checking.add(credit),
            "",
            List.of(
                new TransactionItemRequest(null, TEST_ID, checkingId, checking, List.of(), ""),
                new TransactionItemRequest(null, TEST_ID, creditId, credit, List.of(), ""))));
  }

  // balances are updated asynchronously after the response is sent
  private void assertSavedBalances(UUID accountId, String... expected) throws Exception {
    List<String> actual = List.of();
    for (int i = 0; i < 100; i++) {
      actual = readSavedBalances(accountId);
      if (List.of(expected).equals(actual)) {
        return;
      }
      Thread.sleep(50);
    }
    Assertions.assertEquals(List.of(expected), actual);
  }

  private List<String> readSavedBalances(UUID accountId) throws SQLException {
    List<String> balances = new ArrayList<>();
    try (Connection connection = testDataSource.getConnection();
        PreparedStatement stmt =
            connection.prepareStatement(
                "SELECT account_balance FROM account_balances WHERE account_id = ? ORDER BY year_month")) {
      stmt.setObject(1, accountId);
      try (ResultSet resultSet = stmt.executeQuery()) {
        while (resultSet.next()) {
          balances.add(resultSet.getBigDecimal(1).toPlainString());
        }
      }
    }
    return balances;
  }
}
