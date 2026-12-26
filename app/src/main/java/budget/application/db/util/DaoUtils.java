package budget.application.db.util;

import budget.application.common.Constants;
import java.sql.Array;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

public class DaoUtils {

  public static void bindParams(PreparedStatement stmt, List<?> params, boolean isSelect)
      throws SQLException {
    for (int i = 0; i < params.size(); i++) {
      Object param = params.get(i);
      int idx = i + 1;

      switch (param) {
        case null -> {
          stmt.setNull(idx, Types.NULL);
          continue;
        }
        case String s -> {
          stmt.setString(idx, updateString(s));
          continue;
        }
        case Array array -> {
          stmt.setArray(idx, array);
          continue;
        }
        case List<?> list -> {
          if (list.isEmpty()) {
            if (isSelect) {
              stmt.setNull(idx, Types.NULL);
            } else {
              stmt.setArray(idx, stmt.getConnection().createArrayOf("text", new String[0]));
            }
            continue;
          }

          Object first = list.getFirst();

          if (first instanceof UUID) {
            UUID[] arr = list.toArray(UUID[]::new);
            stmt.setArray(idx, stmt.getConnection().createArrayOf("UUID", arr));
            continue;
          }

          if (first instanceof Integer) {
            Integer[] arr = list.toArray(Integer[]::new);
            stmt.setArray(idx, stmt.getConnection().createArrayOf("INTEGER", arr));
            continue;
          }

          if (first instanceof String) {
            String[] arr = list.toArray(String[]::new);
            stmt.setArray(idx, stmt.getConnection().createArrayOf("text", updateStrings(arr)));
            continue;
          }

          String[] arr = list.stream().map(Object::toString).toArray(String[]::new);
          stmt.setArray(idx, stmt.getConnection().createArrayOf("text", arr));
          continue;
        }
        default -> {}
      }

      stmt.setObject(idx, param);
    }
  }

  public static String placeholders(int count) {
    return String.join(",", Collections.nCopies(count, "?"));
  }

  public static String getYearMonth(LocalDate date) {
    return String.format("%02d/%02d", date.getYear() % 100, date.getMonthValue());
  }

  public static boolean isYearly(int totalMonths) {
    return totalMonths == Constants.INSIGHTS_YEARLY_TOTAL_MONTHS;
  }

  public static String getPeriodLabel(LocalDate date, boolean isYearly) {
    return isYearly ? String.valueOf(date.getYear()) : getYearMonth(date);
  }

  private static String updateString(String value) {
    return value == null ? null : value.toUpperCase().trim();
  }

  private static String[] updateStrings(String[] values) {
    return values == null
        ? null
        : Arrays.stream(values).map(DaoUtils::updateString).toArray(String[]::new);
  }
}
