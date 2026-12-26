package cafe.woden.ircclient.ui.coordinator;

import cafe.woden.ircclient.ignore.api.IgnoreListCommandPort;
import cafe.woden.ircclient.ignore.api.IgnoreMaskNormalizer;
import cafe.woden.ircclient.ignore.api.IgnoreStatusPort;
import cafe.woden.ircclient.irc.IrcEvent.NickInfo;
import cafe.woden.ircclient.irc.roster.UserListPort;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.chat.ChatDockable;
import cafe.woden.ircclient.ui.localization.UiMessages;
import cafe.woden.ircclient.ui.userlist.NickContextMenuFactory;
import java.awt.Component;
import java.util.Objects;
import java.util.function.Supplier;
import javax.swing.JOptionPane;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;

/** Owns nick context-menu rendering and ignore prompt flows for {@link ChatDockable}. */
public final class ChatNickContextCoordinator {

  private static final UiMessages MESSAGES = UiMessages.bundledDefaults();

  private final IgnoreListCommandPort ignoreListCommands;
  private final IgnoreStatusPort ignoreStatus;
  private final UserListPort userListStore;
  private final NickContextMenuFactory.NickContextMenu nickContextMenu;
  private final Supplier<TargetRef> activeTargetSupplier;
  private final Component dialogParent;

  public ChatNickContextCoordinator(
      IgnoreListCommandPort ignoreListCommands,
      IgnoreStatusPort ignoreStatus,
      UserListPort userListStore,
      NickContextMenuFactory.NickContextMenu nickContextMenu,
      Supplier<TargetRef> activeTargetSupplier,
      Component dialogParent) {
    this.ignoreListCommands = ignoreListCommands;
    this.ignoreStatus = ignoreStatus;
    this.userListStore = Objects.requireNonNull(userListStore, "userListStore");
    this.nickContextMenu = Objects.requireNonNull(nickContextMenu, "nickContextMenu");
    this.activeTargetSupplier =
        Objects.requireNonNull(activeTargetSupplier, "activeTargetSupplier");
    this.dialogParent = Objects.requireNonNull(dialogParent, "dialogParent");
  }

  public JPopupMenu nickContextMenuFor(String nick) {
    if (nick == null || nick.isBlank()) return null;
    return nickContextMenuFor(activeTargetSupplier.get(), nick);
  }

  public JPopupMenu nickContextMenuFor(TargetRef target, String nick) {
    if (nick == null || nick.isBlank()) return null;
    if (target == null) return null;

    String sid = ignoreScopeServerId(target);
    if (sid.isEmpty()) return null;

    String normalizedNick = nick.trim();
    if (normalizedNick.isEmpty()) return null;

    NickInfo nickInfo = findNickInfo(target, normalizedNick);
    String hostmask = Objects.toString(nickInfo == null ? "" : nickInfo.hostmask(), "").trim();

    IgnoreStatusPort.Status status =
        (ignoreStatus == null)
            ? new IgnoreStatusPort.Status(false, false, false, "")
            : ignoreStatus.status(sid, normalizedNick, hostmask);

    return nickContextMenu.forNick(
        target,
        normalizedNick,
        new NickContextMenuFactory.IgnoreMark(status.hard(), status.soft()));
  }

  public void promptIgnore(TargetRef target, String nick, boolean removing, boolean soft) {
    if (ignoreListCommands == null) return;
    if (target == null) return;
    String sid = ignoreScopeServerId(target);
    if (sid.isEmpty()) return;

    String normalizedNick = Objects.toString(nick, "").trim();
    if (normalizedNick.isEmpty()) return;

    NickInfo nickInfo = findNickInfo(target, normalizedNick);
    String hostmask = Objects.toString(nickInfo == null ? "" : nickInfo.hostmask(), "").trim();
    String seedBase =
        (ignoreStatus == null)
            ? normalizedNick
            : ignoreStatus.bestSeedForMask(sid, normalizedNick, hostmask);
    String seed = IgnoreMaskNormalizer.normalizeMaskOrNickToHostmask(seedBase);

    String title = ignorePromptTitle(removing, soft);
    String message = ignorePromptMessage(removing, soft, normalizedNick, seed);

    int result =
        JOptionPane.showConfirmDialog(
            SwingUtilities.getWindowAncestor(dialogParent),
            "<html>" + message + "</html>",
            title,
            JOptionPane.OK_CANCEL_OPTION,
            JOptionPane.QUESTION_MESSAGE);

    if (result != JOptionPane.OK_OPTION) return;

    boolean changed;
    if (soft) {
      changed =
          removing
              ? ignoreListCommands.removeSoftMask(sid, seed)
              : ignoreListCommands.addSoftMask(sid, seed);
    } else {
      changed =
          removing
              ? ignoreListCommands.removeMask(sid, seed)
              : ignoreListCommands.addMask(sid, seed);
    }

    if (!changed) {
      JOptionPane.showMessageDialog(
          SwingUtilities.getWindowAncestor(dialogParent),
          message("nickContext.ignorePrompt.noChange"),
          title,
          JOptionPane.INFORMATION_MESSAGE);
    }
  }

  private static String ignorePromptTitle(boolean removing, boolean soft) {
    if (soft) {
      return message(
          removing
              ? "nickContext.ignorePrompt.soft.remove.title"
              : "nickContext.ignorePrompt.soft.add.title");
    }
    return message(
        removing
            ? "nickContext.ignorePrompt.hard.remove.title"
            : "nickContext.ignorePrompt.hard.add.title");
  }

  private static String ignorePromptMessage(
      boolean removing, boolean soft, String normalizedNick, String seed) {
    String nick = escapeHtml(normalizedNick);
    String mask = escapeHtml(seed);
    if (soft) {
      return message(
          removing
              ? "nickContext.ignorePrompt.soft.remove.message"
              : "nickContext.ignorePrompt.soft.add.message",
          nick,
          mask);
    }
    return message(
        removing
            ? "nickContext.ignorePrompt.hard.remove.message"
            : "nickContext.ignorePrompt.hard.add.message",
        nick,
        mask);
  }

  private NickInfo findNickInfo(TargetRef target, String nick) {
    if (target == null || nick == null || nick.isBlank()) return null;
    if (!target.isChannel()) return null;

    try {
      for (NickInfo nickInfo : userListStore.get(target.serverId(), target.target())) {
        if (nickInfo == null) continue;
        if (nickInfo.nick() == null) continue;
        if (nickInfo.nick().equalsIgnoreCase(nick)) return nickInfo;
      }
    } catch (Exception ignored) {
      // Defensive: userListStore should never throw, but context menus should never crash the UI.
    }

    return null;
  }

  private static String escapeHtml(String value) {
    String input = Objects.toString(value, "");
    return input
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;");
  }

  private static String ignoreScopeServerId(TargetRef target) {
    if (target == null) return "";
    String sid = Objects.toString(target.serverId(), "").trim();
    if (sid.isEmpty()) return "";
    String token = Objects.toString(target.networkQualifierToken(), "").trim();
    return token.isEmpty() ? sid : TargetRef.withNetworkQualifier(sid, token);
  }

  private static String message(String code, Object... args) {
    return MESSAGES.text(code, args);
  }
}
