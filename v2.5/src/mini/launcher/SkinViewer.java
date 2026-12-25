package mini.launcher;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Point;
import java.awt.Window;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.function.Consumer;

/** A large, draggable skin preview window with save / apply / front-back actions. */
public final class SkinViewer {

    private SkinViewer() {
    }

    public static void show(Component parent, SkinService.Skin skin, String skinSite,
                            Consumer<String> log, Consumer<Component> applyAction) {
        if (skin == null) return;
        Window owner = parent == null ? null : SwingUtilities.getWindowAncestor(parent);
        JDialog dialog = new JDialog(owner, "皮肤预览", Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setUndecorated(true);
        dialog.setBackground(Theme.BG);

        JPanel root = new JPanel(new BorderLayout(0, 8));
        root.setBackground(Theme.BG);
        root.setBorder(BorderFactory.createLineBorder(Theme.BORDER, 1));

        JPanel head = new JPanel(new BorderLayout());
        head.setBackground(Theme.BG);
        head.setBorder(BorderFactory.createEmptyBorder(12, 16, 6, 12));
        JLabel title = Theme.section("皮肤预览");
        head.add(title, BorderLayout.WEST);
        JLabel subtitle = Theme.caption(skin.playerName + " · " + skin.modelLabel());
        head.add(subtitle, BorderLayout.CENTER);
        JButton close = Theme.ghostButton("×");
        close.setFont(Theme.bold(17));
        close.addActionListener(e -> dialog.dispose());
        head.add(close, BorderLayout.EAST);
        root.add(head, BorderLayout.NORTH);

        JPanel body = new JPanel(new BorderLayout(18, 0));
        body.setOpaque(false);
        body.setBorder(BorderFactory.createEmptyBorder(0, 18, 12, 18));

        SkinPreview preview = new SkinPreview();
        preview.setPreferredSize(new Dimension(340, 440));
        preview.setSkin(skin);
        body.add(preview, BorderLayout.WEST);

        JPanel info = new JPanel();
        info.setOpaque(false);
        info.setLayout(new BoxLayout(info, BoxLayout.Y_AXIS));
        info.setPreferredSize(new Dimension(270, 440));

        JLabel name = Theme.title(skin.playerName);
        name.setAlignmentX(Component.LEFT_ALIGNMENT);
        info.add(name);
        info.add(Box.createVerticalStrut(3));

        JPanel pills = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
        pills.setOpaque(false);
        pills.setAlignmentX(Component.LEFT_ALIGNMENT);
        pills.add(new Theme.Pill(skin.modelLabel(), Theme.ACCENT_SOFT, Theme.ACCENT));
        pills.add(sourcePill(skin.source));
        if (skin.hasCape()) {
            pills.add(new Theme.Pill("披风", Theme.GREEN_SOFT, Theme.GREEN));
        }
        info.add(pills);
        info.add(Box.createVerticalStrut(18));

        info.add(infoLine("来源", skin.source));
        info.add(Box.createVerticalStrut(6));
        info.add(infoLine("模型", skin.modelLabel()));
        info.add(Box.createVerticalStrut(6));
        info.add(infoLine("尺寸", skin.sizeLabel()));
        info.add(Box.createVerticalStrut(6));
        info.add(infoLine("披风", skin.hasCape() ? "已设置" : "未设置"));
        info.add(Box.createVerticalStrut(18));

        JButton flip = Theme.secondaryButton("查看背面");
        flip.setAlignmentX(Component.LEFT_ALIGNMENT);
        flip.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
        flip.addActionListener(e -> {
            preview.setView(preview.getView().next());
            flip.setText(preview.getView() == SkinPreview.View.FRONT ? "查看背面" : "查看正面");
        });
        info.add(flip);
        info.add(Box.createVerticalStrut(8));

        JButton save = Theme.secondaryButton("保存皮肤 PNG…");
        save.setAlignmentX(Component.LEFT_ALIGNMENT);
        save.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
        save.addActionListener(e -> savePng(dialog, skin.image,
                SkinService.sanitizeName(skin.playerName) + ".png", "保存皮肤", log));
        info.add(save);
        info.add(Box.createVerticalStrut(8));

        if (skin.hasCape()) {
            JButton saveCape = Theme.secondaryButton("保存披风 PNG…");
            saveCape.setAlignmentX(Component.LEFT_ALIGNMENT);
            saveCape.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
            saveCape.addActionListener(e -> savePng(dialog, skin.cape,
                    SkinService.sanitizeName(skin.playerName) + "-cape.png", "保存披风", log));
            info.add(saveCape);
            info.add(Box.createVerticalStrut(8));
        }

        JButton apply = Theme.secondaryButton("应用到游戏目录");
        apply.setAlignmentX(Component.LEFT_ALIGNMENT);
        apply.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
        apply.setToolTipText("写入 CustomSkinLoader/LocalSkin，需要安装 CSL");
        apply.addActionListener(e -> {
            if (applyAction != null) applyAction.accept(dialog);
        });
        info.add(apply);
        info.add(Box.createVerticalStrut(8));

        JButton site = Theme.ghostButton("在浏览器打开皮肤站");
        site.setAlignmentX(Component.LEFT_ALIGNMENT);
        site.addActionListener(e -> openUrl(dialog, SkinService.webRoot(skinSite)));
        info.add(site);
        info.add(Box.createVerticalGlue());

        JLabel note = Theme.caption(noteFor(skin.source));
        note.setAlignmentX(Component.LEFT_ALIGNMENT);
        info.add(note);
        body.add(info, BorderLayout.CENTER);
        root.add(body, BorderLayout.CENTER);

        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 8));
        footer.setBackground(Theme.BG);
        JButton done = Theme.primaryButton("关闭");
        done.addActionListener(e -> dialog.dispose());
        footer.add(done);
        root.add(footer, BorderLayout.SOUTH);

        installDrag(title, dialog);
        installDrag(head, dialog);

        dialog.setContentPane(root);
        dialog.setSize(720, 600);
        dialog.setMinimumSize(new Dimension(680, 560));
        dialog.setLocationRelativeTo(parent);
        dialog.setVisible(true);
    }

    private static String noteFor(String source) {
        if (SkinService.SOURCE_DEFAULT.equals(source)) {
            return "未获取到皮肤，当前为内置头像。";
        }
        if (SkinService.SOURCE_LOCAL.equals(source) || SkinService.SOURCE_CSL.equals(source)) {
            return "本地皮肤只在本机预览；写入 CustomSkinLoader 后游戏内生效。";
        }
        return "只读取皮肤站公开材质，不会上传密码。";
    }

    private static Theme.Pill sourcePill(String source) {        if (SkinService.SOURCE_LOCAL.equals(source) || SkinService.SOURCE_CSL.equals(source)) {
            return new Theme.Pill("本地", Theme.AMBER_SOFT, Theme.AMBER);
        }
        if (SkinService.SOURCE_CACHE.equals(source)) {
            return new Theme.Pill("缓存", Theme.BG, Theme.MUTED);
        }
        if (SkinService.SOURCE_DEFAULT.equals(source)) {
            return new Theme.Pill("默认", Theme.BG, Theme.MUTED);
        }
        return new Theme.Pill("皮肤站", new Color(0xED, 0xE9, 0xFE),
                new Color(0x7C, 0x3A, 0xED));
    }

    private static JLabel infoLine(String key, String value) {
        JLabel label = Theme.muted(key + " · " + (value == null || value.isBlank() ? "—" : value));
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        return label;
    }

    private static void savePng(Component parent, java.awt.image.BufferedImage image,
                                String suggestedName, String title, Consumer<String> log) {
        if (image == null) return;
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(title);
        chooser.setFileFilter(new FileNameExtensionFilter("PNG 图片", "png"));
        chooser.setSelectedFile(new File(suggestedName));
        if (chooser.showSaveDialog(parent) != JFileChooser.APPROVE_OPTION) return;
        Path target = chooser.getSelectedFile().toPath();
        if (!target.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".png")) {
            target = target.resolveSibling(target.getFileName() + ".png");
        }
        try {
            SkinService.writePng(image, target);
            if (log != null) log.accept("[皮肤] 已保存 " + target.toAbsolutePath());
            JOptionPane.showMessageDialog(parent, "已保存：\n" + target.toAbsolutePath(),
                    "保存完成", JOptionPane.INFORMATION_MESSAGE);
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(parent, "保存失败：\n" + ex.getMessage(),
                    "保存失败", JOptionPane.ERROR_MESSAGE);
        }
    }

    private static void openUrl(Component parent, String url) {
        try {
            java.awt.Desktop.getDesktop().browse(java.net.URI.create(url));
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(parent, "无法打开浏览器：\n" + ex.getMessage(),
                    "打开失败", JOptionPane.WARNING_MESSAGE);
        }
    }

    private static void installDrag(Component component, JDialog dialog) {
        final Point[] press = new Point[1];
        component.addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                press[0] = e.getPoint();
            }
        });
        component.addMouseMotionListener(new MouseAdapter() {
            @Override public void mouseDragged(MouseEvent e) {
                if (press[0] == null) return;
                dialog.setLocation(e.getXOnScreen() - press[0].x,
                        e.getYOnScreen() - press[0].y);
            }
        });
    }
}
