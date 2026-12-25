package mini.launcher;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public final class LaunchCore {

    private final Consumer<String> log;

    public LaunchCore(Consumer<String> log) {
        this.log = log;
    }

    private void info(String message) {
        if (log != null) log.accept(message);
    }

    public int launch(Path gameDir, String version, AuthProvider auth, String javaExe,
                      LaunchOptions options) throws Exception {
        if (auth instanceof AuthProvider.Microsoft) {
            info("[Error] Microsoft login is not implemented.");
            throw new IllegalStateException("MSA_NOT_IMPLEMENTED");
        }
        if (options == null) options = new LaunchOptions();

        Path javaPath = Path.of(javaExe);
        if (!Files.isRegularFile(javaPath)) {
            throw new IllegalStateException("NO_JAVA");
        }

        VersionResolver.Resolved resolved;
        try {
            resolved = VersionResolver.resolve(gameDir, version, this::info);
        } catch (IOException ex) {
            info("[Error] " + ex.getMessage());
            throw new IllegalStateException("NO_VERSION_JSON", ex);
        }
        JsonObject root = resolved.json;
        Path versionDir = resolved.versionDir;

        String mainClass = string(root, "mainClass");
        if (mainClass.isBlank()) {
            info("[Error] Version JSON has no mainClass.");
            throw new IllegalStateException("INVALID_VERSION_JSON");
        }

        Path effectiveGameDir;
        if (options.versionIsolation) {
            effectiveGameDir = VersionIsolation.prepare(versionDir, true);
            info("[Isolation] 版本隔离目录: " + effectiveGameDir);
        } else {
            effectiveGameDir = gameDir;
        }
        Files.createDirectories(effectiveGameDir);

        Path nativesDir = versionDir.resolve("natives");
        Files.createDirectories(nativesDir);
        int natives = autoExtractNatives(root, gameDir, nativesDir);
        info("[Natives] 已解压 " + natives + " 个原生库到 " + nativesDir);
        if (!nativesDirHasLibs(nativesDir)) {
            info("[Fatal] 未找到原生库，游戏会因为 UnsatisfiedLinkError 崩溃。");
            info("        请点击“补全文件”重新下载 natives。");
            throw new IllegalStateException("MISSING_NATIVES");
        }

        List<String> classpath = buildClasspath(gameDir, root, resolved.jar);
        String cp = String.join(File.pathSeparator, classpath);

        Map<String, String> vars = buildVariables(gameDir, effectiveGameDir, versionDir,
                version, auth, root);
        vars.put("classpath", cp);
        vars.put("classpath_separator", File.pathSeparator);
        vars.put("natives_directory", nativesDir.toString());
        vars.put("library_directory", gameDir.resolve("libraries").toString());
        vars.put("versions_directory", gameDir.resolve("versions").toString());

        List<String> cmd = new ArrayList<>();
        cmd.add(javaPath.toString());
        cmd.addAll(JvmArgs.build(options));
        cmd.add("-Djava.library.path=" + nativesDir);
        cmd.add("-Dminecraft.launcher.brand=Minecraft Launch MINI");
        cmd.add("-Dminecraft.launcher.version=2.5");

        if (auth instanceof AuthProvider.LittleSkin littleSkin) {
            Path injector = options.authlibInjector;
            if (injector != null && Files.isRegularFile(injector)) {
                cmd.add("-javaagent:" + injector.toAbsolutePath() + "="
                        + LittleSkinAuth.normalizeRoot(littleSkin.skinSite()));
                info("[Skin] 已启用 authlib-injector: " + injector.getFileName());
            } else {
                info("[Skin] 警告：未找到 authlib-injector.jar，LittleSkin 皮肤/外置登录不会生效。");
                info("       把 authlib-injector.jar 放到 lib/ 目录，或在设置中指定路径。");
            }
        }

        addJvmArguments(cmd, root, vars);
        cmd.add("-cp");
        cmd.add(cp);
        cmd.add(mainClass);
        addGameArguments(cmd, root, vars, auth);

        info("[Launch] 工作目录: " + effectiveGameDir);
        info("[Launch] Java: " + javaPath);
        info("[Launch] 命令行: " + redact(cmd, auth.accessToken()));

        ProcessBuilder builder = new ProcessBuilder(cmd);
        builder.directory(effectiveGameDir.toFile());
        builder.redirectErrorStream(true);
        Process process = builder.start();

        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                info(line);
            }
        }
        int code = process.waitFor();
        info("[Exit] 游戏进程退出，代码 " + code);
        return code;
    }

    private List<String> buildClasspath(Path gameDir, JsonObject root, Path clientJar) {
        List<String> classpath = new ArrayList<>();
        JsonArray libraries = root.has("libraries") ? root.getAsJsonArray("libraries") : null;
        if (libraries != null) {
            for (JsonElement element : libraries) {
                if (!element.isJsonObject()) continue;
                JsonObject library = element.getAsJsonObject();
                if (!RuleEvaluator.allows(library, null)) continue;
                if (!library.has("downloads") || !library.get("downloads").isJsonObject()) continue;
                JsonObject downloads = library.getAsJsonObject("downloads");
                if (!downloads.has("artifact") || !downloads.get("artifact").isJsonObject()) continue;
                String path = string(downloads.getAsJsonObject("artifact"), "path");
                if (path.isBlank()) continue;
                Path jar = gameDir.resolve("libraries").resolve(path);
                if (!Files.isRegularFile(jar)) {
                    info("[Warning] 缺少库文件: " + jar);
                }
                classpath.add(jar.toString());
            }
        }
        if (clientJar != null && Files.isRegularFile(clientJar)) {
            classpath.add(clientJar.toString());
        } else {
            info("[Fatal] 客户端 jar 缺失，请使用“补全文件”。");
            throw new IllegalStateException("NO_CLIENT_JAR");
        }
        return classpath;
    }

    private Map<String, String> buildVariables(Path gameDir, Path effectiveGameDir, Path versionDir,
                                               String version, AuthProvider auth, JsonObject root) {
        Map<String, String> vars = new HashMap<>();
        vars.put("auth_player_name", auth.username());
        vars.put("version_name", version);
        vars.put("game_directory", effectiveGameDir.toString());
        vars.put("assets_root", gameDir.resolve("assets").toString());
        vars.put("game_assets", gameDir.resolve("assets").toString());
        vars.put("assets_index_name", assetIndex(root));
        vars.put("auth_uuid", auth.uuid());
        vars.put("auth_access_token", auth.accessToken());
        vars.put("auth_session", auth.accessToken());
        vars.put("user_type", auth.userType());
        vars.put("version_type", stringOr(root, "type", "release"));
        vars.put("user_properties", "{}");
        vars.put("clientid", "");
        vars.put("launcher_name", "Minecraft Launch MINI");
        vars.put("launcher_version", "2.5");
        vars.put("resolution_width", "854");
        vars.put("resolution_height", "480");
        return vars;
    }

    private void addJvmArguments(List<String> cmd, JsonObject root, Map<String, String> vars) {
        if (!root.has("arguments") || !root.get("arguments").isJsonObject()) return;
        JsonObject args = root.getAsJsonObject("arguments");
        if (!args.has("jvm") || !args.get("jvm").isJsonArray()) return;

        JsonArray jvm = args.getAsJsonArray("jvm");
        for (int i = 0; i < jvm.size(); i++) {
            JsonElement element = jvm.get(i);
            List<String> values = argumentValues(element, vars);
            for (String value : values) {
                if (value.equals("-cp") || value.equals("-classpath")) {
                    i++;
                    break;
                }
                if (value.equals("${classpath}") || value.equals("${classpath_separator}")) continue;
                cmd.add(value);
            }
        }
    }

    private void addGameArguments(List<String> cmd, JsonObject root, Map<String, String> vars,
                                  AuthProvider auth) {
        if (root.has("minecraftArguments")) {
            for (String arg : JvmArgs.tokenize(string(root, "minecraftArguments"))) {
                if (!arg.isBlank()) cmd.add(replaceVars(arg, vars));
            }
        }
        if (root.has("arguments") && root.get("arguments").isJsonObject()) {
            JsonObject args = root.getAsJsonObject("arguments");
            if (args.has("game") && args.get("game").isJsonArray()) {
                for (JsonElement element : args.getAsJsonArray("game")) {
                    cmd.addAll(argumentValues(element, vars));
                }
            }
        }

        addIfMissing(cmd, "--username", auth.username());
        addIfMissing(cmd, "--uuid", auth.uuid());
        addIfMissing(cmd, "--accessToken", auth.accessToken());
        addIfMissing(cmd, "--userType", auth.userType());
        addIfMissing(cmd, "--versionType", stringOr(root, "type", "release"));
        addIfMissing(cmd, "--gameDir", vars.get("game_directory"));
        addIfMissing(cmd, "--assetsDir", vars.get("assets_root"));
        addIfMissing(cmd, "--assetIndex", vars.get("assets_index_name"));
        addIfMissing(cmd, "--userProperties", "{}");
        addIfMissing(cmd, "--version", vars.get("version_name"));
    }

    private List<String> argumentValues(JsonElement element, Map<String, String> vars) {
        List<String> values = new ArrayList<>();
        if (element == null) return values;
        if (element.isJsonPrimitive()) {
            values.add(replaceVars(element.getAsString(), vars));
        } else if (element.isJsonObject()) {
            JsonObject object = element.getAsJsonObject();
            if (!RuleEvaluator.allows(object, null)) return values;
            if (!object.has("value")) return values;
            JsonElement value = object.get("value");
            if (value.isJsonPrimitive()) {
                values.add(replaceVars(value.getAsString(), vars));
            } else if (value.isJsonArray()) {
                for (JsonElement child : value.getAsJsonArray()) {
                    if (child.isJsonPrimitive()) values.add(replaceVars(child.getAsString(), vars));
                }
            }
        }
        return values;
    }

    private static void addIfMissing(List<String> cmd, String flag, String value) {
        if (value == null || value.isBlank()) return;
        if (cmd.contains(flag)) return;
        cmd.add(flag);
        cmd.add(value);
    }

    private String replaceVars(String value, Map<String, String> vars) {
        String result = value;
        for (Map.Entry<String, String> entry : vars.entrySet()) {
            result = result.replace("${" + entry.getKey() + "}", entry.getValue());
        }
        return result;
    }

    private String redact(List<String> cmd, String token) {
        StringBuilder out = new StringBuilder();
        String previous = "";
        for (String arg : cmd) {
            String display = arg;
            if ((token != null && !token.isBlank() && arg.equals(token))
                    || "--accessToken".equals(previous)
                    || arg.startsWith("--accessToken=")) {
                display = "<redacted>";
            }
            if (out.length() > 0) out.append(' ');
            if (display.contains(" ")) out.append('"').append(display).append('"');
            else out.append(display);
            previous = arg;
        }
        return out.toString();
    }

    int autoExtractNatives(JsonObject root, Path gameDir, Path nativesDir) throws IOException {
        int count = 0;
        JsonArray libraries = root.has("libraries") ? root.getAsJsonArray("libraries") : null;
        if (libraries != null) {
            String os = PathDetector.osKey();
            for (JsonElement element : libraries) {
                if (!element.isJsonObject()) continue;
                JsonObject library = element.getAsJsonObject();
                if (!library.has("downloads")) continue;
                JsonObject downloads = library.getAsJsonObject("downloads");
                if (!downloads.has("classifiers") || !downloads.get("classifiers").isJsonObject()) continue;
                JsonObject classifiers = downloads.getAsJsonObject("classifiers");
                for (String key : classifiers.keySet()) {
                    String lower = key.toLowerCase();
                    boolean matches = lower.contains("natives-" + os)
                            || ("osx".equals(os) && lower.contains("natives-macos"))
                            || ("windows".equals(os) && lower.contains("natives-windows"));
                    if (!matches) continue;
                    JsonObject classifier = classifiers.getAsJsonObject(key);
                    String path = string(classifier, "path");
                    if (path.isBlank()) continue;
                    Path jar = gameDir.resolve("libraries").resolve(path);
                    if (Files.isRegularFile(jar)) count += extractNatives(jar, nativesDir);
                }
            }
        }

        // Fallback for legacy / modded metadata without classifiers.
        if (count == 0) {
            Path libRoot = gameDir.resolve("libraries");
            if (Files.isDirectory(libRoot)) {
                String os = PathDetector.osKey();
                try (Stream<Path> stream = Files.walk(libRoot, 7)) {
                    List<Path> jars = stream.filter(Files::isRegularFile)
                            .filter(path -> path.getFileName().toString().toLowerCase().endsWith(".jar"))
                            .filter(path -> {
                                String name = path.getFileName().toString().toLowerCase();
                                return name.contains("natives-" + os)
                                        || ("osx".equals(os) && name.contains("natives-macos"));
                            }).toList();
                    for (Path jar : jars) count += extractNatives(jar, nativesDir);
                } catch (Exception ex) {
                    info("[Warning] 扫描原生库失败: " + ex.getMessage());
                }
            }
        }
        return count;
    }

    boolean nativesDirHasLibs(Path dir) {
        if (!Files.isDirectory(dir)) return false;
        try (Stream<Path> stream = Files.list(dir)) {
            return stream.anyMatch(path -> {
                String name = path.getFileName().toString().toLowerCase();
                return name.endsWith(".dll") || name.endsWith(".so")
                        || name.endsWith(".dylib") || name.endsWith(".jnilib");
            });
        } catch (Exception ex) {
            return false;
        }
    }

    int extractNatives(Path jar, Path outDir) throws IOException {
        int count = 0;
        try (ZipInputStream zis = new ZipInputStream(Files.newInputStream(jar))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                String name = entry.getName();
                if (name.contains("/") || name.contains("\\")) continue;
                if (name.startsWith("META-INF")) continue;
                String lower = name.toLowerCase();
                if (!(lower.endsWith(".dll") || lower.endsWith(".so")
                        || lower.endsWith(".dylib") || lower.endsWith(".jnilib"))) continue;
                Path out = outDir.resolve(name);
                if (Files.exists(out)) continue;
                Files.copy(zis, out, StandardCopyOption.REPLACE_EXISTING);
                count++;
            }
        }
        return count;
    }

    public static boolean isArgAllowed(JsonObject arg) {
        return RuleEvaluator.allows(arg, null);
    }

    public static boolean isLibAllowed(JsonObject lib) {
        return RuleEvaluator.allows(lib, null);
    }

    private static String assetIndex(JsonObject root) {
        if (root.has("assetIndex") && root.get("assetIndex").isJsonObject()) {
            return string(root.getAsJsonObject("assetIndex"), "id");
        }
        return string(root, "assets");
    }

    private static String string(JsonObject object, String key) {
        if (object == null || !object.has(key) || object.get(key).isJsonNull()) return "";
        try {
            return object.get(key).getAsString();
        } catch (Exception ex) {
            return "";
        }
    }

    private static String stringOr(JsonObject object, String key, String fallback) {
        String value = string(object, key);
        return value.isBlank() ? fallback : value;
    }
}
