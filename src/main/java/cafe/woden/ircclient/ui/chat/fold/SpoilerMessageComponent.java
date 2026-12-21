package cafe.woden.ircclient.ui.chat.fold;

import cafe.woden.ircclient.ui.localization.UiMessages;
import cafe.woden.ircclient.ui.util.UiColorKeys;
import cafe.woden.ircclient.ui.util.UiFontKeys;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Insets;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/** A single-line "spoiler" placeholder for soft-ignored messages. */
public class SpoilerMessageComponent extends JPanel {
  private static final UiMessages MESSAGES = UiMessages.bundledDefaults();

  /** WCAG contrast kept between the "click to reveal" hint and its chip. */
  static final double MIN_HINT_CONTRAST = 4.5;

  private static final double QUIETEST_HINT_WEIGHT = 0.55;
  private static final int HINT_STEPS = 9;

  // IMPORTANT: FlowLayout's hgap is also used as the *leading* left padding.
  // We keep it at 0 so the timestamp/nick column lines up with normal transcript text.
  private final JPanel header = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
  private final JLabel ts = new JLabel();
  private final JLabel from = new JLabel();
  private final JLabel pill = new JLabel();

  private volatile BooleanSupplier onReveal = () -> false;
  private Supplier<Color> fromColorSource = () -> null;
  private Supplier<Color> timestampColorSource = () -> null;
  private boolean revealing = false;

  public SpoilerMessageComponent(String timestampText, String fromText) {
    super(new BorderLayout());
    setOpaque(false);

    header.setOpaque(false);

    ts.setText(Objects.toString(timestampText, ""));
    from.setText(Objects.toString(fromText, ""));

    // Keep it looking like a "chip" / covered pill.
    pill.setOpaque(true);
    // No vertical padding: it causes the whole line height to grow and makes the prefix look
    // misaligned.
    pill.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 8));
    pill.setText(MESSAGES.text("chat.fold.spoiler.hidden"));
    applyPillColors();
    applyTimestampColor();

    // Match transcript fonts as closely as we can (embedded Swing components do NOT automatically
    // inherit the JTextPane's styled font). Callers may override via setTranscriptFont(...).
    Font base = UIManager.getFont(UiFontKeys.TEXT_PANE_FONT);
    if (base == null) base = UIManager.getFont(UiFontKeys.LABEL_FONT);
    setTranscriptFont(base);

    if (!ts.getText().isBlank()) header.add(ts);
    if (!from.getText().isBlank()) header.add(from);
    header.add(pill);

    java.awt.event.MouseAdapter reveal =
        new java.awt.event.MouseAdapter() {
          @Override
          public void mouseClicked(java.awt.event.MouseEvent e) {
            if (SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 1) {
              revealOnce();
            }
          }

          @Override
          public void mouseEntered(java.awt.event.MouseEvent e) {
            header.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
          }

          @Override
          public void mouseExited(java.awt.event.MouseEvent e) {
            header.setCursor(Cursor.getDefaultCursor());
          }
        };

    header.addMouseListener(reveal);
    pill.addMouseListener(reveal);
    ts.addMouseListener(reveal);
    from.addMouseListener(reveal);

    // Remove any left "prefix" so it aligns with normal transcript lines.
    add(header, BorderLayout.CENTER);

    setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 0));
  }

  public void setTranscriptFont(Font base) {
    if (base == null) return;
    ts.setFont(base);
    from.setFont(base.deriveFont(Font.BOLD));
    pill.setFont(base);
  }

  /**
   * JTextPane embeds Swing components using a baseline-aware view. JPanel has no baseline by
   * default, which can create a subtle "north" padding above the component.
   */
  @Override
  public int getBaseline(int width, int height) {
    Insets in = getInsets();
    int ascent = 0;

    try {
      if (ts.getFont() != null) ascent = Math.max(ascent, getFontMetrics(ts.getFont()).getAscent());
      if (from.getFont() != null)
        ascent = Math.max(ascent, getFontMetrics(from.getFont()).getAscent());
      if (pill.getFont() != null)
        ascent = Math.max(ascent, getFontMetrics(pill.getFont()).getAscent());
    } catch (Exception ignored) {
    }

    if (ascent <= 0) return -1;
    return in.top + ascent;
  }

  @Override
  public java.awt.Component.BaselineResizeBehavior getBaselineResizeBehavior() {
    return java.awt.Component.BaselineResizeBehavior.CONSTANT_ASCENT;
  }

  /** Set the reveal handler. Must be safe to call from the EDT. */
  public void setOnReveal(BooleanSupplier onReveal) {
    this.onReveal = Objects.requireNonNullElse(onReveal, () -> false);
  }

  /**
   * Where the nick's colour comes from. It is asked again on every {@link #refreshThemeColors()},
   * since a nick colour is chosen against the transcript background and that changes with the
   * theme. A {@code null} answer leaves the nick in the plain label colour.
   */
  public void setFromColorSource(Supplier<Color> source) {
    this.fromColorSource = Objects.requireNonNullElse(source, () -> null);
    applyFromColor();
  }

  /**
   * Where the timestamp's colour comes from, so it matches the timestamps on the lines around it.
   * Asked again on every {@link #refreshThemeColors()}; a {@code null} answer falls back to the
   * disabled label colour.
   */
  public void setTimestampColorSource(Supplier<Color> source) {
    this.timestampColorSource = Objects.requireNonNullElse(source, () -> null);
    applyTimestampColor();
  }

  /**
   * Re-derive every colour in the row from the current theme and nick colour settings. The
   * transcript restyle pass calls this, which also reaches rows in transcripts that are not on
   * screen and so never see {@link #updateUI()}.
   */
  public void refreshThemeColors() {
    if (!SwingUtilities.isEventDispatchThread()) {
      SwingUtilities.invokeLater(this::refreshThemeColors);
      return;
    }
    applyPillColors();
    applyTimestampColor();
    applyFromColor();
  }

  private void applyTimestampColor() {
    Color color = null;
    try {
      color = timestampColorSource.get();
    } catch (RuntimeException ignored) {
      // A colour is decoration; the row still has to render.
    }
    if (color == null) color = fallbackTimestampColor();
    ts.setForeground(color);
  }

  private static Color fallbackTimestampColor() {
    Color dim = UIManager.getColor(UiColorKeys.LABEL_DISABLED_FOREGROUND);
    if (dim != null) return dim;
    Color bg = UIManager.getColor(UiColorKeys.TEXT_PANE_BACKGROUND);
    Color fg = UIManager.getColor(UiColorKeys.TEXT_PANE_FOREGROUND);
    return mix(fg != null ? fg : Color.BLACK, bg != null ? bg : Color.WHITE, 0.35);
  }

  private void applyFromColor() {
    Color color = null;
    try {
      color = fromColorSource.get();
    } catch (RuntimeException ignored) {
      // A colour is decoration; the row still has to render.
    }
    if (color == null) color = UIManager.getColor(UiColorKeys.LABEL_FOREGROUND);
    if (color != null) from.setForeground(color);
  }

  private void revealOnce() {
    if (revealing) return;
    revealing = true;

    pill.setText(MESSAGES.text("chat.fold.spoiler.revealing"));
    try {
      boolean ok = onReveal != null && onReveal.getAsBoolean();
      if (!ok) {
        // Reveal failed (often because the embedded component shifted due to folding/edits).
        // Allow retry.
        pill.setText(MESSAGES.text("chat.fold.spoiler.revealFailed"));
        revealing = false;
        repaint();
      }
      // If ok, the component will be removed from the transcript, so there's nothing else to do.
    } catch (Exception ex) {
      pill.setText(MESSAGES.text("chat.fold.spoiler.revealFailed"));
      revealing = false;
      repaint();
    }
  }

  private void applyPillColors() {
    Color bg = UIManager.getColor(UiColorKeys.TEXT_PANE_BACKGROUND);
    Color fg = UIManager.getColor(UiColorKeys.TEXT_PANE_FOREGROUND);

    if (bg == null) bg = Color.WHITE;
    if (fg == null) fg = Color.BLACK;

    // chip background: mix bg and fg, but very subtly so it's readable in both light/dark
    Color chipBg = mix(bg, fg, 0.92);
    Color chipFg = hintForeground(fg, chipBg);

    pill.setBackground(chipBg);
    pill.setForeground(chipFg);
  }

  /**
   * The chip covers the message, not its own caption: the hint is kept quieter than body text but
   * never below {@link #MIN_HINT_CONTRAST}, stepping toward the full text colour until it gets
   * there.
   */
  static Color hintForeground(Color fg, Color chipBg) {
    if (fg == null || chipBg == null) return fg;
    for (int step = 0; step <= HINT_STEPS; step++) {
      double fgWeight = QUIETEST_HINT_WEIGHT + (1.0 - QUIETEST_HINT_WEIGHT) * step / HINT_STEPS;
      Color candidate = mix(fg, chipBg, fgWeight);
      if (contrastRatio(candidate, chipBg) >= MIN_HINT_CONTRAST) return candidate;
    }
    // The theme's own text colour cannot reach it either; take the plainer of black and white.
    return contrastRatio(Color.WHITE, chipBg) >= contrastRatio(Color.BLACK, chipBg)
        ? Color.WHITE
        : Color.BLACK;
  }

  /** Follow a live theme switch: the chip and nick are tinted from the transcript colours. */
  @Override
  public void updateUI() {
    super.updateUI();
    // Also runs from the superclass constructor, before the labels exist.
    if (pill != null) {
      applyPillColors();
      applyTimestampColor();
      applyFromColor();
    }
  }

  @Override
  public Insets getInsets() {
    Insets i = super.getInsets();
    if (i == null) return new Insets(0, 0, 0, 0);
    return i;
  }

  private static Color mix(Color a, Color b, double aWeight) {
    if (a == null) return b;
    if (b == null) return a;

    double bw = 1.0 - aWeight;
    int r = clamp((int) Math.round(a.getRed() * aWeight + b.getRed() * bw));
    int g = clamp((int) Math.round(a.getGreen() * aWeight + b.getGreen() * bw));
    int bl = clamp((int) Math.round(a.getBlue() * aWeight + b.getBlue() * bw));
    return new Color(r, g, bl);
  }

  private static int clamp(int v) {
    return Math.max(0, Math.min(255, v));
  }

  private static double contrastRatio(Color a, Color b) {
    double la = relativeLuminance(a);
    double lb = relativeLuminance(b);
    return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
  }

  private static double relativeLuminance(Color c) {
    return 0.2126 * linear(c.getRed())
        + 0.7152 * linear(c.getGreen())
        + 0.0722 * linear(c.getBlue());
  }

  private static double linear(int channel) {
    double v = channel / 255.0;
    return v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
  }
}
