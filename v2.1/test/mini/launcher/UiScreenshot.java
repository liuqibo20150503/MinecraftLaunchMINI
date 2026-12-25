package mini.launcher;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;

/** Manual visual smoke check; not part of the normal test suite. */
public final class UiScreenshot {

    public static void main(String[] args) throws Exception {
        Path root = Path.of(args.length > 0 ? args[0] : "out/ui.png").toAbsolutePath();
        Path game = Files.createTempDirectory("mlm-ui-game");
        Path version = game.resolve("versions/1.20.1");
        Files.createDirectories(version);
        Files.writeString(version.resolve("1.20.1.json"),
                "{\"id\":\"1.20.1\",\"mainClass\":\"net.minecraft.client.main.Main\","
                        + "\"assetIndex\":{\"id\":\"5\"},\"libraries\":[],"
                        + "\"arguments\":{\"game\":[],\"jvm\":[]}}");
        Files.write(version.resolve("1.20.1.jar"), new byte[]{1});

        Theme.setup();
        AppConfig config = AppConfig.load(root.resolveSibling("ui-config/launcher.json"),
                root.resolveSibling("ui-config/launcher.key"));
        config.gameDir = game.toString();
        config.version = "1.20.1";
        config.username = "Steve";
        config.memoryMb = 4096;

        LauncherUI[] holder = new LauncherUI[1];
        SwingUtilities.invokeAndWait(() -> holder[0] = new LauncherUI(config, null));
        LauncherUI ui = holder[0];
        SwingUtilities.invokeAndWait(() -> {
            ui.setSize(1200, 840);
            ui.setLocationRelativeTo(null);
            ui.setVisible(true);
        });
        Thread.sleep(2200);
        SwingUtilities.invokeAndWait(() -> dump(ui, 0));
        SwingUtilities.invokeAndWait(() -> {
            BufferedImage image = new BufferedImage(ui.getWidth(), ui.getHeight(),
                    BufferedImage.TYPE_INT_ARGB);
            Graphics2D graphics = image.createGraphics();
            ui.paint(graphics);
            graphics.dispose();
            try {
                Files.createDirectories(root.getParent());
                ImageIO.write(image, "png", root.toFile());
            } catch (Exception ex) {
                ex.printStackTrace();
            }
            ui.dispose();
        });
        System.out.println("UI_SCREENSHOT=" + root);
        System.exit(0);
    }

    private static void dump(java.awt.Component component, int depth) {
        String text = "";
        if (component instanceof javax.swing.AbstractButton button) text = button.getText();
        if (component instanceof javax.swing.JLabel label) text = label.getText();
        if (component instanceof javax.swing.JComboBox<?> combo) {
            text = "combo " + combo.getSelectedItem();
        }
        if (component instanceof javax.swing.JPanel panel
                && panel.getLayout() instanceof java.awt.CardLayout) {
            text = "CARD";
        }
        if (depth < 12) {
            System.out.println("  ".repeat(depth) + component.getClass().getSimpleName()
                    + " [" + text + "] " + component.getBounds());
            if (component instanceof java.awt.Container container) {
                for (java.awt.Component child : container.getComponents()) dump(child, depth + 1);
            }
        }
    }
}
