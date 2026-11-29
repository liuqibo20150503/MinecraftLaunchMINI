package mini.launcher;

import com.formdev.flatlaf.FlatLightLaf;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.border.EmptyBorder;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.HashSet;
import java.util.Set;

/** Central design tokens and small custom-painted widgets. */
public final class Theme {

    public static final Color BG = new Color(0xF5, 0xF5, 0xF5);
    public static final Color CARD = Color.WHITE;
    public static final Color BORDER = new Color(0xE6, 0xE8, 0xEC);
    public static final Color TEXT = new Color(0x11, 0x18, 0x27);
    public static final Color MUTED = new Color(0x6B, 0x72, 0x80);
    public static final Color SUBTLE = new Color(0x9C, 0xA3, 0xAF);
    public static final Color ACCENT = new Color(0x2F, 0x6F, 0xED);
    public static final Color ACCENT_HOVER = new Color(0x1D, 0x4E, 0xD8);
    public static final Color ACCENT_SOFT = new Color(0xEF, 0xF4, 0xFF);
    public static final Color GREEN = new Color(0x16, 0xA3, 0x4A);
    public static final Color GREEN_SOFT = new Color(0xEC, 0xFD, 0xF5);
    public static final Color RED = new Color(0xDC, 0x26, 0x26);
    public static final Color RED_SOFT = new Color(0xFE, 0xF2, 0xF2);
    public static final Color AMBER = new Color(0xD9, 0x77, 0x06);
    public static final Color AMBER_SOFT = new Color(0xFF, 0xFB, 0xEB);
    public static final Color CONSOLE_BG = new Color(0x0F, 0x17, 0x2A);
    public static final Color CONSOLE_TEXT = new Color(0xD1, 0xD5, 0xDB);

    public static final int RADIUS = 18;

    private static final Set<String> FONT_FAMILIES = new HashSet<>();

    private Theme() {
    }

    public static void setup() {
        try {
            FlatLightLaf.setup();
        } catch (Exception ex) {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {
            }
        }

        Font base = new Font(fontFamily(), Font.PLAIN, 13);
        UIManager.put("defaultFont", base);
        UIManager.put("Label.font", base);
        UIManager.put("Button.font", base);
        UIManager.put("TextField.font", base);
        UIManager.put("TextArea.font", new Font(Font.MONOSPACED, Font.PLAIN, 12));
        UIManager.put("ComboBox.font", base);
        UIManager.put("CheckBox.font", base);
        UIManager.put("RadioButton.font", base);
        UIManager.put("TitledBorder.font", base.deriveFont(Font.BOLD));
        UIManager.put("ToolTip.font", base.deriveFont(12f));

        UIManager.put("Panel.background", BG);
        UIManager.put("Label.foreground", TEXT);
        UIManager.put("Label.disabledForeground", SUBTLE);
        UIManager.put("TextField.background", CARD);
        UIManager.put("TextField.foreground", TEXT);
        UIManager.put("TextField.placeholderForeground", SUBTLE);
        UIManager.put("TextField.borderColor", BORDER);
        UIManager.put("TextField.focusedBorderColor", ACCENT);
        UIManager.put("ComboBox.background", CARD);
        UIManager.put("ComboBox.foreground", TEXT);
        UIManager.put("ComboBox.borderColor", BORDER);
        UIManager.put("ComboBox.focusedBorderColor", ACCENT);
        UIManager.put("ComboBox.buttonBackground", CARD);
        UIManager.put("ComboBox.buttonArrowColor", MUTED);
        UIManager.put("CheckBox.background", CARD);
        UIManager.put("CheckBox.foreground", TEXT);
        UIManager.put("ScrollPane.background", CARD);
        UIManager.put("Viewport.background", CARD);
        UIManager.put("ScrollBar.thumb", new Color(0xCB, 0xD0, 0xD8));
        UIManager.put("ScrollBar.track", CARD);
        UIManager.put("ScrollBar.width", 9);
        UIManager.put("ProgressBar.background", new Color(0xEF, 0xF1, 0xF4));
        UIManager.put("ProgressBar.foreground", ACCENT);
        UIManager.put("ProgressBar.selectionForeground", Color.WHITE);
        UIManager.put("ProgressBar.selectionBackground", Color.WHITE);
        UIManager.put("ProgressBar.arc", 8);
        UIManager.put("Component.arc", 12);
        UIManager.put("Button.arc", 12);
        UIManager.put("TextComponent.arc", 12);
        UIManager.put("Component.focusWidth", 1);
        UIManager.put("Component.innerFocusWidth", 0);
        UIManager.put("Component.focusColor", ACCENT);
        UIManager.put("Button.margin", new Insets(7, 14, 7, 14));
        UIManager.put("OptionPane.background", CARD);
        UIManager.put("OptionPane.messageForeground", TEXT);
    }

    public static String fontFamily() {
        if (!FONT_FAMILIES.isEmpty()) return FONT_FAMILIES.iterator().next();
        String[] preferred = {"Microsoft YaHei UI", "Microsoft YaHei", "Segoe UI",
                "PingFang SC", "Noto Sans CJK SC", "Source Han Sans SC", "SansSerif"};
        try {
            Set<String> available = new HashSet<>();
            for (String name : java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment()
                    .getAvailableFontFamilyNames()) {
                available.add(name);
            }
            for (String name : preferred) {
                if (available.contains(name)) {
                    FONT_FAMILIES.add(name);
                    return name;
                }
            }
        } catch (Exception ignored) {
        }
        FONT_FAMILIES.add("SansSerif");
        return "SansSerif";
    }

    public static Font font(float size) {
        return new Font(fontFamily(), Font.PLAIN, Math.round(size));
    }

    public static Font bold(float size) {
        return new Font(fontFamily(), Font.BOLD, Math.round(size));
    }

    public static JButton primaryButton(String text) {
        JButton button = baseButton(text);
        button.setBackground(ACCENT);
        button.setForeground(Color.WHITE);
        button.putClientProperty("JButton.buttonType", "roundRect");
        button.addMouseListener(new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent e) {
                if (button.isEnabled()) button.setBackground(ACCENT_HOVER);
            }
            @Override public void mouseExited(MouseEvent e) {
                button.setBackground(ACCENT);
            }
        });
        return button;
    }

    public static JButton secondaryButton(String text) {
        JButton button = baseButton(text);
        button.setBackground(CARD);
        button.setForeground(TEXT);
        button.putClientProperty("JButton.buttonType", "roundRect");
        button.putClientProperty("JComponent.outline", BORDER);
        button.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER, 1, true),
                new EmptyBorder(6, 13, 6, 13)));
        return button;
    }

    public static JButton ghostButton(String text) {
        JButton button = baseButton(text);
        button.setBackground(new Color(0, 0, 0, 0));
        button.setForeground(MUTED);
        button.setContentAreaFilled(false);
        button.setBorder(new EmptyBorder(6, 9, 6, 9));
        return button;
    }

    private static JButton baseButton(String text) {
        JButton button = new JButton(text);
        button.setFont(bold(13));
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        button.setFocusPainted(false);
        button.setBorderPainted(false);
        button.setOpaque(true);
        button.setMargin(new Insets(7, 14, 7, 14));
        return button;
    }

    public static void styleField(JComponent field) {
        field.setBackground(CARD);
        field.setForeground(TEXT);
        if (field instanceof JTextField textField) {
            textField.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(BORDER, 1, true),
                    new EmptyBorder(6, 9, 6, 9)));
            textField.setCaretColor(TEXT);
        }
    }

    public static void styleScroll(JScrollPane scroll) {
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getViewport().setBackground(CARD);
        scroll.setBackground(CARD);
        JScrollBar bar = scroll.getVerticalScrollBar();
        bar.setUnitIncrement(18);
        bar.setBorder(BorderFactory.createEmptyBorder());
    }

    public static JLabel title(String text) {
        JLabel label = new JLabel(text);
        label.setFont(bold(20));
        label.setForeground(TEXT);
        return label;
    }

    public static JLabel section(String text) {
        JLabel label = new JLabel(text);
        label.setFont(bold(15));
        label.setForeground(TEXT);
        return label;
    }

    public static JLabel muted(String text) {
        JLabel label = new JLabel(text);
        label.setFont(font(12));
        label.setForeground(MUTED);
        return label;
    }

    public static JLabel caption(String text) {
        JLabel label = new JLabel(text);
        label.setFont(font(11.5f));
        label.setForeground(SUBTLE);
        return label;
    }

    public static JPanel card(java.awt.LayoutManager layout) {
        return new Card(layout);
    }

    public static JPanel transparent(java.awt.LayoutManager layout) {
        JPanel panel = new JPanel(layout);
        panel.setOpaque(false);
        return panel;
    }

    public static void addHover(JComponent component) {
        component.addMouseListener(new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent e) {
                component.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            }
        });
    }

    public static final class Card extends JPanel {
        public Card(java.awt.LayoutManager layout) {
            super(layout);
            setOpaque(false);
            setBorder(new EmptyBorder(16, 18, 16, 18));
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g2 = (Graphics2D) graphics.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth();
            int h = getHeight();

            // A restrained two-layer shadow, not a giant drop shadow.
            for (int i = 3; i >= 1; i--) {
                g2.setColor(new Color(15, 23, 42, 5 + (3 - i) * 3));
                g2.fillRoundRect(i, i + 1, w - i * 2, h - i * 2, RADIUS, RADIUS);
            }
            g2.setColor(CARD);
            g2.fillRoundRect(0, 0, w - 1, h - 1, RADIUS, RADIUS);
            g2.setColor(BORDER);
            g2.setStroke(new BasicStroke(1f));
            g2.drawRoundRect(0, 0, w - 1, h - 1, RADIUS, RADIUS);
            g2.dispose();
            super.paintComponent(graphics);
        }
    }

    public static final class Pill extends JLabel {
        private Color background;
        private Color foreground;

        public Pill(String text, Color background, Color foreground) {
            super(text);
            this.background = background;
            this.foreground = foreground;
            setFont(bold(11.5f));
            setForeground(foreground);
            setBorder(new EmptyBorder(4, 9, 4, 9));
            setOpaque(false);
        }

        public void setColors(Color background, Color foreground) {
            this.background = background;
            this.foreground = foreground;
            setForeground(foreground);
            repaint();
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g2 = (Graphics2D) graphics.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(background);
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), getHeight(), getHeight());
            g2.dispose();
            super.paintComponent(graphics);
        }
    }

    public static final class SkeletonPanel extends JPanel {
        private final Timer timer;
        private float phase;

        public SkeletonPanel() {
            setOpaque(false);
            setPreferredSize(new Dimension(220, 36));
            setMinimumSize(new Dimension(120, 36));
            timer = new Timer(40, e -> {
                phase += 0.045f;
                if (phase > 1f) phase = 0f;
                repaint();
            });
        }

        @Override
        public void addNotify() {
            super.addNotify();
            timer.start();
        }

        @Override
        public void removeNotify() {
            timer.stop();
            super.removeNotify();
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g2 = (Graphics2D) graphics.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth();
            int h = getHeight();
            int barHeight = 10;
            int gap = 7;
            int[] widths = {Math.max(40, (int) (w * 0.78)), Math.max(30, (int) (w * 0.55)),
                    Math.max(24, (int) (w * 0.36))};
            int totalHeight = widths.length * barHeight + (widths.length - 1) * gap;
            int y = Math.max(0, (h - totalHeight) / 2);

            for (int i = 0; i < widths.length; i++) {
                int x = 0;
                int bw = widths[i];
                g2.setColor(new Color(0xEE, 0xF0, 0xF3));
                g2.fillRoundRect(x, y, bw, barHeight, barHeight, barHeight);

                int shimmerX = (int) ((bw + 80) * phase) - 80;
                g2.setPaint(new GradientPaint(shimmerX, 0,
                        new Color(255, 255, 255, 0), shimmerX + 55, 0,
                        new Color(255, 255, 255, 190)));
                g2.setComposite(AlphaComposite.SrcAtop);
                g2.fillRoundRect(x, y, bw, barHeight, barHeight, barHeight);
                g2.setComposite(AlphaComposite.SrcOver);
                y += barHeight + gap;
            }
            g2.dispose();
        }
    }

    public static final class Logo extends JComponent {
        public Logo() {
            setPreferredSize(new Dimension(34, 34));
            setMinimumSize(new Dimension(34, 34));
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g2 = (Graphics2D) graphics.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setPaint(new GradientPaint(0, 0, new Color(0x34, 0xD3, 0x99),
                    getWidth(), getHeight(), new Color(0x16, 0x8F, 0x6A)));
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), 10, 10);
            g2.setColor(new Color(255, 255, 255, 235));
            g2.setFont(bold(17));
            String mark = "M";
            var metrics = g2.getFontMetrics();
            int x = (getWidth() - metrics.stringWidth(mark)) / 2;
            int y = (getHeight() - metrics.getHeight()) / 2 + metrics.getAscent();
            g2.drawString(mark, x, y);
            g2.dispose();
        }
    }

    public static void styleConsole(JTextArea area) {
        area.setEditable(false);
        area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        area.setBackground(CONSOLE_BG);
        area.setForeground(CONSOLE_TEXT);
        area.setCaretColor(Color.WHITE);
        area.setMargin(new Insets(12, 14, 12, 14));
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
    }

    public static void setEnabledDeep(Component component, boolean enabled) {
        component.setEnabled(enabled);
        if (component instanceof java.awt.Container container) {
            for (Component child : container.getComponents()) setEnabledDeep(child, enabled);
        }
    }
}
