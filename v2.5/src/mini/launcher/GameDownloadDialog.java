package mini.launcher;

import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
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
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;

/**
 * 游戏本体下载窗口：从微软官方版本清单（BMCLAPI 优先）列出全部版本，
 * 选中后按“镜像优先、官方兜底”下载版本 JSON 与全部游戏文件。
 */
public final class GameDownloadDialog {

    private static final String FILTER_RELEASE = "正式版";
    private static final String FILTER_ALL = "全部版本";
    private static final String FILTER_SNAPSHOT = "快照";
    private static final String FILTER_OLD = "旧版";

    private final JDialog dialog;
    private final Path gameDir;
    private final String mirror;
    private final Set<String> installed;
    private final Consumer<String> log;
    private final Consumer<String> onInstalled;

    private final List<GameInstaller.VersionEntry> all = new ArrayList<>();
    private final DefaultListModel<GameInstaller.VersionEntry> model = new DefaultListModel<>();
    private final JList<GameInstaller.VersionEntry> list = new JList<>(model);
    private final JComboBox<String> filterBox =
            new JComboBox<>(new String[]{FILTER_RELEASE, FILTER_ALL, FILTER_SNAPSHOT, FILTER_OLD});
    private final JTextField searchField = new JTextField();
    private final JProgressBar progress = new JProgressBar(0, 100);
    private final JLabel status = Theme.caption("正在获取版本清单…");
    private final JButton downloadBtn = Theme.primaryButton("下载选中版本");
    private final JButton closeBtn = Theme.secondaryButton("关闭");

    private volatile boolean cancelled;
    private boolean downloading;
    private boolean loaded;

    private GameDownloadDialog(Component parent, Path gameDir, String mirror, Set<String> installed,
                               Consumer<String> log, Consumer<String> onInstalled) {
        this.gameDir = gameDir;
        this.mirror = mirror;
        this.installed = installed;
        this.log = log;
        this.onInstalled = onInstalled;
        Window owner = parent == null ? null : SwingUtilities.getWindowAncestor(parent);
        this.dialog = new JDialog(owner, "下载游戏本体", Dialog.ModalityType.APPLICATION_MODAL);
        build();
    }

    public static void show(Component parent, Path gameDir, String mirror, Set<String> installed,
                            Consumer<String> log, Consumer<String> onInstalled) {
        GameDownloadDialog window = new GameDownloadDialog(parent, gameDir, mirror, installed,
                log, onInstalled);
        window.loadManifest();
        window.dialog.setLocationRelativeTo(parent);
        window.dialog.setVisible(true);
    }

    private void build() {
        dialog.setUndecorated(true);
        dialog.setBackground(Theme.BG);

        JPanel root = new JPanel(new BorderLayout(0, 10));
        root.setBackground(Theme.BG);
        root.setBorder(BorderFactory.createLineBorder(Theme.BORDER, 1));

        root.add(buildHeader(), BorderLayout.NORTH);
        root.add(buildBody(), BorderLayout.CENTER);
        root.add(buildFooter(), BorderLayout.SOUTH);

        installDrag(root);
        dialog.setContentPane(root);
        dialog.setSize(640, 600);
        dialog.setMinimumSize(new Dimension(560, 460));
    }

    private JPanel buildHeader() {
        JPanel head = new JPanel(new BorderLayout(10, 0));
        head.setBackground(Theme.BG);
        head.setBorder(BorderFactory.createEmptyBorder(14, 18, 4, 12));

        JPanel text = new JPanel();
        text.setOpaque(false);
        text.setLayout(new javax.swing.BoxLayout(text, javax.swing.BoxLayout.Y_AXIS));
        JLabel title = Theme.section("下载游戏本体");
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        text.add(title);
        JLabel subtitle = Theme.caption("目标目录 · " + gameDir);
        subtitle.setAlignmentX(Component.LEFT_ALIGNMENT);
        text.add(subtitle);
        head.add(text, BorderLayout.WEST);

        JButton close = Theme.ghostButton("×");
        close.setFont(Theme.bold(17));
        close.addActionListener(e -> close());
        head.add(close, BorderLayout.EAST);
        return head;
    }

    private JPanel buildBody() {
        JPanel body = new JPanel(new BorderLayout(0, 8));
        body.setOpaque(false);
        body.setBorder(BorderFactory.createEmptyBorder(0, 18, 0, 18));

        JPanel filters = new JPanel(new BorderLayout(8, 0));
        filters.setOpaque(false);
        filterBox.setPreferredSize(new Dimension(120, 32));
        filterBox.putClientProperty("JComponent.roundRect", true);
        filterBox.addActionListener(e -> applyFilter());
        filters.add(filterBox, BorderLayout.WEST);

        Theme.styleField(searchField);
        searchField.setToolTipText("按版本号搜索，例如 1.20");
        searchField.getDocument().addDocumentListener(new DocumentWatcher(this::applyFilter));
        filters.add(searchField, BorderLayout.CENTER);

        JLabel sourcePill = Theme.caption(sourceLabel());
        sourcePill.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 0));
        filters.add(sourcePill, BorderLayout.EAST);
        body.add(filters, BorderLayout.NORTH);

        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setFixedCellHeight(38);
        list.setBackground(Theme.BG);
        list.setFont(Theme.font(13));
        list.setCellRenderer(new VersionRenderer());
        list.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) startDownload();
            }
        });
        JScrollPane scroll = new JScrollPane(list);
        Theme.styleScroll(scroll);
        scroll.setBorder(BorderFactory.createLineBorder(Theme.BORDER, 1, true));
        body.add(scroll, BorderLayout.CENTER);
        return body;
    }

    private JPanel buildFooter() {
        JPanel footer = new JPanel(new BorderLayout(10, 6));
        footer.setBackground(Theme.BG);
        footer.setBorder(BorderFactory.createEmptyBorder(2, 18, 14, 18));

        JPanel info = new JPanel(new BorderLayout(0, 6));
        info.setOpaque(false);
        info.add(status, BorderLayout.NORTH);
        progress.setStringPainted(false);
        progress.setBorderPainted(false);
        progress.setPreferredSize(new Dimension(0, 5));
        progress.setBackground(new Color(0xE8, 0xEC, 0xF2));
        progress.setIndeterminate(true);
        info.add(progress, BorderLayout.CENTER);
        footer.add(info, BorderLayout.CENTER);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        actions.setOpaque(false);
        downloadBtn.setEnabled(false);
        downloadBtn.addActionListener(e -> startDownload());
        closeBtn.addActionListener(e -> close());
        actions.add(closeBtn);
        actions.add(downloadBtn);
        footer.add(actions, BorderLayout.EAST);
        return footer;
    }

    private String sourceLabel() {
        if ("official".equalsIgnoreCase(mirror)) return "下载源 · 官方";
        return "下载源 · BMCLAPI 优先";
    }

    private void loadManifest() {
        new SwingWorker<List<GameInstaller.VersionEntry>, Void>() {
            @Override protected List<GameInstaller.VersionEntry> doInBackground() throws Exception {
                return GameInstaller.fetchManifest(mirror, () -> cancelled);
            }

            @Override protected void done() {
                if (!dialog.isDisplayable()) return;
                try {
                    List<GameInstaller.VersionEntry> entries = get();
                    all.clear();
                    all.addAll(entries);
                    loaded = true;
                    applyFilter();
                    status.setText("共 " + entries.size() + " 个版本 · 双击可直接下载");
                    progress.setIndeterminate(false);
                    progress.setValue(0);
                    downloadBtn.setEnabled(true);
                } catch (Exception ex) {
                    Throwable cause = ex instanceof ExecutionException ? ex.getCause() : ex;
                    status.setText("获取版本清单失败：" + messageOf(cause));
                    progress.setIndeterminate(false);
                    if (log != null) log.accept("[Install] 获取版本清单失败：" + messageOf(cause));
                }
            }
        }.execute();
    }

    private void applyFilter() {
        if (!loaded) return;
        String filter = String.valueOf(filterBox.getSelectedItem());
        String keyword = searchField.getText().trim().toLowerCase(Locale.ROOT);
        GameInstaller.VersionEntry selected = list.getSelectedValue();
        model.clear();
        for (GameInstaller.VersionEntry entry : all) {
            if (!matches(filter, entry)) continue;
            if (!keyword.isEmpty() && !entry.id.toLowerCase(Locale.ROOT).contains(keyword)) continue;
            model.addElement(entry);
        }
        if (selected != null && model.contains(selected)) {
            list.setSelectedValue(selected, true);
        } else if (!model.isEmpty()) {
            list.setSelectedIndex(0);
        }
        if (model.isEmpty()) {
            status.setText("没有匹配的版本");
        } else if (loaded) {
            status.setText("共 " + model.size() + " 个版本 · 双击可直接下载");
        }
    }

    private static boolean matches(String filter, GameInstaller.VersionEntry entry) {
        return switch (filter) {
            case FILTER_SNAPSHOT -> "snapshot".equals(entry.type);
            case FILTER_OLD -> "old_beta".equals(entry.type) || "old_alpha".equals(entry.type);
            case FILTER_ALL -> true;
            default -> entry.isRelease();
        };
    }

    private void startDownload() {
        if (downloading || !loaded) return;
        GameInstaller.VersionEntry entry = list.getSelectedValue();
        if (entry == null) {
            status.setText("请先选择一个版本");
            return;
        }
        downloading = true;
        cancelled = false;
        setBusy(true);
        progress.setIndeterminate(true);
        progress.setValue(0);
        status.setText("正在下载 " + entry.id + " …");
        if (log != null) log.accept("[Install] 开始下载 " + entry.id + "（" + entry.typeLabel() + "）");

        new SwingWorker<VersionRepair.Result, String>() {
            @Override protected VersionRepair.Result doInBackground() throws Exception {
                return GameInstaller.install(gameDir, entry, mirror, new GameInstaller.Listener() {
                    @Override public void log(String message) {
                        publish(message);
                    }

                    @Override public void progress(long done, long total) {
                        if (total <= 0) return;
                        int value = (int) Math.min(100, done * 100 / total);
                        SwingUtilities.invokeLater(() -> {
                            if (value == progress.getValue() && !progress.isIndeterminate()) return;
                            progress.setIndeterminate(false);
                            progress.setValue(value);
                        });
                    }

                    @Override public boolean cancelled() {
                        return cancelled;
                    }
                });
            }

            @Override protected void process(List<String> chunks) {
                if (log != null) {
                    for (String line : chunks) log.accept(line);
                }
                if (!chunks.isEmpty()) status.setText(chunks.get(chunks.size() - 1));
            }

            @Override protected void done() {
                downloading = false;
                downloadBtn.setText("下载选中版本");
                setBusy(false);
                progress.setIndeterminate(false);
                progress.setValue(0);
                try {
                    VersionRepair.Result result = get();
                    installed.add(entry.id);
                    status.setText(result.files == 0
                            ? entry.id + " 文件完整，无需下载" : entry.id + " 安装完成");
                    list.repaint();
                    if (onInstalled != null) onInstalled.accept(entry.id);
                } catch (Exception ex) {
                    Throwable cause = ex instanceof ExecutionException ? ex.getCause() : ex;
                    if (cause instanceof DownloadManager.CancelledException) {
                        status.setText("已取消 " + entry.id + " 的下载");
                        if (log != null) log.accept("[Install] 已取消 " + entry.id);
                    } else {
                        status.setText("下载失败：" + messageOf(cause));
                        if (log != null) log.accept("[Install] 下载失败：" + messageOf(cause));
                    }
                }
            }
        }.execute();
    }

    private void setBusy(boolean busy) {
        filterBox.setEnabled(!busy);
        searchField.setEnabled(!busy);
        list.setEnabled(!busy);
        closeBtn.setEnabled(!busy);
        downloadBtn.setText(busy ? "取消下载" : "下载选中版本");
    }

    private void close() {
        cancelled = true;
        if (downloading) {
            status.setText("正在取消…");
            return;
        }
        dialog.dispose();
    }

    private static String messageOf(Throwable error) {
        if (error == null) return "未知错误";
        String message = error.getMessage();
        return message == null || message.isBlank() ? error.getClass().getSimpleName() : message;
    }

    private void installDrag(Component component) {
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

    /** 版本列表渲染：版本号 + 类型 + 发布日期，已安装的追加标记。 */
    private final class VersionRenderer extends DefaultListCellRenderer {
        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                      boolean selected, boolean focus) {
            JLabel label = (JLabel) super.getListCellRendererComponent(list, value, index,
                    selected, focus);
            if (value instanceof GameInstaller.VersionEntry entry) {
                String text = entry.id + "    " + entry.typeLabel() + "    " + entry.dateLabel();
                if (installed.contains(entry.id)) text += "    已安装";
                label.setText(text);
            }
            label.setBorder(BorderFactory.createEmptyBorder(6, 10, 6, 10));
            label.setFont(Theme.font(13));
            if (!selected) {
                label.setBackground(Theme.BG);
                label.setForeground(Theme.TEXT);
            }
            return label;
        }
    }

    /** DocumentListener adapter. */
    private record DocumentWatcher(Runnable onChange) implements javax.swing.event.DocumentListener {
        @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { onChange.run(); }
        @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { onChange.run(); }
        @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { onChange.run(); }
    }
}
