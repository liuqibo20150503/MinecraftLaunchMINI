package mini.launcher;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public final class PathDetector {

    private PathDetector() {
    }

    public static String osKey() {
        String os = System.getProperty("os.name", "").toLowerCase();
        if (os.contains("win")) return "windows";
        if (os.contains("mac")) return "osx";
        return "linux";
    }

    public static boolean isWindows() {
        return "windows".equals(osKey());
    }

    /**
     * Application data directory. It intentionally lives outside .minecraft so
     * that a broken installation cannot destroy launcher settings.
     */
    public static Path configDir() {
        String os = osKey();
        if ("windows".equals(os)) {
            String appData = System.getenv("APPDATA");
            if (appData != null && !appData.isBlank()) {
                return Paths.get(appData, "MinecraftLaunchMINI");
            }
        } else if ("osx".equals(os)) {
            return Paths.get(System.getProperty("user.home"),
                    "Library", "Application Support", "MinecraftLaunchMINI");
        } else {
            String xdg = System.getenv("XDG_CONFIG_HOME");
            if (xdg != null && !xdg.isBlank()) {
                return Paths.get(xdg, "minecraft-launch-mini");
            }
            return Paths.get(System.getProperty("user.home"), ".config", "minecraft-launch-mini");
        }
        return Paths.get(System.getProperty("user.home"), ".minecraft-launch-mini");
    }

    /** Auto-scan common .minecraft directories and launcher instances. */
    public static List<Path> autoDetectGameDirs() {
        Set<Path> dirs = new LinkedHashSet<>();
        String os = osKey();

        if ("windows".equals(os)) {
            String appData = System.getenv("APPDATA");
            if (appData != null) {
                addIfGameDir(dirs, Paths.get(appData, ".minecraft"));
                addInstanceDirs(dirs, Paths.get(appData, "PrismLauncher", "instances"));
                addInstanceDirs(dirs, Paths.get(appData, "ModrinthApp", "profiles"));
                addInstanceDirs(dirs, Paths.get(appData, "MultiMC", "instances"));
            }

            String local = System.getenv("LOCALAPPDATA");
            if (local != null) {
                addIfGameDir(dirs, Paths.get(local, "Packages",
                        "Microsoft.4297127D64EC6_8wekyb3d8bbwe",
                        "LocalCache", "Local", "Minecraft"));
            }

            String userHome = System.getProperty("user.home");
            if (userHome != null) {
                addInstanceDirs(dirs, Paths.get(userHome, "curseforge", "minecraft", "Instances"));
                addInstanceDirs(dirs, Paths.get(userHome, "Documents", "Curse", "Minecraft", "Instances"));
            }
        } else if ("osx".equals(os)) {
            String home = System.getProperty("user.home");
            addIfGameDir(dirs, Paths.get(home, "Library", "Application Support", "minecraft"));
            addInstanceDirs(dirs, Paths.get(home, "Library", "Application Support", "PrismLauncher", "instances"));
            addInstanceDirs(dirs, Paths.get(home, "Library", "Application Support", "ModrinthApp", "profiles"));
        } else {
            String home = System.getProperty("user.home");
            addIfGameDir(dirs, Paths.get(home, ".minecraft"));
            addInstanceDirs(dirs, Paths.get(home, ".local", "share", "PrismLauncher", "instances"));
            addInstanceDirs(dirs, Paths.get(home, ".local", "share", "ModrinthApp", "profiles"));
            addInstanceDirs(dirs, Paths.get(home, ".var", "app", "org.prismlauncher.PrismLauncher",
                    "data", "PrismLauncher", "instances"));
        }

        // A portable launcher may sit next to .minecraft.
        Path cwd = Paths.get("").toAbsolutePath();
        for (Path p = cwd; p != null; p = p.getParent()) {
            addIfGameDir(dirs, p.resolve(".minecraft"));
            if (p.getParent() == null) break;
        }

        return new ArrayList<>(dirs);
    }

    private static void addInstanceDirs(Set<Path> dirs, Path instancesRoot) {
        if (!Files.isDirectory(instancesRoot)) return;
        try (Stream<Path> stream = Files.list(instancesRoot)) {
            stream.filter(Files::isDirectory).forEach(instance -> {
                addIfGameDir(dirs, instance.resolve(".minecraft"));
                addIfGameDir(dirs, instance);
            });
        } catch (Exception ignored) {
        }
    }

    private static void addIfGameDir(Set<Path> dirs, Path candidate) {
        if (candidate == null) return;
        try {
            if (Files.isDirectory(candidate) && Files.isDirectory(candidate.resolve("versions"))) {
                dirs.add(candidate.toAbsolutePath().normalize());
            }
        } catch (Exception ignored) {
        }
    }

    public static List<String> listVersions(Path gameDir) {
        Path versionsRoot = gameDir.resolve("versions");
        if (!Files.isDirectory(versionsRoot)) return List.of();
        try (Stream<Path> stream = Files.list(versionsRoot)) {
            return stream.filter(Files::isDirectory)
                    .map(path -> path.getFileName().toString())
                    .filter(name -> Files.isRegularFile(
                            versionsRoot.resolve(name).resolve(name + ".json")))
                    .sorted(Comparator.comparing(String::toLowerCase))
                    .collect(Collectors.toList());
        } catch (Exception ex) {
            return List.of();
        }
    }

    /**
     * Resolve the effective game directory for old-style "isolated" version
     * folders. New code passes an explicit isolation option; this helper is
     * retained for compatibility with existing installations.
     */
    public static Path resolveGameDir(Path rootGameDir, Path versionDir, boolean jsonIsolationFlag) {
        boolean isolated = jsonIsolationFlag
                || Files.exists(versionDir.resolve("mods"))
                || Files.exists(versionDir.resolve("saves"))
                || Files.exists(versionDir.resolve("options.txt"))
                || Files.exists(versionDir.resolve("logs"))
                || Files.exists(versionDir.resolve("resourcepacks"))
                || Files.exists(versionDir.resolve(".minecraft"));
        if (!isolated) return rootGameDir;

        Path hmcl = versionDir.resolve(".minecraft");
        if (Files.exists(hmcl)) return hmcl;
        return versionDir;
    }

    public static Path latestLog(Path gameDir) {
        return gameDir.resolve("logs").resolve("latest.log");
    }

    public static Path newestCrashReport(Path gameDir) {
        Path dir = gameDir.resolve("crash-reports");
        if (!Files.isDirectory(dir)) return null;
        try (Stream<Path> stream = Files.list(dir)) {
            return stream.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".txt"))
                    .max(Comparator.comparingLong(p -> p.toFile().lastModified()))
                    .orElse(null);
        } catch (Exception ex) {
            return null;
        }
    }

    public static Path findAuthlibInjector(String configured) {
        List<Path> candidates = new ArrayList<>();
        if (configured != null && !configured.isBlank()) {
            candidates.add(Paths.get(configured.trim()));
        }
        Path cwd = Paths.get("").toAbsolutePath();
        candidates.add(cwd.resolve("lib").resolve("authlib-injector.jar"));
        candidates.add(cwd.resolve("authlib-injector.jar"));
        candidates.add(configDir().resolve("authlib-injector.jar"));

        // When launched from an IDE the working directory is the project root.
        for (Path candidate : candidates) {
            try {
                if (Files.isRegularFile(candidate)) return candidate.toAbsolutePath().normalize();
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    public static String fileName(Path path) {
        Path name = path == null ? null : path.getFileName();
        return name == null ? "" : name.toString();
    }

    public static String pathSeparatorDisplay(Path path) {
        return path == null ? "" : path.toString();
    }

    public static boolean isSameFile(Path a, Path b) {
        try {
            return Files.isSameFile(a, b);
        } catch (Exception ex) {
            return a != null && b != null && a.toAbsolutePath().normalize()
                    .equals(b.toAbsolutePath().normalize());
        }
    }

    public static String relativeTo(Path base, Path child) {
        try {
            return base.relativize(child).toString().replace(File.separatorChar, '/');
        } catch (Exception ex) {
            return child.toString();
        }
    }
}
