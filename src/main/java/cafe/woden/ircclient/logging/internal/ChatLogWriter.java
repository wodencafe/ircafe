package cafe.woden.ircclient.logging.internal;

@FunctionalInterface
public interface ChatLogWriter {
  void log(LogLine line);
}
