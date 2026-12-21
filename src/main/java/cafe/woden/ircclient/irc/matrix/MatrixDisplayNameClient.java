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

/** Updates Matrix display name via {@code /_matrix/client/v3/profile/{userId}/displayname}. */
@Component
@InfrastructureLayer
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
final class MatrixDisplayNameClient {

  private static final Map<String, String> REQUEST_HEADERS =
      MatrixHttpHeaders.jsonWithContentType("ircafe-matrix-displayname/1.0");

  private static final ObjectMapper JSON = new ObjectMapper();

  @NonNull private final ServerProxyPlanPort proxyResolver;

  UpdateResult setDisplayName(
      String serverId,
      IrcProperties.Server server,
      String accessToken,
      String userId,
      String displayName) {
    URI endpoint = MatrixEndpointResolver.userDisplayNameUri(server, userId);
    String token = normalize(accessToken);
    if (token.isEmpty()) {
      return UpdateResult.failed(endpoint, MatrixProtocol.ACCESS_TOKEN_BLANK);
    }
    String nick = normalize(displayName);
    if (nick.isEmpty()) {
      return UpdateResult.failed(endpoint, "display name is blank");
    }

    ObjectNode payload = JSON.createObjectNode();
    payload.put(MatrixProtocol.JSON_DISPLAY_NAME, nick);

    ProxyPlan plan = proxyResolver.planForServer(serverId);
    Map<String, String> headers = MatrixHttpHeaders.withBearerToken(REQUEST_HEADERS, token);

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
        return UpdateResult.failed(endpoint, "HTTP " + code + " from displayname endpoint");
      }
      return UpdateResult.updated(endpoint, nick);
    } catch (IOException ex) {
      String message = normalize(ex.getMessage());
      if (message.isEmpty()) {
        message = ex.getClass().getSimpleName();
      }
      return UpdateResult.failed(endpoint, message);
    }
  }

  private static String normalize(String value) {
    return Objects.toString(value, "").trim();
  }

  record UpdateResult(boolean updated, URI endpoint, String displayName, String detail) {
    static UpdateResult updated(URI endpoint, String displayName) {
      return new UpdateResult(
          true, Objects.requireNonNull(endpoint, "endpoint"), normalize(displayName), "");
    }

    static UpdateResult failed(URI endpoint, String detail) {
      String message = normalize(detail);
      if (message.isEmpty()) {
        message = "display name update failed";
      }
      return new UpdateResult(false, Objects.requireNonNull(endpoint, "endpoint"), "", message);
    }
  }
}
