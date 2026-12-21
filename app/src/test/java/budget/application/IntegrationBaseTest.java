package budget.application;

import budget.application.common.Constants;
import budget.application.server.core.ServerNetty;
import budget.application.server.core.ServerSecurity;
import budget.application.server.util.ProxyClient;
import budget.application.server.util.TokenValidator;
import io.github.bibekaryal86.shdsvc.Email;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.mockito.Mock;
import org.mockito.Mockito;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

public abstract class IntegrationBaseTest {

  protected static ServerNetty server;
  protected static int port;
  protected static final UUID TEST_ID = UUID.fromString("5b15fdaf-758b-4c4f-97d1-2405b716867a");

  protected static DataSource testDataSource;
  protected static TestDataHelper testDataHelper;
  protected static AppContext testAppContext;
  protected static ProxyClient testProxyClient;
  protected static TokenValidator testTokenValidator;

  @Mock protected static Email testEmail;

  @BeforeAll
  static void beforeAll() throws Exception {
    setSystemEnvPropertyTestData();

    TestDataSource.start();
    testDataSource = TestDataSource.getDataSource();
    testDataHelper = new TestDataHelper(testDataSource);

    testProxyClient = Mockito.mock(ProxyClient.class);
    testTokenValidator = Mockito.mock(TokenValidator.class);

    testAppContext = new AppContext(testDataSource, testEmail, testProxyClient, testTokenValidator);
    server = new ServerNetty(testAppContext.getServerContext());
    server.start();
    port = server.getBoundPort();

    when(testTokenValidator.validate(anyString(), anyInt()))
            .thenReturn(true);
  }

  @AfterAll
  static void afterAll() {
    server.stop();
  }

  private static void setSystemEnvPropertyTestData() {
    Constants.ENV_KEY_NAMES.forEach(
        env -> {
          if (!(Constants.ENV_SERVER_PORT.equals(env)
              || Constants.SPRING_PROFILES_ACTIVE.equals(env))) {
            System.setProperty(env, env);
          }
        });
    System.setProperty(Constants.SPRING_PROFILES_ACTIVE, Constants.TESTING_ENV);
    System.setProperty(Constants.ENV_SERVER_PORT, Constants.ENV_PORT_DEFAULT);
    System.setProperty(Constants.ENV_PROXY_HEADERS, "authorization,x-auth-csrf");
    System.setProperty(Constants.ENV_AUTH_PROXY_URL, "https://auth.example.com");
  }

  private final String basicAuthCredentialsForTest =
      Base64.getEncoder()
          .encodeToString(
              String.format("%s:%s", Constants.ENV_SELF_USERNAME, Constants.ENV_SELF_PASSWORD)
                  .getBytes(StandardCharsets.UTF_8));

  protected HttpResponse<String> httpGet(String path, boolean isIncludeAuth) throws Exception {
    HttpRequest.Builder builder =
        HttpRequest.newBuilder().uri(URI.create("http://localhost:" + port + path)).GET();
    if (isIncludeAuth) {
      builder.header("Authorization", "Basic " + basicAuthCredentialsForTest).build();
    }

    return HttpClient.newHttpClient().send(builder.build(), HttpResponse.BodyHandlers.ofString());
  }

  protected HttpResponse<String> httpGet(
      String path, boolean isIncludeAuth, java.util.Map<String, String> headers) throws Exception {
    HttpRequest.Builder builder =
        HttpRequest.newBuilder().uri(URI.create("http://localhost:" + port + path)).GET();
    headers.forEach(builder::header);
    if (isIncludeAuth) {
      builder.header("Authorization", "Basic " + basicAuthCredentialsForTest).build();
    }
    return HttpClient.newHttpClient().send(builder.build(), HttpResponse.BodyHandlers.ofString());
  }

  protected HttpResponse<String> httpPost(String path, String json, boolean isIncludeAuth)
      throws Exception {
    HttpRequest.Builder builder =
        HttpRequest.newBuilder()
            .uri(URI.create("http://localhost:" + port + path))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(json));
    if (isIncludeAuth) {
      builder.header("Authorization", "Basic " + basicAuthCredentialsForTest).build();
    }
    return HttpClient.newHttpClient().send(builder.build(), HttpResponse.BodyHandlers.ofString());
  }

  protected HttpResponse<String> httpPut(String path, String json, boolean isIncludeAuth)
      throws Exception {
    HttpRequest.Builder builder =
        HttpRequest.newBuilder()
            .uri(URI.create("http://localhost:" + port + path))
            .header("Content-Type", "application/json")
            .PUT(HttpRequest.BodyPublishers.ofString(json));
    if (isIncludeAuth) {
      builder.header("Authorization", "Basic " + basicAuthCredentialsForTest).build();
    }
    return HttpClient.newHttpClient().send(builder.build(), HttpResponse.BodyHandlers.ofString());
  }

  protected HttpResponse<String> httpDelete(String path, boolean isIncludeAuth) throws Exception {
    HttpRequest.Builder builder =
        HttpRequest.newBuilder().uri(URI.create("http://localhost:" + port + path)).DELETE();
    if (isIncludeAuth) {
      builder.header("Authorization", "Basic " + basicAuthCredentialsForTest).build();
    }
    return HttpClient.newHttpClient().send(builder.build(), HttpResponse.BodyHandlers.ofString());
  }
}
