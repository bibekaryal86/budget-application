package budget.application.server.handlers;

import budget.application.common.Constants;
import budget.application.server.util.ApiPaths;
import budget.application.server.util.ProxyClient;
import budget.application.server.util.ServerUtils;
import budget.application.service.util.ResponseUtils;
import io.github.bibekaryal86.shdsvc.dtos.ResponseMetadata;
import io.github.bibekaryal86.shdsvc.helpers.CommonUtilities;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.handler.codec.http.DefaultFullHttpResponse;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpHeaderValues;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpStatusClass;
import io.netty.handler.codec.http.HttpVersion;
import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import okhttp3.Headers;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class AuthProxyHandler extends SimpleChannelInboundHandler<FullHttpRequest> {
  private static final Logger log = LoggerFactory.getLogger(AuthProxyHandler.class);
  private final ProxyClient proxyClient;
  private final List<String> proxyHeaders;
  private final String proxyPath;
  private final HttpUrl authProxyUrl;

  public AuthProxyHandler(final ProxyClient proxyClient) {
    this(
        proxyClient,
        Arrays.stream(CommonUtilities.getSystemEnvProperty(Constants.ENV_PROXY_HEADERS).split(","))
            .map(String::trim)
            .map(String::toLowerCase)
            .filter(header -> !header.isEmpty())
            .toList(),
        HttpUrl.parse(CommonUtilities.getSystemEnvProperty(Constants.ENV_AUTH_PROXY_URL)));
  }

  public AuthProxyHandler(
      final ProxyClient proxyClient, final List<String> proxyHeaders, final HttpUrl authProxyUrl) {
    this.proxyClient = proxyClient;
    this.proxyHeaders = proxyHeaders;
    this.proxyPath = ApiPaths.AUTH_PROXY;
    this.authProxyUrl = authProxyUrl;
  }

  @Override
  protected void channelRead0(
      ChannelHandlerContext channelHandlerContext, FullHttpRequest fullHttpRequest)
      throws Exception {
    HttpMethod method = fullHttpRequest.method();
    String path = fullHttpRequest.uri();

    if (!path.startsWith(ApiPaths.AUTH_PROXY)) {
      channelHandlerContext.fireChannelRead(fullHttpRequest.retain());
      return;
    }

    try (Response response = proxyClient.proxy(getProxyRequest(fullHttpRequest))) {
      HttpResponseStatus status = HttpResponseStatus.valueOf(response.code());
      FullHttpResponse fullHttpResponse =
          new DefaultFullHttpResponse(
              HttpVersion.HTTP_1_1, status, Unpooled.copiedBuffer(response.body().bytes()));

      for (Map.Entry<String, List<String>> header : response.headers().toMultimap().entrySet()) {
        for (String value : header.getValue()) {
          fullHttpResponse.headers().add(header.getKey(), value);
        }
      }

      if (List.of(
                  HttpStatusClass.SUCCESS,
                  HttpStatusClass.CLIENT_ERROR,
                  HttpStatusClass.SERVER_ERROR)
              .contains(status.codeClass())
          && fullHttpResponse.headers().get(HttpHeaderNames.CONTENT_TYPE) == null) {
        fullHttpResponse
            .headers()
            .set(HttpHeaderNames.CONTENT_TYPE, HttpHeaderValues.APPLICATION_JSON);
      }

      channelHandlerContext
          .writeAndFlush(fullHttpResponse)
          .addListener(ChannelFutureListener.CLOSE);
    } catch (Exception ex) {
      log.error("Auth Proxy Handler Error...", ex);
      ResponseMetadata responseMetadata =
          ResponseUtils.defaultStatusInfoResponseMetadata(ex.getMessage(), null);
      ServerUtils.sendResponse(
          channelHandlerContext, HttpResponseStatus.BAD_GATEWAY, responseMetadata);
    }
  }

  @Override
  public void exceptionCaught(
      final ChannelHandlerContext channelHandlerContext, final Throwable throwable) {
    log.error("Proxy Handler Exception Caught...", throwable);
    ResponseMetadata responseMetadata =
        ResponseUtils.defaultStatusInfoResponseMetadata(throwable.getMessage(), null);
    ServerUtils.sendResponse(
        channelHandlerContext, HttpResponseStatus.BAD_GATEWAY, responseMetadata);
  }

  private Request getProxyRequest(final FullHttpRequest fullHttpRequest) {
    final HttpUrl targetUrl = rewriteUrl(fullHttpRequest.uri());
    final RequestBody body =
        fullHttpRequest.content() == null || fullHttpRequest.content().readableBytes() == 0
            ? null
            : RequestBody.create(
                ByteBufUtil.getBytes(fullHttpRequest.content()),
                MediaType.parse(HttpHeaderValues.APPLICATION_JSON.toString()));

    final Headers.Builder headersBuilder = new Headers.Builder();
    fullHttpRequest.headers().entries().stream()
        .filter(stringStringEntry -> isProxyHeader(stringStringEntry.getKey()))
        .forEach(httpHeaders -> headersBuilder.add(httpHeaders.getKey(), httpHeaders.getValue()));

    Request.Builder requestBuilder =
        new Request.Builder()
            .url(targetUrl)
            .method(fullHttpRequest.method().name(), body)
            .headers(headersBuilder.build());

    return requestBuilder.build();
  }

  private boolean isProxyHeader(final String headerName) {
    return HttpHeaderNames.COOKIE.contentEqualsIgnoreCase(headerName)
        || proxyHeaders.contains(headerName.toLowerCase());
  }

  private HttpUrl rewriteUrl(final String incomingUri) {
    final URI uri = URI.create(incomingUri);
    final String incomingPath = uri.getRawPath();

    if (incomingPath == null
        || !(incomingPath.equals(proxyPath) || incomingPath.startsWith(proxyPath + "/"))) {
      throw new IllegalArgumentException("Invalid proxy path: " + incomingUri);
    }

    String remainingPath = incomingPath.substring(proxyPath.length());

    if (remainingPath.startsWith("/")) {
      remainingPath = remainingPath.substring(1);
    }

    final HttpUrl.Builder builder = authProxyUrl.newBuilder();

    if (!remainingPath.isEmpty()) {
      builder.addEncodedPathSegments(remainingPath);
    }

    if (uri.getRawQuery() != null) {
      builder.encodedQuery(uri.getRawQuery());
    }

    return builder.build();
  }
}
