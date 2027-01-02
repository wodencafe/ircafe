package cafe.woden.ircclient.app.core;

import cafe.woden.ircclient.config.IrcProperties;
import java.util.Objects;
import java.util.Optional;
import java.util.function.UnaryOperator;

/** Decides which changes to a server's settings only take effect after reconnecting. */
final class ServerReconnectRules {
  private ServerReconnectRules() {}

  /**
   * Returns what changed, in words for the user, or empty if the connection can stay as it is.
   *
   * @param backendName turns a backend id into the name shown to the user
   */
  static Optional<String> reconnectReason(
      IrcProperties.Server previous, IrcProperties.Server next, UnaryOperator<String> backendName) {
    if (!Objects.equals(previous.backendId(), next.backendId())) {
      return Optional.of(
          "backend "
              + backendName.apply(previous.backendId())
              + " → "
              + backendName.apply(next.backendId()));
    }
    if (!sameTrimmed(previous.host(), next.host())
        || previous.port() != next.port()
        || previous.tls() != next.tls()) {
      return Optional.of(
          "endpoint "
              + Objects.toString(next.host(), "")
              + ":"
              + next.port()
              + (next.tls() ? " (tls)" : " (plain)"));
    }
    if (previous.trustAllCertificates() != next.trustAllCertificates()) {
      return Optional.of(
          next.trustAllCertificates()
              ? "TLS certificate validation disabled"
              : "TLS certificate validation enabled");
    }
    if (!Objects.equals(previous.proxy(), next.proxy())) return Optional.of("proxy updated");
    if (!Objects.equals(previous.serverPassword(), next.serverPassword())) {
      return Optional.of("server password updated");
    }
    if (!sameTrimmed(previous.login(), next.login())
        || !sameTrimmed(previous.realName(), next.realName())
        || !Objects.equals(previous.sasl(), next.sasl())) {
      return Optional.of("authentication profile updated");
    }
    return Optional.empty();
  }

  private static boolean sameTrimmed(String a, String b) {
    return Objects.toString(a, "").trim().equals(Objects.toString(b, "").trim());
  }
}
