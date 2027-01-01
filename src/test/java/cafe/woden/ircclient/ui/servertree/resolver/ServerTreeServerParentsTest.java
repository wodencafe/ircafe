package cafe.woden.ircclient.ui.servertree.resolver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import cafe.woden.ircclient.ui.servertree.state.ServerTreeBouncerServers;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.swing.tree.DefaultMutableTreeNode;
import org.junit.jupiter.api.Test;

class ServerTreeServerParentsTest {

  private final DefaultMutableTreeNode ircRoot = new DefaultMutableTreeNode("IRC");
  private final Map<String, DefaultMutableTreeNode> groups = new HashMap<>();
  private final List<String> servers = new ArrayList<>(List.of("work"));
  private final ServerTreeBouncerServers bouncers = new ServerTreeBouncerServers();
  private final ServerTreeServerParents parents =
      new ServerTreeServerParents(
          new ServerTreeServerParentResolver(),
          bouncers,
          servers::contains,
          servers::add,
          ircRoot,
          (backendId, bouncer) -> groups.get(backendId + "/" + bouncer));

  @Test
  void addsAMissingBouncerOnce() {
    DefaultMutableTreeNode group = new DefaultMutableTreeNode("Networks");
    groups.put("znc/away", group);

    assertSame(group, parents.parentFor("znc:away:libera"));
    assertSame(group, parents.parentFor("znc:away:oftc"));
    assertEquals(List.of("work", "away"), servers);
  }

  @Test
  void prefersTheKnownBouncer() {
    DefaultMutableTreeNode group = new DefaultMutableTreeNode("Networks");
    groups.put("soju/work", group);
    bouncers.replaceOrigins(Map.of("soju:away:libera", "work"));

    assertSame(group, parents.parentFor("soju:away:libera"));
    assertEquals(List.of("work"), servers);
  }

  @Test
  void fallsBackToTheIrcNode() {
    assertSame(ircRoot, parents.parentFor("libera"));
    assertSame(ircRoot, parents.parentFor("soju:work:libera"));
    assertSame(ircRoot, parents.parentFor("soju:libera"));
    assertSame(ircRoot, parents.parentFor(null));
    assertEquals(List.of("work"), servers);
  }
}
