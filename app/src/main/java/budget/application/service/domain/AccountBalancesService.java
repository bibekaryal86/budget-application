package budget.application.service.domain;

import budget.application.common.Constants;
import budget.application.db.dao.AccountBalancesDao;
import budget.application.db.dao.AccountDao;
import budget.application.db.dao.DaoFactory;
import budget.application.db.util.DaoUtils;
import budget.application.db.util.TransactionManager;
import budget.application.model.dto.AccountResponse;
import budget.application.model.dto.InsightsResponse;
import budget.application.model.dto.RequestParams;
import budget.application.model.entity.Account;
import budget.application.model.entity.AccountBalances;
import budget.application.service.util.ResponseUtils;
import io.github.bibekaryal86.shdsvc.dtos.ResponseMetadata;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class AccountBalancesService {
  private static final Logger log = LoggerFactory.getLogger(AccountBalancesService.class);

  private final TransactionManager transactionManager;
  private final DaoFactory<AccountBalancesDao> accountBalancesDaoFactory;
  private final DaoFactory<AccountDao> accountDaoFactory;

  public AccountBalancesService(
      DataSource dataSource,
      DaoFactory<AccountBalancesDao> accountBalancesDaoFactory,
      DaoFactory<AccountDao> accountDaoFactory) {
    this.transactionManager = new TransactionManager(dataSource);
    this.accountBalancesDaoFactory = accountBalancesDaoFactory;
    this.accountDaoFactory = accountDaoFactory;
  }

  public void createAccountBalances() throws SQLException {
    log.debug("Create Account Balances: YearMonth={}", LocalDate.now());
    transactionManager.executeVoid(transactionContext -> {
      AccountDao accountDao = accountDaoFactory.create(transactionContext.connection());
      List<Account> accounts = accountDao.readNoEx(List.of());
      List<AccountBalances> accountBalances =
          accounts.stream()
              .map(account ->
                  new AccountBalances(
                      null,
                      account.id(),
                      LocalDate.now().withDayOfMonth(1),
                      account.accountBalance(),
                      "",
                      null,
                      null))
              .toList();

      AccountBalancesDao accountBalancesDao =
          accountBalancesDaoFactory.create(transactionContext.connection());
      accountBalancesDao.createAccountBalances(accountBalances);
      log.debug("Created [{}] Account Balances", accountBalances.size());
    });
  }

  public void createAccountBalances(List<AccountBalances> accountBalances) throws SQLException {
    log.debug("Create Account Balances: AccountBalances={}", accountBalances);
    transactionManager.executeVoid(transactionContext -> {
      AccountBalancesDao accountBalancesDao =
          accountBalancesDaoFactory.create(transactionContext.connection());
      accountBalancesDao.createAccountBalances(accountBalances);
      log.debug("Created [{}] Account Balances", accountBalances.size());
    });
  }

  public InsightsResponse.AccountSummaries readAccountBalances(
      RequestParams.AccountSummaryParams requestParams) throws SQLException {
    log.debug("Read Account Balances: RequestParams=[{}]", requestParams);
    boolean isYearly = DaoUtils.isYearly(requestParams.totalMonths());
    LocalDate beginDate;
    LocalDate endDate;
    if (isYearly) {
      // last completed years up to the selected year, the current year uses the current balance
      int endYear = Math.min(requestParams.endDate().getYear(), LocalDate.now().getYear() - 1);
      beginDate = LocalDate.of(endYear - Constants.INSIGHTS_YEARLY_TOTAL_YEARS + 1, 1, 1);
      endDate = LocalDate.of(endYear, 12, 31);
    } else {
      beginDate = requestParams.beginDate().minusMonths(requestParams.totalMonths());
      endDate = requestParams.endDate();
    }
    List<UUID> accountIds = requestParams.accountIds();

    List<InsightsResponse.AccountSummary> accountBalanceSummaries =
        transactionManager.execute(transactionContext -> {
          AccountBalancesDao accountBalancesDao =
              accountBalancesDaoFactory.create(transactionContext.connection());

          // get current month data
          AccountDao accountDao = accountDaoFactory.create(transactionContext.connection());
          List<Account> accounts = accountDao.read(accountIds);
          AccountResponse accountResponse =
              ResponseUtils.getAccountResponse(
                  accounts, Map.of(), ResponseMetadata.emptyResponseMetadata());
          InsightsResponse.AccountSummary currentMonth =
              new InsightsResponse.AccountSummary(
                  DaoUtils.getPeriodLabel(LocalDate.now(), isYearly),
                  Map.of(),
                  accountResponse.data());

          List<InsightsResponse.AccountSummary> accountSummaries =
              accountBalancesDao.readAccountBalances(beginDate, endDate, accountIds, isYearly);

          // Replace the DAO's current month data with the current account data.
          // If the DAO did not return the current month, add it to the end.
          boolean currentMonthReplaced = false;

          for (int i = 0; i < accountSummaries.size(); i++) {
            if (accountSummaries.get(i).yearMonth().equals(currentMonth.yearMonth())) {
              accountSummaries.set(i, currentMonth);
              currentMonthReplaced = true;
              break;
            }
          }

          if (!currentMonthReplaced) {
            accountSummaries.addLast(currentMonth);
          }

          return accountSummaries;
        });

    return new InsightsResponse.AccountSummaries(
        calculateNetWorth(accountBalanceSummaries), ResponseMetadata.emptyResponseMetadata());
  }

  public Map<UUID, Boolean> checkAccountBalanceExists(List<UUID> accountIds) throws SQLException {
    log.debug("Check Account Balance Exists: AccountIds={}", accountIds);
    return transactionManager.execute(transactionContext -> {
      AccountBalancesDao accountBalancesDao =
          accountBalancesDaoFactory.create(transactionContext.connection());
      return accountBalancesDao.readAccountBalancesExist(accountIds);
    });
  }

  public void adjustAccountBalances(
      LocalDate yearMonth, String notes, Map<UUID, BigDecimal> accountBalanceChanges)
      throws SQLException {
    log.debug(
        "Adjust Account Balances: YearMonth=[{}], Notes=[{}], AccountBalanceChanges={}",
        yearMonth,
        notes,
        accountBalanceChanges);
    transactionManager.executeVoid(transactionContext -> {
      AccountBalancesDao accountBalancesDao =
          accountBalancesDaoFactory.create(transactionContext.connection());
      int rowsUpdated =
          accountBalancesDao.adjustAccountBalances(yearMonth, notes, accountBalanceChanges);
      log.debug("Adjusted [{}] Account Balances", rowsUpdated);
    });
  }

  private List<InsightsResponse.AccountSummary> calculateNetWorth(
      List<InsightsResponse.AccountSummary> accountSummaries) {
    return accountSummaries.stream()
        .map(summary ->
            InsightsResponse.AccountSummary.withNetWorth(summary.yearMonth(), summary.accounts()))
        .toList();
  }
}
