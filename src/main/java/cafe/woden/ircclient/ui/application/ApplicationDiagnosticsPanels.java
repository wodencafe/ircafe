package cafe.woden.ircclient.ui.application;

import cafe.woden.ircclient.config.api.InstalledPluginsPort;
import cafe.woden.ircclient.diagnostics.api.ApplicationDiagnosticsPort;
import cafe.woden.ircclient.diagnostics.api.JfrRuntimeEventsPort;
import cafe.woden.ircclient.diagnostics.api.RuntimeDiagnosticEvent;
import cafe.woden.ircclient.diagnostics.api.SpringRuntimeEventsPort;
import cafe.woden.ircclient.ui.localization.UiMessages;
import io.reactivex.rxjava3.core.Flowable;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

/** The diagnostics views listed under the server tree's application node. */
public record ApplicationDiagnosticsPanels(
    RuntimeEventsPanel unhandledErrors,
    RuntimeEventsPanel assertjSwing,
    RuntimeEventsPanel jhiccup,
    InboundDedupDiagnosticsPanel inboundDedup,
    RuntimeEventsPanel plugins,
    JfrDiagnosticsPanel jfr,
    RuntimeEventsPanel springEvents) {

  private static final UiMessages MESSAGES = UiMessages.bundledDefaults();
  private static final int MAX_APPLICATION_EVENTS = 1200;
  private static final int MAX_SPRING_EVENTS = 600;

  /** Spring events scanned for dedup rows; higher because most of them are unrelated. */
  private static final int MAX_SPRING_EVENTS_FOR_DEDUP = 1200;

  public ApplicationDiagnosticsPanels {
    Objects.requireNonNull(unhandledErrors, "unhandledErrors");
    Objects.requireNonNull(assertjSwing, "assertjSwing");
    Objects.requireNonNull(jhiccup, "jhiccup");
    Objects.requireNonNull(inboundDedup, "inboundDedup");
    Objects.requireNonNull(plugins, "plugins");
    Objects.requireNonNull(jfr, "jfr");
    Objects.requireNonNull(springEvents, "springEvents");
  }

  /** Builds the panels. A null diagnostics port leaves its panels empty. */
  public static ApplicationDiagnosticsPanels create(
      ApplicationDiagnosticsPort applicationDiagnostics,
      JfrRuntimeEventsPort jfrEvents,
      SpringRuntimeEventsPort springEvents,
      InstalledPluginsPort installedPlugins) {
    return new ApplicationDiagnosticsPanels(
        eventsPanel(
            MESSAGES.text("chatDock.runtime.unhandledErrors.title"),
            MESSAGES.text("chatDock.runtime.unhandledErrors.subtitle"),
            "uncaught",
            applicationDiagnostics,
            port -> port.recentUnhandledErrorEvents(MAX_APPLICATION_EVENTS),
            ApplicationDiagnosticsPort::clearUnhandledErrorEvents,
            ApplicationDiagnosticsPort::unhandledErrorChangeStream),
        eventsPanel(
            MESSAGES.text("chatDock.runtime.assertj.title"),
            MESSAGES.text("chatDock.runtime.assertj.subtitle"),
            "assertj-swing",
            applicationDiagnostics,
            port -> port.recentAssertjSwingEvents(MAX_APPLICATION_EVENTS),
            ApplicationDiagnosticsPort::clearAssertjSwingEvents,
            ApplicationDiagnosticsPort::assertjSwingChangeStream),
        eventsPanel(
            MESSAGES.text("chatDock.runtime.jhiccup.title"),
            MESSAGES.text("chatDock.runtime.jhiccup.subtitle"),
            "jhiccup",
            applicationDiagnostics,
            port -> port.recentJhiccupEvents(MAX_APPLICATION_EVENTS),
            ApplicationDiagnosticsPort::clearJhiccupEvents,
            ApplicationDiagnosticsPort::jhiccupChangeStream),
        new InboundDedupDiagnosticsPanel(
            () ->
                springEvents != null
                    ? springEvents.recentEvents(MAX_SPRING_EVENTS_FOR_DEDUP)
                    : List.of(),
            springEvents != null ? springEvents.changeStream() : null),
        new RuntimeEventsPanel(
            MESSAGES.text("chatDock.runtime.plugins.title"),
            MESSAGES.text("chatDock.runtime.plugins.subtitle"),
            () -> InstalledPluginRuntimeEvents.build(installedPlugins),
            null,
            "plugins",
            null),
        new JfrDiagnosticsPanel(jfrEvents),
        eventsPanel(
            MESSAGES.text("chatDock.runtime.springEvents.title"),
            MESSAGES.text("chatDock.runtime.springEvents.subtitle"),
            "spring-events",
            springEvents,
            port -> port.recentEvents(MAX_SPRING_EVENTS),
            SpringRuntimeEventsPort::clearEvents,
            SpringRuntimeEventsPort::changeStream));
  }

  private static <P> RuntimeEventsPanel eventsPanel(
      String title,
      String subtitle,
      String exportBaseName,
      P port,
      Function<P, List<RuntimeDiagnosticEvent>> recentEvents,
      Consumer<P> clearEvents,
      Function<P, Flowable<?>> changeStream) {
    return new RuntimeEventsPanel(
        title,
        subtitle,
        () -> port != null ? recentEvents.apply(port) : List.of(),
        () -> {
          if (port != null) clearEvents.accept(port);
        },
        exportBaseName,
        port != null ? changeStream.apply(port) : null);
  }
}
