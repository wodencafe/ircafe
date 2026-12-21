package cafe.woden.ircclient.ui.settings.theme;

import cafe.woden.ircclient.ui.util.UiColorKeys;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import javax.swing.JComponent;
import javax.swing.Painter;
import javax.swing.UIManager;
import javax.swing.plaf.UIResource;

/**
 * Painters for the stock Nimbus widgets whose artwork is drawn for a light desktop.
 *
 * <p>Nimbus derives check boxes, radio buttons, buttons, progress bars and split dividers from a
 * few base colours with fixed brightness offsets. On a dark palette those offsets produce light
 * check boxes, disabled buttons brighter than enabled ones, a glossy progress bar and pale popup
 * menu backgrounds. These painters draw the same widgets from the variant's own surface, text and
 * accent colours.
 */
final class NimbusDarkWidgetPainters {
  private static final String[] BUTTON_STATES = {
    "Enabled",
    "Disabled",
    "Focused",
    "MouseOver",
    "Pressed",
    "Focused+MouseOver",
    "Focused+Pressed",
    "Default",
    "Default+Focused",
    "Default+MouseOver",
    "Default+Pressed",
    "Default+Focused+MouseOver",
    "Default+Focused+Pressed"
  };
  private static final String[] TOGGLE_STATES = {
    "Enabled",
    "Disabled",
    "Focused",
    "MouseOver",
    "Pressed",
    "Focused+MouseOver",
    "Focused+Pressed",
    "Selected",
    "Disabled+Selected",
    "Focused+Selected",
    "MouseOver+Selected",
    "Pressed+Selected",
    "Focused+MouseOver+Selected",
    "Focused+Pressed+Selected"
  };
  private static final String[] PROGRESS_STATES = {"Enabled", "Disabled"};

  private NimbusDarkWidgetPainters() {}

  /** Installs the painters from the palette that is currently in {@link UIManager}. */
  static void apply() {
    Palette palette = Palette.current();
    if (palette == null) return;
    applyButtons(palette);
    applyChecks(palette);
    applyProgressBar(palette);
    applySplitDivider(palette);
    applySeparators(palette);
  }

  private record Palette(
      Color panel,
      Color text,
      Color disabledText,
      Color focus,
      Color selection,
      Color selectionText,
      Color button,
      Color accent) {
    static Palette current() {
      Color panel = UIManager.getColor(UiColorKeys.PANEL_BACKGROUND);
      Color text = UIManager.getColor(UiColorKeys.TEXT);
      Color focus = UIManager.getColor(UiColorKeys.NIMBUS_FOCUS);
      Color selection = UIManager.getColor(UiColorKeys.NIMBUS_SELECTION_BACKGROUND);
      if (panel == null || text == null || focus == null || selection == null) return null;
      Color disabledText = UIManager.getColor(UiColorKeys.NIMBUS_DISABLED_TEXT);
      if (disabledText == null) disabledText = ThemeColorUtils.mix(panel, text, 0.5);
      Color selectionText = UIManager.getColor(UiColorKeys.NIMBUS_SELECTED_TEXT);
      if (selectionText == null) selectionText = text;
      // Buttons keep a hint of the variant hue so they still belong to the theme.
      Color button =
          ThemeColorUtils.mix(
              ThemeColorUtils.lighten(panel, 0.10),
              ThemeColorUtils.mix(selection, focus, 0.2),
              0.3);
      // Filled marks (checked boxes, progress) are lifted off the panel, then held dark enough
      // to carry the dimmer of the two text colours.
      Color accent =
          ThemeColorUtils.ensureContrastAgainstBackground(
              ThemeColorUtils.ensureContrastAgainstBackground(
                  ThemeColorUtils.mix(selection, focus, 0.5), panel, 3.0),
              ThemeColorUtils.contrastRatio(text, panel)
                      < ThemeColorUtils.contrastRatio(selectionText, panel)
                  ? text
                  : selectionText,
              4.6);
      return new Palette(
          panel, text, disabledText, focus, selection, selectionText, button, accent);
    }

    Color outline() {
      return ThemeColorUtils.ensureContrastAgainstBackground(
          ThemeColorUtils.mix(panel, text, 0.36), panel, 3.0);
    }

    Color faintOutline() {
      return ThemeColorUtils.mix(panel, text, 0.16);
    }

    Color well() {
      return ThemeColorUtils.darken(panel, 0.22);
    }
  }

  private static void applyButtons(Palette p) {
    for (String state : BUTTON_STATES) {
      UIManager.put("Button[" + state + "].backgroundPainter", buttonPainter(p, state, false));
    }
    for (String state : TOGGLE_STATES) {
      UIManager.put(
          "ToggleButton[" + state + "].backgroundPainter",
          buttonPainter(p, state, state.contains("Selected")));
    }
    Color selectedDisabled = ThemeColorUtils.mix(p.panel(), p.selection(), 0.45);
    UIManager.put(
        "ToggleButton[Disabled+Selected].textForeground",
        new javax.swing.plaf.ColorUIResource(
            ThemeColorUtils.ensureContrastAgainstBackground(
                p.disabledText(), selectedDisabled, 3.0)));
  }

  private static Painter<JComponent> buttonPainter(Palette p, String state, boolean selected) {
    boolean disabled = state.contains("Disabled");
    boolean isDefault = state.contains("Default");
    Color fill = selected ? ThemeColorUtils.mix(p.button(), p.selection(), 0.8) : p.button();
    if (isDefault) fill = ThemeColorUtils.mix(fill, p.focus(), 0.22);
    Color border = ThemeColorUtils.lighten(fill, 0.16);
    if (isDefault || selected) border = ThemeColorUtils.mix(border, p.focus(), 0.55);
    if (state.contains("MouseOver")) {
      fill = ThemeColorUtils.lighten(fill, 0.07);
      border = ThemeColorUtils.lighten(border, 0.10);
    }
    if (state.contains("Pressed")) {
      fill = ThemeColorUtils.darken(fill, 0.16);
    }
    if (disabled) {
      // Recede towards the panel so a disabled button is never brighter than an enabled one.
      fill =
          selected
              ? ThemeColorUtils.mix(p.panel(), p.selection(), 0.45)
              : ThemeColorUtils.lighten(p.panel(), 0.03);
      border = p.faintOutline();
    }
    Color top = disabled ? fill : ThemeColorUtils.lighten(fill, 0.05);
    Color bottom = disabled ? fill : ThemeColorUtils.darken(fill, 0.06);
    double ownShade = state.contains("Pressed") ? -0.16 : state.contains("MouseOver") ? 0.07 : 0.0;
    return new ButtonPainter(
        top, bottom, border, state.contains("Focused") ? p.focus() : null, ownShade, disabled);
  }

  private static void applyChecks(Palette p) {
    for (String widget : new String[] {"CheckBox", "RadioButton"}) {
      boolean round = widget.equals("RadioButton");
      for (String state : TOGGLE_STATES) {
        boolean selected = state.contains("Selected");
        boolean disabled = state.contains("Disabled");
        Color fill = selected ? p.accent() : p.well();
        Color border = selected ? ThemeColorUtils.lighten(p.accent(), 0.14) : p.outline();
        Color mark = selected ? p.selectionText() : null;
        if (state.contains("MouseOver")) {
          fill = ThemeColorUtils.lighten(fill, 0.08);
          border =
              ThemeColorUtils.ensureContrastAgainstBackground(
                  ThemeColorUtils.lighten(p.focus(), 0.1), p.panel(), 3.0);
        }
        if (state.contains("Pressed")) fill = ThemeColorUtils.darken(fill, 0.18);
        if (disabled) {
          fill = selected ? ThemeColorUtils.mix(p.panel(), p.accent(), 0.4) : p.panel();
          border = selected ? fill : p.faintOutline();
          mark = selected ? ThemeColorUtils.mix(p.panel(), p.text(), 0.55) : null;
        }
        UIManager.put(
            widget + "[" + state + "].iconPainter",
            new CheckPainter(
                round, fill, border, mark, state.contains("Focused") ? p.focus() : null));
      }
    }
  }

  private static void applyProgressBar(Palette p) {
    for (String state : PROGRESS_STATES) {
      boolean disabled = state.equals("Disabled");
      Color fill = disabled ? ThemeColorUtils.mix(p.panel(), p.accent(), 0.4) : p.accent();
      Color track = disabled ? p.panel() : p.well();
      Color border = disabled ? p.faintOutline() : ThemeColorUtils.mix(p.panel(), p.text(), 0.22);
      String key = "ProgressBar[" + state;
      UIManager.put(key + "].backgroundPainter", new TrackPainter(track, border));
      UIManager.put(key + "].foregroundPainter", new FillPainter(fill, false));
      UIManager.put(key + "+Finished].foregroundPainter", new FillPainter(fill, false));
      UIManager.put(key + "+Indeterminate].foregroundPainter", new FillPainter(fill, true));
    }
    UIManager.put(
        "ProgressBar[Enabled].textForeground", new javax.swing.plaf.ColorUIResource(p.text()));
  }

  private static void applySplitDivider(Palette p) {
    Painter<JComponent> surface = new FlatPainter(p.panel());
    Painter<JComponent> grip = new GripPainter(ThemeColorUtils.mix(p.panel(), p.text(), 0.3));
    UIManager.put("SplitPane:SplitPaneDivider[Enabled].backgroundPainter", surface);
    UIManager.put(
        "SplitPane:SplitPaneDivider[Focused].backgroundPainter",
        new FlatPainter(ThemeColorUtils.mix(p.panel(), p.focus(), 0.35)));
    UIManager.put("SplitPane:SplitPaneDivider[Enabled].foregroundPainter", grip);
    UIManager.put("SplitPane:SplitPaneDivider[Enabled+Vertical].foregroundPainter", grip);
  }

  private static void applySeparators(Palette p) {
    // The stock separators are a light, embossed double rule.
    Painter<JComponent> rule = new RulePainter(ThemeColorUtils.mix(p.panel(), p.text(), 0.14));
    UIManager.put("PopupMenuSeparator[Enabled].backgroundPainter", rule);
    UIManager.put("Separator[Enabled].backgroundPainter", rule);

    // The stock popup background is a light gradient. Menu items cover most of it, but it shows
    // through as pale bars around every separator.
    Color popup = UIManager.getColor(UiColorKeys.POPUP_MENU_BACKGROUND);
    if (popup == null) popup = ThemeColorUtils.lighten(p.panel(), 0.03);
    Color edge = UIManager.getColor(UiColorKeys.NIMBUS_BORDER);
    if (edge == null) edge = p.faintOutline();
    Painter<JComponent> surface = new FramePainter(popup, edge);
    UIManager.put("PopupMenu[Enabled].backgroundPainter", surface);
    UIManager.put("PopupMenu[Disabled].backgroundPainter", surface);
  }

  private static Graphics2D smooth(Graphics2D g) {
    Graphics2D copy = (Graphics2D) g.create();
    copy.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    copy.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    return copy;
  }

  /**
   * Rounded button body inside the two pixel margin Nimbus reserves for the focus ring.
   *
   * <p>Like the stock painter, a background the application set on the button itself wins over the
   * theme fill; {@code ownShade} lightens or darkens it for hover and pressed, and {@code muted}
   * fades it towards the theme's disabled fill.
   */
  record ButtonPainter(
      Color top, Color bottom, Color border, Color ring, double ownShade, boolean muted)
      implements Painter<JComponent> {
    @Override
    public void paint(Graphics2D g, JComponent c, int width, int height) {
      if (width <= 6 || height <= 6) return;
      Color fillTop = top;
      Color fillBottom = bottom;
      Color edge = border;
      Color own = c != null ? c.getBackground() : null;
      if (own != null && !(own instanceof UIResource) && own.getAlpha() == 255) {
        Color base =
            ownShade >= 0
                ? ThemeColorUtils.lighten(own, ownShade)
                : ThemeColorUtils.darken(own, -ownShade);
        if (muted) base = ThemeColorUtils.mix(base, top, 0.6);
        fillTop = muted ? base : ThemeColorUtils.lighten(base, 0.05);
        fillBottom = muted ? base : ThemeColorUtils.darken(base, 0.06);
        edge = ThemeColorUtils.darken(base, 0.3);
      }
      Graphics2D g2 = smooth(g);
      try {
        if (ring != null) {
          g2.setColor(ring);
          g2.fill(new RoundRectangle2D.Float(0.5f, 0.5f, width - 1f, height - 1f, 10f, 10f));
        }
        g2.setColor(edge);
        g2.fill(new RoundRectangle2D.Float(2f, 2f, width - 4f, height - 4f, 8f, 8f));
        g2.setPaint(new GradientPaint(0f, 3f, fillTop, 0f, height - 3f, fillBottom));
        g2.fill(new RoundRectangle2D.Float(3f, 3f, width - 6f, height - 6f, 6f, 6f));
      } finally {
        g2.dispose();
      }
    }
  }

  /** Check box or radio button indicator; {@code mark} is null when unchecked. */
  record CheckPainter(boolean round, Color fill, Color border, Color mark, Color ring)
      implements Painter<JComponent> {
    @Override
    public void paint(Graphics2D g, JComponent c, int width, int height) {
      float size = Math.min(width, height);
      if (size < 8f) return;
      Graphics2D g2 = smooth(g);
      try {
        g2.translate((width - size) / 2.0, (height - size) / 2.0);
        if (ring != null) {
          g2.setColor(ring);
          g2.fill(shape(0.5f, size - 1f, 7f));
        }
        g2.setColor(border);
        g2.fill(shape(2f, size - 4f, 5f));
        g2.setColor(fill);
        g2.fill(shape(3f, size - 6f, 3f));
        if (mark == null) return;
        g2.setColor(mark);
        if (round) {
          float dot = size / 3f;
          g2.fill(new Ellipse2D.Float((size - dot) / 2f, (size - dot) / 2f, dot, dot));
        } else {
          float unit = size / 18f;
          Path2D.Float tick = new Path2D.Float();
          tick.moveTo(5.4f * unit, 9.3f * unit);
          tick.lineTo(8.0f * unit, 11.9f * unit);
          tick.lineTo(12.7f * unit, 6.3f * unit);
          g2.setStroke(new BasicStroke(1.9f * unit, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
          g2.draw(tick);
        }
      } finally {
        g2.dispose();
      }
    }

    private Shape shape(float inset, float size, float arc) {
      return round
          ? new Ellipse2D.Float(inset, inset, size, size)
          : new RoundRectangle2D.Float(inset, inset, size, size, arc, arc);
    }
  }

  /** Progress bar trough. */
  record TrackPainter(Color fill, Color border) implements Painter<JComponent> {
    @Override
    public void paint(Graphics2D g, JComponent c, int width, int height) {
      if (width <= 2 || height <= 2) return;
      Graphics2D g2 = smooth(g);
      try {
        g2.setColor(border);
        g2.fill(new RoundRectangle2D.Float(0f, 0f, width, height, 7f, 7f));
        g2.setColor(fill);
        g2.fill(new RoundRectangle2D.Float(1f, 1f, width - 2f, height - 2f, 5f, 5f));
      } finally {
        g2.dispose();
      }
    }
  }

  /** Progress bar value; {@code striped} draws one tile of the indeterminate animation. */
  record FillPainter(Color fill, boolean striped) implements Painter<JComponent> {
    @Override
    public void paint(Graphics2D g, JComponent c, int width, int height) {
      if (width <= 0 || height <= 4) return;
      Graphics2D g2 = smooth(g);
      try {
        g2.setColor(fill);
        if (striped) {
          float half = width / 2f;
          Path2D.Float stripe = new Path2D.Float();
          stripe.moveTo(0f, height - 2f);
          stripe.lineTo(half, 2f);
          stripe.lineTo(width, 2f);
          stripe.lineTo(half, height - 2f);
          stripe.closePath();
          g2.fill(stripe);
        } else if (width > 4) {
          g2.fill(new RoundRectangle2D.Float(2f, 2f, width - 4f, height - 4f, 4f, 4f));
        }
      } finally {
        g2.dispose();
      }
    }
  }

  record FlatPainter(Color fill) implements Painter<JComponent> {
    @Override
    public void paint(Graphics2D g, JComponent c, int width, int height) {
      g.setColor(fill);
      g.fillRect(0, 0, width, height);
    }
  }

  /** Flat surface with a one pixel frame. */
  record FramePainter(Color fill, Color border) implements Painter<JComponent> {
    @Override
    public void paint(Graphics2D g, JComponent c, int width, int height) {
      if (width <= 0 || height <= 0) return;
      g.setColor(fill);
      g.fillRect(0, 0, width, height);
      g.setColor(border);
      g.drawRect(0, 0, width - 1, height - 1);
    }
  }

  /** One pixel rule through the middle of a separator, along its long axis. */
  record RulePainter(Color color) implements Painter<JComponent> {
    @Override
    public void paint(Graphics2D g, JComponent c, int width, int height) {
      g.setColor(color);
      if (width >= height) {
        g.fillRect(0, height / 2, width, 1);
      } else {
        g.fillRect(width / 2, 0, 1, height);
      }
    }
  }

  /** Three dots along the long axis of a split divider. */
  record GripPainter(Color color) implements Painter<JComponent> {
    @Override
    public void paint(Graphics2D g, JComponent c, int width, int height) {
      Graphics2D g2 = smooth(g);
      try {
        g2.setColor(color);
        boolean wide = width >= height;
        float cx = width / 2f;
        float cy = height / 2f;
        for (int i = -1; i <= 1; i++) {
          float x = wide ? cx + i * 6f : cx;
          float y = wide ? cy : cy + i * 6f;
          g2.fill(new Ellipse2D.Float(x - 1.25f, y - 1.25f, 2.5f, 2.5f));
        }
      } finally {
        g2.dispose();
      }
    }
  }
}
