package cafe.woden.ircclient.ui.servertree.state;

import cafe.woden.ircclient.diagnostics.api.JfrRuntimeEventsPort;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.localization.UiMessages;
import cafe.woden.ircclient.ui.servertree.model.ServerTreeNodeData;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;

/** Owns the nodes below the application root, their labels and the flight recorder state. */
public final class ServerTreeApplicationNodes {

  private static final UiMessages MESSAGES = UiMessages.bundledDefaults();

  private static final String UNHANDLED_ERRORS_LABEL =
      MESSAGES.text("serverTree.applicationNode.unhandledErrors");
  private static final String ASSERTJ_SWING_LABEL =
      MESSAGES.text("serverTree.applicationNode.assertjSwing");
  private static final String JHICCUP_LABEL = MESSAGES.text("serverTree.applicationNode.jhiccup");
  private static final String INBOUND_DEDUP_LABEL =
      MESSAGES.text("serverTree.applicationNode.inboundDedup");
  private static final String PLUGINS_LABEL = MESSAGES.text("serverTree.applicationNode.plugins");
  private static final String JFR_LABEL = MESSAGES.text("serverTree.applicationNode.jfr");
  private static final String SPRING_LABEL = MESSAGES.text("serverTree.applicationNode.spring");
  private static final String TERMINAL_LABEL = MESSAGES.text("serverTree.applicationNode.terminal");

  private final DefaultMutableTreeNode applicationRoot;
  private final Map<TargetRef, DefaultMutableTreeNode> leaves;
  private final DefaultTreeModel model;
  private final JfrRuntimeEventsPort jfrRuntimeEventsService;
  private final LinkedHashMap<TargetRef, String> builtInLabelsByRef = new LinkedHashMap<>();
  private final TargetRef jfrRef = TargetRef.applicationJfr();

  /**
   * @param jfrRuntimeEventsService may be null; the flight recorder then counts as active
   */
  public ServerTreeApplicationNodes(
      DefaultMutableTreeNode applicationRoot,
      Map<TargetRef, DefaultMutableTreeNode> leaves,
      DefaultTreeModel model,
      JfrRuntimeEventsPort jfrRuntimeEventsService) {
    this.applicationRoot = Objects.requireNonNull(applicationRoot, "applicationRoot");
    this.leaves = Objects.requireNonNull(leaves, "leaves");
    this.model = Objects.requireNonNull(model, "model");
    this.jfrRuntimeEventsService = jfrRuntimeEventsService;
    builtInLabelsByRef.put(TargetRef.applicationUnhandledErrors(), UNHANDLED_ERRORS_LABEL);
    builtInLabelsByRef.put(TargetRef.applicationAssertjSwing(), ASSERTJ_SWING_LABEL);
    builtInLabelsByRef.put(TargetRef.applicationJhiccup(), JHICCUP_LABEL);
    builtInLabelsByRef.put(TargetRef.applicationInboundDedup(), INBOUND_DEDUP_LABEL);
    builtInLabelsByRef.put(TargetRef.applicationPlugins(), PLUGINS_LABEL);
    builtInLabelsByRef.put(jfrRef, JFR_LABEL);
    builtInLabelsByRef.put(TargetRef.applicationSpring(), SPRING_LABEL);
    builtInLabelsByRef.put(TargetRef.applicationTerminal(), TERMINAL_LABEL);
  }

  public void initialize() {
    applicationRoot.removeAllChildren();
    for (Map.Entry<TargetRef, String> entry : builtInLabelsByRef.entrySet()) {
      addLeaf(entry.getKey(), entry.getValue());
    }
  }

  public void addLeaf(TargetRef ref, String label) {
    if (ref == null) return;
    String normalizedLabel = Objects.toString(label, "").trim();
    String nodeLabel = normalizedLabel.isEmpty() ? labelFor(ref) : normalizedLabel;
    DefaultMutableTreeNode leaf =
        new DefaultMutableTreeNode(new ServerTreeNodeData(ref, nodeLabel));
    leaves.put(ref, leaf);
    applicationRoot.add(leaf);
  }

  public String labelFor(TargetRef ref) {
    if (ref == null) return "";
    String known = builtInLabelsByRef.get(ref);
    if (known != null && !known.isBlank()) return known;
    return Objects.toString(ref.target(), "");
  }

  public boolean isJfrActive() {
    return jfrRuntimeEventsService == null || jfrRuntimeEventsService.isEnabled();
  }

  /** Redraws the flight recorder node after recording was turned on or off. */
  public void refreshJfrNode() {
    DefaultMutableTreeNode node = leaves.get(jfrRef);
    if (node != null) model.nodeChanged(node);
  }
}
