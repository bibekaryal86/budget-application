package budget.application.db.dao;

import budget.application.db.mapper.AccountBalancesRowMappers;
import budget.application.db.mapper.AccountRowMappers;
import budget.application.db.util.DaoUtils;
import budget.application.model.dto.AccountResponse;
import budget.application.model.dto.InsightsResponse;
import budget.application.model.entity.AccountBalances;
import io.github.bibekaryal86.shdsvc.helpers.CommonUtilities;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class AccountBalancesDao extends BaseDao<AccountBalances> {

  public AccountBalancesDao(Connection connection) {
    super(connection, new AccountBalancesRowMappers.AccountBalancesRowMapper(), null);
  }

  @Override
  protected String tableName() {
    return "account_balances";
  }

  @Override
  protected List<String> insertColumns() {
    return List.of("account_id", "year_month", "account_balance");
  }

  @Override
  protected List<Object> insertValues(AccountBalances accountBalances) {
    return List.of(
        accountBalances.accountId(), accountBalances.yearMonth(), accountBalances.accountBalance());
  }

  @Override
  protected List<String> updateColumns() {
    throw new UnsupportedOperationException("Not supported yet.");
  }

  @Override
  protected List<Object> updateValues(AccountBalances accountBalances) {
    throw new UnsupportedOperationException("Not supported yet.");
  }

  @Override
  protected UUID getId(AccountBalances accountBalances) {
    return accountBalances.id();
  }

  @Override
  protected String orderByClause() {
    return "year_month ASC";
  }

  public void createAccountBalances(List<AccountBalances> accountBalances) throws SQLException {
    for (AccountBalances accountBalance : accountBalances) {
      create(accountBalance);
    }
  }

  public List<InsightsResponse.AccountSummary> readAccountBalances(
      LocalDate beginDate, LocalDate endDate, List<UUID> accountIds, boolean isYearly)
      throws SQLException {
    log.debug(
        "Read account balances: BeginDate=[{}], EndDate=[{}], AccountIds=[{}], IsYearly=[{}]",
        beginDate,
        endDate,
        accountIds,
        isYearly);
    List<Object> params = new ArrayList<>();
    params.add(beginDate);
    params.add(endDate);

    boolean hasAccountIds = !CommonUtilities.isEmpty(accountIds);
    params.add(hasAccountIds);
    params.add(hasAccountIds ? accountIds.toArray(new UUID[0]) : null);
    // yearly uses the december balance as the year end balance
    params.add(isYearly);

    String sql =
        """
             SELECT
               ab.year_month,
               ab.account_id,
               ab.account_balance,
               a.name as account_name,
               a.account_type,
               a.bank_name as account_bank_name,
               a.status as account_status
             FROM
                 account_balances ab
                 INNER JOIN account a on ab.account_id = a.id
             WHERE
                 ab.year_month BETWEEN ? AND ? AND (? = FALSE OR ab.account_id = ANY(?))
                 AND (? = FALSE OR EXTRACT(MONTH FROM ab.year_month) = 12)
             ORDER BY ab.year_month ASC
        """;

    Map<String, InsightsResponse.AccountSummary> accountBalanceSummaryMap = new LinkedHashMap<>();
    try (PreparedStatement preparedStatement = connection.prepareStatement(sql)) {
      DaoUtils.bindParams(preparedStatement, params, Boolean.TRUE);
      try (ResultSet resultSet = preparedStatement.executeQuery()) {
        while (resultSet.next()) {
          LocalDate yearMonth = resultSet.getObject("year_month", LocalDate.class);
          String yearMonthStr = DaoUtils.getPeriodLabel(yearMonth, isYearly);

          AccountResponse.Account accountWithBalance =
              new AccountRowMappers.AccountRowMapperResponse().map(resultSet);
          accountBalanceSummaryMap
              .computeIfAbsent(
                  yearMonthStr,
                  k ->
                      new InsightsResponse.AccountSummary(
                          yearMonthStr, Map.of(), new ArrayList<>()))
              .accounts()
              .add(accountWithBalance);
        }
      }
    }
    return new ArrayList<>(accountBalanceSummaryMap.values());
  }

  public Map<UUID, List<AccountResponse.AccountBalanceHistory>> readAccountBalancesHistory(
      List<UUID> accountIds) throws SQLException {
    LocalDate currentDate = LocalDate.now();
    LocalDate beginDate = currentDate.withDayOfMonth(1).minusMonths(4);
    LocalDate endDate = currentDate.withDayOfMonth(1).plusMonths(1);

    log.debug(
        "Read account balances history: CurrentDate=[{}], BeginDate=[{}], EndDate=[{}], AccountIds=[{}]",
        currentDate,
        beginDate,
        endDate,
        accountIds);

    List<Object> params = new ArrayList<>();
    params.add(beginDate);
    params.add(endDate);

    boolean hasAccountIds = !CommonUtilities.isEmpty(accountIds);
    params.add(hasAccountIds);
    params.add(hasAccountIds ? accountIds.toArray(new UUID[0]) : null);

    String sql =
        """
            SELECT
              ab.account_id,
              ab.year_month,
              ab.account_balance
            FROM
              account_balances ab
            WHERE
              ab.year_month >= ?
              AND ab.year_month < ?
              AND (? = FALSE OR ab.account_id = ANY(?))
            ORDER BY
              ab.account_id ASC,
              ab.year_month DESC
        """;

    Map<UUID, List<AccountResponse.AccountBalanceHistory>> accountBalanceHistoryMap =
        new LinkedHashMap<>();

    try (PreparedStatement preparedStatement = connection.prepareStatement(sql)) {
      DaoUtils.bindParams(preparedStatement, params, Boolean.TRUE);

      try (ResultSet resultSet = preparedStatement.executeQuery()) {
        while (resultSet.next()) {
          UUID accountId = resultSet.getObject("account_id", UUID.class);
          LocalDate yearMonth = resultSet.getObject("year_month", LocalDate.class);
          BigDecimal balance = resultSet.getBigDecimal("account_balance");

          accountBalanceHistoryMap
              .computeIfAbsent(accountId, k -> new ArrayList<>())
              .add(
                  new AccountResponse.AccountBalanceHistory(
                      DaoUtils.getYearMonth(yearMonth), balance));
        }
      }
    }

    return accountBalanceHistoryMap;
  }

  public Map<UUID, AccountResponse.AccountBalanceHistory> readAccountBeginningBalances(
      List<UUID> accountIds) throws SQLException {

    log.debug("Read account beginning balances: AccountIds=[{}]", accountIds);

    List<Object> params = new ArrayList<>();

    boolean hasAccountIds = !CommonUtilities.isEmpty(accountIds);
    params.add(hasAccountIds);
    params.add(hasAccountIds ? accountIds.toArray(new UUID[0]) : null);

    String sql =
        """
            SELECT DISTINCT ON (ab.account_id)
              ab.account_id,
              ab.year_month,
              ab.account_balance
            FROM
              account_balances ab
            WHERE
              (? = FALSE OR ab.account_id = ANY(?))
            ORDER BY
              ab.account_id ASC,
              ab.year_month ASC
        """;

    Map<UUID, AccountResponse.AccountBalanceHistory> beginningBalanceMap = new LinkedHashMap<>();

    try (PreparedStatement preparedStatement = connection.prepareStatement(sql)) {
      DaoUtils.bindParams(preparedStatement, params, Boolean.TRUE);

      try (ResultSet resultSet = preparedStatement.executeQuery()) {
        while (resultSet.next()) {
          UUID accountId = resultSet.getObject("account_id", UUID.class);
          LocalDate yearMonth = resultSet.getObject("year_month", LocalDate.class);
          BigDecimal balance = resultSet.getBigDecimal("account_balance");

          beginningBalanceMap.put(
              accountId,
              new AccountResponse.AccountBalanceHistory(DaoUtils.getYearMonth(yearMonth), balance));
        }
      }
    }

    return beginningBalanceMap;
  }

  public Map<UUID, Boolean> readAccountBalancesExist(List<UUID> accountIds) throws SQLException {
    log.debug("Read account balances exist: AccountIds=[{}]", accountIds);

    boolean hasAccountIds = !CommonUtilities.isEmpty(accountIds);
    List<Object> params = new ArrayList<>();
    params.add(hasAccountIds);
    params.add(hasAccountIds ? accountIds.toArray(new UUID[0]) : null);

    String sql =
        """
            SELECT DISTINCT
              ab.account_id
            FROM
              account_balances ab
            WHERE
              (? = FALSE OR ab.account_id = ANY(?))
        """;

    Map<UUID, Boolean> existsMap = new LinkedHashMap<>();

    if (hasAccountIds) {
      accountIds.forEach(accountId -> existsMap.put(accountId, Boolean.FALSE));
    }

    try (PreparedStatement preparedStatement = connection.prepareStatement(sql)) {
      DaoUtils.bindParams(preparedStatement, params, Boolean.TRUE);

      try (ResultSet resultSet = preparedStatement.executeQuery()) {
        while (resultSet.next()) {
          UUID accountId = resultSet.getObject("account_id", UUID.class);
          existsMap.put(accountId, Boolean.TRUE);
        }
      }
    }

    return existsMap;
  }

  /** Adds the change to the saved balances of the given month and every later saved month. */
  public int adjustAccountBalances(
      LocalDate yearMonth, String notes, Map<UUID, BigDecimal> accountBalanceChanges)
      throws SQLException {
    String sql =
        """
            WITH data(account_id, balance_change) AS (
              SELECT * FROM UNNEST(?::uuid[], ?::numeric[]))
              UPDATE account_balances a
              SET account_balance = a.account_balance + d.balance_change,
              notes = CASE
                        WHEN a.notes IS NULL OR a.notes = '' THEN ?
                        ELSE a.notes || ', ' || ?
                      END
              FROM data d
              WHERE a.account_id = d.account_id
              AND a.year_month >= ?
        """;

    boolean originalAutoCommit = connection.getAutoCommit();
    int updatedCount = 0;

    try {
      connection.setAutoCommit(false);

      UUID[] accountIds = accountBalanceChanges.keySet().toArray(UUID[]::new);
      BigDecimal[] balanceChanges = accountBalanceChanges.values().toArray(BigDecimal[]::new);

      try (PreparedStatement preparedStatement = connection.prepareStatement(sql)) {
        preparedStatement.setArray(1, connection.createArrayOf("uuid", accountIds));
        preparedStatement.setArray(2, connection.createArrayOf("numeric", balanceChanges));
        preparedStatement.setObject(3, notes);
        preparedStatement.setObject(4, notes);
        preparedStatement.setObject(5, yearMonth);
        updatedCount = preparedStatement.executeUpdate();
      }

      connection.commit();
      return updatedCount;
    } catch (SQLException e) {
      connection.rollback();
      throw e;
    } finally {
      connection.setAutoCommit(originalAutoCommit);
    }
  }
}
