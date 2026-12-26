package budget.application.event;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import budget.application.common.Constants;
import budget.application.model.dto.AccountResponse;
import budget.application.model.dto.CategoryResponse;
import budget.application.model.dto.CategoryTypeResponse;
import budget.application.model.dto.TransactionItemResponse;
import budget.application.model.dto.TransactionResponse;
import budget.application.model.entity.AccountBalances;
import budget.application.service.domain.AccountBalancesService;
import budget.application.service.domain.AccountService;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

public class AccountBalanceSubscriberUnitTest {
  private static final LocalDate THIS_MONTH = LocalDate.now().withDayOfMonth(1);
  private static final LocalDate LAST_MONTH = THIS_MONTH.minusMonths(1);

  private static final CategoryResponse.Category INCOME =
      category(Constants.CATEGORY_TYPE_INCOME_NAME, "SALARY");
  private static final CategoryResponse.Category EXPENSE = category("FOOD", "GROCERIES");
  private static final CategoryResponse.Category TRANSFER_IN =
      category(Constants.CATEGORY_TYPE_TRANSFER_NAME, Constants.CATEGORY_TRANSFER_IN);
  private static final CategoryResponse.Category TRANSFER_OUT =
      category(Constants.CATEGORY_TYPE_TRANSFER_NAME, Constants.CATEGORY_TRANSFER_OUT);

  // the current balance is 1000.00 in all accounts
  private final AccountResponse.Account checking = account("CHECKING");
  private final AccountResponse.Account credit = account("CREDIT");

  private AccountService accountService;
  private AccountBalancesService accountBalancesService;
  private AccountBalanceSubscriber subscriber;

  @BeforeEach
  void setup() throws SQLException {
    accountService = mock(AccountService.class);
    accountBalancesService = mock(AccountBalancesService.class);
    when(accountBalancesService.checkAccountBalanceExists(anyList()))
        .thenReturn(Map.of(checking.id(), true, credit.id(), true));
    subscriber = new AccountBalanceSubscriber(accountService, accountBalancesService);
  }

  @Test
  void testBalanceDirectionByAccountAndCategory() throws Exception {
    for (String type : List.of("CASH", "CHECKING", "SAVINGS", "INVESTMENT", "OTHER")) {
      assertCreateAndDelete(type, INCOME, "1100.00", "900.00");
      assertCreateAndDelete(type, TRANSFER_IN, "1100.00", "900.00");
      assertCreateAndDelete(type, EXPENSE, "900.00", "1100.00");
      assertCreateAndDelete(type, TRANSFER_OUT, "900.00", "1100.00");
    }
    for (String type : List.of("CREDIT", "LOAN")) {
      assertCreateAndDelete(type, INCOME, "900.00", "1100.00");
      assertCreateAndDelete(type, TRANSFER_IN, "900.00", "1100.00");
      assertCreateAndDelete(type, EXPENSE, "1100.00", "900.00");
      assertCreateAndDelete(type, TRANSFER_OUT, "1100.00", "900.00");
    }
  }

  @Test
  void testItemsOfSameAccountAreCombined() throws Exception {
    subscriber.onEvent(
        create(
            transaction(
                LAST_MONTH, item(checking, EXPENSE, "30.00"), item(checking, EXPENSE, "20.00"))));

    verify(accountService)
        .updateAccountBalances("test", Map.of(checking.id(), new BigDecimal("950.00")));
    verify(accountBalancesService)
        .adjustAccountBalances(
            eq(LAST_MONTH), anyString(), eq(Map.of(checking.id(), new BigDecimal("-50.00"))));
  }

  @Test
  void testCurrentMonthDoesNotAdjustSavedBalances() throws Exception {
    TransactionResponse.Transaction transaction =
        transaction(THIS_MONTH, item(checking, EXPENSE, "50.00"));

    subscriber.onEvent(create(transaction));
    subscriber.onEvent(update(transaction, transaction));
    subscriber.onEvent(delete(transaction));

    verify(accountBalancesService, never()).adjustAccountBalances(any(), any(), anyMap());
  }

  @Test
  void testUpdateReversesOldVersionAndAppliesNewVersion() throws Exception {
    LocalDate twoMonthsAgo = THIS_MONTH.minusMonths(2);
    TransactionResponse.Transaction before =
        transaction(twoMonthsAgo, item(checking, EXPENSE, "50.00"));
    TransactionResponse.Transaction after = transaction(LAST_MONTH, item(credit, EXPENSE, "30.00"));

    subscriber.onEvent(update(before, after));

    verify(accountService)
        .updateAccountBalances(
            "test",
            Map.of(
                checking.id(), new BigDecimal("1050.00"),
                credit.id(), new BigDecimal("1030.00")));
    InOrder inOrder = inOrder(accountBalancesService);
    inOrder
        .verify(accountBalancesService)
        .adjustAccountBalances(
            twoMonthsAgo, before.id().toString(), Map.of(checking.id(), new BigDecimal("50.00")));
    inOrder
        .verify(accountBalancesService)
        .adjustAccountBalances(
            LAST_MONTH, after.id().toString(), Map.of(credit.id(), new BigDecimal("30.00")));
  }

  @Test
  void testDeleteMultipleAdjustsEachMonth() throws Exception {
    LocalDate twoMonthsAgo = THIS_MONTH.minusMonths(2);
    TransactionResponse.Transaction first =
        transaction(LAST_MONTH, item(checking, EXPENSE, "10.00"));
    TransactionResponse.Transaction second =
        transaction(twoMonthsAgo, item(checking, INCOME, "40.00"));

    subscriber.onEvent(delete(first, second));

    verify(accountService)
        .updateAccountBalances("test", Map.of(checking.id(), new BigDecimal("970.00")));
    verify(accountBalancesService)
        .adjustAccountBalances(
            LAST_MONTH, first.id().toString(), Map.of(checking.id(), new BigDecimal("10.00")));
    verify(accountBalancesService)
        .adjustAccountBalances(
            twoMonthsAgo, second.id().toString(), Map.of(checking.id(), new BigDecimal("-40.00")));
  }

  @Test
  void testFirstTransactionIsSavedAsOpeningBalanceOfMonthBefore() throws Exception {
    when(accountBalancesService.checkAccountBalanceExists(anyList()))
        .thenReturn(Map.of(checking.id(), false, credit.id(), true));

    subscriber.onEvent(
        create(
            transaction(
                THIS_MONTH, item(checking, INCOME, "100.00"), item(credit, INCOME, "100.00"))));

    @SuppressWarnings("unchecked")
    ArgumentCaptor<List<AccountBalances>> captor = ArgumentCaptor.forClass(List.class);
    verify(accountBalancesService).createAccountBalances(captor.capture());
    // only for the account without saved balances
    Assertions.assertEquals(1, captor.getValue().size());
    AccountBalances created = captor.getValue().getFirst();
    Assertions.assertEquals(checking.id(), created.accountId());
    Assertions.assertEquals(LAST_MONTH, created.yearMonth());
    Assertions.assertEquals(new BigDecimal("1100.00"), created.accountBalance());
  }

  @Test
  void testOpeningBalanceIsNotCreatedWhenBalancesExist() throws Exception {
    subscriber.onEvent(create(transaction(THIS_MONTH, item(checking, INCOME, "100.00"))));
    verify(accountBalancesService, never()).createAccountBalances(anyList());
  }

  @Test
  void testFailuresAreNotThrown() throws Exception {
    // unknown account type
    TransactionEvent unknownType =
        create(transaction(LAST_MONTH, item(account("UNKNOWN"), EXPENSE, "10.00")));
    Assertions.assertDoesNotThrow(() -> subscriber.onEvent(unknownType));
    verifyNoInteractions(accountService);

    // saved balances are not changed when the current balance could not be updated
    doThrow(new SQLException("test"))
        .when(accountService)
        .updateAccountBalances(anyString(), anyMap());
    TransactionResponse.Transaction transaction =
        transaction(LAST_MONTH, item(checking, EXPENSE, "10.00"));
    for (TransactionEvent event :
        List.of(create(transaction), update(transaction, transaction), delete(transaction))) {
      Assertions.assertDoesNotThrow(() -> subscriber.onEvent(event));
    }
    verify(accountBalancesService, never()).adjustAccountBalances(any(), any(), anyMap());
  }

  private void assertCreateAndDelete(
      String accountType,
      CategoryResponse.Category category,
      String balanceAfterCreate,
      String balanceAfterDelete)
      throws SQLException {
    AccountResponse.Account account = account(accountType);
    TransactionResponse.Transaction transaction =
        transaction(THIS_MONTH, item(account, category, "100.00"));

    subscriber.onEvent(create(transaction));
    verify(accountService)
        .updateAccountBalances("test", Map.of(account.id(), new BigDecimal(balanceAfterCreate)));
    subscriber.onEvent(delete(transaction));
    verify(accountService)
        .updateAccountBalances("test", Map.of(account.id(), new BigDecimal(balanceAfterDelete)));
  }

  private static CategoryResponse.Category category(String type, String name) {
    return new CategoryResponse.Category(
        UUID.randomUUID(), new CategoryTypeResponse.CategoryType(UUID.randomUUID(), type), name);
  }

  private static AccountResponse.Account account(String type) {
    return new AccountResponse.Account(
        UUID.randomUUID(), type, type, "BANK", new BigDecimal("1000.00"), "ACTIVE", List.of());
  }

  private static TransactionItemResponse.TransactionItem item(
      AccountResponse.Account account, CategoryResponse.Category category, String amount) {
    return new TransactionItemResponse.TransactionItem(
        UUID.randomUUID(), null, category, account, new BigDecimal(amount), List.of(), "");
  }

  private static TransactionResponse.Transaction transaction(
      LocalDate yearMonth, TransactionItemResponse.TransactionItem... items) {
    return new TransactionResponse.Transaction(
        UUID.randomUUID(),
        yearMonth.withDayOfMonth(15).atTime(10, 0),
        "MERCHANT",
        null,
        List.of(items));
  }

  private static TransactionEvent create(TransactionResponse.Transaction transaction) {
    return new TransactionEvent(
        "test", TransactionEvent.Type.CREATE, List.of(transaction), List.of());
  }

  private static TransactionEvent update(
      TransactionResponse.Transaction before, TransactionResponse.Transaction after) {
    return new TransactionEvent(
        "test", TransactionEvent.Type.UPDATE, List.of(after), List.of(before));
  }

  private static TransactionEvent delete(TransactionResponse.Transaction... transactions) {
    return new TransactionEvent(
        "test", TransactionEvent.Type.DELETE, List.of(), List.of(transactions));
  }
}
