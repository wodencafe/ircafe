package cafe.woden.ircclient.ui.servertree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.diagnostics.api.JfrRuntimeEventsPort;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.controls.ConnectButton;
import cafe.woden.ircclient.ui.controls.DisconnectButton;
import cafe.woden.ircclient.ui.servertree.model.ServerTreeNodeData;
import java.awt.Component;
import java.awt.Container;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.event.TreeModelEvent;
import javax.swing.event.TreeModelListener;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Checks in a real tree that the flight recorder node shows whether recording is on. */
class ServerTreeDockableJfrNodeTest {

  private final AtomicBoolean enabled = new AtomicBoolean(true);
  private final AtomicReference<PropertyChangeListener> stateListener = new AtomicReference<>();
  private ServerTreeDockable dockable;

  @AfterEach
  void closeTree() throws Exception {
    onEdt(
        () -> {
          dockable.shutdown();
          return null;
        });
  }

  @Test
  void tooltipFollowsTheRecorder() throws Exception {
    openTree(recorder());
    assertTrue(tooltip().contains("are active"), tooltip());

    enabled.set(false);

    assertTrue(tooltip().contains("are disabled"), tooltip());
  }

  @Test
  void countsAsActiveWithoutARecorder() throws Exception {
    openTree(null);

    assertTrue(tooltip().contains("are active"), tooltip());
  }

  @Test
  void refreshesOnlyItsOwnNodeWhenTheRecorderChanges() throws Exception {
    openTree(recorder());
    List<Object> changed = new ArrayList<>();
    onEdt(
        () -> {
          tree(dockable).getModel().addTreeModelListener(recordChanges(changed));
          return null;
        });

    stateListener.get().propertyChange(new PropertyChangeEvent(this, "other", null, null));
    assertEquals(List.of(), onEdt(() -> List.copyOf(changed)));

    stateListener
        .get()
        .propertyChange(new PropertyChangeEvent(this, JfrRuntimeEventsPort.PROP_STATE, null, null));
    assertEquals(List.of(jfrNode()), onEdt(() -> List.copyOf(changed)));
  }

  private JfrRuntimeEventsPort recorder() {
    JfrRuntimeEventsPort recorder = mock(JfrRuntimeEventsPort.class);
    when(recorder.isEnabled()).thenAnswer(call -> enabled.get());
    doAnswer(
            call -> {
              stateListener.set(call.getArgument(0));
              return null;
            })
        .when(recorder)
        .addStateListener(any());
    return recorder;
  }

  private void openTree(JfrRuntimeEventsPort recorder) throws Exception {
    dockable =
        onEdt(
            () ->
                ServerTreeDockableTestSupport.newDockable(
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    new ConnectButton(),
                    new DisconnectButton(),
                    null,
                    null,
                    null,
                    null,
                    null,
                    recorder));
    onEdt(() -> null);
  }

  private DefaultMutableTreeNode jfrNode() throws Exception {
    return onEdt(
        () -> {
          DefaultMutableTreeNode root =
              (DefaultMutableTreeNode) tree(dockable).getModel().getRoot();
          return Collections.list(root.preorderEnumeration()).stream()
              .map(DefaultMutableTreeNode.class::cast)
              .filter(
                  node ->
                      node.getUserObject() instanceof ServerTreeNodeData data
                          && TargetRef.applicationJfr().equals(data.ref))
              .findFirst()
              .orElseThrow();
        });
  }

  private String tooltip() throws Exception {
    DefaultMutableTreeNode node = jfrNode();
    return onEdt(
        () -> {
          JTree tree = tree(dockable);
          TreePath path = new TreePath(node.getPath());
          tree.makeVisible(path);
          tree.setSize(tree.getPreferredSize());
          Rectangle row = tree.getPathBounds(path);
          return tree.getToolTipText(
              new MouseEvent(
                  tree, MouseEvent.MOUSE_MOVED, 0, 0, row.x + 2, row.y + row.height / 2, 0, false));
        });
  }

  private static TreeModelListener recordChanges(List<Object> changed) {
    return new TreeModelListener() {
      @Override
      public void treeNodesChanged(TreeModelEvent event) {
        Collections.addAll(changed, event.getChildren());
      }

      @Override
      public void treeNodesInserted(TreeModelEvent event) {}

      @Override
      public void treeNodesRemoved(TreeModelEvent event) {}

      @Override
      public void treeStructureChanged(TreeModelEvent event) {}
    };
  }

  private static JTree tree(Container parent) {
    for (Component child : parent.getComponents()) {
      if (child instanceof JTree tree) return tree;
      if (child instanceof Container container) {
        JTree tree = tree(container);
        if (tree != null) return tree;
      }
    }
    return null;
  }

  private static <T> T onEdt(Callable<T> action) throws Exception {
    FutureTask<T> task = new FutureTask<>(action);
    SwingUtilities.invokeLater(task);
    return task.get();
  }
}
