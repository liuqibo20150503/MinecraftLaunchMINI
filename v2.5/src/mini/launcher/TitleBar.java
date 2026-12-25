package mini.launcher;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

/** Hand-drawn title bar for the undecorated window. */
public final class TitleBar extends JPanel {

    private final JFrame frame;
    private Point dragOffset;
    private Rectangle restoreBounds;
    private boolean dragging;

    public TitleBar(JFrame frame) {
        this.frame = frame;
        setLayout(new BorderLayout());
        setBackground(Theme.BG);
        setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, Theme.BORDER),
                new EmptyBorder(0, 12, 0, 7)));
        setPreferredSize(new Dimension(0, 50));

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 9, 0));
        left.setOpaque(false);
        Theme.Logo logo = new Theme.Logo();
        logo.setPreferredSize(new Dimension(26, 26));
        JLabel name = new JLabel("Minecraft Launch MINI");
        name.setFont(Theme.bold(13.5f));
        name.setForeground(Theme.TEXT);
        Theme.Pill version = new Theme.Pill("v2.5", Theme.GREEN_SOFT, Theme.GREEN);
        left.add(logo);
        left.add(name);
        left.add(version);
        add(left, BorderLayout.WEST);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 2, 0));
        right.setOpaque(false);
        right.add(new WindowButton("—", "最小化", new Color(0xF1, 0xF3, 0xF6)) {
            @Override void action() {
                frame.setExtendedState(frame.getExtendedState() | Frame.ICONIFIED);
            }
        });
        right.add(new WindowButton("□", "最大化 / 还原", new Color(0xF1, 0xF3, 0xF6)) {
            @Override void action() {
                toggleMaximize();
            }
        });
        right.add(new WindowButton("×", "关闭", new Color(0xFE, 0xE2, 0xE2)) {
            @Override void action() {
                frame.dispatchEvent(new java.awt.event.WindowEvent(
                        frame, java.awt.event.WindowEvent.WINDOW_CLOSING));
            }
        });
        add(right, BorderLayout.EAST);

        installDrag(this);
        installDrag(left);
        installDrag(name);
        installDrag(logo);
        installDrag(version);
    }

    private void installDrag(java.awt.Component component) {
        MouseAdapter adapter = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e)) return;
                if (e.getClickCount() == 2) return;
                if ((frame.getExtendedState() & Frame.MAXIMIZED_BOTH) == Frame.MAXIMIZED_BOTH) {
                    restoreBounds = frame.getBounds();
                    Rectangle max = frame.getGraphicsConfiguration().getBounds();
                    int restoredWidth = Math.max(frame.getMinimumSize().width, restoreBounds.width);
                    int x = e.getXOnScreen() - restoredWidth / 2;
                    int y = Math.max(max.y, e.getYOnScreen() - 18);
                    frame.setExtendedState(Frame.NORMAL);
                    frame.setBounds(x, y, restoredWidth, restoreBounds.height);
                }
                Point point = SwingUtilities.convertPoint(component, e.getPoint(), frame);
                dragOffset = point;
                dragging = true;
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (!dragging || dragOffset == null) return;
                frame.setLocation(e.getXOnScreen() - dragOffset.x,
                        e.getYOnScreen() - dragOffset.y);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                dragging = false;
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) {
                    toggleMaximize();
                }
            }
        };
        component.addMouseListener(adapter);
        component.addMouseMotionListener(adapter);
    }

    public void toggleMaximize() {
        if ((frame.getExtendedState() & Frame.MAXIMIZED_BOTH) == Frame.MAXIMIZED_BOTH) {
            frame.setExtendedState(Frame.NORMAL);
            if (restoreBounds != null) frame.setBounds(restoreBounds);
        } else {
            restoreBounds = frame.getBounds();
            frame.setExtendedState(Frame.MAXIMIZED_BOTH);
        }
    }

    public Rectangle getRestoreBounds() {
        return restoreBounds;
    }

    private abstract static class WindowButton extends JButton {
        private final Color hover;

        WindowButton(String text, String tooltip, Color hover) {
            super(text);
            this.hover = hover;
            setToolTipText(tooltip);
            setFont(new Font("Segoe UI", Font.PLAIN, 18));
            setForeground(Theme.MUTED);
            setBackground(Theme.BG);
            setOpaque(true);
            setContentAreaFilled(true);
            setBorderPainted(false);
            setFocusPainted(false);
            setMargin(new java.awt.Insets(0, 0, 0, 0));
            setBorder(new EmptyBorder(0, 0, 0, 0));
            setPreferredSize(new Dimension(44, 34));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) {
                    setBackground(hover);
                    setForeground(Theme.TEXT);
                }
                @Override public void mouseExited(MouseEvent e) {
                    setBackground(Theme.BG);
                    setForeground(Theme.MUTED);
                }
                @Override public void mouseClicked(MouseEvent e) {
                    action();
                }
            });
        }

        abstract void action();
    }

    public static void installResizeGrip(JFrame frame, JPanel parent) {
        ResizeGrip grip = new ResizeGrip(frame);
        parent.add(grip, BorderLayout.SOUTH);
    }

    private static final class ResizeGrip extends JPanel {
        private final JFrame frame;
        private Point press;
        private Rectangle startBounds;

        ResizeGrip(JFrame frame) {
            this.frame = frame;
            setOpaque(false);
            setPreferredSize(new Dimension(0, 6));
            setCursor(Cursor.getPredefinedCursor(Cursor.SE_RESIZE_CURSOR));
            MouseAdapter adapter = new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) {
                    press = e.getPoint();
                    startBounds = frame.getBounds();
                }
                @Override public void mouseDragged(MouseEvent e) {
                    if (press == null || startBounds == null) return;
                    int width = Math.max(frame.getMinimumSize().width,
                            startBounds.width + e.getX() - press.x);
                    int height = Math.max(frame.getMinimumSize().height,
                            startBounds.height + e.getY() - press.y);
                    frame.setSize(width, height);
                }
                @Override public void mouseReleased(MouseEvent e) {
                    press = null;
                }
            };
            addMouseListener(adapter);
            addMouseMotionListener(adapter);
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g2 = (Graphics2D) graphics.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(new Color(0xC9, 0xCF, 0xD8));
            for (int i = 0; i < 3; i++) {
                g2.drawLine(getWidth() - 12 + i * 3, getHeight() - 2,
                        getWidth() - 2, getHeight() - 12 + i * 3);
            }
            g2.dispose();
        }
    }
}
