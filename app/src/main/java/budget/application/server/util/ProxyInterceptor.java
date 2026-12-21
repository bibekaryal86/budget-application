package budget.application.server.util;

import java.io.IOException;
import okhttp3.Interceptor;
import okhttp3.Request;
import okhttp3.Response;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ProxyInterceptor implements Interceptor {
  private static final Logger logger = LoggerFactory.getLogger(ProxyInterceptor.class);

  @Override
  public Response intercept(Chain chain) throws IOException {
    Request request = chain.request();
    long startTime = System.nanoTime();

    logger.info("Proxy Request OUT: [{}] [{}]", request.method(), request.url());

    Response response = chain.proceed(request);
    long endTime = System.nanoTime();

    logger.info(
        "Proxy Response IN: [{}] in [{}s]",
        response.code(),
        String.format("%.2f", (endTime - startTime) / 1e9d));
    return response;
  }
}
