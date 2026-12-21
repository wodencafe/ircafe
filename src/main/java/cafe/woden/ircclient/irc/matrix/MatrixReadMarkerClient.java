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

/** Updates Matrix read markers via {@code /_matrix/client/v3/rooms/{roomId}/read_markers}. */
@Component
@InfrastructureLayer
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
final class MatrixReadMarkerClient {

  private static final Map<String, String> REQUEST_HEADERS =
      MatrixHttpHeaders.jsonWithContentType("ircafe-matrix-read-marker/1.0");

  private static final ObjectMapper JSON = new ObjectMapper();

  @NonNull private final ServerProxyPlanPort proxyResolver;

  ReadMarkerResult updateReadMarker(
      String serverId,
      IrcProperties.Server server,
      String accessToken,
      String roomId,
      String eventId) {
    URI endpoint = MatrixEndpointResolver.roomReadMarkersUri(server, roomId);
    String token = normalize(accessToken);
    if (token.isEmpty()) {
      return ReadMarkerResult.failed(endpoint, MatrixProtocol.ACCESS_TOKEN_BLANK);
    }
    String eid = normalize(eventId);
    if (eid.isEmpty()) {
      return ReadMarkerResult.failed(endpoint, "event id is blank");
    }

    ProxyPlan plan = proxyResolver.planForServer(serverId);
    Map<String, String> headers = MatrixHttpHeaders.withBearerToken(REQUEST_HEADERS, token);

    ObjectNode payload = JSON.createObjectNode();
    payload.put(MatrixProtocol.READ_MARKER_READ, eid);
    payload.put(MatrixProtocol.READ_MARKER_FULLY_READ, eid);

    try {
      HttpLite.Response<String> response =
          HttpLite.postString(
              endpoint,
              headers,
              payload.toString(),
              plan.proxy(),
              plan.connectTimeoutMs(),
              plan.readTimeoutMs());
      int code = response.statusCode();
      if (code < 200 || code >= 300) {
        return ReadMarkerResult.failed(endpoint, "HTTP " + code + " from read marker endpoint");
      }
      return ReadMarkerResult.success(endpoint, roomId, eid);
    } catch (IOException ex) {
      String message = normalize(ex.getMessage());
      if (message.isEmpty()) {
        message = ex.getClass().getSimpleName();
      }
      return ReadMarkerResult.failed(endpoint, message);
    }
  }

  private static String normalize(String value) {
    return Objects.toString(value, "").trim();
  }

  record ReadMarkerResult(
      boolean success, URI endpoint, String roomId, String eventId, String detail) {
    static ReadMarkerResult success(URI endpoint, String roomId, String eventId) {
      return new ReadMarkerResult(
          true,
          Objects.requireNonNull(endpoint, "endpoint"),
          normalize(roomId),
          normalize(eventId),
          "");
    }

    static ReadMarkerResult failed(URI endpoint, String detail) {
      String message = normalize(detail);
      if (message.isEmpty()) {
        message = "read marker update failed";
      }
      return new ReadMarkerResult(
          false, Objects.requireNonNull(endpoint, "endpoint"), "", "", message);
    }
  }
}
