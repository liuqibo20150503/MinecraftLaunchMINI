package mini.launcher;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JTextPane;
import javax.swing.ListCellRenderer;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutionException;

public final class LauncherUI extends JFrame {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final int MAX_LOG_CHARS = 300_000;

    private final AppConfig config;
    private final SingleInstance singleInstance;

    private final JTextField dirField = new JTextField();
    private final JComboBox<Path> autoDirsBox = new JComboBox<>();
    private final JButton browseBtn = Theme.secondaryButton("浏览");
    private final JButton rescanBtn = Theme.ghostButton("重新扫描");
    private final JLabel dirsPillLabel = Theme.muted("正在扫描目录…");

    private final JComboBox<String> versionBox = new JComboBox<>();
    private final JPanel versionStack = new JPanel(new CardLayout());
    private final JButton refreshBtn = Theme.secondaryButton("刷新");
    private final JCheckBox isolationBox = new JCheckBox("版本隔离");

    private final JComboBox<String> mirrorBox = new JComboBox<>(
            new String[]{"自动（BMCLAPI 优先）", "BMCLAPI", "官方源"});
    private final JButton installBtn = Theme.secondaryButton("下载游戏");
    private final JButton repairBtn = Theme.secondaryButton("补全文件");

    private final JComboBox<String> accountModeBox = new JComboBox<>(
            new String[]{"离线登录", "LittleSkin 皮肤站"});
    private final JTextField userField = new JTextField();
    private final JLabel littleSkinStatus = Theme.muted("未登录皮肤站");
    private final JButton littleSkinBtn = Theme.secondaryButton("登录");
    private final JButton logoutBtn = Theme.ghostButton("退出");
    private final JButton skinSettingsBtn = Theme.ghostButton("皮肤站设置");
    private final Theme.Pill accountPill = new Theme.Pill("离线模式", Theme.GREEN_SOFT, Theme.GREEN);
    private final SkinPanel skinPanel = new SkinPanel();
    private SkinService.Skin currentSkin;
    private Timer skinDebounce;
    private int skinRequest;

    private final JComboBox<JavaDetector.JavaInfo> javaBox = new JComboBox<>();
    private final JButton detectJavaBtn = Theme.secondaryButton("探测");
    private final JButton browseJavaBtn = Theme.ghostButton("选择");
    private final JLabel javaHint = Theme.caption(" ");
    private final Theme.Pill javaPill = new Theme.Pill("检测中", Theme.ACCENT_SOFT, Theme.ACCENT);

    private final JSlider memorySlider = new JSlider(1024, 16384, 4096);
    private final JLabel memoryValue = new JLabel("4 GB");
    private final JCheckBox aikarBox = new JCheckBox("Aikar's Flags");
    private final JButton advancedJvmBtn = Theme.ghostButton("JVM…");
    private final JTextArea extraJvmArea = new JTextArea(6, 36);

    private final JTextArea logArea = new JTextArea();
    private final JButton analyzeBtn = Theme.ghostButton("分析日志");
    private final JButton clearBtn = Theme.ghostButton("清空");
    private final JButton openDirBtn = Theme.ghostButton("打开目录");
    private final Theme.Pill consolePill = new Theme.Pill("空闲", Theme.BG, Theme.MUTED);
    private final JProgressBar progress = new JProgressBar(0, 100);

    private final JButton launchBtn = Theme.primaryButton("启动游戏");
    private final JButton supportBtn = new JButton("⭐ 喜欢这个启动器？支持作者");
    private final JLabel statusLabel = Theme.muted("就绪");
    private final JLabel headline = Theme.title("开始游戏");
    private final Theme.Pill modePill = new Theme.Pill("离线模式", Theme.GREEN_SOFT, Theme.GREEN);
    private final Theme.Pill instancePill = new Theme.Pill("单实例保护", Theme.ACCENT_SOFT, Theme.ACCENT);

    private int versionRequest;
    private boolean scanningDirs;
    private boolean updatingDirs;
    private boolean loadingVersions;
    private boolean updatingAccount;
    private boolean launching;
    private boolean repairing;
    private volatile boolean repairCancelled;
    private String lastScannedDir = "";

    public LauncherUI(AppConfig config, SingleInstance singleInstance) {
        this.config = config;
        this.singleInstance = singleInstance;

        setTitle("Minecraft Launch MINI");
        setUndecorated(true);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        setBackground(Theme.BG);
        setMinimumSize(new Dimension(1120, 760));
        setContentPane(buildRoot());
        restoreConfig();
        setSize(Math.max(1120, config.windowWidth), Math.max(760, config.windowHeight));
        setLocationRelativeTo(null);
        if (config.windowMaximized) setExtendedState(MAXIMIZED_BOTH);

        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) {
                closeLauncher();
            }
        });


        SwingUtilities.invokeLater(() -> {
            scanDirs();
            scanJava();
            refreshSkin(false);
        });
    }

    private JPanel buildRoot() {
        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(Theme.BG);
        root.setBorder(BorderFactory.createLineBorder(Theme.BORDER, 1));
        root.add(new TitleBar(this), BorderLayout.NORTH);

        JPanel body = new JPanel(new BorderLayout(0, 12));
        body.setOpaque(false);
        body.setBorder(BorderFactory.createEmptyBorder(16, 22, 10, 22));
        body.add(buildHeader(), BorderLayout.NORTH);
        body.add(buildContent(), BorderLayout.CENTER);
        body.add(buildBottom(), BorderLayout.SOUTH);
        root.add(body, BorderLayout.CENTER);
        TitleBar.installResizeGrip(this, root);
        return root;
    }

    private JPanel buildHeader() {
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);

        JPanel left = new JPanel();
        left.setOpaque(false);
        left.setLayout(new BoxLayout(left, BoxLayout.Y_AXIS));
        headline.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel subtitle = Theme.muted("选择一个版本，剩下的交给 MINI。");
        subtitle.setAlignmentX(Component.LEFT_ALIGNMENT);
        left.add(headline);
        left.add(Box.createVerticalStrut(3));
        left.add(subtitle);
        header.add(left, BorderLayout.WEST);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 7, 10));
        right.setOpaque(false);
        right.add(instancePill);
        right.add(modePill);
        header.add(right, BorderLayout.EAST);
        return header;
    }

    private JPanel buildContent() {
        JPanel content = new JPanel(new GridBagLayout());
        content.setOpaque(false);

        GridBagConstraints gc = new GridBagConstraints();
        gc.fill = GridBagConstraints.BOTH;
        gc.insets = new Insets(0, 0, 12, 0);
        gc.gridx = 0;
        gc.gridy = 0;
        gc.gridwidth = 3;
        gc.weightx = 1;
        gc.weighty = 0;
        content.add(buildGameCard(), gc);

        gc.gridy = 1;
        gc.gridwidth = 1;
        gc.weightx = 0.34;
        gc.insets = new Insets(0, 0, 12, 12);
        content.add(buildAccountCard(), gc);

        gc.gridx = 1;
        gc.weightx = 0.28;
        content.add(buildSkinCard(), gc);

        gc.gridx = 2;
        gc.weightx = 0.38;
        gc.insets = new Insets(0, 0, 12, 0);
        content.add(buildPerformanceCard(), gc);

        gc.gridx = 0;
        gc.gridy = 2;
        gc.gridwidth = 3;
        gc.weightx = 1;
        gc.weighty = 1;
        gc.insets = new Insets(0, 0, 0, 0);
        content.add(buildConsoleCard(), gc);
        return content;
    }

    private void add(JPanel panel, GridBagConstraints gc, int x, int y, int width,
                     Component component) {
        gc.gridx = x;
        gc.gridy = y;
        gc.gridwidth = width;
        panel.add(component, gc);
        gc.gridwidth = 1;
    }

    private JPanel buildGameCard() {
        JPanel card = Theme.card(new BorderLayout(0, 10));

        JPanel head = new JPanel(new BorderLayout());
        head.setOpaque(false);
        head.add(Theme.section("游戏与版本"), BorderLayout.WEST);
        head.add(dirsPillLabel, BorderLayout.EAST);
        card.add(head, BorderLayout.NORTH);

        JPanel form = new JPanel();
        form.setOpaque(false);
        form.setLayout(new BoxLayout(form, BoxLayout.Y_AXIS));

        JPanel dirRow = new JPanel(new BorderLayout(8, 0));
        dirRow.setOpaque(false);
        JLabel dirLabel = new JLabel("游戏目录");
        dirLabel.setPreferredSize(new Dimension(64, 18));
        Theme.styleField(dirField);
        dirField.setToolTipText("包含 versions 文件夹的 .minecraft 目录");
        JPanel dirActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        dirActions.setOpaque(false);
        dirActions.add(browseBtn);
        dirActions.add(rescanBtn);
        dirRow.add(dirLabel, BorderLayout.WEST);
        dirRow.add(dirField, BorderLayout.CENTER);
        dirRow.add(dirActions, BorderLayout.EAST);
        form.add(dirRow);
        form.add(Box.createVerticalStrut(8));

        JPanel versionRow = new JPanel(new BorderLayout(8, 0));
        versionRow.setOpaque(false);
        JLabel quickLabel = new JLabel("快速选择");
        quickLabel.setPreferredSize(new Dimension(64, 18));
        autoDirsBox.setPreferredSize(new Dimension(280, 34));
        autoDirsBox.setRenderer(pathRenderer());
        autoDirsBox.putClientProperty("JComponent.roundRect", true);
        versionStack.setOpaque(false);
        versionStack.setPreferredSize(new Dimension(220, 36));
        versionStack.add(buildSkeletonCard(), "skeleton");
        versionStack.add(buildVersionCard(), "combo");
        versionStack.add(buildEmptyVersionCard(), "empty");

        JPanel versionGroup = new JPanel(new BorderLayout(6, 0));
        versionGroup.setOpaque(false);
        versionGroup.add(new JLabel("版本"), BorderLayout.WEST);
        versionGroup.add(versionStack, BorderLayout.CENTER);
        JPanel versionCenter = new JPanel(new BorderLayout(10, 0));
        versionCenter.setOpaque(false);
        versionCenter.add(autoDirsBox, BorderLayout.WEST);
        versionCenter.add(versionGroup, BorderLayout.CENTER);
        versionRow.add(quickLabel, BorderLayout.WEST);
        versionRow.add(versionCenter, BorderLayout.CENTER);
        versionRow.add(refreshBtn, BorderLayout.EAST);
        form.add(versionRow);
        form.add(Box.createVerticalStrut(10));

        JPanel tools = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        tools.setOpaque(false);
        isolationBox.setOpaque(false);
        isolationBox.setToolTipText("把 mods / saves / config 放到 versions/<版本>/ 下");
        mirrorBox.setPreferredSize(new Dimension(180, 32));
        mirrorBox.putClientProperty("JComponent.roundRect", true);
        tools.add(isolationBox);
        tools.add(Box.createHorizontalStrut(4));
        tools.add(Theme.caption("下载源"));
        tools.add(mirrorBox);
        tools.add(installBtn);
        tools.add(repairBtn);
        form.add(tools);

        card.add(form, BorderLayout.CENTER);
        return card;
    }

    private JPanel buildSkeletonCard() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setOpaque(false);
        Theme.SkeletonPanel skeleton = new Theme.SkeletonPanel();
        skeleton.setPreferredSize(new Dimension(210, 34));
        panel.add(skeleton, BorderLayout.CENTER);
        return panel;
    }

    private JPanel buildVersionCard() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setOpaque(false);
        versionBox.setPreferredSize(new Dimension(210, 34));
        versionBox.setMinimumSize(new Dimension(190, 34));
        versionBox.putClientProperty("JComponent.roundRect", true);
        versionBox.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                          boolean selected, boolean focus) {
                JLabel label = (JLabel) super.getListCellRendererComponent(list, value, index,
                        selected, focus);
                label.setText(value == null ? "" : value.toString());
                return label;
            }
        });
        panel.add(versionBox, BorderLayout.CENTER);
        return panel;
    }

    private JPanel buildEmptyVersionCard() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setOpaque(false);
        JLabel label = Theme.caption("未找到版本，先检查目录");
        label.setHorizontalAlignment(JLabel.CENTER);
        panel.add(label, BorderLayout.CENTER);
        return panel;
    }

    private JPanel buildAccountCard() {
        JPanel card = Theme.card(new BorderLayout(0, 10));

        JPanel head = new JPanel(new BorderLayout());
        head.setOpaque(false);
        head.add(Theme.section("账户"), BorderLayout.WEST);
        head.add(accountPill, BorderLayout.EAST);
        card.add(head, BorderLayout.NORTH);

        JPanel form = new JPanel(new GridBagLayout());
        form.setOpaque(false);
        GridBagConstraints gc = new GridBagConstraints();
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.insets = new Insets(4, 3, 4, 5);

        add(form, gc, 0, 0, 1, new JLabel("登录方式"));
        accountModeBox.setPreferredSize(new Dimension(190, 34));
        accountModeBox.putClientProperty("JComponent.roundRect", true);
        gc.gridx = 1;
        gc.gridy = 0;
        gc.gridwidth = 2;
        gc.weightx = 1;
        form.add(accountModeBox, gc);

        gc.gridx = 0;
        gc.gridy = 1;
        gc.gridwidth = 1;
        gc.weightx = 0;
        add(form, gc, 0, 1, 1, new JLabel("玩家名"));
        Theme.styleField(userField);
        userField.setToolTipText("离线模式使用该名称生成 UUID");
        gc.gridx = 1;
        gc.gridy = 1;
        gc.gridwidth = 2;
        gc.weightx = 1;
        form.add(userField, gc);

        gc.gridx = 0;
        gc.gridy = 2;
        gc.gridwidth = 3;
        gc.weightx = 1;
        form.add(littleSkinStatus, gc);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        actions.setOpaque(false);
        actions.add(littleSkinBtn);
        actions.add(logoutBtn);
        actions.add(skinSettingsBtn);
        gc.gridy = 3;
        form.add(actions, gc);

        JLabel note = Theme.caption("离线 UUID 本地生成 · LittleSkin 需注入器");
        gc.gridy = 4;
        form.add(note, gc);

        card.add(form, BorderLayout.CENTER);
        return card;
    }

    private JPanel buildSkinCard() {
        JPanel card = Theme.card(new BorderLayout());
        skinPanel.setListener(new SkinPanel.Listener() {
            @Override public void refreshRequested() {
                refreshSkin(true);
            }

            @Override public void importRequested() {
                chooseSkinFile();
            }

            @Override public void applyRequested() {
                applyCurrentSkin();
            }

            @Override public void siteRequested() {
                openSkinSite();
            }

            @Override public void viewRequested() {
                showSkinViewer();
            }

            @Override public void skinDropped(Path file) {
                importSkinFile(file);
            }
        });
        card.add(skinPanel, BorderLayout.CENTER);
        return card;
    }

    private JPanel buildPerformanceCard() {
        JPanel card = Theme.card(new BorderLayout(0, 9));

        JPanel head = new JPanel(new BorderLayout());
        head.setOpaque(false);
        head.add(Theme.section("Java 与性能"), BorderLayout.WEST);
        head.add(javaPill, BorderLayout.EAST);
        card.add(head, BorderLayout.NORTH);

        JPanel form = new JPanel(new GridBagLayout());
        form.setOpaque(false);
        GridBagConstraints gc = new GridBagConstraints();
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.insets = new Insets(3, 3, 3, 5);

        gc.gridx = 0;
        gc.gridy = 0;
        gc.weightx = 0;
        form.add(new JLabel("Java"), gc);
        javaBox.setPreferredSize(new Dimension(160, 34));
        javaBox.setMinimumSize(new Dimension(120, 34));
        javaBox.putClientProperty("JComponent.roundRect", true);
        javaBox.setRenderer(javaRenderer());
        detectJavaBtn.setToolTipText("重新扫描 JAVA_HOME、PATH、注册表和常见目录");
        browseJavaBtn.setToolTipText("手动选择 java.exe");
        advancedJvmBtn.setToolTipText("编辑额外的 JVM 参数");
        gc.gridx = 1;
        gc.weightx = 1;
        form.add(javaBox, gc);
        gc.gridx = 2;
        gc.weightx = 0;
        form.add(detectJavaBtn, gc);
        gc.gridx = 3;
        form.add(browseJavaBtn, gc);

        gc.gridx = 0;
        gc.gridy = 1;
        gc.gridwidth = 4;
        gc.insets = new Insets(0, 3, 4, 5);
        form.add(javaHint, gc);

        gc.gridy = 2;
        gc.gridwidth = 1;
        gc.insets = new Insets(4, 3, 3, 5);
        form.add(new JLabel("内存"), gc);
        memorySlider.setOpaque(false);
        memorySlider.setMajorTickSpacing(2048);
        memorySlider.setMinorTickSpacing(512);
        gc.gridx = 1;
        gc.weightx = 1;
        form.add(memorySlider, gc);
        memoryValue.setFont(Theme.bold(13));
        gc.gridx = 2;
        gc.gridwidth = 2;
        gc.weightx = 0;
        form.add(memoryValue, gc);

        JPanel presets = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        presets.setOpaque(false);
        presets.add(memoryPreset("2G", 2048));
        presets.add(memoryPreset("4G", 4096));
        presets.add(memoryPreset("8G", 8192));
        aikarBox.setOpaque(false);
        aikarBox.setToolTipText("G1GC 调优参数，适合大多数整合包");
        presets.add(aikarBox);
        presets.add(advancedJvmBtn);
        gc.gridx = 0;
        gc.gridy = 3;
        gc.gridwidth = 4;
        form.add(presets, gc);

        gc.gridy = 4;
        form.add(Theme.caption("Aikar's Flags 会按内存自动切换 8G / 12G+ 参数。"), gc);

        card.add(form, BorderLayout.CENTER);
        return card;
    }

    private JButton memoryPreset(String text, int mb) {
        JButton button = Theme.ghostButton(text);
        button.setFont(Theme.font(11.5f));
        button.setBorder(new javax.swing.border.EmptyBorder(4, 5, 4, 5));
        button.addActionListener(e -> memorySlider.setValue(mb));
        return button;
    }

    private JPanel buildConsoleCard() {
        JPanel card = Theme.card(new BorderLayout(0, 8));

        JPanel head = new JPanel(new BorderLayout());
        head.setOpaque(false);
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        left.setOpaque(false);
        left.add(Theme.section("控制台"));
        left.add(consolePill);
        head.add(left, BorderLayout.WEST);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 2, 0));
        actions.setOpaque(false);
        actions.add(analyzeBtn);
        actions.add(clearBtn);
        actions.add(openDirBtn);
        head.add(actions, BorderLayout.EAST);
        card.add(head, BorderLayout.NORTH);

        Theme.styleConsole(logArea);
        JScrollPane scroll = new JScrollPane(logArea);
        Theme.styleScroll(scroll);
        scroll.setBorder(BorderFactory.createLineBorder(new Color(0x1E, 0x29, 0x3B), 1, true));
        card.add(scroll, BorderLayout.CENTER);

        progress.setStringPainted(false);
        progress.setBorderPainted(false);
        progress.setPreferredSize(new Dimension(0, 5));
        progress.setBackground(new Color(0xE8, 0xEC, 0xF2));
        card.add(progress, BorderLayout.SOUTH);
        return card;
    }

    private JPanel buildBottom() {
        JPanel bottom = new JPanel(new BorderLayout());
        bottom.setOpaque(false);
        bottom.setBorder(BorderFactory.createEmptyBorder(10, 0, 0, 0));

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        left.setOpaque(false);
        supportBtn.setVisible(false);
        supportBtn.setForeground(new Color(0xDB, 0x27, 0x77));
        supportBtn.setFont(Theme.bold(12));
        supportBtn.setContentAreaFilled(false);
        supportBtn.setBorderPainted(false);
        supportBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        supportBtn.setFocusPainted(false);
        supportBtn.addActionListener(e -> openUrl("https://space.bilibili.com/3546930445551792"));
        left.add(supportBtn);
        left.add(statusLabel);
        bottom.add(left, BorderLayout.WEST);

        launchBtn.setPreferredSize(new Dimension(180, 44));
        launchBtn.setFont(Theme.bold(14.5f));
        launchBtn.putClientProperty("JButton.buttonType", "roundRect");
        bottom.add(launchBtn, BorderLayout.EAST);
        return bottom;
    }

    private void restoreConfig() {
        dirField.setText(config.gameDir == null ? "" : config.gameDir);
        userField.setText(config.username);
        memorySlider.setValue(Math.max(1024, Math.min(16384, config.memoryMb)));
        updateMemoryLabel();
        aikarBox.setSelected(config.aikarFlags);
        extraJvmArea.setText(config.extraJvmArgs);
        isolationBox.setSelected(config.versionIsolation);
        mirrorBox.setSelectedItem(mirrorLabel(config.mirror));
        boolean restoreLittleSkin = "littleskin".equals(config.accountType)
                && config.hasLittleSkinSession();
        if (!restoreLittleSkin) config.accountType = "offline";
        accountModeBox.setSelectedIndex(restoreLittleSkin ? 1 : 0);
        updateAccountUI();
        updateJavaPill();

        accountModeBox.addActionListener(e -> onAccountModeChanged());
        littleSkinBtn.addActionListener(e -> loginLittleSkin());
        logoutBtn.addActionListener(e -> logoutLittleSkin());
        skinSettingsBtn.addActionListener(e -> openSkinSettings());
        browseBtn.addActionListener(e -> browseGameDir());
        rescanBtn.addActionListener(e -> scanDirs());
        refreshBtn.addActionListener(e -> refreshVersions());
        autoDirsBox.addActionListener(e -> onAutoDirSelected());
        dirField.addActionListener(e -> refreshVersions());
        dirField.addFocusListener(new FocusAdapter() {
            @Override public void focusLost(FocusEvent e) {
                if (!Objects.equals(lastScannedDir, dirField.getText().trim())) {
                    lastScannedDir = dirField.getText().trim();
                    refreshVersions();
                }
                updateSkinAvailability();
            }
        });
        versionBox.addActionListener(e -> {
            Object selected = versionBox.getSelectedItem();
            if (selected != null) config.version = selected.toString();
            updateJavaHint();
            updateSkinAvailability();
        });
        detectJavaBtn.addActionListener(e -> scanJava());
        browseJavaBtn.addActionListener(e -> browseJava());
        javaBox.addActionListener(e -> {
            JavaDetector.JavaInfo info = selectedJava();
            if (info != null) {
                config.javaPath = info.path.toString();
                updateJavaHint();
            }
        });
        memorySlider.addChangeListener(e -> {
            updateMemoryLabel();
            config.memoryMb = memorySlider.getValue();
        });
        aikarBox.addActionListener(e -> config.aikarFlags = aikarBox.isSelected());
        extraJvmArea.getDocument().addDocumentListener(new SimpleDocumentListener(
                () -> config.extraJvmArgs = extraJvmArea.getText()));
        isolationBox.addActionListener(e -> {
            config.versionIsolation = isolationBox.isSelected();
            updateSkinAvailability();
        });
        mirrorBox.addActionListener(e -> config.mirror = mirrorKey(
                String.valueOf(mirrorBox.getSelectedItem())));
        advancedJvmBtn.addActionListener(e -> openAdvancedJvm());
        launchBtn.addActionListener(e -> onLaunch());
        installBtn.addActionListener(e -> openVersionDownload());
        repairBtn.addActionListener(e -> onRepair());
        analyzeBtn.addActionListener(e -> analyzeCrash(true));
        clearBtn.addActionListener(e -> logArea.setText(""));
        openDirBtn.addActionListener(e -> openGameDir());

        userField.getDocument().addDocumentListener(new SimpleDocumentListener(() -> {
            if (updatingAccount) return;
            if (accountModeBox.getSelectedIndex() == 1 && config.hasLittleSkinSession()) return;
            scheduleSkinRefresh();
        }));
        userField.addFocusListener(new FocusAdapter() {
            @Override public void focusLost(FocusEvent e) {
                if (!updatingAccount) refreshSkin(false);
            }
        });
        updateSkinAvailability();
    }

    private void scheduleSkinRefresh() {
        if (skinDebounce == null) {
            skinDebounce = new Timer(750, e -> refreshSkin(false));
            skinDebounce.setRepeats(false);
        }
        skinDebounce.restart();
    }

    private void onAutoDirSelected() {
        if (scanningDirs || updatingDirs) return;
        Object selected = autoDirsBox.getSelectedItem();
        if (selected instanceof Path path) {
            dirField.setText(path.toString());
            lastScannedDir = path.toString();
            refreshVersions();
            updateSkinAvailability();
        }
    }

    private void scanDirs() {
        if (scanningDirs) return;
        scanningDirs = true;
        rescanBtn.setEnabled(false);
        dirsPillLabel.setText("正在扫描目录…");
        new SwingWorker<List<Path>, Void>() {
            @Override protected List<Path> doInBackground() {
                List<Path> found = new ArrayList<>(PathDetector.autoDetectGameDirs());
                String configured = config.gameDir;
                if (configured != null && !configured.isBlank()) {
                    Path path = safePath(configured);
                    if (path != null && Files.isDirectory(path.resolve("versions"))
                            && found.stream().noneMatch(existing -> PathDetector.isSameFile(existing, path))) {
                        found.add(0, path);
                    }
                }
                return found;
            }

            @Override protected void done() {
                rescanBtn.setEnabled(true);
                try {
                    updatingDirs = true;
                    List<Path> dirs = get();
                    autoDirsBox.removeAllItems();
                    for (Path dir : dirs) autoDirsBox.addItem(dir);
                    dirsPillLabel.setText(dirs.isEmpty()
                            ? "未自动发现目录" : "发现 " + dirs.size() + " 个目录");
                    if (dirField.getText().isBlank() && !dirs.isEmpty()) {
                        dirField.setText(dirs.get(0).toString());
                    } else if (!dirField.getText().isBlank()) {
                        Path configured = safePath(dirField.getText().trim());
                        if (configured != null) {
                            for (int i = 0; i < autoDirsBox.getItemCount(); i++) {
                                if (PathDetector.isSameFile(autoDirsBox.getItemAt(i), configured)) {
                                    autoDirsBox.setSelectedIndex(i);
                                    break;
                                }
                            }
                        }
                    }
                    updatingDirs = false;
                    scanningDirs = false;
                    refreshVersions();
                } catch (Exception ex) {
                    updatingDirs = false;
                    scanningDirs = false;
                    logError("扫描目录失败", ex);
                }
            }
        }.execute();
    }

    private void browseGameDir() {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setDialogTitle("选择 .minecraft 目录");
        Path current = safePath(dirField.getText().trim());
        if (current != null && Files.isDirectory(current)) chooser.setCurrentDirectory(current.toFile());
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            dirField.setText(chooser.getSelectedFile().getAbsolutePath());
            lastScannedDir = dirField.getText();
            refreshVersions();
            updateSkinAvailability();
        }
    }

    private void refreshVersions() {
        String text = dirField.getText().trim();
        if (text.isEmpty()) {
            showVersionCard("empty");
            return;
        }
        Path dir = safePath(text);
        if (dir == null || !Files.isDirectory(dir)) {
            showVersionCard("empty");
            return;
        }
        final int request = ++versionRequest;
        loadingVersions = true;
        showVersionCard("skeleton");
        refreshBtn.setEnabled(false);
        new SwingWorker<List<String>, Void>() {
            @Override protected List<String> doInBackground() {
                return PathDetector.listVersions(dir);
            }

            @Override protected void done() {
                if (request != versionRequest) return;
                loadingVersions = false;
                refreshBtn.setEnabled(true);
                try {
                    List<String> versions = get();
                    versionBox.removeAllItems();
                    for (String version : versions) versionBox.addItem(version);
                    if (versions.isEmpty()) {
                        showVersionCard("empty");
                        log("未找到版本，请确认目录中包含 versions/<版本>/<版本>.json");
                    } else {
                        showVersionCard("combo");
                        String preferred = config.version;
                        if (preferred != null && versions.contains(preferred)) {
                            versionBox.setSelectedItem(preferred);
                        } else {
                            versionBox.setSelectedIndex(0);
                        }
                        log("已加载 " + versions.size() + " 个本地版本");
                    }
                    updateJavaHint();
                    updateSkinAvailability();
                    refreshSkin(false);
                } catch (Exception ex) {
                    showVersionCard("empty");
                    logError("读取版本失败", ex);
                }
            }
        }.execute();
    }

    private void showVersionCard(String card) {
        ((CardLayout) versionStack.getLayout()).show(versionStack, card);
    }

    private void scanJava() {
        detectJavaBtn.setEnabled(false);
        browseJavaBtn.setEnabled(false);
        javaBox.setEnabled(false);
        javaPill.setColors(Theme.ACCENT_SOFT, Theme.ACCENT);
        javaPill.setText("检测中");
        javaHint.setForeground(Theme.MUTED);
        javaHint.setText("正在扫描 JAVA_HOME、PATH、注册表与常见安装目录…");
        new SwingWorker<List<JavaDetector.JavaInfo>, Void>() {
            @Override protected List<JavaDetector.JavaInfo> doInBackground() {
                List<JavaDetector.JavaInfo> found = new ArrayList<>(JavaDetector.detectDetailed());
                Path configured = safePath(config.javaPath);
                if (configured != null && Files.isRegularFile(configured)
                        && found.stream().noneMatch(info -> PathDetector.isSameFile(info.path, configured))) {
                    JavaDetector.JavaInfo info = JavaDetector.probe(configured);
                    if (info != null) found.add(0, info);
                }
                return found;
            }

            @Override protected void done() {
                detectJavaBtn.setEnabled(true);
                browseJavaBtn.setEnabled(true);
                javaBox.setEnabled(true);
                try {
                    List<JavaDetector.JavaInfo> found = get();
                    javaBox.removeAllItems();
                    for (JavaDetector.JavaInfo info : found) javaBox.addItem(info);
                    if (found.isEmpty()) {
                        javaPill.setColors(Theme.RED_SOFT, Theme.RED);
                        javaPill.setText("未找到");
                        javaHint.setForeground(Theme.RED);
                        javaHint.setText("未找到 Java，请安装 JDK 17/21 或手动选择 java.exe。");
                        log("未找到 Java，请安装 JDK 17/21");
                    } else {
                        javaPill.setColors(Theme.GREEN_SOFT, Theme.GREEN);
                        javaPill.setText("已找到 " + found.size() + " 个");
                        JavaDetector.JavaInfo selected = null;
                        Path configured = safePath(config.javaPath);
                        if (configured != null) {
                            for (JavaDetector.JavaInfo info : found) {
                                if (PathDetector.isSameFile(info.path, configured)) {
                                    selected = info;
                                    break;
                                }
                            }
                        }
                        if (selected == null) selected = found.get(0);
                        javaBox.setSelectedItem(selected);
                        config.javaPath = selected.path.toString();
                        log("Java 探测完成：" + found.size() + " 个可用运行时");
                    }
                    updateJavaHint();
                } catch (Exception ex) {
                    javaPill.setColors(Theme.RED_SOFT, Theme.RED);
                    javaPill.setText("检测失败");
                    logError("Java 探测失败", ex);
                }
            }
        }.execute();
    }

    private void browseJava() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("选择 java.exe / java");
        FileNameExtensionFilter filter = new FileNameExtensionFilter(
                "Java executable (java.exe, javaw.exe, java)", "exe");
        chooser.setFileFilter(filter);
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            Path selected = chooser.getSelectedFile().toPath();
            new SwingWorker<JavaDetector.JavaInfo, Void>() {
                @Override protected JavaDetector.JavaInfo doInBackground() {
                    return JavaDetector.probe(selected);
                }
                @Override protected void done() {
                    try {
                        JavaDetector.JavaInfo info = get();
                        if (info == null) {
                            JOptionPane.showMessageDialog(LauncherUI.this,
                                    "无法运行该 Java，请选择有效的 java.exe。",
                                    "Java 无效", JOptionPane.WARNING_MESSAGE);
                            return;
                        }
                        javaBox.addItem(info);
                        javaBox.setSelectedItem(info);
                        config.javaPath = info.path.toString();
                        updateJavaHint();
                        log("已手动添加 Java：" + info.path);
                    } catch (Exception ex) {
                        logError("读取 Java 失败", ex);
                    }
                }
            }.execute();
        }
    }

    private void updateJavaHint() {
        JavaDetector.JavaInfo info = selectedJava();
        String version = selectedVersion();
        if (info == null) {
            javaHint.setForeground(Theme.MUTED);
            javaHint.setText("选择一个 Java 运行时后再启动。");
            return;
        }
        int suggested = JavaDetector.suggestedMajor(version);
        int major = info.majorVersion();
        if (major > 0 && suggested > 0 && major < suggested) {
            javaHint.setForeground(Theme.AMBER);
            javaHint.setText("建议 Java " + suggested + "+（当前 " + major + "），可能崩溃。");
        } else if (major > 0 && version != null && version.startsWith("1.16") && major > 11) {
            javaHint.setForeground(Theme.AMBER);
            javaHint.setText("1.16.5 建议 Java 8/11（当前 " + major + "）。");
        } else {
            javaHint.setForeground(Theme.GREEN);
            javaHint.setText("Java 版本匹配" + (version == null ? "" : "（" + version + "）"));
        }
    }

    private void updateJavaPill() {
        javaPill.setColors(Theme.ACCENT_SOFT, Theme.ACCENT);
        javaPill.setText("检测中");
    }

    private void updateMemoryLabel() {
        int mb = memorySlider.getValue();
        memoryValue.setText(mb % 1024 == 0 ? (mb / 1024) + " GB" : mb + " MB");
    }

    private void onAccountModeChanged() {
        if (updatingAccount) return;
        if (accountModeBox.getSelectedIndex() == 1) {
            config.accountType = "littleskin";
            if (!config.hasLittleSkinSession()) {
                boolean ok = loginLittleSkin();
                if (!ok) {
                    updatingAccount = true;
                    accountModeBox.setSelectedIndex(0);
                    updatingAccount = false;
                    config.accountType = "offline";
                }
            }
        } else {
            config.accountType = "offline";
        }
        updateAccountUI();
        updateSkinAvailability();
        saveConfigQuietly();
        refreshSkin(true);
    }

    private boolean loginLittleSkin() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setOpaque(false);
        GridBagConstraints gc = new GridBagConstraints();
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.insets = new Insets(4, 4, 4, 4);
        gc.gridx = 0;
        gc.gridy = 0;
        panel.add(new JLabel("皮肤站 API"), gc);
        JTextField siteField = new JTextField(config.skinSite);
        Theme.styleField(siteField);
        gc.gridx = 1;
        gc.weightx = 1;
        panel.add(siteField, gc);

        gc.gridx = 0;
        gc.gridy = 1;
        gc.weightx = 0;
        panel.add(new JLabel("邮箱 / 用户名"), gc);
        JTextField emailField = new JTextField(config.littleSkinName);
        Theme.styleField(emailField);
        gc.gridx = 1;
        gc.weightx = 1;
        panel.add(emailField, gc);

        gc.gridx = 0;
        gc.gridy = 2;
        gc.weightx = 0;
        panel.add(new JLabel("密码"), gc);
        JPasswordField passwordField = new JPasswordField();
        Theme.styleField(passwordField);
        gc.gridx = 1;
        gc.weightx = 1;
        panel.add(passwordField, gc);

        JLabel note = Theme.caption("密码只发送给皮肤站，不会写入 launcher.json。");
        gc.gridx = 0;
        gc.gridy = 3;
        gc.gridwidth = 2;
        panel.add(note, gc);

        int result = JOptionPane.showConfirmDialog(this, panel, "登录 LittleSkin",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (result != JOptionPane.OK_OPTION) return false;

        String site = siteField.getText().trim();
        String email = emailField.getText().trim();
        char[] passwordChars = passwordField.getPassword();
        String password = new String(passwordChars);
        java.util.Arrays.fill(passwordChars, '\0');
        if (site.isEmpty() || email.isEmpty() || password.isEmpty()) {
            JOptionPane.showMessageDialog(this, "皮肤站、邮箱和密码都不能为空。",
                    "登录信息不完整", JOptionPane.WARNING_MESSAGE);
            return false;
        }

        littleSkinBtn.setEnabled(false);
        littleSkinStatus.setText("正在登录皮肤站…");
        accountPill.setColors(Theme.ACCENT_SOFT, Theme.ACCENT);
        accountPill.setText("登录中");

        SwingWorker<LittleSkinAuth.Session, Void> worker = new SwingWorker<>() {
            @Override protected LittleSkinAuth.Session doInBackground() throws Exception {
                return LittleSkinAuth.login(site, email, password);
            }
            @Override protected void done() {
                littleSkinBtn.setEnabled(true);
                try {
                    LittleSkinAuth.Session session = get();
                    config.skinSite = site;
                    config.littleSkinName = session.name;
                    config.littleSkinUuid = session.uuid;
                    config.littleSkinAccessToken = session.accessToken;
                    config.littleSkinClientToken = session.clientToken;
                    config.accountType = "littleskin";
                    config.localSkinPath = "";
                    updatingAccount = true;
                    accountModeBox.setSelectedIndex(1);
                    updatingAccount = false;
                    updateAccountUI();
                    saveConfigQuietly();
                    log("已登录 LittleSkin：" + session.name);
                    refreshSkin(false);
                } catch (Exception ex) {
                    Throwable cause = ex instanceof ExecutionException ? ex.getCause() : ex;
                    updateAccountUI();
                    if (!config.hasLittleSkinSession()) {
                        updatingAccount = true;
                        accountModeBox.setSelectedIndex(0);
                        updatingAccount = false;
                        config.accountType = "offline";
                    }
                    JOptionPane.showMessageDialog(LauncherUI.this,
                            "LittleSkin 登录失败：\n" + messageOf(cause),
                            "登录失败", JOptionPane.ERROR_MESSAGE);
                }
            }
        };
        worker.execute();
        return true;
    }

    private void logoutLittleSkin() {
        int result = JOptionPane.showConfirmDialog(this,
                "确定退出 LittleSkin 并切回离线模式？", "退出账户",
                JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (result != JOptionPane.YES_OPTION) return;
        config.clearLittleSkinSession();
        updatingAccount = true;
        accountModeBox.setSelectedIndex(0);
        updatingAccount = false;
        updateAccountUI();
        saveConfigQuietly();
        log("已退出 LittleSkin，切换为离线模式");
        refreshSkin(false);
    }

    private void updateAccountUI() {
        boolean loggedIn = config.hasLittleSkinSession();
        if (loggedIn) {
            accountPill.setColors(new Color(0xED, 0xE9, 0xFE), new Color(0x7C, 0x3A, 0xED));
            accountPill.setText("LittleSkin");
            userField.setText(config.littleSkinName);
            userField.setEnabled(false);
            littleSkinStatus.setText("已登录：" + config.littleSkinName
                    + "  ·  " + shortUuid(config.littleSkinUuid));
            littleSkinStatus.setForeground(Theme.GREEN);
            littleSkinBtn.setText("切换账号");
            logoutBtn.setVisible(true);
            modePill.setColors(new Color(0xED, 0xE9, 0xFE), new Color(0x7C, 0x3A, 0xED));
            modePill.setText("LittleSkin");
        } else {
            accountPill.setColors(Theme.GREEN_SOFT, Theme.GREEN);
            accountPill.setText("离线模式");
            if (!userField.isEnabled()) userField.setText(config.username);
            userField.setEnabled(true);
            littleSkinStatus.setText("未登录皮肤站 · 离线 UUID 本地生成");
            littleSkinStatus.setForeground(Theme.MUTED);
            littleSkinBtn.setText("登录");
            logoutBtn.setVisible(false);
            modePill.setColors(Theme.GREEN_SOFT, Theme.GREEN);
            modePill.setText("离线模式");
        }
    }

    private void refreshSkin(boolean forceSite) {
        if (config == null) return;
        if (skinDebounce != null) skinDebounce.stop();
        if (forceSite && config.localSkinPath != null && !config.localSkinPath.isBlank()) {
            config.localSkinPath = "";
            saveConfigQuietly();
            skinPanel.setMessage("已切换到皮肤站皮肤", false);
        }

        final String player = currentPlayerName();
        final String uuid = isLittleSkinAccount() ? config.littleSkinUuid : "";
        final String site = config.skinSite;
        final String local = forceSite ? "" : config.localSkinPath;
        final Path gameDir = effectiveGameDir();
        final Path cacheDir = SkinService.cacheDir(config);
        final int request = ++skinRequest;
        skinPanel.setLoading(player);
        updateSkinAvailability();

        new SwingWorker<SkinService.Result, Void>() {
            @Override protected SkinService.Result doInBackground() {
                return SkinService.resolve(player, uuid, site, local, gameDir, cacheDir);
            }

            @Override protected void done() {
                if (request != skinRequest) return;
                skinPanel.setBusy(false);
                try {
                    SkinService.Result result = get();
                    currentSkin = result.skin;
                    skinPanel.setSkin(result.skin);
                    skinPanel.setGameDirAvailable(hasUsableGameDir());
                    if (result.warning != null && !result.warning.isBlank()) {
                        skinPanel.setMessage(result.warning, false);
                        log("[皮肤] " + result.warning);
                    } else {
                        log("[皮肤] 已加载 " + result.skin.source + " · "
                                + result.skin.modelLabel() + " · " + result.skin.sizeLabel());
                    }
                } catch (Exception ex) {
                    Throwable cause = ex instanceof ExecutionException ? ex.getCause() : ex;
                    skinPanel.setMessage("皮肤加载失败：" + messageOf(cause), true);
                    log("[皮肤] 加载失败：" + messageOf(cause));
                }
                updateSkinAvailability();
            }
        }.execute();
    }

    private String currentPlayerName() {
        if (isLittleSkinAccount()) {
            String name = config.littleSkinName == null ? "" : config.littleSkinName.trim();
            return name.isEmpty() ? "Player" : name;
        }
        String name = userField.getText().trim();
        return name.isEmpty() ? "Player" : name;
    }

    private boolean isLittleSkinAccount() {
        return accountModeBox.getSelectedIndex() == 1 && config.hasLittleSkinSession();
    }

    private Path effectiveGameDir() {
        Path root = safePath(dirField.getText().trim());
        if (root == null) return null;
        String version = selectedVersion();
        if (isolationBox.isSelected() && version != null && !version.isBlank()) {
            return root.resolve("versions").resolve(version);
        }
        return root;
    }

    private boolean hasUsableGameDir() {
        Path root = safePath(dirField.getText().trim());
        return root != null && Files.isDirectory(root) && effectiveGameDir() != null;
    }

    private void updateSkinAvailability() {
        skinPanel.setGameDirAvailable(hasUsableGameDir());
    }

    private void chooseSkinFile() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("选择 Minecraft 皮肤 PNG");
        chooser.setFileFilter(new FileNameExtensionFilter("Minecraft 皮肤 (*.png)", "png"));
        Path current = safePath(config.localSkinPath);
        if (current != null && Files.isRegularFile(current)) {
            chooser.setSelectedFile(current.toFile());
        } else {
            Path dir = safePath(dirField.getText().trim());
            if (dir != null && Files.isDirectory(dir)) chooser.setCurrentDirectory(dir.toFile());
        }
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            importSkinFile(chooser.getSelectedFile().toPath());
        }
    }

    private void importSkinFile(Path file) {
        if (file == null || !Files.isRegularFile(file)) {
            JOptionPane.showMessageDialog(this, "请选择有效的 PNG 皮肤文件。",
                    "文件无效", JOptionPane.WARNING_MESSAGE);
            return;
        }
        skinPanel.setLoading(currentPlayerName());
        skinPanel.setMessage("正在读取本地皮肤…", false);
        new SwingWorker<SkinService.Skin, Void>() {
            @Override protected SkinService.Skin doInBackground() throws Exception {
                return SkinService.loadLocal(file, currentPlayerName());
            }

            @Override protected void done() {
                skinPanel.setBusy(false);
                try {
                    SkinService.Skin skin = get();
                    currentSkin = skin;
                    config.localSkinPath = file.toAbsolutePath().normalize().toString();
                    skinPanel.setSkin(skin);
                    skinPanel.setBusy(false);
                    skinPanel.setMessage("本地皮肤已载入", false);
                    saveConfigQuietly();
                    log("[皮肤] 已载入本地文件 " + file);
                } catch (Exception ex) {
                    Throwable cause = ex instanceof ExecutionException ? ex.getCause() : ex;
                    skinPanel.setMessage("本地皮肤无效：" + messageOf(cause), true);
                    JOptionPane.showMessageDialog(LauncherUI.this,
                            "无法读取该皮肤：\n" + messageOf(cause)
                                    + "\n\n支持 64×32、64×64 或对应的高清倍数 PNG。",
                            "皮肤无效", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void applyCurrentSkin() {
        applyCurrentSkin(this);
    }

    private void applyCurrentSkin(Component parent) {
        SkinService.Skin skin = currentSkin == null ? skinPanel.getSkin() : currentSkin;
        if (skin == null) {
            JOptionPane.showMessageDialog(parent, "还没有可应用的皮肤，请先刷新或导入。",
                    "没有皮肤", JOptionPane.WARNING_MESSAGE);
            return;
        }
        Path gameDir = effectiveGameDir();
        if (gameDir == null || !Files.isDirectory(safePath(dirField.getText().trim()))) {
            JOptionPane.showMessageDialog(parent, "请先选择有效的游戏目录。",
                    "无法应用", JOptionPane.WARNING_MESSAGE);
            return;
        }
        String player = currentPlayerName();
        Path target = gameDir.resolve("CustomSkinLoader").resolve("LocalSkin")
                .resolve("skins").resolve(SkinService.sanitizeName(player) + ".png");
        int confirm = JOptionPane.showConfirmDialog(parent,
                "将皮肤写入：\n" + target
                        + "\n\n需要安装 CustomSkinLoader 才能生效。继续吗？",
                "应用为本地皮肤", JOptionPane.YES_NO_OPTION,
                JOptionPane.QUESTION_MESSAGE);
        if (confirm != JOptionPane.YES_OPTION) return;

        try {
            SkinService.ApplyResult applied = SkinService.applyToCustomSkinLoader(
                    gameDir, player, skin);
            config.localSkinPath = applied.skinFile.toString();
            saveConfigQuietly();
            statusLabel.setText("皮肤已写入游戏目录");
            log("[皮肤] 已写入 " + applied.skinFile);
            if (applied.capeFile != null) log("[皮肤] 已写入披风 " + applied.capeFile);
            refreshSkin(false);
            int open = JOptionPane.showConfirmDialog(parent,
                    "皮肤已写入：\n" + applied.skinFile
                            + "\n\n打开 CustomSkinLoader 文件夹？",
                    "应用完成", JOptionPane.YES_NO_OPTION,
                    JOptionPane.INFORMATION_MESSAGE);
            if (open == JOptionPane.YES_OPTION) openPath(applied.root);
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(parent,
                    "写入皮肤失败：\n" + ex.getMessage(),
                    "应用失败", JOptionPane.ERROR_MESSAGE);
            log("[皮肤] 写入失败：" + ex.getMessage());
        }
    }

    private void showSkinViewer() {
        SkinService.Skin skin = currentSkin == null ? skinPanel.getSkin() : currentSkin;
        if (skin == null) {
            refreshSkin(false);
            return;
        }
        SkinViewer.show(this, skin, config.skinSite, this::log, this::applyCurrentSkin);
    }

    private void openSkinSite() {
        openUrl(SkinService.webRoot(config.skinSite));
    }

    private void openAdvancedJvm() {
        JTextArea editor = new JTextArea(extraJvmArea.getText(), 7, 42);
        editor.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        editor.setLineWrap(true);
        editor.setWrapStyleWord(true);
        editor.setBorder(BorderFactory.createEmptyBorder(7, 9, 7, 9));
        JScrollPane scroll = new JScrollPane(editor);
        Theme.styleScroll(scroll);
        scroll.setBorder(BorderFactory.createLineBorder(Theme.BORDER, 1, true));
        JPanel panel = new JPanel(new BorderLayout(0, 6));
        panel.setOpaque(false);
        panel.add(Theme.caption("空格或换行分隔；含空格的参数用双引号包起来。"), BorderLayout.NORTH);
        panel.add(scroll, BorderLayout.CENTER);
        int result = JOptionPane.showConfirmDialog(this, panel, "高级 JVM 参数",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (result == JOptionPane.OK_OPTION) {
            extraJvmArea.setText(editor.getText());
            config.extraJvmArgs = editor.getText();
            saveConfigQuietly();
        }
    }

    private void openSkinSettings() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setOpaque(false);
        GridBagConstraints gc = new GridBagConstraints();
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.insets = new Insets(4, 4, 4, 4);
        gc.gridx = 0;
        gc.gridy = 0;
        panel.add(new JLabel("皮肤站 API"), gc);
        JTextField site = new JTextField(config.skinSite);
        Theme.styleField(site);
        gc.gridx = 1;
        gc.weightx = 1;
        panel.add(site, gc);

        gc.gridx = 0;
        gc.gridy = 1;
        gc.weightx = 0;
        panel.add(new JLabel("authlib-injector"), gc);
        JTextField injector = new JTextField(config.authlibInjector);
        Theme.styleField(injector);
        gc.gridx = 1;
        gc.weightx = 1;
        panel.add(injector, gc);
        JButton browse = Theme.ghostButton("…");
        gc.gridx = 2;
        gc.weightx = 0;
        panel.add(browse, gc);
        browse.addActionListener(e -> {
            JFileChooser chooser = new JFileChooser();
            chooser.setDialogTitle("选择 authlib-injector.jar");
            chooser.setFileFilter(new FileNameExtensionFilter("JAR", "jar"));
            if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
                injector.setText(chooser.getSelectedFile().getAbsolutePath());
            }
        });

        JLabel note = Theme.caption("authlib-injector.jar 可自动识别；离线皮肤可写入 CustomSkinLoader。");
        gc.gridx = 0;
        gc.gridy = 2;
        gc.gridwidth = 3;
        panel.add(note, gc);

        String oldSite = config.skinSite;
        int result = JOptionPane.showConfirmDialog(this, panel, "皮肤站设置",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (result == JOptionPane.OK_OPTION) {
            config.skinSite = site.getText().trim();
            config.authlibInjector = injector.getText().trim();
            saveConfigQuietly();
            if (!Objects.equals(oldSite, config.skinSite)) refreshSkin(true);
        }
    }

    private void onLaunch() {
        if (launching) return;
        saveConfigQuietly();
        Path gameDir = safePath(dirField.getText().trim());
        String version = selectedVersion();
        JavaDetector.JavaInfo java = selectedJava();
        String username = userField.getText().trim();

        if (gameDir == null || !Files.isDirectory(gameDir)) {
            JOptionPane.showMessageDialog(this, "请选择有效的 .minecraft 游戏目录。",
                    "目录无效", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (version == null || version.isBlank()) {
            JOptionPane.showMessageDialog(this, "没有可启动的版本，请刷新版本列表。",
                    "缺少版本", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (java == null || !Files.isRegularFile(java.path)) {
            JOptionPane.showMessageDialog(this, "没有可用的 Java，请重新探测或手动选择 java.exe。",
                    "缺少 Java", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (username.isEmpty()) username = "Player";

        if (accountModeBox.getSelectedIndex() == 1 && !config.hasLittleSkinSession()) {
            if (!loginLittleSkin()) return;
            if (!config.hasLittleSkinSession()) {
                statusLabel.setText("请等待 LittleSkin 登录完成后再启动");
                return;
            }
            username = config.littleSkinName;
        }
        AuthProvider auth = config.hasLittleSkinSession()
                && config.accountType.equals("littleskin")
                ? new AuthProvider.LittleSkin(config.littleSkinName, config.littleSkinUuid,
                config.littleSkinAccessToken, config.skinSite)
                : new AuthProvider.Offline(username);

        Path injector = PathDetector.findAuthlibInjector(config.authlibInjector);
        if (auth instanceof AuthProvider.LittleSkin && injector == null) {
            int result = JOptionPane.showConfirmDialog(this,
                    "未找到 authlib-injector.jar。\n\nLittleSkin 皮肤/外置登录将不会生效，仍要启动吗？",
                    "缺少 authlib-injector", JOptionPane.YES_NO_OPTION,
                    JOptionPane.WARNING_MESSAGE);
            if (result != JOptionPane.YES_OPTION) return;
        }

        int suggested = JavaDetector.suggestedMajor(version);
        if (java.majorVersion() > 0 && suggested > 0 && java.majorVersion() < suggested) {
            int result = JOptionPane.showConfirmDialog(this,
                    "该版本建议 Java " + suggested + "+，当前 Java 为 "
                            + java.majorVersion() + "。\n仍要启动吗？",
                    "Java 版本提示", JOptionPane.YES_NO_OPTION,
                    JOptionPane.WARNING_MESSAGE);
            if (result != JOptionPane.YES_OPTION) return;
        }

        LaunchOptions options = new LaunchOptions(
                memorySlider.getValue(), aikarBox.isSelected(), extraJvmArea.getText(),
                isolationBox.isSelected(), injector, config.skinSite);
        config.gameDir = gameDir.toString();
        config.version = version;
        config.javaPath = java.path.toString();
        config.username = username;
        config.rememberGameDir(gameDir.toString());
        saveConfigQuietly();

        launching = true;
        setLaunchUi(true, "正在启动…");
        logArea.append("\n========== " + LocalTime.now().format(TIME)
                + "  Start " + version + "  ==========\n");
        progress.setIndeterminate(true);

        SwingWorker<Integer, String> worker = new SwingWorker<>() {
            @Override protected Integer doInBackground() throws Exception {
                LaunchCore core = new LaunchCore(this::publish);
                return core.launch(gameDir, version, auth, java.path.toString(), options);
            }
            @Override protected void process(List<String> chunks) {
                for (String line : chunks) appendLog(line);
            }
            @Override protected void done() {
                launching = false;
                progress.setIndeterminate(false);
                progress.setValue(0);
                setLaunchUi(false, "就绪");
                try {
                    int code = get();
                    if (code == 0) {
                        supportBtn.setVisible(true);
                        statusLabel.setText("游戏已退出");
                        consolePill.setColors(Theme.GREEN_SOFT, Theme.GREEN);
                        consolePill.setText("已完成");
                    } else {
                        statusLabel.setText("异常退出 · 代码 " + code);
                        consolePill.setColors(Theme.RED_SOFT, Theme.RED);
                        consolePill.setText("异常");
                        appendLog("===== Exit Code: " + code + " =====");
                        if (config.autoAnalyzeCrash) analyzeCrash(false);
                    }
                    revalidate();
                    repaint();
                } catch (InterruptedException ignored) {
                } catch (ExecutionException ex) {
                    handleLaunchError(ex.getCause());
                }
            }
        };
        worker.execute();
    }

    private void setLaunchUi(boolean running, String status) {
        launchBtn.setEnabled(!running && !repairing);
        launchBtn.setText(running ? "启动中…" : "启动游戏");
        repairBtn.setEnabled(!running && !repairing);
        refreshBtn.setEnabled(!running && !loadingVersions);
        isolationBox.setEnabled(!running);
        statusLabel.setText(status);
        headline.setText(running ? "正在启动" : "开始游戏");
        modePill.setText(config.accountType.equals("littleskin") && config.hasLittleSkinSession()
                ? "LittleSkin" : "离线模式");
        if (running) {
            consolePill.setColors(Theme.AMBER_SOFT, Theme.AMBER);
            consolePill.setText("运行中");
        } else if (consolePill.getText().equals("运行中")) {
            consolePill.setColors(Theme.BG, Theme.MUTED);
            consolePill.setText("空闲");
        }
    }

    private void handleLaunchError(Throwable cause) {
        String message = messageOf(cause);
        String code = cause instanceof IllegalStateException ? cause.getMessage() : "";
        if ("MISSING_NATIVES".equals(code)) {
            JOptionPane.showMessageDialog(this,
                    "缺少原生库。\n\n点击“补全文件”重新下载 natives，或检查 libraries 目录。",
                    "启动失败：缺少原生库", JOptionPane.ERROR_MESSAGE);
        } else if ("NO_CLIENT_JAR".equals(code)) {
            JOptionPane.showMessageDialog(this,
                    "客户端 jar 缺失。\n\n点击“补全文件”修复当前版本。",
                    "启动失败：缺少客户端", JOptionPane.ERROR_MESSAGE);
        } else if ("NO_VERSION_JSON".equals(code)) {
            JOptionPane.showMessageDialog(this,
                    "版本 JSON 缺失或损坏。\n\n请重新安装该版本，或检查 versions 目录。",
                    "启动失败：版本文件损坏", JOptionPane.ERROR_MESSAGE);
        } else if ("NO_JAVA".equals(code)) {
            JOptionPane.showMessageDialog(this, "Java 路径无效，请重新探测。",
                    "启动失败：Java 无效", JOptionPane.ERROR_MESSAGE);
        } else if ("MSA_NOT_IMPLEMENTED".equals(code)) {
            JOptionPane.showMessageDialog(this, "微软登录尚未实现，请使用离线或 LittleSkin 账户。",
                    "启动失败", JOptionPane.WARNING_MESSAGE);
        } else {
            JOptionPane.showMessageDialog(this, "启动失败：\n" + message,
                    "启动失败", JOptionPane.ERROR_MESSAGE);
        }
        appendLog("[Error] " + message);
        consolePill.setColors(Theme.RED_SOFT, Theme.RED);
        consolePill.setText("异常");
    }

    private void openVersionDownload() {
        Path gameDir = safePath(dirField.getText().trim());
        if (gameDir == null || !Files.isDirectory(gameDir)) {
            JOptionPane.showMessageDialog(this, "请先选择有效的 .minecraft 游戏目录。",
                    "无法下载", JOptionPane.WARNING_MESSAGE);
            return;
        }
        List<String> local = new ArrayList<>();
        for (int i = 0; i < versionBox.getItemCount(); i++) local.add(versionBox.getItemAt(i));
        Set<String> installed = new HashSet<>(local);
        String mirror = mirrorKey(String.valueOf(mirrorBox.getSelectedItem()));
        GameDownloadDialog.show(this, gameDir, mirror, installed, this::log, version -> {
            config.version = version;
            lastScannedDir = dirField.getText().trim();
            refreshVersions();
        });
    }

    private void onRepair() {
        if (repairing) {
            repairCancelled = true;
            repairBtn.setText("正在取消…");
            return;
        }
        Path gameDir = safePath(dirField.getText().trim());
        String version = selectedVersion();
        if (gameDir == null || !Files.isDirectory(gameDir) || version == null || version.isBlank()) {
            JOptionPane.showMessageDialog(this, "请先选择游戏目录和版本。",
                    "无法补全", JOptionPane.WARNING_MESSAGE);
            return;
        }
        repairing = true;
        repairCancelled = false;
        repairBtn.setText("取消补全");
        launchBtn.setEnabled(false);
        progress.setIndeterminate(true);
        progress.setValue(0);
        statusLabel.setText("正在检查文件…");
        consolePill.setColors(Theme.ACCENT_SOFT, Theme.ACCENT);
        consolePill.setText("补全中");
        logArea.append("\n========== " + LocalTime.now().format(TIME)
                + "  Repair " + version + "  ==========\n");

        String mirror = mirrorKey(String.valueOf(mirrorBox.getSelectedItem()));
        new SwingWorker<Integer, String>() {
            @Override protected Integer doInBackground() throws Exception {
                VersionRepair.Result result = VersionRepair.repair(gameDir, version, mirror,
                        new VersionRepair.Listener() {
                            @Override public void log(String message) {
                                publish(message);
                            }
                            @Override public void progress(long done, long total) {
                                if (total <= 0) return;
                                int value = (int) Math.min(100, done * 100 / total);
                                SwingUtilities.invokeLater(() -> {
                                    if (value == progress.getValue()) return;
                                    progress.setIndeterminate(false);
                                    progress.setValue(value);
                                });
                            }
                            @Override public boolean cancelled() {
                                return repairCancelled;
                            }
                        });
                return result.files;
            }
            @Override protected void process(List<String> chunks) {
                for (String line : chunks) appendLog(line);
            }
            @Override protected void done() {
                repairing = false;
                repairBtn.setText("补全文件");
                repairBtn.setEnabled(!launching);
                launchBtn.setEnabled(!launching);
                progress.setIndeterminate(false);
                progress.setValue(0);
                consolePill.setColors(Theme.BG, Theme.MUTED);
                consolePill.setText("空闲");
                try {
                    int files = get();
                    statusLabel.setText(files == 0 ? "文件完整" : "补全完成 · " + files + " 个文件");
                    appendLog(files == 0 ? "[Repair] 文件完整，无需下载。" : "[Repair] 补全完成。");
                } catch (Exception ex) {
                    Throwable cause = ex instanceof ExecutionException ? ex.getCause() : ex;
                    if (cause instanceof DownloadManager.CancelledException) {
                        statusLabel.setText("补全已取消");
                        appendLog("[Repair] 已取消。");
                    } else {
                        statusLabel.setText("补全失败");
                        logError("补全失败", cause);
                    }
                }
            }
        }.execute();
    }

    private void analyzeCrash(boolean showDialog) {
        Path gameDir = safePath(dirField.getText().trim());
        if (gameDir == null || !Files.isDirectory(gameDir)) {
            if (showDialog) {
                JOptionPane.showMessageDialog(this, "请先选择有效的游戏目录。",
                        "无法分析", JOptionPane.WARNING_MESSAGE);
            }
            return;
        }
        new SwingWorker<CrashAnalyzer.Report, Void>() {
            @Override protected CrashAnalyzer.Report doInBackground() throws Exception {
                return CrashAnalyzer.analyze(gameDir);
            }
            @Override protected void done() {
                try {
                    CrashAnalyzer.Report report = get();
                    if (showDialog) showCrashDialog(report);
                    else {
                        appendLog("\n[CrashAnalyzer] " + report.summary);
                        for (String suggestion : report.suggestions) {
                            appendLog("  • " + suggestion);
                        }
                    }
                } catch (Exception ex) {
                    logError("日志分析失败", ex);
                }
            }
        }.execute();
    }

    private void showCrashDialog(CrashAnalyzer.Report report) {
        JDialog dialog = new JDialog(this, "崩溃日志分析", true);
        dialog.setUndecorated(true);
        dialog.setBackground(Theme.BG);
        JPanel root = new JPanel(new BorderLayout(0, 10));
        root.setBackground(Theme.BG);
        root.setBorder(BorderFactory.createLineBorder(Theme.BORDER, 1));

        JPanel head = new JPanel(new BorderLayout());
        head.setBackground(Theme.BG);
        head.setBorder(BorderFactory.createEmptyBorder(12, 16, 8, 12));
        JLabel title = Theme.section("崩溃日志分析");
        head.add(title, BorderLayout.WEST);
        JLabel summary = Theme.caption(report.summary.replace("\n", " · "));
        head.add(summary, BorderLayout.CENTER);
        JButton close = Theme.ghostButton("×");
        close.setFont(Theme.bold(16));
        close.addActionListener(e -> dialog.dispose());
        head.add(close, BorderLayout.EAST);
        root.add(head, BorderLayout.NORTH);

        JTextPane text = new JTextPane();
        text.setEditable(false);
        text.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        text.setBackground(Color.WHITE);
        text.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        CrashAnalyzer.applyHighlight(text, report);
        JScrollPane scroll = new JScrollPane(text);
        Theme.styleScroll(scroll);
        scroll.setBorder(BorderFactory.createEmptyBorder(0, 12, 0, 12));
        root.add(scroll, BorderLayout.CENTER);

        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 8));
        bottom.setBackground(Theme.BG);
        JButton open = Theme.secondaryButton("打开日志目录");
        open.addActionListener(e -> {
            if (report.source != null) openPath(report.source.getParent());
        });
        JButton copy = Theme.secondaryButton("复制分析");
        copy.addActionListener(e -> {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(
                    new StringSelection(CrashAnalyzer.toPlainText(report)), null);
        });
        JButton ok = Theme.primaryButton("关闭");
        ok.addActionListener(e -> dialog.dispose());
        bottom.add(open);
        bottom.add(copy);
        bottom.add(ok);
        root.add(bottom, BorderLayout.SOUTH);

        // Drag the dialog by its header.
        final java.awt.Point[] press = new java.awt.Point[1];
        head.addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                press[0] = e.getPoint();
            }
        });
        head.addMouseMotionListener(new MouseAdapter() {
            @Override public void mouseDragged(MouseEvent e) {
                if (press[0] != null) {
                    dialog.setLocation(e.getXOnScreen() - press[0].x,
                            e.getYOnScreen() - press[0].y);
                }
            }
        });

        dialog.setContentPane(root);
        dialog.setSize(900, 680);
        dialog.setLocationRelativeTo(this);
        dialog.setVisible(true);
    }

    private ListCellRenderer<? super Path> pathRenderer() {
        return new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                          boolean selected, boolean focus) {
                JLabel label = (JLabel) super.getListCellRendererComponent(list, value, index,
                        selected, focus);
                if (value instanceof Path path) {
                    label.setText(path.toString());
                    label.setToolTipText(path.toString());
                }
                return label;
            }
        };
    }

    private ListCellRenderer<? super JavaDetector.JavaInfo> javaRenderer() {
        return new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                          boolean selected, boolean focus) {
                JLabel label = (JLabel) super.getListCellRendererComponent(list, value, index,
                        selected, focus);
                if (value instanceof JavaDetector.JavaInfo info) {
                    label.setText(info.label());
                    label.setToolTipText(info.tooltip());
                }
                return label;
            }
        };
    }

    private void openGameDir() {
        Path dir = safePath(dirField.getText().trim());
        if (dir == null || !Files.isDirectory(dir)) {
            log("游戏目录不存在");
            return;
        }
        openPath(dir);
    }

    private void openPath(Path path) {
        try {
            if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(path.toFile());
        } catch (Exception ex) {
            logError("无法打开目录", ex);
        }
    }

    private void openUrl(String url) {
        try {
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().browse(URI.create(url));
            }
        } catch (Exception ex) {
            logError("无法打开链接", ex);
        }
    }

    private void saveConfigQuietly() {
        if (config == null) return;
        config.gameDir = dirField.getText().trim();
        config.version = selectedVersion() == null ? config.version : selectedVersion();
        if (!config.hasLittleSkinSession()) {
            config.username = userField.getText().trim().isEmpty()
                    ? "Player" : userField.getText().trim();
        }
        config.javaPath = selectedJava() == null ? config.javaPath : selectedJava().path.toString();
        config.memoryMb = memorySlider.getValue();
        config.aikarFlags = aikarBox.isSelected();
        config.extraJvmArgs = extraJvmArea.getText();
        config.versionIsolation = isolationBox.isSelected();
        config.mirror = mirrorKey(String.valueOf(mirrorBox.getSelectedItem()));
        config.accountType = accountModeBox.getSelectedIndex() == 1
                && config.hasLittleSkinSession() ? "littleskin" : "offline";
        config.windowWidth = getWidth();
        config.windowHeight = getHeight();
        config.windowMaximized = (getExtendedState() & MAXIMIZED_BOTH) == MAXIMIZED_BOTH;
        if (config.gameDir != null && !config.gameDir.isBlank()) config.rememberGameDir(config.gameDir);
        try {
            config.save();
        } catch (IOException ex) {
            log("配置保存失败：" + ex.getMessage());
        }
    }

    private void closeLauncher() {
        saveConfigQuietly();
        if (singleInstance != null) singleInstance.close();
        dispose();
        System.exit(0);
    }

    public void restoreAndFocus() {
        if (!isVisible()) setVisible(true);
        if ((getExtendedState() & JFrame.ICONIFIED) != 0) {
            setExtendedState(getExtendedState() & ~JFrame.ICONIFIED);
        }
        setAlwaysOnTop(true);
        toFront();
        requestFocus();
        setAlwaysOnTop(false);
    }

    private void appendLog(String line) {
        if (line == null) return;
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> appendLog(line));
            return;
        }
        int length = logArea.getDocument().getLength();
        if (length > MAX_LOG_CHARS) {
            logArea.replaceRange("", 0, length / 3);
        }
        logArea.append(line + "\n");
        logArea.setCaretPosition(logArea.getDocument().getLength());
    }

    private void log(String message) {
        appendLog("[" + LocalTime.now().format(TIME) + "] " + message);
    }

    private void logError(String prefix, Throwable error) {
        log(prefix + "：" + messageOf(error));
    }

    private static String messageOf(Throwable error) {
        if (error == null) return "未知错误";
        String message = error.getMessage();
        return message == null || message.isBlank() ? error.getClass().getSimpleName() : message;
    }

    private String selectedVersion() {
        Object value = versionBox.getSelectedItem();
        return value == null ? null : value.toString();
    }

    private JavaDetector.JavaInfo selectedJava() {
        Object value = javaBox.getSelectedItem();
        return value instanceof JavaDetector.JavaInfo info ? info : null;
    }

    private static Path safePath(String text) {
        if (text == null || text.isBlank()) return null;
        try {
            return Paths.get(text.trim()).toAbsolutePath().normalize();
        } catch (InvalidPathException ex) {
            return null;
        }
    }

    private static String mirrorLabel(String key) {
        if ("bmclapi".equalsIgnoreCase(key)) return "BMCLAPI";
        if ("official".equalsIgnoreCase(key)) return "官方源";
        return "自动（BMCLAPI 优先）";
    }

    private static String mirrorKey(String label) {
        if ("BMCLAPI".equals(label)) return "bmclapi";
        if ("官方源".equals(label)) return "official";
        return "auto";
    }

    private static String shortUuid(String uuid) {
        if (uuid == null || uuid.length() < 8) return "";
        return uuid.substring(0, 8) + "…";
    }

    /** Small DocumentListener adapter. */
    private static final class SimpleDocumentListener implements javax.swing.event.DocumentListener {
        private final Runnable onChange;

        SimpleDocumentListener(Runnable onChange) {
            this.onChange = onChange;
        }

        @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { onChange.run(); }
        @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { onChange.run(); }
        @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { onChange.run(); }
    }
}
