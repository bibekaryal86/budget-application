package budget.application.server.core;

import budget.application.common.Constants;
import budget.application.server.util.ServerUtils;
import budget.application.server.util.TokenValidator;
import budget.application.server.util.TokenValidatorAuthProxy;
import io.github.bibekaryal86.shdsvc.dtos.ResponseWithMetadata;
import io.github.bibekaryal86.shdsvc.helpers.CommonUtilities;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.http.*;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ServerSecurity extends ChannelDuplexHandler {
  private static final Logger log = LoggerFactory.getLogger(ServerSecurity.class);

  private final TokenValidator tokenValidator;

  public ServerSecurity() {
    this(new TokenValidatorAuthProxy());
  }

  public ServerSecurity(TokenValidator tokenValidator) {
    this.tokenValidator = tokenValidator;
  }

  @Override
  public void channelRead(final ChannelHandlerContext channelHandlerContext, final Object object)
      throws Exception {
    if (object instanceof FullHttpRequest fullHttpRequest) {
      final String requestUri = fullHttpRequest.uri();

      final boolean isNoAuth = isNoAuthCheck(requestUri);
      if (isNoAuth) {
        log.debug("No Auth Request: [{}]", requestUri);
        super.channelRead(channelHandlerContext, fullHttpRequest);
        return;
      }

      String authHeader = fullHttpRequest.headers().get(HttpHeaderNames.AUTHORIZATION);
      if (CommonUtilities.isEmpty(authHeader)) {
        authHeader = fullHttpRequest.headers().get(HttpHeaderNames.AUTHORIZATION.toLowerCase());
      }

      if (CommonUtilities.isEmpty(authHeader)) {
        ResponseWithMetadata response = ServerUtils.getResponseWithMetadata("Not Authenticated...");
        ServerUtils.sendResponse(channelHandlerContext, HttpResponseStatus.UNAUTHORIZED, response);
        return;
      }

      // Validate the auth token
      boolean isBearerAuthenticated = false;
      boolean isBasicAuthenticated = false;
      final String authAppId = fullHttpRequest.headers().get(Constants.HEADER_X_AUTH_APPID);
      final int authHeaderAppId = CommonUtilities.parseIntNoEx(authAppId);
      isBearerAuthenticated = isBearerAuthenticated(authHeader, authHeaderAppId);

      // Validate basic authentication, comes from gateway requests
      if (!isBearerAuthenticated) {
        isBasicAuthenticated = isBasicAuthenticated(authHeader);
      }

      // Return an error only if both validations fail
      if (!isBearerAuthenticated && !isBasicAuthenticated) {
        ResponseWithMetadata response = ServerUtils.getResponseWithMetadata("Not Authorized...");
        ServerUtils.sendResponse(channelHandlerContext, HttpResponseStatus.UNAUTHORIZED, response);
        return;
      }
    }

    super.channelRead(channelHandlerContext, object);
  }

  private boolean isNoAuthCheck(final String requestUri) {
    return requestUri.matches("^.*/tests/ping.*") || requestUri.startsWith("/api/auth");
  }

  private boolean isBasicAuthenticated(final String actualAuth) {
    final String username = CommonUtilities.getSystemEnvProperty(Constants.ENV_SELF_USERNAME);
    final String password = CommonUtilities.getSystemEnvProperty(Constants.ENV_SELF_PASSWORD);
    final String expectedAuth = CommonUtilities.getBasicAuth(username, password);
    return Objects.equals(expectedAuth, actualAuth);
  }

  private boolean isBearerAuthenticated(final String tokenToValidate, final int appIdToValidate) {
    return tokenValidator.validate(tokenToValidate, appIdToValidate);
  }
}
