package mini.launcher;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Finds JDKs from JAVA_HOME, PATH, the Windows registry, common vendor
 * directories and the Mojang runtime. Each candidate is probed for its real
 * version/vendor so the UI can show a human-readable list.
 */
public final class JavaDetector {

    private static final Pattern VERSION_PROP = Pattern.compile("(?m)^\\s*java\\.version\\s*=\\s*(.+)$");
    private static final Pattern VENDOR_PROP = Pattern.compile("(?m)^\\s*java\\.vendor\\s*=\\s*(.+)$");
    private static final Pattern ARCH_PROP = Pattern.compile("(?m)^\\s*os\\.arch\\s*=\\s*(.+)$");
    private static final Pattern VERSION_QUOTED = Pattern.compile("version\\s+\"([^\"]+)\"");
    private static final Pattern REG_JAVA_HOME = Pattern.compile(
            "(?im)^\\s*JavaHome\\s+REG_\\w+\\s+(.+?)\\s*$");

    private JavaDetector() {
    }

    public static final class JavaInfo {
        public final Path path;
        public final String version;
        public final String vendor;
        public final String arch;

        JavaInfo(Path path, String version, String vendor, String arch) {
            this.path = path;
            this.version = version == null || version.isBlank() ? "未知版本" : version;
            this.vendor = vendor == null || vendor.isBlank() ? vendorFromPath(path) : vendor;
            this.arch = arch == null || arch.isBlank() ? System.getProperty("os.arch", "") : arch;
        }

        public int majorVersion() {
            return parseMajor(version);
        }

        public boolean is64Bit() {
            String value = arch.toLowerCase();
            return value.contains("64") || value.contains("aarch64");
        }

        public String label() {
            return version + "  ·  " + vendor + (is64Bit() ? "  ·  x64" : "  ·  x86");
        }

        @Override
        public String toString() {
            return label();
        }

        public String tooltip() {
            return path.toString();
        }
    }

    public static List<Path> detect() {
        return detectDetailed().stream().map(info -> info.path).collect(Collectors.toList());
    }

    public static List<JavaInfo> detectDetailed() {
        List<Path> candidates = collectCandidates();
        List<JavaInfo> result = new ArrayList<>();
        int probed = 0;
        for (Path candidate : candidates) {
            if (probed++ >= 40) break;
            JavaInfo info = probe(candidate);
            if (info != null) result.add(info);
        }
        result.sort(Comparator
                .comparingInt(JavaInfo::majorVersion).reversed()
                .thenComparing(info -> info.path.toString().toLowerCase()));
        return result;
    }

    private static List<Path> collectCandidates() {
        Set<Path> paths = new LinkedHashSet<>();
        String os = PathDetector.osKey();
        String exe = "windows".equals(os) ? "javaw.exe" : "java";

        for (String env : new String[]{"JAVA_HOME", "JDK_HOME", "GRAALVM_HOME"}) {
            String home = System.getenv(env);
            if (home != null && !home.isBlank()) addExecutable(paths, Paths.get(home, "bin", exe));
        }

        String pathEnv = System.getenv("PATH");
        if (pathEnv != null) {
            for (String dir : pathEnv.split(java.io.File.pathSeparator)) {
                if (dir.isBlank()) continue;
                addExecutable(paths, Paths.get(dir, exe));
                if ("windows".equals(os)) addExecutable(paths, Paths.get(dir, "java.exe"));
            }
        }

        if ("windows".equals(os)) {
            collectWindowsRegistry(paths);
            collectWindowsDefaults(paths);
        } else if ("osx".equals(os)) {
            collectMacDefaults(paths);
        } else {
            collectLinuxDefaults(paths);
        }

        return new ArrayList<>(paths);
    }

    private static void collectWindowsRegistry(Set<Path> paths) {
        String[] roots = {
                "HKLM\\SOFTWARE\\JavaSoft",
                "HKLM\\SOFTWARE\\WOW6432Node\\JavaSoft",
                "HKCU\\SOFTWARE\\JavaSoft",
                "HKLM\\SOFTWARE\\Eclipse Adoptium",
                "HKLM\\SOFTWARE\\Microsoft\\JDK",
                "HKLM\\SOFTWARE\\Azul Systems\\Zulu"
        };
        for (String root : roots) {
            String output = runForOutput(new String[]{"reg", "query", root, "/s", "/v", "JavaHome"});
            Matcher matcher = REG_JAVA_HOME.matcher(output);
            while (matcher.find()) {
                addHome(paths, Paths.get(matcher.group(1).trim()));
            }
        }
    }

    private static void collectWindowsDefaults(Set<Path> paths) {
        List<Path> bases = new ArrayList<>();
        addEnvBase(bases, "ProgramFiles", "Java");
        addEnvBase(bases, "ProgramFiles", "Eclipse Adoptium");
        addEnvBase(bases, "ProgramFiles", "Zulu");
        addEnvBase(bases, "ProgramFiles", "Microsoft");
        addEnvBase(bases, "ProgramFiles", "BellSoft");
        addEnvBase(bases, "ProgramFiles", "Amazon Corretto");
        addEnvBase(bases, "ProgramFiles", "Semeru");
        addEnvBase(bases, "ProgramFiles", "JetBrains", "Runtime");
        addEnvBase(bases, "ProgramFiles(x86)", "Java");
        addEnvBase(bases, "ProgramFiles(x86)", "Eclipse Adoptium");
        addEnvBase(bases, "ProgramFiles(x86)", "Zulu");
        addEnvBase(bases, "ProgramFiles(x86)", "Microsoft");
        addEnvBase(bases, "ProgramFiles(x86)", "BellSoft");
        addEnvBase(bases, "ProgramFiles(x86)", "Amazon Corretto");
        addEnvBase(bases, "LOCALAPPDATA", "Programs");
        addEnvBase(bases, "USERPROFILE", ".jdks");
        addEnvBase(bases, "USERPROFILE", ".gradle", "jdks");
        addEnvBase(bases, "APPDATA", ".minecraft", "runtime");
        addEnvBase(bases, "ProgramFiles(x86)", "Minecraft Launcher", "runtime");
        addEnvBase(bases, "ProgramFiles", "Minecraft Launcher", "runtime");

        for (Path base : bases) {
            scanForJavaHomes(base, 4, paths);
        }
    }

    private static void collectMacDefaults(Set<Path> paths) {
        scanForJavaHomes(Paths.get("/Library/Java/JavaVirtualMachines"), 3, paths);
        scanForJavaHomes(Paths.get(System.getProperty("user.home"),
                "Library", "Java", "JavaVirtualMachines"), 3, paths);
        scanForJavaHomes(Paths.get("/opt/homebrew/opt"), 2, paths);
        scanForJavaHomes(Paths.get("/usr/local/opt"), 2, paths);
    }

    private static void collectLinuxDefaults(Set<Path> paths) {
        for (Path base : new Path[]{
                Paths.get("/usr/lib/jvm"),
                Paths.get("/usr/java"),
                Paths.get("/opt"),
                Paths.get(System.getProperty("user.home"), ".sdkman", "candidates", "java"),
                Paths.get(System.getProperty("user.home"), ".gradle", "jdks")
        }) {
            scanForJavaHomes(base, 3, paths);
        }
    }

    private static void scanForJavaHomes(Path base, int maxDepth, Set<Path> out) {
        if (base == null || !Files.isDirectory(base)) return;
        String exe = "windows".equals(PathDetector.osKey()) ? "javaw.exe" : "java";
        try (Stream<Path> stream = Files.walk(base, maxDepth)) {
            stream.filter(Files::isDirectory)
                    .map(dir -> dir.resolve("bin").resolve(exe))
                    .filter(Files::isRegularFile)
                    .forEach(exePath -> addExecutable(out, exePath));
        } catch (Exception ignored) {
        }
    }

    private static void addEnvBase(List<Path> bases, String env, String... children) {
        String value = System.getenv(env);
        if (value == null || value.isBlank()) return;
        Path path = Paths.get(value);
        for (String child : children) path = path.resolve(child);
        bases.add(path);
    }

    private static void addHome(Set<Path> paths, Path home) {
        if (home == null) return;
        String exe = "windows".equals(PathDetector.osKey()) ? "javaw.exe" : "java";
        addExecutable(paths, home.resolve("bin").resolve(exe));
    }

    private static void addExecutable(Set<Path> paths, Path executable) {
        try {
            if (!Files.isRegularFile(executable)) return;
            Path real = executable.toRealPath();
            // Prefer javaw.exe on Windows; both are accepted.
            paths.add(real);
        } catch (Exception ignored) {
        }
    }

    public static JavaInfo probe(Path executable) {
        if (executable == null || !Files.isRegularFile(executable)) return null;
        Path probeExe = executable;
        if ("windows".equals(PathDetector.osKey())
                && executable.getFileName().toString().equalsIgnoreCase("javaw.exe")) {
            Path javaExe = executable.resolveSibling("java.exe");
            if (Files.isRegularFile(javaExe)) probeExe = javaExe;
        }

        Process process = null;
        try {
            process = new ProcessBuilder(probeExe.toString(), "-XshowSettings:properties", "-version")
                    .redirectErrorStream(true)
                    .start();
            if (!process.waitFor(4, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return new JavaInfo(executable, "未知版本", vendorFromPath(executable), "");
            }
            String output = readAll(process);
            String version = firstGroup(VERSION_PROP, output);
            String vendor = firstGroup(VENDOR_PROP, output);
            String arch = firstGroup(ARCH_PROP, output);

            if (version == null) {
                Matcher matcher = VERSION_QUOTED.matcher(output);
                if (matcher.find()) version = matcher.group(1);
            }
            if (vendor == null) {
                for (String line : output.split("\\R")) {
                    if (line.contains("Runtime Environment")) {
                        vendor = line.replace("Runtime Environment", "").trim();
                        break;
                    }
                }
            }
            return new JavaInfo(executable, version, vendor, arch);
        } catch (Exception ex) {
            return new JavaInfo(executable, "未知版本", vendorFromPath(executable), "");
        } finally {
            if (process != null && process.isAlive()) process.destroyForcibly();
        }
    }

    private static String readAll(Process process) throws IOException {
        StringBuilder builder = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                builder.append(line).append('\n');
                if (builder.length() > 32_000) break;
            }
        }
        return builder.toString();
    }

    private static String firstGroup(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        return matcher.find() ? matcher.group(1).trim() : null;
    }

    private static String runForOutput(String[] command) {
        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            if (!process.waitFor(4, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return "";
            }
            return readAll(process);
        } catch (Exception ex) {
            return "";
        }
    }

    private static String vendorFromPath(Path path) {
        String lower = path.toString().toLowerCase();
        if (lower.contains("adoptium") || lower.contains("temurin")) return "Eclipse Temurin";
        if (lower.contains("zulu")) return "Azul Zulu";
        if (lower.contains("corretto")) return "Amazon Corretto";
        if (lower.contains("liberica") || lower.contains("bellsoft")) return "BellSoft Liberica";
        if (lower.contains("microsoft")) return "Microsoft OpenJDK";
        if (lower.contains("semeru") || lower.contains("ibm")) return "IBM Semeru";
        if (lower.contains("graal")) return "GraalVM";
        if (lower.contains("minecraft") || lower.contains("mojang")) return "Mojang Runtime";
        return "Java";
    }

    public static int parseMajor(String version) {
        if (version == null) return 0;
        Matcher matcher = Pattern.compile("(\\d+)(?:\\.(\\d+))?").matcher(version);
        if (!matcher.find()) return 0;
        int first = Integer.parseInt(matcher.group(1));
        if (first == 1 && matcher.group(2) != null) {
            return Integer.parseInt(matcher.group(2));
        }
        return first;
    }

    /** A rough compatibility hint for the UI; it never blocks a launch. */
    public static int suggestedMajor(String mcVersion) {
        if (mcVersion == null) return 17;
        String v = mcVersion.toLowerCase();
        if (v.startsWith("1.20.5") || v.startsWith("1.21")) return 21;
        if (v.startsWith("1.18") || v.startsWith("1.19") || v.startsWith("1.20")) return 17;
        if (v.startsWith("1.17")) return 17;
        if (v.startsWith("1.16")) return 8;
        if (v.startsWith("1.12") || v.startsWith("1.8") || v.startsWith("1.7")) return 8;
        return 17;
    }
}
