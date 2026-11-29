package mini.launcher;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.GraphicsEnvironment;
import java.nio.file.Files;
import java.nio.file.Path;

public final class Main {

    private Main() {
    }

    public static void main(String[] args) {
        Theme.setup();

        boolean smokeTest = hasArg(args, "--smoke-test");
        boolean skipSingleInstance = hasArg(args, "--no-single-instance") || smokeTest;

        Path configDir = smokeTest
                ? Path.of(System.getProperty("java.io.tmpdir"), "minecraft-launch-mini-smoke")
                : PathDetector.configDir();
        try {
            Files.createDirectories(configDir);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(null, "无法创建配置目录：\n" + ex.getMessage(),
                    "启动失败", JOptionPane.ERROR_MESSAGE);
            return;
        }

        AppConfig config = AppConfig.load(configDir.resolve("launcher.json"),
                configDir.resolve("launcher.key"));

        if (GraphicsEnvironment.isHeadless()) {
            System.out.println(smokeTest
                    ? "HEADLESS_SMOKE_SKIPPED"
                    : "This launcher requires a graphical desktop.");
            return;
        }

        SingleInstance instance = null;
        if (!skipSingleInstance) {
            try {
                instance = SingleInstance.acquire(configDir);
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(null, "单实例锁初始化失败：\n" + ex.getMessage(),
                        "启动失败", JOptionPane.ERROR_MESSAGE);
                return;
            }
            if (instance == null) {
                boolean sent = SingleInstance.notifyExisting(configDir);
                if (!sent) {
                    JOptionPane.showMessageDialog(null,
                            "启动器已经在运行，但无法唤起它的窗口。\n请从任务栏切换到已有窗口。",
                            "已在运行", JOptionPane.INFORMATION_MESSAGE);
                }
                return;
            }
        }

        final SingleInstance owner = instance;
        SwingUtilities.invokeLater(() -> {
            try {
                LauncherUI ui = new LauncherUI(config, owner);
                if (owner != null) {
                    owner.setActivationHandler(() -> SwingUtilities.invokeLater(ui::restoreAndFocus));
                }
                ui.setVisible(true);

                if (smokeTest) {
                    Timer timer = new Timer(1200, e -> {
                        ui.dispose();
                        if (owner != null) owner.close();
                        System.out.println("SMOKE_OK");
                        System.exit(0);
                    });
                    timer.setRepeats(false);
                    timer.start();
                }
            } catch (Throwable ex) {
                ex.printStackTrace();
                if (owner != null) owner.close();
                if (!GraphicsEnvironment.isHeadless()) {
                    JOptionPane.showMessageDialog(null, "界面初始化失败：\n" + ex,
                            "启动失败", JOptionPane.ERROR_MESSAGE);
                }
                System.exit(1);
            }
        });
    }

    private static boolean hasArg(String[] args, String value) {
        if (args == null) return false;
        for (String arg : args) {
            if (value.equalsIgnoreCase(arg)) return true;
        }
        return false;
    }
}
