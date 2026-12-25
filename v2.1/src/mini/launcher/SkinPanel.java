package mini.launcher;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.nio.file.Path;
import java.util.List;

/**
 * Compact skin card: live preview, source/model info and the four actions.
 * The actual network/file work is delegated to the launcher through
 * {@link Listener}.
 */
public final class SkinPanel extends JPanel {

    public interface Listener {
        void refreshRequested();

        void importRequested();

        void applyRequested();

        void siteRequested();

        void viewRequested();

        void skinDropped(Path file);
    }

    private final SkinPreview preview = new SkinPreview();
    private final JLabel nameLabel = new JLabel("Player");
    private final JLabel modelLabel = Theme.muted("正在读取皮肤…");
    private final JLabel sizeLabel = Theme.caption(" ");
    private final Theme.Pill sourcePill = new Theme.Pill("加载中",
            Theme.ACCENT_SOFT, Theme.ACCENT);
    private final JLabel hint = Theme.caption("拖入 PNG 预览");

    private final JButton refreshBtn = compactSecondary("刷新");
    private final JButton importBtn = compactGhost("本地");
    private final JButton applyBtn = compactSecondary("应用");
    private final JButton siteBtn = compactGhost("站点");

    private SkinService.Skin skin;
    private Listener listener;
    private boolean busy;
    private boolean gameDirAvailable;

    public SkinPanel() {
        setOpaque(false);
        setLayout(new BorderLayout(0, 8));

        JPanel head = new JPanel(new BorderLayout());
        head.setOpaque(false);
        head.add(Theme.section("皮肤"), BorderLayout.WEST);
        head.add(sourcePill, BorderLayout.EAST);
        add(head, BorderLayout.NORTH);

        JPanel body = new JPanel(new BorderLayout(10, 0));
        body.setOpaque(false);
        preview.setPreferredSize(new Dimension(96, 176));
        body.add(preview, BorderLayout.WEST);

        JPanel info = new JPanel();
        info.setOpaque(false);
        info.setLayout(new BoxLayout(info, BoxLayout.Y_AXIS));

        nameLabel.setFont(Theme.bold(14));
        nameLabel.setForeground(Theme.TEXT);
        nameLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        modelLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        sizeLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        hint.setAlignmentX(Component.LEFT_ALIGNMENT);

        JPanel actions = new JPanel(new GridLayout(2, 2, 5, 4));
        actions.setOpaque(false);
        actions.setAlignmentX(Component.LEFT_ALIGNMENT);
        actions.setMaximumSize(new Dimension(Integer.MAX_VALUE, 62));
        actions.add(refreshBtn);
        actions.add(importBtn);
        actions.add(applyBtn);
        actions.add(siteBtn);

        info.add(nameLabel);
        info.add(Box.createVerticalStrut(2));
        info.add(modelLabel);
        info.add(Box.createVerticalStrut(1));
        info.add(sizeLabel);
        info.add(Box.createVerticalGlue());
        info.add(actions);
        info.add(Box.createVerticalStrut(4));
        info.add(hint);
        body.add(info, BorderLayout.CENTER);
        add(body, BorderLayout.CENTER);

        refreshBtn.setToolTipText("重新从皮肤站获取（会清除本地导入）");
        importBtn.setToolTipText("导入本地 PNG 皮肤");
        applyBtn.setToolTipText("写入 CustomSkinLoader/LocalSkin，需要安装 CSL");
        siteBtn.setToolTipText("在浏览器中打开皮肤站");
        preview.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

        refreshBtn.addActionListener(e -> fireRefresh());
        importBtn.addActionListener(e -> fireImport());
        applyBtn.addActionListener(e -> fireApply());
        siteBtn.addActionListener(e -> fireSite());
        preview.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e) && !busy) fireView();
            }
        });
        preview.setTransferHandler(new TransferHandler() {
            @Override public boolean canImport(TransferSupport support) {
                return !busy && support.isDataFlavorSupported(DataFlavor.javaFileListFlavor);
            }

            @Override public boolean importData(TransferSupport support) {
                if (!canImport(support) || listener == null) return false;
                try {
                    @SuppressWarnings("unchecked")
                    List<File> files = (List<File>) support.getTransferable()
                            .getTransferData(DataFlavor.javaFileListFlavor);
                    if (files != null && !files.isEmpty()) {
                        File file = files.get(0);
                        if (file != null && file.isFile()) {
                            listener.skinDropped(file.toPath());
                            return true;
                        }
                    }
                } catch (Exception ignored) {
                }
                return false;
            }
        });

        updateButtons();
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public void setSkin(SkinService.Skin skin) {
        this.skin = skin;
        preview.setSkin(skin);
        if (skin == null) {
            nameLabel.setText("Player");
            modelLabel.setText("暂无皮肤");
            sizeLabel.setText(" ");
            sourcePill.setColors(Theme.BG, Theme.MUTED);
            sourcePill.setText("默认");
            return;
        }
        nameLabel.setText(skin.playerName);
        nameLabel.setToolTipText(skin.playerName + " · " + skin.source);
        modelLabel.setText(skin.modelLabel() + (skin.hasCape() ? " · 含披风" : " · 无披风"));
        sizeLabel.setText(skin.sizeLabel());
        applySource(skin.source);
        hint.setText("点击查看大图");
        hint.setForeground(Theme.SUBTLE);
        hint.setToolTipText("点击预览查看大图；也可以把 PNG 文件拖到这里");
        updateButtons();
    }

    public void setLoading(String playerName) {
        nameLabel.setText(playerName == null || playerName.isBlank() ? "Player" : playerName);
        modelLabel.setText("正在读取皮肤…");
        sourcePill.setColors(Theme.ACCENT_SOFT, Theme.ACCENT);
        sourcePill.setText("加载中");
        hint.setText("正在连接皮肤站…");
        hint.setForeground(Theme.SUBTLE);
        hint.setToolTipText("正在从皮肤站获取皮肤");
        busy = true;
        updateButtons();
    }

    public void setBusy(boolean busy) {
        this.busy = busy;
        updateButtons();
    }

    public void setGameDirAvailable(boolean available) {
        this.gameDirAvailable = available;
        updateButtons();
        if (!available) {
            applyBtn.setToolTipText("请先选择有效的游戏目录");
        } else {
            applyBtn.setToolTipText("写入 CustomSkinLoader/LocalSkin，需要安装 CSL");
        }
    }

    public void setMessage(String message, boolean error) {
        if (message == null || message.isBlank()) {
            hint.setText("点击查看大图");
            hint.setForeground(Theme.SUBTLE);
            hint.setToolTipText("点击预览查看大图；也可以把 PNG 文件拖到这里");
            return;
        }
        hint.setText(shorten(message, 13));
        hint.setForeground(error ? Theme.RED : Theme.SUBTLE);
        hint.setToolTipText(message);
    }

    public SkinService.Skin getSkin() {
        return skin;
    }

    public SkinPreview getPreview() {
        return preview;
    }

    private void updateButtons() {
        refreshBtn.setEnabled(!busy);
        importBtn.setEnabled(!busy);
        siteBtn.setEnabled(!busy);
        applyBtn.setEnabled(!busy && gameDirAvailable && skin != null);
        preview.setCursor(Cursor.getPredefinedCursor(
                busy ? Cursor.WAIT_CURSOR : Cursor.HAND_CURSOR));
    }

    private void applySource(String source) {
        if (SkinService.SOURCE_DEFAULT.equals(source)) {
            sourcePill.setColors(Theme.BG, Theme.MUTED);
            sourcePill.setText("默认");
        } else if (SkinService.SOURCE_CACHE.equals(source)) {
            sourcePill.setColors(Theme.BG, Theme.MUTED);
            sourcePill.setText("缓存");
        } else if (SkinService.SOURCE_LOCAL.equals(source)
                || SkinService.SOURCE_CSL.equals(source)) {
            sourcePill.setColors(Theme.AMBER_SOFT, Theme.AMBER);
            sourcePill.setText("本地");
        } else {
            sourcePill.setColors(new java.awt.Color(0xED, 0xE9, 0xFE),
                    new java.awt.Color(0x7C, 0x3A, 0xED));
            sourcePill.setText("皮肤站");
        }
    }

    private void fireRefresh() {
        if (listener != null && !busy) listener.refreshRequested();
    }

    private void fireImport() {
        if (listener != null && !busy) listener.importRequested();
    }

    private void fireApply() {
        if (listener != null && !busy && applyBtn.isEnabled()) listener.applyRequested();
    }

    private void fireSite() {
        if (listener != null && !busy) listener.siteRequested();
    }

    private void fireView() {
        if (listener != null) listener.viewRequested();
    }

    private static String shorten(String text, int max) {
        String value = text == null ? "" : text.replace('\n', ' ').trim();
        if (value.length() <= max) return value;
        return value.substring(0, Math.max(1, max - 1)) + "…";
    }

    private static JButton compactSecondary(String text) {
        JButton button = Theme.secondaryButton(text);
        button.setFont(Theme.bold(11.5f));
        button.setMargin(new Insets(0, 0, 0, 0));
        button.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Theme.BORDER, 1, true),
                new EmptyBorder(4, 6, 4, 6)));
        return button;
    }

    private static JButton compactGhost(String text) {
        JButton button = Theme.ghostButton(text);
        button.setFont(Theme.font(11.5f));
        button.setMargin(new Insets(0, 0, 0, 0));
        button.setBorder(new EmptyBorder(4, 6, 4, 6));
        return button;
    }
}
