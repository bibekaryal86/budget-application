package budget.application.handlers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import budget.application.IntegrationBaseTest;
import budget.application.server.handlers.AuthProxyHandler;
import budget.application.server.util.ApiPaths;
import budget.application.server.util.ProxyClient;
import com.sun.net.httpserver.HttpServer;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.http.DefaultFullHttpRequest;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpHeaderValues;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpVersion;
import io.netty.util.CharsetUtil;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import okhttp3.Headers;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.Buffer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class AuthProxyHandlerTest extends IntegrationBaseTest {
  private ProxyClient proxyClient;
  private AuthProxyHandler handler;

  @BeforeEach
  void resetIntegrationProxyClient() {
    reset(testProxyClient);
  }

  @AfterEach
  void cleanup() {
    System.clearProperty("PROXY_HEADERS");
    System.clearProperty("AUTH_PROXY_URL");
  }

  @Test
  void forwardsMatchingRequestAndCopiesProxyResponse() throws Exception {
    proxyClient = mock(ProxyClient.class);
    handler =
        new AuthProxyHandler(
            proxyClient,
            List.of("authorization", "x-auth-token"),
            HttpUrl.parse("https://auth.example.com/base"));

    FullHttpRequest request =
        new DefaultFullHttpRequest(
            HttpVersion.HTTP_1_1,
            HttpMethod.POST,
            ApiPaths.AUTH_PROXY + "/login?mode=test",
            Unpooled.copiedBuffer("{\"email\":\"test@example.com\"}", CharsetUtil.UTF_8));
    request.headers().set("Authorization", "Bearer token");
    request.headers().set("X-Auth-Token", "auth-token");
    request.headers().set("Ignored-Header", "ignored");

    Response proxyResponse =
        new Response.Builder()
            .request(new Request.Builder().url("https://auth.example.com").build())
            .protocol(okhttp3.Protocol.HTTP_1_1)
            .code(201)
            .message("Created")
            .headers(Headers.of("X-Proxy-Header", "proxy-value"))
            .body(ResponseBody.create("{\"ok\":true}", MediaType.get("application/json")))
            .build();
    when(proxyClient.proxy(any(Request.class))).thenReturn(proxyResponse);

    EmbeddedChannel channel = new EmbeddedChannel(handler);
    channel.writeInbound(request);

    FullHttpResponse response = channel.readOutbound();
    assertNotNull(response);
    assertEquals(HttpResponseStatus.CREATED, response.status());
    assertEquals("{\"ok\":true}", response.content().toString(CharsetUtil.UTF_8));
    assertEquals("proxy-value", response.headers().get("X-Proxy-Header"));

    ArgumentCaptor<Request> requestCaptor = ArgumentCaptor.forClass(Request.class);
    verify(proxyClient).proxy(requestCaptor.capture());
    Request proxiedRequest = requestCaptor.getValue();
    assertEquals(HttpMethod.POST.toString(), proxiedRequest.method());
    assertEquals("https://auth.example.com/base/login?mode=test", proxiedRequest.url().toString());
    assertEquals("Bearer token", proxiedRequest.header("Authorization"));
    assertEquals("auth-token", proxiedRequest.header("X-Auth-Token"));
    assertFalse(proxiedRequest.headers().names().contains("Ignored-Header"));
    assertEquals("{\"email\":\"test@example.com\"}", proxiedRequestBody(proxiedRequest));

    channel.finishAndReleaseAll();
  }

  @Test
  void forwardsCookiesInBothDirections() throws Exception {
    // use a real client and server, to include what the http client does with cookies
    AtomicReference<com.sun.net.httpserver.Headers> received = new AtomicReference<>();
    HttpServer authServer =
        HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    authServer.createContext(
        "/api/v1/cors/platform/4/profile/1/refresh",
        exchange -> {
          received.set(exchange.getRequestHeaders());
          exchange.getResponseHeaders().add("Set-Cookie", "refresh_token=new-refresh; Path=/");
          exchange.getResponseHeaders().add("Set-Cookie", "csrf_token=new-csrf; Path=/");
          exchange.sendResponseHeaders(200, 2);
          exchange.getResponseBody().write("{}".getBytes());
          exchange.close();
        });
    authServer.start();

    try {
      // cookie is not in the configured headers
      handler =
          new AuthProxyHandler(
              new ProxyClient(),
              List.of("x-auth-csrf"),
              HttpUrl.parse("http://127.0.0.1:" + authServer.getAddress().getPort() + "/api"));
      FullHttpRequest request =
          new DefaultFullHttpRequest(
              HttpVersion.HTTP_1_1,
              HttpMethod.GET,
              ApiPaths.AUTH_PROXY + "/v1/cors/platform/4/profile/1/refresh");
      request.headers().set("Cookie", "refresh_token=old-refresh; csrf_token=old-csrf");
      request.headers().set("X-Auth-Csrf", "old-csrf");
      request.headers().set("Ignored-Header", "ignored");

      EmbeddedChannel channel = new EmbeddedChannel(handler);
      channel.writeInbound(request);

      FullHttpResponse response = channel.readOutbound();
      assertNotNull(response);
      assertEquals(HttpResponseStatus.OK, response.status());
      assertEquals(
          List.of("refresh_token=new-refresh; Path=/", "csrf_token=new-csrf; Path=/"),
          response.headers().getAll(HttpHeaderNames.SET_COOKIE));
      assertEquals(
          List.of("refresh_token=old-refresh; csrf_token=old-csrf"), received.get().get("Cookie"));
      assertEquals(List.of("old-csrf"), received.get().get("X-Auth-Csrf"));
      assertFalse(received.get().containsKey("Ignored-Header"));

      channel.finishAndReleaseAll();
    } finally {
      authServer.stop(0);
    }
  }

  @Test
  void addsJsonContentTypeWhenProxyResponseDoesNotHaveOne() throws Exception {
    proxyClient = mock(ProxyClient.class);
    handler =
        new AuthProxyHandler(
            proxyClient, List.of("authorization"), HttpUrl.parse("https://auth.example.com"));

    Response proxyResponse =
        new Response.Builder()
            .request(new Request.Builder().url("https://auth.example.com").build())
            .protocol(okhttp3.Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(ResponseBody.create("{}", MediaType.get("application/json")))
            .build();
    when(proxyClient.proxy(any(Request.class))).thenReturn(proxyResponse);

    EmbeddedChannel channel = new EmbeddedChannel(handler);
    channel.writeInbound(
        new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, ApiPaths.AUTH_PROXY));

    FullHttpResponse response = channel.readOutbound();
    assertNotNull(response);
    assertEquals(HttpResponseStatus.OK, response.status());
    assertEquals(
        HttpHeaderValues.APPLICATION_JSON.toString(),
        response.headers().get(HttpHeaderNames.CONTENT_TYPE));

    channel.finishAndReleaseAll();
  }

  @Test
  void fallsThroughWhenPathDoesNotMatch() throws Exception {
    proxyClient = mock(ProxyClient.class);
    handler =
        new AuthProxyHandler(proxyClient, List.of(), HttpUrl.parse("https://auth.example.com"));
    EmbeddedChannel channel = new EmbeddedChannel(handler);
    FullHttpRequest request =
        new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "/api/v1/accounts");

    assertTrue(channel.writeInbound(request));
    assertSame(request, channel.readInbound());
    verify(proxyClient, never()).proxy(any(Request.class));

    channel.finishAndReleaseAll();
  }

  @Test
  void sendsBadGatewayWhenProxyCallFails() throws Exception {
    proxyClient = mock(ProxyClient.class);
    handler =
        new AuthProxyHandler(proxyClient, List.of(), HttpUrl.parse("https://auth.example.com"));
    when(proxyClient.proxy(any(Request.class))).thenThrow(new IllegalStateException("proxy down"));
    EmbeddedChannel channel = new EmbeddedChannel(handler);

    channel.writeInbound(
        new DefaultFullHttpRequest(
            HttpVersion.HTTP_1_1, HttpMethod.GET, ApiPaths.AUTH_PROXY + "/login"));

    FullHttpResponse response = channel.readOutbound();
    assertNotNull(response);
    assertEquals(HttpResponseStatus.BAD_GATEWAY, response.status());
    assertTrue(response.content().toString(CharsetUtil.UTF_8).contains("proxy down"));

    channel.finishAndReleaseAll();
  }

  @Test
  void exceptionCaughtSendsBadGatewayResponse() {
    proxyClient = mock(ProxyClient.class);
    handler =
        new AuthProxyHandler(proxyClient, List.of(), HttpUrl.parse("https://auth.example.com"));
    ChannelHandlerContext context = mock(ChannelHandlerContext.class);
    ChannelFuture channelFuture = mock(ChannelFuture.class);
    when(context.writeAndFlush(any(FullHttpResponse.class))).thenReturn(channelFuture);

    handler.exceptionCaught(context, new IllegalArgumentException("handler failed"));

    ArgumentCaptor<FullHttpResponse> responseCaptor =
        ArgumentCaptor.forClass(FullHttpResponse.class);
    verify(context).writeAndFlush(responseCaptor.capture());
    verify(channelFuture).addListener(any());
    FullHttpResponse response = responseCaptor.getValue();
    assertEquals(HttpResponseStatus.BAD_GATEWAY, response.status());
    assertTrue(response.content().toString(CharsetUtil.UTF_8).contains("handler failed"));
  }

  @Test
  void proxiesLoginRequest() throws Exception {
    setupProxyForRequest("https://auth.example.com");

    FullHttpRequest request =
        new DefaultFullHttpRequest(
            HttpVersion.HTTP_1_1,
            HttpMethod.POST,
            ApiPaths.AUTH_PROXY + "/v1/cors/platform/123/login",
            Unpooled.copiedBuffer(
                "{\"email\":\"test@example.com\",\"password\":\"secret\"}", CharsetUtil.UTF_8));
    EmbeddedChannel channel = new EmbeddedChannel(handler);
    channel.writeInbound(request);

    Request proxiedRequest = captureProxiedRequest();
    assertEquals("POST", proxiedRequest.method());
    assertEquals(
        "https://auth.example.com/v1/cors/platform/123/login", proxiedRequest.url().toString());
    assertEquals(
        "{\"email\":\"test@example.com\",\"password\":\"secret\"}",
        proxiedRequestBody(proxiedRequest));

    channel.finishAndReleaseAll();
  }

  @Test
  void proxiesRefreshTokenRequestWithCsrfHeader() throws Exception {
    setupProxyForRequest("https://auth.example.com");

    FullHttpRequest request =
        new DefaultFullHttpRequest(
            HttpVersion.HTTP_1_1,
            HttpMethod.GET,
            ApiPaths.AUTH_PROXY + "/v1/cors/platform/123/profile/456/refresh");
    request.headers().set("X-Auth-CSRF", "csrf-token");
    EmbeddedChannel channel = new EmbeddedChannel(handler);
    channel.writeInbound(request);

    Request proxiedRequest = captureProxiedRequest();
    assertEquals("GET", proxiedRequest.method());
    assertEquals(
        "https://auth.example.com/v1/cors/platform/123/profile/456/refresh",
        proxiedRequest.url().toString());
    assertEquals("csrf-token", proxiedRequest.header("X-Auth-CSRF"));

    channel.finishAndReleaseAll();
  }

  @Test
  void proxiesLogoutRequest() throws Exception {
    setupProxyForRequest("https://auth.example.com");

    FullHttpRequest request =
        new DefaultFullHttpRequest(
            HttpVersion.HTTP_1_1,
            HttpMethod.GET,
            ApiPaths.AUTH_PROXY + "/v1/cors/platform/123/profile/456/logout");
    EmbeddedChannel channel = new EmbeddedChannel(handler);
    channel.writeInbound(request);

    Request proxiedRequest = captureProxiedRequest();
    assertEquals("GET", proxiedRequest.method());
    assertEquals(
        "https://auth.example.com/v1/cors/platform/123/profile/456/logout",
        proxiedRequest.url().toString());
    assertEquals(null, proxiedRequest.body());

    channel.finishAndReleaseAll();
  }

  @Test
  void proxiesResetProfileInitRequestWithEmailQuery() throws Exception {
    setupProxyForRequest("https://auth.example.com");

    FullHttpRequest request =
        new DefaultFullHttpRequest(
            HttpVersion.HTTP_1_1,
            HttpMethod.GET,
            ApiPaths.AUTH_PROXY + "/v1/auth/platform/123/reset_init?email=test%40example.com");
    EmbeddedChannel channel = new EmbeddedChannel(handler);
    channel.writeInbound(request);

    Request proxiedRequest = captureProxiedRequest();
    assertEquals("GET", proxiedRequest.method());
    assertEquals(
        "https://auth.example.com/v1/auth/platform/123/reset_init?email=test%40example.com",
        proxiedRequest.url().toString());

    channel.finishAndReleaseAll();
  }

  @Test
  void proxiesResetProfileRequest() throws Exception {
    setupProxyForRequest("https://auth.example.com");

    String requestBody =
        "{\"profileId\":456,\"password\":\"new-password\",\"resetToken\":\"reset-token\"}";
    FullHttpRequest request =
        new DefaultFullHttpRequest(
            HttpVersion.HTTP_1_1,
            HttpMethod.POST,
            ApiPaths.AUTH_PROXY + "/v1/auth/platform/123/reset",
            Unpooled.copiedBuffer(requestBody, CharsetUtil.UTF_8));
    EmbeddedChannel channel = new EmbeddedChannel(handler);
    channel.writeInbound(request);

    Request proxiedRequest = captureProxiedRequest();
    assertEquals("POST", proxiedRequest.method());
    assertEquals(
        "https://auth.example.com/v1/auth/platform/123/reset", proxiedRequest.url().toString());
    assertEquals(requestBody, proxiedRequestBody(proxiedRequest));

    channel.finishAndReleaseAll();
  }

  @Test
  void loginRequestReturnsProxyResponseOverHttp() throws Exception {
    mockIntegrationProxyResponse(200, "{\"profileId\":456}");

    HttpResponse<String> response =
        httpPost(
            ApiPaths.AUTH_PROXY + "/v1/cors/platform/123/login",
            "{\"email\":\"test@example.com\",\"password\":\"secret\"}",
            false);

    assertEquals(200, response.statusCode());
    assertEquals("{\"profileId\":456}", response.body());
    Request proxiedRequest = captureIntegrationProxyRequest();
    assertEquals("POST", proxiedRequest.method());
    assertEquals(
        "https://auth.example.com/v1/cors/platform/123/login", proxiedRequest.url().toString());
    assertEquals(
        "{\"email\":\"test@example.com\",\"password\":\"secret\"}",
        proxiedRequestBody(proxiedRequest));
  }

  @Test
  void refreshTokenRequestForwardsCsrfHeaderOverHttp() throws Exception {
    mockIntegrationProxyResponse(200, "{\"token\":\"refreshed\"}");

    HttpResponse<String> response =
        httpGet(
            ApiPaths.AUTH_PROXY + "/v1/cors/platform/123/profile/456/refresh",
            false,
            Map.of("X-Auth-CSRF", "csrf-token"));

    assertEquals(200, response.statusCode());
    assertEquals("{\"token\":\"refreshed\"}", response.body());
    Request proxiedRequest = captureIntegrationProxyRequest();
    assertEquals(
        "https://auth.example.com/v1/cors/platform/123/profile/456/refresh",
        proxiedRequest.url().toString());
    assertEquals("csrf-token", proxiedRequest.header("X-Auth-CSRF"));
  }

  @Test
  void logoutRequestReturnsProxyResponseOverHttp() throws Exception {
    mockIntegrationProxyResponse(204, "");

    HttpResponse<String> response =
        httpGet(ApiPaths.AUTH_PROXY + "/v1/cors/platform/123/profile/456/logout", false);

    assertEquals(204, response.statusCode());
    assertTrue(response.body().isEmpty());
    Request proxiedRequest = captureIntegrationProxyRequest();
    assertEquals(
        "https://auth.example.com/v1/cors/platform/123/profile/456/logout",
        proxiedRequest.url().toString());
  }

  @Test
  void resetProfileInitRequestForwardsEmailQueryOverHttp() throws Exception {
    mockIntegrationProxyResponse(200, "{\"success\":true}");

    HttpResponse<String> response =
        httpGet(
            ApiPaths.AUTH_PROXY + "/v1/auth/platform/123/reset_init?email=test%40example.com",
            false);

    assertEquals(200, response.statusCode());
    Request proxiedRequest = captureIntegrationProxyRequest();
    assertEquals(
        "https://auth.example.com/v1/auth/platform/123/reset_init?email=test%40example.com",
        proxiedRequest.url().toString());
  }

  @Test
  void resetProfileRequestReturnsProxyResponseOverHttp() throws Exception {
    mockIntegrationProxyResponse(200, "{\"success\":true}");
    String requestBody =
        "{\"profileId\":456,\"password\":\"new-password\",\"resetToken\":\"reset-token\"}";

    HttpResponse<String> response =
        httpPost(ApiPaths.AUTH_PROXY + "/v1/auth/platform/123/reset", requestBody, false);

    assertEquals(200, response.statusCode());
    assertEquals("{\"success\":true}", response.body());
    Request proxiedRequest = captureIntegrationProxyRequest();
    assertEquals(
        "https://auth.example.com/v1/auth/platform/123/reset", proxiedRequest.url().toString());
    assertEquals(requestBody, proxiedRequestBody(proxiedRequest));
  }

  private void mockIntegrationProxyResponse(int statusCode, String body) throws Exception {
    Response proxyResponse =
        new Response.Builder()
            .request(new Request.Builder().url("https://auth.example.com").build())
            .protocol(okhttp3.Protocol.HTTP_1_1)
            .code(statusCode)
            .message(statusCode == 204 ? "No Content" : "OK")
            .body(ResponseBody.create(body, MediaType.get("application/json")))
            .build();
    when(testProxyClient.proxy(any(Request.class))).thenReturn(proxyResponse);
  }

  private Request captureIntegrationProxyRequest() throws Exception {
    ArgumentCaptor<Request> requestCaptor = ArgumentCaptor.forClass(Request.class);
    verify(testProxyClient).proxy(requestCaptor.capture());
    return requestCaptor.getValue();
  }

  private void setupProxyForRequest(String authProxyUrl) throws Exception {
    proxyClient = mock(ProxyClient.class);
    handler =
        new AuthProxyHandler(proxyClient, List.of("x-auth-csrf"), HttpUrl.parse(authProxyUrl));

    Response proxyResponse =
        new Response.Builder()
            .request(new Request.Builder().url(authProxyUrl).build())
            .protocol(okhttp3.Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(ResponseBody.create("{}", MediaType.get("application/json")))
            .build();
    when(proxyClient.proxy(any(Request.class))).thenReturn(proxyResponse);
  }

  private Request captureProxiedRequest() throws Exception {
    ArgumentCaptor<Request> requestCaptor = ArgumentCaptor.forClass(Request.class);
    verify(proxyClient).proxy(requestCaptor.capture());
    return requestCaptor.getValue();
  }

  private String proxiedRequestBody(Request request) throws Exception {
    Buffer buffer = new Buffer();
    request.body().writeTo(buffer);
    return buffer.readUtf8();
  }
}
