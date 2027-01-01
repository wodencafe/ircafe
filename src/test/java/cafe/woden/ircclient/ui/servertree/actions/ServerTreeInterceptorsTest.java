package cafe.woden.ircclient.ui.servertree.actions;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.interceptors.api.InterceptorStorePort;
import cafe.woden.ircclient.model.InterceptorDefinition;
import cafe.woden.ircclient.model.TargetRef;
import javax.swing.JPanel;
import org.junit.jupiter.api.Test;

class ServerTreeInterceptorsTest {

  private static final TargetRef AUDIT = TargetRef.interceptor("libera", "audit");

  @Test
  void findsTheInterceptorOfATarget() {
    InterceptorStorePort store = mock(InterceptorStorePort.class);
    InterceptorDefinition paused = mock(InterceptorDefinition.class);
    when(store.interceptor("libera", "audit")).thenReturn(paused);
    ServerTreeInterceptors interceptors = interceptors(store);

    assertTrue(interceptors.available());
    assertSame(paused, interceptors.definition(AUDIT));
    assertFalse(interceptors.isEnabled(AUDIT));

    TargetRef unknown = TargetRef.interceptor("libera", "other");
    assertNull(interceptors.definition(unknown));
    assertTrue(interceptors.isEnabled(unknown));
    assertNull(interceptors.definition(new TargetRef("libera", "#cat")));
    assertNull(interceptors.definition(null));
  }

  @Test
  void hasNoInterceptorsWithoutAStore() {
    ServerTreeInterceptors interceptors = interceptors(null);

    assertFalse(interceptors.available());
    assertNull(interceptors.definition(AUDIT));
    assertTrue(interceptors.isEnabled(AUDIT));
    assertDoesNotThrow(() -> interceptors.setEnabled(AUDIT, false));
    assertDoesNotThrow(() -> interceptors.refresh("libera", "audit"));
  }

  private static ServerTreeInterceptors interceptors(InterceptorStorePort store) {
    return new ServerTreeInterceptors(
        new ServerTreeInterceptorActions(),
        new JPanel(),
        store,
        "Interceptors",
        ref -> {},
        ref -> {},
        ref -> {},
        ref -> null,
        serverId -> null,
        node -> {});
  }
}
