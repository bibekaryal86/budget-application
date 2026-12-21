package budget.application.server.core;

import static net.logstash.logback.argument.StructuredArguments.keyValue;

import budget.application.common.Constants;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import io.netty.handler.codec.http.*;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

public class ServerLogging extends ChannelDuplexHandler {
  private static final Logger log = LoggerFactory.getLogger(ServerLogging.class);

  private String getMemoryUsage() {
    final Runtime runtime = Runtime.getRuntime();

    final long totalMemory = runtime.totalMemory();
    final long freeMemory = runtime.freeMemory();
    final long usedMemory = totalMemory - freeMemory;
    final long maxMemory = runtime.maxMemory();

    return String.format(
        "HeapUsed=[%d MB], HeapTotal=[%d MB], HeapMax=[%d MB]",
        usedMemory / (1024 * 1024), totalMemory / (1024 * 1024), maxMemory / (1024 * 1024));
  }

  private Map<String, Object> getHeapMetrics() {
    Runtime runtime = Runtime.getRuntime();

    final long totalMemory = runtime.totalMemory();
    final long freeMemory = runtime.freeMemory();
    final long usedMemory = totalMemory - freeMemory;
    final long maxMemory = runtime.maxMemory();

    return Map.of(
        "HeapUsed", usedMemory / (1024 * 1024),
        "HeapTotal", totalMemory / (1024 * 1024),
        "HeapMax", maxMemory / (1024 * 1024));
  }

  @Override
  public void channelRead(final ChannelHandlerContext channelHandlerContext, final Object object)
      throws Exception {
    if (object instanceof FullHttpRequest fullHttpRequest) {
      MDC.put("requestId", UUID.randomUUID().toString());

      final String requestContentLength =
          fullHttpRequest
              .headers()
              .get(HttpHeaderNames.CONTENT_LENGTH, Constants.CONTENT_LENGTH_DEFAULT);
      log.info(
          "Request IN",
          // keyValue("requestId", requestId),
          keyValue("method", fullHttpRequest.method()),
          keyValue("uri", fullHttpRequest.uri()),
          keyValue("contentLength", requestContentLength),
          keyValue("heap", getHeapMetrics()));
    }
    super.channelRead(channelHandlerContext, object);
  }

  @Override
  public void write(
      final ChannelHandlerContext channelHandlerContext,
      final Object object,
      final ChannelPromise channelPromise)
      throws Exception {
    try {
      if (object instanceof FullHttpResponse fullHttpResponse) {
        final String responseContentLength =
            fullHttpResponse
                .headers()
                .get(HttpHeaderNames.CONTENT_LENGTH, Constants.CONTENT_LENGTH_DEFAULT);
        final HttpResponseStatus responseStatus = fullHttpResponse.status();
        log.info(
            "Response OUT",
            // keyValue("requestId", requestId),
            keyValue("status", responseStatus.code()),
            keyValue("contentLength", responseContentLength),
            keyValue("heap", getHeapMetrics()));
      }
    } finally {
      MDC.clear();
    }
    super.write(channelHandlerContext, object, channelPromise);
  }
}
