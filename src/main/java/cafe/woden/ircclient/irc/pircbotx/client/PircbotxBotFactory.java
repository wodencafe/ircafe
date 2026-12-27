package cafe.woden.ircclient.irc.pircbotx.client;

import static cafe.woden.ircclient.util.Ircv3CapabilityNames.SOJU_BOUNCER_NETWORKS;

import cafe.woden.ircclient.config.IrcProperties;
import cafe.woden.ircclient.config.api.AutoJoinEntryCodec;
import cafe.woden.ircclient.config.api.IrcSessionRuntimeConfigPort;
import cafe.woden.ircclient.config.properties.SojuProperties;
import cafe.woden.ircclient.irc.ircv3.Ircv3ExtensionCatalog;
import cafe.woden.ircclient.irc.ircv3.Ircv3InboundCommandSignalRuntimeCatalog;
import cafe.woden.ircclient.irc.ircv3.Ircv3RuntimeCatalogs;
import cafe.woden.ircclient.irc.ircv3.Ircv3SaslRuntimeSupport;
import cafe.woden.ircclient.irc.pircbotx.capability.BatchedEnableCapHandler;
import cafe.woden.ircclient.irc.pircbotx.capability.MultiSaslCapHandler;
import cafe.woden.ircclient.net.DeferredConnectSocksSocketFactory;
import cafe.woden.ircclient.net.NetFloodProtectionContext;
import cafe.woden.ircclient.net.NetTlsContext;
import cafe.woden.ircclient.net.ProxyPlan;
import cafe.woden.ircclient.net.ServerProxyPlanPort;
import cafe.woden.ircclient.util.VirtualThreads;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.net.SocketFactory;
import javax.net.ssl.SSLSocketFactory;
import org.jmolecules.architecture.layered.InfrastructureLayer;
import org.pircbotx.Configuration;
import org.pircbotx.InputParser;
import org.pircbotx.PircBotX;
import org.pircbotx.hooks.CoreHooks;
import org.pircbotx.hooks.ListenerAdapter;
import org.pircbotx.hooks.events.FingerEvent;
import org.pircbotx.hooks.events.PingEvent;
import org.pircbotx.hooks.events.TimeEvent;
import org.pircbotx.hooks.events.VersionEvent;
import org.pircbotx.hooks.managers.ThreadedListenerManager;
import org.pircbotx.output.OutputRaw;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** Factory for building a configured {@link PircBotX} instance for a given server. */
@Component
@InfrastructureLayer
public class PircbotxBotFactory {

  private static final long LISTENER_THREAD_KEEP_ALIVE_SECONDS = 30L;
  private static final AtomicInteger LISTENER_THREAD_SEQ = new AtomicInteger();

  private final ServerProxyPlanPort proxyResolver;
  private final SojuProperties sojuProps;
  private final IrcSessionRuntimeConfigPort runtimeConfig;
  private final Ircv3ExtensionCatalog ircv3ExtensionCatalog;
  private final Ircv3SaslRuntimeSupport saslRuntimeSupport;

  @Autowired
  public PircbotxBotFactory(
      ServerProxyPlanPort proxyResolver,
      SojuProperties sojuProps,
      IrcSessionRuntimeConfigPort runtimeConfig,
      Ircv3ExtensionCatalog ircv3ExtensionCatalog,
      Ircv3RuntimeCatalogs catalogs) {
    this(
        proxyResolver,
        sojuProps,
        runtimeConfig,
        ircv3ExtensionCatalog,
        Objects.requireNonNull(catalogs, "catalogs").inboundCommands());
  }

  public PircbotxBotFactory(
      ServerProxyPlanPort proxyResolver,
      SojuProperties sojuProps,
      IrcSessionRuntimeConfigPort runtimeConfig,
      Ircv3ExtensionCatalog ircv3ExtensionCatalog,
      Ircv3InboundCommandSignalRuntimeCatalog inboundCommandRuntimeCatalog) {
    this.proxyResolver = proxyResolver;
    this.sojuProps = sojuProps;
    this.runtimeConfig = runtimeConfig;
    this.ircv3ExtensionCatalog =
        ircv3ExtensionCatalog == null
            ? Ircv3ExtensionCatalog.builtInCatalog()
            : ircv3ExtensionCatalog;
    this.saslRuntimeSupport =
        new Ircv3SaslRuntimeSupport(
            Objects.requireNonNull(inboundCommandRuntimeCatalog, "inboundCommandRuntimeCatalog"));
  }

  public PircBotX build(IrcProperties.Server s, String version, ListenerAdapter listener) {
    ProxyPlan plan = proxyResolver.planForServer(s.id());
    // PircBotX creates the socket first and applies its own connect/read timeouts during the
    // later connect step, so the resolved proxy plan must be copied into the configuration too.
    int connectTimeoutMs = Math.max(1, plan.connectTimeoutMs());
    int readTimeoutMs = Math.max(1, plan.readTimeoutMs());

    SSLSocketFactory ssl = NetTlsContext.sslSocketFactory(s.trustAllCertificates());

    SocketFactory socketFactory;
    if (plan.enabled()) {
      socketFactory =
          s.tls()
              ? new DeferredConnectSocksSocketFactory(plan.cfg(), s.host(), s.port(), ssl)
              : new DeferredConnectSocksSocketFactory(plan.cfg(), s.host(), s.port());
    } else {
      socketFactory =
          s.tls()
              ? new DirectTlsSocketFactory(ssl, plan.connectTimeoutMs(), plan.readTimeoutMs())
              : new DirectSocketFactory(plan.connectTimeoutMs(), plan.readTimeoutMs());
    }

    IrcProperties.FloodProtection flood = NetFloodProtectionContext.settings();
    Configuration.Builder builder =
        new Configuration.Builder()
            .setName(s.nick())
            .setLogin(s.login())
            .setRealName(s.realName())
            .setVersion(version)
            .addServer(s.host(), s.port())
            .setSocketFactory(socketFactory)
            .setSocketConnectTimeout(connectTimeoutMs)
            .setSocketTimeout(readTimeoutMs)
            .setCapEnabled(true)
            .setAutoNickChange(true)
            .setAutoReconnect(false);
    // Keep listener callbacks serialized per connection; CHATHISTORY batch control lines must stay
    // in order with tagged messages to avoid replay lines leaking into live transcript flow.
    builder.setListenerManager(createOrderedListenerManager(s.id()));
    builder.addListener(listener);
    // Keep core behavior (PING, NickServ flows, etc.) but disable automatic CTCP replies.
    builder.replaceCoreHooksListener(new NoAutoCtcpCoreHooks());
    configureCapHandlers(builder);
    builder.setMessageDelay(() -> flood.enabled() ? flood.commandIntervalMs() : 0);
    builder.setBotFactory(
        new Configuration.BotFactory() {
          @Override
          public InputParser createInputParser(PircBotX bot) {
            return new PircbotxJoinInputParser(bot);
          }

          @Override
          public OutputRaw createOutputRaw(PircBotX bot) {
            return new PircbotxPacedOutput(bot, flood);
          }
        });

    if (s.serverPassword() != null && !s.serverPassword().isBlank()) {
      builder.setServerPassword(s.serverPassword());
    }
    List<String> autoJoinChannels = new ArrayList<>();
    for (String chan : s.autoJoin()) {
      String ch = chan == null ? "" : chan.trim();
      if (AutoJoinEntryCodec.isPrivateMessageEntry(ch)) continue;
      if (!ch.isEmpty() && !autoJoinChannels.contains(ch)) autoJoinChannels.add(ch);
    }
    boolean saslEnabled = s.sasl() != null && s.sasl().enabled();
    boolean nickservEnabled = s.nickserv() != null && s.nickserv().enabled();
    if (saslEnabled && nickservEnabled) {
      throw new IllegalStateException("SASL and NickServ auth cannot both be enabled");
    }

    if (nickservEnabled) {
      String password = (s.nickserv().password() == null) ? "" : s.nickserv().password();
      if (password.isBlank()) {
        throw new IllegalStateException("NickServ enabled but password not set");
      }

      String service =
          (s.nickserv().service() == null) ? "NickServ" : s.nickserv().service().trim();
      if (service.isBlank()) service = "NickServ";

      builder.setNickservPassword(password);
      builder.setNickservNick(service);
      builder.setNickservDelayJoin(
          s.nickserv().delayJoinUntilIdentified() == null
              ? true
              : s.nickserv().delayJoinUntilIdentified());
    }

    if (saslEnabled) {
      String mech = (s.sasl().mechanism() == null) ? "PLAIN" : s.sasl().mechanism().trim();
      String user = (s.sasl().username() == null) ? "" : s.sasl().username();
      String secret = (s.sasl().password() == null) ? "" : s.sasl().password();
      String mechUpper = mech.toUpperCase(Locale.ROOT);
      boolean hasSecret = secret != null && !secret.isBlank();
      boolean needsUser =
          switch (mechUpper) {
            case "EXTERNAL" -> false;
            case "AUTO" -> hasSecret;
            default -> true;
          };
      boolean needsSecret =
          switch (mechUpper) {
            case "EXTERNAL" -> false;
            case "AUTO" -> false;
            default -> true;
          };

      if (needsUser && user.isBlank()) {
        throw new IllegalStateException("SASL enabled but username not set");
      }
      if (needsSecret && secret.isBlank()) {
        throw new IllegalStateException("SASL enabled but secret not set");
      }
      builder.setCapEnabled(true);
      builder.addCapHandler(
          new MultiSaslCapHandler(
              user, secret, mech, s.sasl().disconnectOnFailure(), saslRuntimeSupport));
    }

    PircbotxAutoJoinSupport autoJoin =
        new PircbotxAutoJoinSupport(s.id(), autoJoinChannels, flood.autoJoinDelayMs());
    builder.addListener(autoJoin);
    return new PircbotxLagAwareBot(builder.buildConfiguration(), autoJoin);
  }

  private static ThreadedListenerManager createOrderedListenerManager(String serverId) {
    String id = (serverId == null || serverId.isBlank()) ? "server" : serverId.trim();
    String namePrefix = "ircafe-listener-" + id + "-" + LISTENER_THREAD_SEQ.incrementAndGet();
    ThreadPoolExecutor pool =
        new ThreadPoolExecutor(
            1,
            1,
            LISTENER_THREAD_KEEP_ALIVE_SECONDS,
            TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(),
            VirtualThreads.namedFactory(namePrefix));
    pool.allowCoreThreadTimeOut(true);
    return new ThreadedListenerManager(pool);
  }

  private void configureCapHandlers(Configuration.Builder builder) {
    builder.getCapHandlers().clear();
    List<String> caps = new ArrayList<>();
    for (String cap : ircv3ExtensionCatalog.requestableCapabilityTokens()) {
      if (isCapabilityEnabled(cap)) caps.add(cap);
    }
    // Optional: soju network discovery.
    if (sojuProps.discovery().enabled() && isCapabilityEnabled(SOJU_BOUNCER_NETWORKS)) {
      caps.add(SOJU_BOUNCER_NETWORKS);
    }
    builder.addCapHandler(new BatchedEnableCapHandler(caps));
  }

  private boolean isCapabilityEnabled(String capability) {
    if (runtimeConfig == null) return true;
    try {
      return runtimeConfig.isIrcv3CapabilityEnabled(capability, true);
    } catch (Exception ignored) {
      return true;
    }
  }

  private static final class NoAutoCtcpCoreHooks extends CoreHooks {
    @Override
    public void onVersion(VersionEvent event) {}

    @Override
    public void onTime(TimeEvent event) {}

    @Override
    public void onPing(PingEvent event) {}

    @Override
    public void onFinger(FingerEvent event) {}
  }

  /** Direct socket factory that bypasses any JVM global SOCKS properties. */
  static final class DirectSocketFactory extends SocketFactory {

    private final int connectTimeoutMs;
    private final int readTimeoutMs;

    DirectSocketFactory(int connectTimeoutMs, int readTimeoutMs) {
      this.connectTimeoutMs = Math.max(1, connectTimeoutMs);
      this.readTimeoutMs = Math.max(0, readTimeoutMs);
    }

    private Socket base() {
      return new Socket(Proxy.NO_PROXY);
    }

    private Socket connect(Socket s, InetSocketAddress addr) throws IOException {
      s.connect(addr, connectTimeoutMs);
      s.setSoTimeout(readTimeoutMs);
      return s;
    }

    @Override
    public Socket createSocket() {
      return base();
    }

    @Override
    public Socket createSocket(String host, int port) throws IOException {
      return connect(base(), new InetSocketAddress(host, port));
    }

    @Override
    public Socket createSocket(String host, int port, InetAddress localHost, int localPort)
        throws IOException {
      Socket s = base();
      s.bind(new InetSocketAddress(localHost, localPort));
      return connect(s, new InetSocketAddress(host, port));
    }

    @Override
    public Socket createSocket(InetAddress host, int port) throws IOException {
      return connect(base(), new InetSocketAddress(host, port));
    }

    @Override
    public Socket createSocket(
        InetAddress address, int port, InetAddress localAddress, int localPort) throws IOException {
      Socket s = base();
      s.bind(new InetSocketAddress(localAddress, localPort));
      return connect(s, new InetSocketAddress(address, port));
    }
  }

  /** Direct TLS-over-TCP factory that bypasses any JVM global SOCKS properties. */
  static final class DirectTlsSocketFactory extends SocketFactory {

    private final SSLSocketFactory ssl;
    private final int connectTimeoutMs;
    private final int readTimeoutMs;

    DirectTlsSocketFactory(SSLSocketFactory ssl, int connectTimeoutMs, int readTimeoutMs) {
      this.ssl = ssl;
      this.connectTimeoutMs = Math.max(1, connectTimeoutMs);
      this.readTimeoutMs = Math.max(0, readTimeoutMs);
    }

    private Socket wrap(Socket tcp, String host, int port) throws IOException {
      Socket tls = ssl.createSocket(tcp, host, port, true);
      tls.setSoTimeout(readTimeoutMs);
      return tls;
    }

    private Socket connectTcp(String host, int port, InetAddress localHost, Integer localPort)
        throws IOException {
      Socket tcp = new Socket(Proxy.NO_PROXY);
      if (localHost != null && localPort != null) {
        tcp.bind(new InetSocketAddress(localHost, localPort));
      }
      tcp.connect(new InetSocketAddress(host, port), connectTimeoutMs);
      tcp.setSoTimeout(readTimeoutMs);
      return tcp;
    }

    @Override
    public Socket createSocket(String host, int port) throws IOException {
      return wrap(connectTcp(host, port, null, null), host, port);
    }

    @Override
    public Socket createSocket(String host, int port, InetAddress localHost, int localPort)
        throws IOException {
      return wrap(connectTcp(host, port, localHost, localPort), host, port);
    }

    @Override
    public Socket createSocket(InetAddress host, int port) throws IOException {
      return createSocket(host.getHostName(), port);
    }

    @Override
    public Socket createSocket(
        InetAddress address, int port, InetAddress localAddress, int localPort) throws IOException {
      return wrap(
          connectTcp(address.getHostName(), port, localAddress, localPort),
          address.getHostName(),
          port);
    }

    @Override
    public Socket createSocket() throws IOException {
      Socket s = ssl.createSocket();
      s.setSoTimeout(readTimeoutMs);
      return s;
    }
  }
}
