package cafe.woden.ircclient.irc.matrix;

import cafe.woden.ircclient.config.IrcProperties;
import cafe.woden.ircclient.net.HttpLite;
import cafe.woden.ircclient.net.ProxyPlan;
import cafe.woden.ircclient.net.ServerProxyPlanPort;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.util.Map;
import java.util.Objects;
import lombok.AccessLevel;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.jmolecules.architecture.layered.InfrastructureLayer;
import org.springframework.stereotype.Component;

/**
 * Sends Matrix typing notifications via {@code /_matrix/client/v3/rooms/{roomId}/typing/{userId}}.
 */
@Component
@InfrastructureLayer
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
final class MatrixRoomTypingClient {

  private static final Map<String, String> REQUEST_HEADERS =
      MatrixHttpHeaders.jsonWithContentType("ircafe-matrix-typing/1.0");

  private static final ObjectMapper JSON = new ObjectMapper();

  @NonNull private final ServerProxyPlanPort proxyResolver;

  TypingResult setTyping(
      String serverId,
      IrcProperties.Server server,
      String accessToken,
      String roomId,
      String userId,
      boolean typing,
      int timeoutMs) {
    URI endpoint = MatrixEndpointResolver.roomTypingUri(server, roomId, userId);
    String token = normalize(accessToken);
    if (token.isEmpty()) {
      return TypingResult.failed(endpoint, MatrixProtocol.ACCESS_TOKEN_BLANK);
    }

    ProxyPlan plan = proxyResolver.planForServer(serverId);
    Map<String, String> headers = MatrixHttpHeaders.withBearerToken(REQUEST_HEADERS, token);

    ObjectNode payload = JSON.createObjectNode();
    payload.put("typing", typing);
    if (typing) {
      payload.put("timeout", Math.max(1_000, timeoutMs));
    }

    try {
      HttpLite.Response<String> response =
          HttpLite.putString(
              endpoint,
              headers,
              payload.toString(),
              plan.proxy(),
              plan.connectTimeoutMs(),
              plan.readTimeoutMs());
      int code = response.statusCode();
      if (code < 200 || code >= 300) {
        return TypingResult.failed(endpoint, "HTTP " + code + " from typing endpoint");
      }
      return TypingResult.success(endpoint, typing);
    } catch (IOException ex) {
      String message = normalize(ex.getMessage());
      if (message.isEmpty()) {
        message = ex.getClass().getSimpleName();
      }
      return TypingResult.failed(endpoint, message);
    }
  }

  private static String normalize(String value) {
    return Objects.toString(value, "").trim();
  }

  record TypingResult(boolean success, URI endpoint, boolean typing, String detail) {
    static TypingResult success(URI endpoint, boolean typing) {
      return new TypingResult(true, Objects.requireNonNull(endpoint, "endpoint"), typing, "");
    }

    static TypingResult failed(URI endpoint, String detail) {
      String message = normalize(detail);
      if (message.isEmpty()) {
        message = "typing update failed";
      }
      return new TypingResult(false, Objects.requireNonNull(endpoint, "endpoint"), false, message);
    }
  }
}
