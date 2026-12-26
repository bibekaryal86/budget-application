package budget.application.common;

import io.github.bibekaryal86.shdsvc.helpers.CommonUtilities;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

public class Constants {
  private Constants() {}

  public static final boolean IS_PRODUCTION;

  public static final String ENV_SERVER_PORT = "PORT";
  public static final String ENV_TIME_ZONE = "TZ";
  public static final String SPRING_PROFILES_ACTIVE = "SPRING_PROFILES_ACTIVE";
  public static final String ENV_SELF_USERNAME = "SELF_USERNAME";
  public static final String ENV_SELF_PASSWORD = "SELF_PASSWORD";
  public static final String ENV_DB_HOST_PROD = "DB_HOST_PROD";
  public static final String ENV_DB_NAME_PROD = "DB_NAME_PROD";
  public static final String ENV_DB_USERNAME_PROD = "DB_USERNAME_PROD";
  public static final String ENV_DB_PASSWORD_PROD = "DB_PASSWORD_PROD";
  public static final String ENV_DB_SCHEMA_PROD = "DB_SCHEMA_PROD";
  public static final String ENV_DB_HOST_SANDBOX = "DB_HOST_SANDBOX";
  public static final String ENV_DB_NAME_SANDBOX = "DB_NAME_SANDBOX";
  public static final String ENV_DB_USERNAME_SANDBOX = "DB_USERNAME_SANDBOX";
  public static final String ENV_DB_PASSWORD_SANDBOX = "DB_PASSWORD_SANDBOX";
  public static final String ENV_DB_SCHEMA_SANDBOX = "DB_SCHEMA_SANDBOX";
  public static final String ENV_EMAIL_API_URL = "EMAIL_API_URL";
  public static final String ENV_EMAIL_API_USERNAME = "EMAIL_API_USR";
  public static final String ENV_EMAIL_API_PASSWORD = "EMAIL_API_PWD";
  public static final String ENV_RECON_EMAIL_TO = "RECON_EMAIL_TO";
  public static final String ENV_PROXY_HEADERS = "PROXY_HEADERS";
  public static final String ENV_AUTH_PROXY_URL = "AUTH_PROXY_URL";
  public static final List<String> ENV_KEY_NAMES =
      List.of(
          ENV_SERVER_PORT,
          ENV_TIME_ZONE,
          SPRING_PROFILES_ACTIVE,
          ENV_SELF_USERNAME,
          ENV_SELF_PASSWORD,
          ENV_EMAIL_API_URL,
          ENV_EMAIL_API_USERNAME,
          ENV_EMAIL_API_PASSWORD,
          ENV_RECON_EMAIL_TO,
          ENV_PROXY_HEADERS,
          ENV_AUTH_PROXY_URL);
  public static final List<String> ENV_KEY_NAMES_PROD =
      List.of(
          ENV_DB_HOST_PROD,
          ENV_DB_NAME_PROD,
          ENV_DB_USERNAME_PROD,
          ENV_DB_PASSWORD_PROD,
          ENV_DB_SCHEMA_PROD);
  public static final List<String> ENV_KEY_NAMES_SANDBOX =
      List.of(
          ENV_DB_HOST_SANDBOX,
          ENV_DB_NAME_SANDBOX,
          ENV_DB_USERNAME_SANDBOX,
          ENV_DB_PASSWORD_SANDBOX,
          ENV_DB_SCHEMA_SANDBOX);

  public static final String HEADER_X_AUTH_APPID = "x-auth-appid";

  public static final String THIS_APP_NAME = "petssvc";
  public static final String ENV_PORT_DEFAULT = "7201";
  public static final String ENV_TIME_ZONE_DEFAULT = "America/Denver";
  public static final String PRODUCTION_ENV = "production";
  public static final String TESTING_ENV = "test_mode";

  public static final int BOSS_GROUP_THREADS = 1;
  public static final int WORKER_GROUP_THREADS = 8;
  public static final int CONNECT_TIMEOUT_MILLIS = 5000; // 5 seconds
  public static final int MAX_CONTENT_LENGTH = 1048576; // 1MB
  public static final String CONTENT_LENGTH_DEFAULT = "0";

  public static final List<String> ASSET_ACCOUNT_TYPES = List.of("CASH", "CHECKING", "SAVINGS");
  public static final List<String> DEBT_ACCOUNT_TYPES = List.of("CREDIT", "LOAN");
  public static final List<String> INVEST_ACCOUNT_TYPES = List.of("INVESTMENT", "OTHER");
  public static final List<String> ACCOUNT_TYPES =
      Stream.of(ASSET_ACCOUNT_TYPES, DEBT_ACCOUNT_TYPES, INVEST_ACCOUNT_TYPES)
          .flatMap(List::stream)
          .toList();
  public static final List<String> ACCOUNT_STATUSES = List.of("ACTIVE", "INACTIVE");

  public static final String CATEGORY_TYPE_INCOME_NAME = "INCOME";
  public static final String CATEGORY_TYPE_SAVINGS_NAME = "SAVINGS";
  public static final String CATEGORY_TYPE_TRANSFER_NAME = "TRANSFER";
  public static final String CATEGORY_TRANSFER_IN = "TRANSFER IN";
  public static final String CATEGORY_TRANSFER_OUT = "TRANSFER OUT";
  public static final List<String> NO_EXPENSE_CATEGORY_TYPES =
      List.of(CATEGORY_TYPE_INCOME_NAME, CATEGORY_TYPE_SAVINGS_NAME, CATEGORY_TYPE_TRANSFER_NAME);

  public static final int DEFAULT_PAGE_NUMBER = 1;
  public static final int DEFAULT_PER_PAGE = 100;

  // the client sends totalMonths=12 when only a year is selected (no month)
  public static final int INSIGHTS_YEARLY_TOTAL_MONTHS = 12;
  public static final int INSIGHTS_YEARLY_TOTAL_YEARS = 5;

  static {
    IS_PRODUCTION =
        Objects.equals(
            CommonUtilities.getSystemEnvProperty(SPRING_PROFILES_ACTIVE), PRODUCTION_ENV);
  }
}
