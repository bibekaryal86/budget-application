package budget.application.event;

import budget.application.common.Constants;
import budget.application.common.Exceptions;
import budget.application.model.dto.AccountResponse;
import budget.application.model.dto.CategoryResponse;
import budget.application.model.dto.TransactionItemResponse;
import budget.application.model.dto.TransactionResponse;
import budget.application.model.entity.AccountBalances;
import budget.application.service.domain.AccountBalancesService;
import budget.application.service.domain.AccountService;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class AccountBalanceSubscriber implements TransactionEventSubscriber {
  private static final Logger log = LoggerFactory.getLogger(AccountBalanceSubscriber.class);

  public enum AccountType {
    ASSET,
    DEBT
  }

  private final AccountService accountService;
  private final AccountBalancesService accountBalancesService;

  public AccountBalanceSubscriber(
      AccountService accountService, AccountBalancesService accountBalancesService) {
    this.accountService = accountService;
    this.accountBalancesService = accountBalancesService;
  }

  @Override
  public void onEvent(TransactionEvent event) {
    log.info("Transaction event: [{}]", event);
    switch (event.eventType()) {
      case TransactionEvent.Type.CREATE -> updateAccountBalanceOnCreate(event);
      case TransactionEvent.Type.UPDATE -> updateAccountBalanceOnUpdate(event);
      case TransactionEvent.Type.DELETE -> updateAccountBalanceOnDelete(event);
    }
  }

  private AccountType getPositiveNegativeAccountType(String accountType) {
    if (Constants.ASSET_ACCOUNT_TYPES.contains(accountType)
        || Constants.INVEST_ACCOUNT_TYPES.contains(accountType)) {
      return AccountType.ASSET;
    } else if (Constants.DEBT_ACCOUNT_TYPES.contains(accountType)) {
      return AccountType.DEBT;
    } else {
      throw new Exceptions.NotFoundException("Account", "Type");
    }
  }

  private boolean isIncomeTransaction(CategoryResponse.Category category) {
    return Constants.CATEGORY_TYPE_INCOME_NAME.equals(category.categoryType().name());
  }

  private boolean isTransferInTransaction(CategoryResponse.Category category) {
    return Constants.CATEGORY_TYPE_TRANSFER_NAME.equals(category.categoryType().name())
        && Constants.CATEGORY_TRANSFER_IN.equalsIgnoreCase(category.name());
  }

  private boolean isTransferOutTransaction(CategoryResponse.Category category) {
    return Constants.CATEGORY_TYPE_TRANSFER_NAME.equals(category.categoryType().name())
        && Constants.CATEGORY_TRANSFER_OUT.equalsIgnoreCase(category.name());
  }

  private boolean isExpenseTransaction(CategoryResponse.Category category) {
    return !isIncomeTransaction(category)
        && !isTransferInTransaction(category)
        && !isTransferOutTransaction(category);
  }

  private BigDecimal calculateNewAccountBalance(
      TransactionEvent.Type eventType,
      CategoryResponse.Category category,
      AccountType accountType,
      BigDecimal accountBalance,
      BigDecimal transactionAmount) {
    boolean isIncomeTransaction = isIncomeTransaction(category);
    boolean isTransferInTransaction = isTransferInTransaction(category);
    boolean isTransferOutTransaction = isTransferOutTransaction(category);
    boolean isExpenseTransaction = isExpenseTransaction(category);

    BigDecimal delta = BigDecimal.ZERO;

    switch (accountType) {
      case AccountType.ASSET:
        if (isIncomeTransaction || isTransferInTransaction) {
          delta = transactionAmount;
        } else if (isExpenseTransaction || isTransferOutTransaction) {
          delta = transactionAmount.negate();
        }
        break;
      case AccountType.DEBT:
        if (isIncomeTransaction || isTransferInTransaction) {
          delta = transactionAmount.negate();
        } else if (isExpenseTransaction || isTransferOutTransaction) {
          delta = transactionAmount;
        }
        break;
    }

    if (eventType == TransactionEvent.Type.DELETE) {
      delta = delta.negate();
    }

    return accountBalance.add(delta);
  }

  private void processAccountBalanceUpdates(
      String mdcRequestId,
      TransactionEvent.Type eventType,
      List<TransactionItemResponse.TransactionItem> transactionItems,
      Map<UUID, BigDecimal> accountBalanceUpdates) {
    log.info(
        "[{}] Process account balance updates: EventType=[{}], TransactionItems={}",
        mdcRequestId,
        eventType,
        transactionItems);

    for (TransactionItemResponse.TransactionItem transactionItem : transactionItems) {
      AccountResponse.Account account = transactionItem.account();
      CategoryResponse.Category category = transactionItem.category();
      BigDecimal transactionAmount = transactionItem.amount();
      AccountType accountType = getPositiveNegativeAccountType(account.accountType());

      BigDecimal currentAccountBalance = accountBalanceUpdates.getOrDefault(account.id(), null);
      if (currentAccountBalance == null) {
        currentAccountBalance = account.accountBalance();
      }
      BigDecimal newAccountBalance =
          calculateNewAccountBalance(
              eventType, category, accountType, currentAccountBalance, transactionAmount);

      accountBalanceUpdates.put(account.id(), newAccountBalance);
    }
  }

  private void updateAccountBalanceOnCreate(TransactionEvent event) {
    try {
      Map<UUID, BigDecimal> accountBalanceUpdates = new HashMap<>();

      List<TransactionItemResponse.TransactionItem> transactionItems =
          event.transactionResponse().getFirst().items();
      processAccountBalanceUpdates(
          event.mdcRequestId(), event.eventType(), transactionItems, accountBalanceUpdates);

      accountService.updateAccountBalances(event.mdcRequestId(), accountBalanceUpdates);

      // create first account balances if needed for accounts that are created new
      createFirstAccountBalances(event.transactionResponse().getFirst(), accountBalanceUpdates);
      // check and update account balances for previous months if needed
      updatePreviousAccountBalances(TransactionEvent.Type.CREATE, event.transactionResponse());
    } catch (Exception e) {
      log.error(
          "Error updating account balance for transaction create: TransactionEvent=[{}]", event, e);
    }
  }

  private void updateAccountBalanceOnUpdate(TransactionEvent event) {
    try {
      Map<UUID, BigDecimal> accountBalanceUpdates = new HashMap<>();

      // update account balance from before update transaction
      List<TransactionItemResponse.TransactionItem> transactionItems =
          event.transactionResponseBeforeUpdate().stream()
              .map(TransactionResponse.Transaction::items)
              .flatMap(List::stream)
              .toList();
      processAccountBalanceUpdates(
          event.mdcRequestId(),
          TransactionEvent.Type.DELETE,
          transactionItems,
          accountBalanceUpdates);

      // update account balance from after update transaction
      transactionItems =
          event.transactionResponse().stream()
              .map(TransactionResponse.Transaction::items)
              .flatMap(List::stream)
              .toList();
      processAccountBalanceUpdates(
          event.mdcRequestId(),
          TransactionEvent.Type.CREATE,
          transactionItems,
          accountBalanceUpdates);

      accountService.updateAccountBalances(event.mdcRequestId(), accountBalanceUpdates);

      // remove the old version from its month, then add the new version to its month
      updatePreviousAccountBalances(
          TransactionEvent.Type.DELETE, event.transactionResponseBeforeUpdate());
      updatePreviousAccountBalances(TransactionEvent.Type.CREATE, event.transactionResponse());
    } catch (Exception e) {
      log.error(
          "Error updating account balance for transaction update: TransactionEvent=[{}]", event, e);
    }
  }

  private void updateAccountBalanceOnDelete(TransactionEvent event) {
    try {
      Map<UUID, BigDecimal> accountBalanceUpdates = new HashMap<>();

      List<TransactionItemResponse.TransactionItem> transactionItems =
          event.transactionResponseBeforeUpdate().stream()
              .map(TransactionResponse.Transaction::items)
              .flatMap(List::stream)
              .toList();
      processAccountBalanceUpdates(
          event.mdcRequestId(), event.eventType(), transactionItems, accountBalanceUpdates);

      accountService.updateAccountBalances(event.mdcRequestId(), accountBalanceUpdates);

      updatePreviousAccountBalances(
          TransactionEvent.Type.DELETE, event.transactionResponseBeforeUpdate());
    } catch (Exception e) {
      log.error(
          "Error updating account balance for transaction delete: TransactionEvent=[{}]", event, e);
    }
  }

  private void updatePreviousAccountBalances(
      TransactionEvent.Type eventType, List<TransactionResponse.Transaction> transactions) {
    for (TransactionResponse.Transaction transaction : transactions) {
      updatePreviousAccountBalances(eventType, transaction);
    }
  }

  private void updatePreviousAccountBalances(
      TransactionEvent.Type eventType, TransactionResponse.Transaction transaction) {
    try {
      boolean isCurrentMonthEvent = isCurrentMonthTransactionEvent(transaction.txnDate());
      log.debug(
          "Update previous account balances: EventType=[{}], Transaction=[{}], IsCurrentMonthEvent=[{}]",
          eventType,
          transaction,
          isCurrentMonthEvent);

      if (isCurrentMonthEvent) {
        return;
      }

      LocalDate yearMonth = transaction.txnDate().toLocalDate().withDayOfMonth(1);
      accountBalancesService.adjustAccountBalances(
          yearMonth,
          transaction.id().toString(),
          calculateAccountBalanceChanges(eventType, transaction.items()));
    } catch (Exception e) {
      log.error("Error updated previous account balances: Transaction=[{}],", transaction, e);
    }
  }

  private Map<UUID, BigDecimal> calculateAccountBalanceChanges(
      TransactionEvent.Type eventType,
      List<TransactionItemResponse.TransactionItem> transactionItems) {
    Map<UUID, BigDecimal> accountBalanceChanges = new HashMap<>();
    for (TransactionItemResponse.TransactionItem transactionItem : transactionItems) {
      AccountResponse.Account account = transactionItem.account();
      BigDecimal balanceChange =
          calculateNewAccountBalance(
              eventType,
              transactionItem.category(),
              getPositiveNegativeAccountType(account.accountType()),
              BigDecimal.ZERO,
              transactionItem.amount());
      accountBalanceChanges.merge(account.id(), balanceChange, BigDecimal::add);
    }
    return accountBalanceChanges;
  }

  private void createFirstAccountBalances(
      TransactionResponse.Transaction transaction, Map<UUID, BigDecimal> accountBalanceUpdates)
      throws SQLException {
    log.debug(
        "Create first account balances: Transaction=[{}], AccountBalanceUpdates={}",
        transaction,
        accountBalanceUpdates);
    LocalDate yearMonth = transaction.txnDate().toLocalDate().minusMonths(1).withDayOfMonth(1);
    Map<UUID, Boolean> accountBalanceExist =
        accountBalancesService.checkAccountBalanceExists(
            accountBalanceUpdates.keySet().stream().toList());

    List<AccountBalances> accountBalancesToCreate = new ArrayList<>();
    for (UUID accountId : accountBalanceUpdates.keySet()) {
      Boolean accountBalanceExistForAccount = accountBalanceExist.get(accountId);
      if (accountBalanceExistForAccount == null || !accountBalanceExistForAccount) {
        accountBalancesToCreate.add(
            new AccountBalances(
                null, accountId, yearMonth, accountBalanceUpdates.get(accountId), "", null, null));
      }
    }

    if (accountBalancesToCreate.isEmpty()) {
      log.debug("No account balances to create...");
    } else {
      accountBalancesService.createAccountBalances(accountBalancesToCreate);
    }
  }

  private boolean isCurrentMonthTransactionEvent(LocalDateTime date) {
    return YearMonth.from(date).equals(YearMonth.now());
  }
}
