package mini.launcher;

import javax.swing.JComponent;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;

/**
 * Crisp pixel-art front/back preview of a Minecraft skin.
 *
 * <p>The component reads the standard 64x64 (or 64x32 legacy, or HD multiple)
 * texture layout directly. The skin model is respected: slim skins use 3px
 * arms, classic skins 4px. Overlay layers and capes are composited on top.</p>
 */
public final class SkinPreview extends JComponent {

    public enum View {
        FRONT, BACK;

        public View next() {
            return this == FRONT ? BACK : FRONT;
        }

        public String label() {
            return this == FRONT ? "正面" : "背面";
        }
    }

    private SkinService.Skin skin;
    private View view = View.FRONT;
    private boolean showCape = true;
    private boolean hovered;

    public SkinPreview() {
        setOpaque(false);
        setPreferredSize(new Dimension(96, 176));
        setMinimumSize(new Dimension(56, 112));
        setToolTipText("点击查看大图；支持拖入 PNG 皮肤");
        addMouseListener(new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent e) {
                hovered = true;
                repaint();
            }

            @Override public void mouseExited(MouseEvent e) {
                hovered = false;
                repaint();
            }
        });
    }

    public void setSkin(SkinService.Skin skin) {
        this.skin = skin;
        if (skin != null) {
            setToolTipText(skin.playerName + " · " + skin.modelLabel()
                    + (skin.hasCape() ? " · 含披风" : "")
                    + "（点击查看大图，支持拖入 PNG）");
        }
        repaint();
    }

    public SkinService.Skin getSkin() {
        return skin;
    }

    public void setView(View view) {
        this.view = view == null ? View.FRONT : view;
        repaint();
    }

    public View getView() {
        return view;
    }

    public void setShowCape(boolean showCape) {
        this.showCape = showCape;
        repaint();
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) {
            g.dispose();
            return;
        }

        RoundRectangle2D background = new RoundRectangle2D.Float(
                0, 0, width - 1, height - 1, 16, 16);
        g.setPaint(new GradientPaint(0, 0, new Color(0xF9, 0xFB, 0xFF),
                0, height, new Color(0xED, 0xF2, 0xFC)));
        g.fill(background);
        g.setColor(new Color(0xE2, 0xE8, 0xF3));
        g.draw(background);
        if (hovered) {
            g.setColor(new Color(47, 111, 237, 18));
            g.fill(background);
        }

        if (skin == null || skin.image == null) {
            g.setColor(Theme.SUBTLE);
            g.setFont(Theme.bold(20));
            String mark = "?";
            int x = (width - g.getFontMetrics().stringWidth(mark)) / 2;
            int y = (height - g.getFontMetrics().getHeight()) / 2
                    + g.getFontMetrics().getAscent();
            g.drawString(mark, x, y);
            g.dispose();
            return;
        }

        boolean slim = skin.isSlim();
        int logicalWidth = slim ? 14 : 16;
        int availableWidth = Math.max(1, width - 12);
        int availableHeight = Math.max(1, height - 12);
        int scale = Math.max(1, Math.min(availableWidth / logicalWidth,
                availableHeight / 32));
        int drawWidth = logicalWidth * scale;
        int drawHeight = 32 * scale;
        int originX = (width - drawWidth) / 2;
        int originY = (height - drawHeight) / 2;

        int shadowWidth = Math.max(4, drawWidth - 4 * scale);
        g.setColor(new Color(15, 23, 42, 26));
        g.fillOval(originX + (drawWidth - shadowWidth) / 2, originY + drawHeight - 2 * scale,
                shadowWidth, Math.max(2, 3 * scale));

        if (view == View.FRONT) {
            if (showCape) drawCape(g, originX, originY, scale, false);
            Graphics2D parts = (Graphics2D) g.create();
            parts.translate(originX, originY);
            drawPlayer(parts, 0, 0, scale);
            parts.dispose();
        } else {
            Graphics2D parts = (Graphics2D) g.create();
            parts.translate(originX, originY);
            drawPlayer(parts, 0, 0, scale);
            parts.dispose();
            if (showCape) drawCape(g, originX, originY, scale, true);
        }
        g.dispose();
    }

    private void drawPlayer(Graphics2D g, int ox, int oy, int scale) {
        boolean back = view == View.BACK;
        boolean slim = skin.isSlim();
        boolean legacy = skin.isLegacy();
        int bodyX = slim ? 3 : 4;
        int leftArmX = bodyX + 8;

        if (!back) {
            drawLeg(g, false, false, bodyX, 20, scale);
            drawLeg(g, false, true, bodyX + 4, 20, scale);
            drawArm(g, false, false, 0, 8, scale);
            drawArm(g, false, true, leftArmX, 8, scale);
        } else {
            drawLeg(g, true, true, bodyX, 20, scale);
            drawLeg(g, true, false, bodyX + 4, 20, scale);
            drawArm(g, true, true, 0, 8, scale);
            drawArm(g, true, false, leftArmX, 8, scale);
        }
        drawBody(g, back, bodyX, 8, scale);
        drawHead(g, back, bodyX, 0, scale);

        if (!legacy) {
            if (!back) {
                drawLegOverlay(g, false, false, bodyX, 20, scale);
                drawLegOverlay(g, false, true, bodyX + 4, 20, scale);
                drawArmOverlay(g, false, false, 0, 8, scale);
                drawArmOverlay(g, false, true, leftArmX, 8, scale);
            } else {
                drawLegOverlay(g, true, true, bodyX, 20, scale);
                drawLegOverlay(g, true, false, bodyX + 4, 20, scale);
                drawArmOverlay(g, true, true, 0, 8, scale);
                drawArmOverlay(g, true, false, leftArmX, 8, scale);
            }
            drawBodyOverlay(g, back, bodyX, 8, scale);
        }
        drawHeadOverlay(g, back, bodyX, 0, scale);
    }

    private void drawHead(Graphics2D g, boolean back, int x, int y, int scale) {
        int sourceX = back ? 24 : 8;
        drawTex(g, sourceX, 8, 8, 8, x * scale, y * scale, 8 * scale, 8 * scale);
    }

    private void drawHeadOverlay(Graphics2D g, boolean back, int x, int y, int scale) {
        int sourceX = back ? 56 : 40;
        drawTex(g, sourceX, 8, 8, 8, x * scale, y * scale, 8 * scale, 8 * scale);
    }

    private void drawBody(Graphics2D g, boolean back, int x, int y, int scale) {
        int sourceX = back ? 32 : 20;
        drawTex(g, sourceX, 20, 8, 12, x * scale, y * scale, 8 * scale, 12 * scale);
    }

    private void drawBodyOverlay(Graphics2D g, boolean back, int x, int y, int scale) {
        int sourceX = back ? 32 : 20;
        drawTex(g, sourceX, 36, 8, 12, x * scale, y * scale, 8 * scale, 12 * scale);
    }

    private void drawArm(Graphics2D g, boolean back, boolean left, int x, int y, int scale) {
        int width = skin.isSlim() ? 3 : 4;
        int sourceX;
        int sourceY = 20;
        if (!left) {
            sourceX = back ? 52 : 44;
        } else if (skin.isLegacy()) {
            // 64x32 skins only define the right arm; mirror it for the left.
            sourceX = back ? 52 : 44;
            drawMirrorTex(g, sourceX, 20, width, 12,
                    x * scale, y * scale, width * scale, 12 * scale);
            return;
        } else {
            // The left arm lives in the lower half of a 64x64 texture.
            sourceX = back ? 44 : 36;
            sourceY = 52;
        }
        drawTex(g, sourceX, sourceY, width, 12,
                x * scale, y * scale, width * scale, 12 * scale);
    }

    private void drawArmOverlay(Graphics2D g, boolean back, boolean left, int x, int y,
                                int scale) {
        int width = skin.isSlim() ? 3 : 4;
        int sourceX;
        if (!left) sourceX = back ? 52 : 44;
        else sourceX = back ? 60 : 52;
        drawTex(g, sourceX, left ? 52 : 36, width, 12,
                x * scale, y * scale, width * scale, 12 * scale);
    }

    private void drawLeg(Graphics2D g, boolean back, boolean left, int x, int y, int scale) {
        int sourceX;
        int sourceY = 20;
        if (!left) {
            sourceX = back ? 12 : 4;
        } else if (skin.isLegacy()) {
            // 64x32 skins only define the right leg; mirror it for the left.
            sourceX = back ? 12 : 4;
            drawMirrorTex(g, sourceX, 20, 4, 12,
                    x * scale, y * scale, 4 * scale, 12 * scale);
            return;
        } else {
            // The left leg lives in the lower half of a 64x64 texture.
            sourceX = back ? 28 : 20;
            sourceY = 52;
        }
        drawTex(g, sourceX, sourceY, 4, 12,
                x * scale, y * scale, 4 * scale, 12 * scale);
    }

    private void drawLegOverlay(Graphics2D g, boolean back, boolean left, int x, int y,
                                int scale) {
        int sourceX = back ? 12 : 4;
        drawTex(g, sourceX, left ? 52 : 36, 4, 12,
                x * scale, y * scale, 4 * scale, 12 * scale);
    }

    private void drawCape(Graphics2D g, int ox, int oy, int scale, boolean back) {
        BufferedImage cape = skin.cape;
        if (cape == null) return;
        int logicalWidth = skin.isSlim() ? 14 : 16;
        int capeX = ox + ((logicalWidth - 10) / 2) * scale;
        int capeY = oy + 8 * scale;
        int u = Math.max(1, cape.getWidth() / 64);
        int v = Math.max(1, cape.getHeight() / 32);
        int width = 10 * scale;
        int height = 16 * scale;
        g.drawImage(cape, capeX, capeY, capeX + width, capeY + height,
                1 * u, 1 * v, 11 * u, 17 * v, null);
        if (!back) {
            // From the front we see the inside of the cape: tone it down.
            g.setColor(new Color(0, 0, 0, 55));
            g.fillRect(capeX, capeY, width, height);
        }
    }

    private void drawTex(Graphics2D g, int sourceX, int sourceY, int sourceWidth,
                         int sourceHeight, int x, int y, int width, int height) {
        BufferedImage image = skin.image;
        int u = Math.max(1, image.getWidth() / 64);
        int v = Math.max(1, image.getHeight() / (skin.isLegacy() ? 32 : 64));
        if (sourceX + sourceWidth > 64
                || sourceY + sourceHeight > (skin.isLegacy() ? 32 : 64)) {
            return;
        }
        g.drawImage(image, x, y, x + width, y + height,
                sourceX * u, sourceY * v, (sourceX + sourceWidth) * u,
                (sourceY + sourceHeight) * v, null);
    }

    private void drawMirrorTex(Graphics2D g, int sourceX, int sourceY, int sourceWidth,
                               int sourceHeight, int x, int y, int width, int height) {
        BufferedImage image = skin.image;
        int u = Math.max(1, image.getWidth() / 64);
        int v = Math.max(1, image.getHeight() / (skin.isLegacy() ? 32 : 64));
        if (sourceX + sourceWidth > 64
                || sourceY + sourceHeight > (skin.isLegacy() ? 32 : 64)) {
            return;
        }
        g.drawImage(image, x + width, y, x, y + height,
                sourceX * u, sourceY * v, (sourceX + sourceWidth) * u,
                (sourceY + sourceHeight) * v, null);
    }
}
