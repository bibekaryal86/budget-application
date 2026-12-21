package budget.application.server.util;

public interface TokenValidator {
  boolean validate(String token, int appId);
}
