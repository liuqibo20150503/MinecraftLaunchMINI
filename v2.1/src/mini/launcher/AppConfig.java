package mini.launcher;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * The complete launcher configuration. It is deliberately a plain JSON file
 * (with encrypted token fields) instead of a database.
 */
public final class AppConfig {

    public static final int CURRENT_SCHEMA = 2;

    public int schema = CURRENT_SCHEMA;

    // Game
    public String gameDir = "";
    public String version = "";
    public String javaPath = "";
    public boolean versionIsolation = true;
    public List<String> recentGameDirs = new ArrayList<>();

    // Account
    public String username = "Player";
    public String accountType = "offline"; // offline | littleskin
    public String littleSkinName = "";
    public String littleSkinUuid = "";
    public transient String littleSkinAccessToken = "";
    public transient String littleSkinClientToken = "";
    public String skinSite = "https://littleskin.cn/api/yggdrasil";
    public String authlibInjector = "";
    /** Explicit local skin override; empty means use the skin site. */
    public String localSkinPath = "";

    // Performance
    public int memoryMb = 4096;
    public boolean aikarFlags = true;
    public String extraJvmArgs = "";

    // Network
    public String mirror = "auto"; // auto | bmclapi | official

    // Window
    public int windowWidth = 1200;
    public int windowHeight = 840;
    public boolean windowMaximized = false;

    // UI
    public boolean autoAnalyzeCrash = true;

    /** Encrypted copies written to disk. The transient fields are runtime-only. */
    public String encAccessToken = "";
    public String encClientToken = "";

    private transient Path configFile;
    private transient Path keyFile;

    public static AppConfig load(Path configFile, Path keyFile) {
        AppConfig config = new AppConfig();
        config.configFile = configFile;
        config.keyFile = keyFile;

        if (!Files.exists(configFile)) return config;

        try {
            String json = Files.readString(configFile, StandardCharsets.UTF_8);
            Gson gson = new Gson();
            AppConfig loaded = gson.fromJson(json, AppConfig.class);
            if (loaded != null) {
                loaded.configFile = configFile;
                loaded.keyFile = keyFile;
                config = loaded;
            }
        } catch (Exception ex) {
            backupCorrupt(configFile);
            return config;
        }

        config.normalize();
        try {
            config.littleSkinAccessToken = Crypto.decrypt(config.encAccessToken, keyFile);
            config.littleSkinClientToken = Crypto.decrypt(config.encClientToken, keyFile);
        } catch (Exception ex) {
            config.littleSkinAccessToken = "";
            config.littleSkinClientToken = "";
        }
        return config;
    }

    public void save() throws IOException {
        if (configFile == null || keyFile == null) {
            throw new IOException("Configuration path is not initialised");
        }
        normalize();

        try {
            encAccessToken = Crypto.encrypt(littleSkinAccessToken, keyFile);
            encClientToken = Crypto.encrypt(littleSkinClientToken, keyFile);
        } catch (Exception ex) {
            throw new IOException("Unable to encrypt account tokens: " + ex.getMessage(), ex);
        }

        Path parent = configFile.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);

        Gson gson = new GsonBuilder()
                .setPrettyPrinting()
                .disableHtmlEscaping()
                .create();
        String json = gson.toJson(this);

        Path tmp = Files.createTempFile(parent, "launcher-", ".json.tmp");
        Files.writeString(tmp, json, StandardCharsets.UTF_8);
        try {
            Files.move(tmp, configFile, StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException ex) {
            Files.move(tmp, configFile, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public void rememberGameDir(String dir) {
        if (dir == null) return;
        String value = dir.trim();
        if (value.isEmpty()) return;
        recentGameDirs.remove(value);
        recentGameDirs.add(0, value);
        while (recentGameDirs.size() > 8) recentGameDirs.remove(recentGameDirs.size() - 1);
    }

    public void clearLittleSkinSession() {
        accountType = "offline";
        littleSkinName = "";
        littleSkinUuid = "";
        littleSkinAccessToken = "";
        littleSkinClientToken = "";
        encAccessToken = "";
        encClientToken = "";
    }

    public boolean hasLittleSkinSession() {
        return "littleskin".equals(accountType)
                && littleSkinAccessToken != null
                && !littleSkinAccessToken.isBlank();
    }

    public Path getConfigFile() {
        return configFile;
    }

    public Path getKeyFile() {
        return keyFile;
    }

    private void normalize() {
        if (memoryMb < 1024) memoryMb = 1024;
        if (memoryMb > 32768) memoryMb = 32768;
        if (username == null || username.isBlank()) username = "Player";
        if (mirror == null || mirror.isBlank()) mirror = "auto";
        if (skinSite == null || skinSite.isBlank()) skinSite = "https://littleskin.cn/api/yggdrasil";
        if (windowWidth < 1120) windowWidth = 1120;
        if (windowHeight < 760) windowHeight = 760;        if (recentGameDirs == null) recentGameDirs = new ArrayList<>();
        if (accountType == null) accountType = "offline";
        if (localSkinPath == null) localSkinPath = "";
        if (littleSkinAccessToken == null) littleSkinAccessToken = "";
        if (littleSkinClientToken == null) littleSkinClientToken = "";
    }

    private static void backupCorrupt(Path file) {
        try {
            String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
            Files.move(file, file.resolveSibling(file.getFileName() + ".corrupt-" + stamp),
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception ignored) {
        }
    }
}
