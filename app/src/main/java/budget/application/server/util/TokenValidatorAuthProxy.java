package budget.application.server.util;

import budget.application.common.Constants;
import com.fasterxml.jackson.core.type.TypeReference;
import io.github.bibekaryal86.shdsvc.Connector;
import io.github.bibekaryal86.shdsvc.dtos.AuthToken;
import io.github.bibekaryal86.shdsvc.dtos.Enums;
import io.github.bibekaryal86.shdsvc.dtos.HttpResponse;
import io.github.bibekaryal86.shdsvc.helpers.CommonUtilities;

public class TokenValidatorAuthProxy implements TokenValidator {

  @Override
  public boolean validate(String token, int appId) {
    final String VALIDATE_TOKEN_API =
        CommonUtilities.getSystemEnvProperty(Constants.ENV_AUTH_PROXY_URL)
            + "/v1/sso/%s/validate/token";
    final String validateTokenApiUrl = String.format(VALIDATE_TOKEN_API, appId);
    HttpResponse<AuthToken> authTokenHttpResponse =
        Connector.sendRequest(
            validateTokenApiUrl,
            Enums.HttpMethod.GET,
            new TypeReference<AuthToken>() {},
            token,
            null,
            null);
    return authTokenHttpResponse.statusCode() == 200;
  }
}
