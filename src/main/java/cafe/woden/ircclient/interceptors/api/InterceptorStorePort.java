package cafe.woden.ircclient.interceptors.api;

import cafe.woden.ircclient.model.InterceptorDefinition;
import cafe.woden.ircclient.notify.spi.CustomSoundFileExtensionProvider;
import io.reactivex.rxjava3.core.Flowable;
import java.io.File;
import java.util.List;
import org.jmolecules.architecture.hexagonal.SecondaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** Reads and edits interceptor definitions and their captured hits. */
@ApplicationLayer
@SecondaryPort
public interface InterceptorStorePort {

  record Change(String serverId, String interceptorId) {}

  record ScopedInterceptorRef(String serverId, String interceptorId) {}

  /** Emits once for every change to a server's interceptors or their hits. */
  Flowable<Change> changes();

  List<CustomSoundFileExtensionProvider> soundFileExtensionProviders();

  /** Preview interceptor sound settings without waiting for a real interceptor hit. */
  void previewSoundOverride(String soundId, boolean useCustom, String customPath);

  /**
   * Import a custom interceptor sound into IRCafe's runtime sounds directory and return its
   * relative path.
   */
  String importInterceptorCustomSoundFile(File source) throws Exception;

  InterceptorDefinition createInterceptor(String serverId, String requestedName);

  boolean renameInterceptor(String serverId, String interceptorId, String requestedName);

  boolean setInterceptorEnabled(String serverId, String interceptorId, boolean enabled);

  boolean removeInterceptor(String serverId, String interceptorId);

  List<InterceptorDefinition> listInterceptors(String serverId);

  List<ScopedInterceptorRef> listInterceptorRefsForBaseServer(String serverId);

  InterceptorDefinition interceptor(String serverId, String interceptorId);

  String interceptorName(String serverId, String interceptorId);

  boolean saveInterceptor(String serverId, InterceptorDefinition updated);

  List<InterceptorHit> listHits(String serverId, String interceptorId, int maxRows);

  int totalHitCount(String serverId);

  int hitCount(String serverId, String interceptorId);

  void clearHits(String serverId, String interceptorId);

  int clearHits(String serverId, String interceptorId, List<InterceptorHit> selectedHits);

  void clearServer(String serverId);

  /** Clears only captured hits for a server while preserving persisted interceptor definitions. */
  void clearServerHits(String serverId);
}
