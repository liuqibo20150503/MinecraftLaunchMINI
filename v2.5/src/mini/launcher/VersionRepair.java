package mini.launcher;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Repairs a local version by downloading missing client jars, libraries,
 * natives, the asset index and asset objects. Every file gets a candidate list
 * from {@link DownloadSources}: BMCLAPI first for Chinese users, Mojang's
 * official CDN as the fallback.
 */
public final class VersionRepair {

    public interface Listener {
        void log(String message);
        void progress(long done, long total);
        boolean cancelled();
    }

    public static final class Result {
        public final int files;
        public final long bytes;

        Result(int files, long bytes) {
            this.files = files;
            this.bytes = bytes;
        }
    }

    private VersionRepair() {
    }

    public static Result repair(Path gameDir, String version, String mirror, Listener listener)
            throws Exception {
        VersionResolver.Resolved resolved = VersionResolver.resolve(gameDir, version,
                listener == null ? null : listener::log);
        List<DownloadManager.Task> tasks = new ArrayList<>();
        Set<Path> seen = new LinkedHashSet<>();

        // Client jars for the whole inheritance chain.
        for (String id : resolved.chain) {
            Path jsonPath = gameDir.resolve("versions").resolve(id).resolve(id + ".json");
            Path jarPath = gameDir.resolve("versions").resolve(id).resolve(id + ".jar");
            if (Files.isRegularFile(jarPath)) continue;
            JsonObject json = readJson(jsonPath);
            if (json == null || !json.has("downloads")) continue;
            JsonObject downloads = json.getAsJsonObject("downloads");
            if (!downloads.has("client") || !downloads.get("client").isJsonObject()) continue;
            JsonObject client = downloads.getAsJsonObject("client");
            addClient(tasks, seen, client, jarPath, mirror);
        }

        JsonArray libraries = resolved.json.has("libraries")
                ? resolved.json.getAsJsonArray("libraries") : null;
        if (libraries != null) {
            for (JsonElement element : libraries) {
                if (!element.isJsonObject()) continue;
                JsonObject library = element.getAsJsonObject();
                if (!RuleEvaluator.allows(library, null)) continue;
                JsonObject downloads = library.has("downloads")
                        && library.get("downloads").isJsonObject()
                        ? library.getAsJsonObject("downloads") : null;
                if (downloads == null) continue;

                if (downloads.has("artifact") && downloads.get("artifact").isJsonObject()) {
                    addLibrary(tasks, seen, gameDir, downloads.getAsJsonObject("artifact"), mirror);
                }
                if (downloads.has("classifiers") && downloads.get("classifiers").isJsonObject()) {
                    JsonObject classifiers = downloads.getAsJsonObject("classifiers");
                    String os = PathDetector.osKey();
                    for (String key : classifiers.keySet()) {
                        String lower = key.toLowerCase(Locale.ROOT);
                        boolean wanted = lower.contains("natives-" + os)
                                || ("osx".equals(os) && lower.contains("natives-macos"))
                                || ("windows".equals(os) && lower.contains("natives-windows"));
                        if (wanted && classifiers.get(key).isJsonObject()) {
                            addLibrary(tasks, seen, gameDir,
                                    classifiers.getAsJsonObject(key), mirror);
                        }
                    }
                }
            }
        }

        DownloadManager manager = new DownloadManager(8);
        try {
            // Ensure the asset index before enumerating its objects.
            String assetId = resolved.json.has("assetIndex")
                    && resolved.json.get("assetIndex").isJsonObject()
                    ? string(resolved.json.getAsJsonObject("assetIndex"), "id") : "";
            Path indexPath = gameDir.resolve("assets").resolve("indexes").resolve(assetId + ".json");
            if (!assetId.isBlank() && !Files.isRegularFile(indexPath)) {
                JsonObject indexInfo = resolved.json.getAsJsonObject("assetIndex");
                List<URI> urls = assetIndexUrls(indexInfo, assetId, mirror);
                long size = number(indexInfo, "size", -1);
                String sha1 = string(indexInfo, "sha1");
                if (!urls.isEmpty()) {
                    if (listener != null) listener.log("[Assets] 下载资源索引 " + assetId);
                    manager.downloadAny(urls, indexPath, size, sha1, 1,
                            listener == null ? null : listener::progress,
                            listener == null ? () -> false : listener::cancelled);
                }
            }

            if (!assetId.isBlank() && Files.isRegularFile(indexPath)) {
                addAssetObjects(tasks, seen, gameDir, indexPath, mirror, listener);
            }

            if (tasks.isEmpty()) {
                if (listener != null) listener.log("[Repair] 所有文件均已完整，无需下载。");
                return new Result(0, 0);
            }
            long totalBytes = tasks.stream().mapToLong(task -> Math.max(0, task.size)).sum();
            if (listener != null) {
                listener.log("[Repair] 需要补全 " + tasks.size() + " 个文件，约 "
                        + formatBytes(totalBytes));
            }
            manager.downloadAll(tasks, listener == null ? null : listener::progress,
                    listener == null ? () -> false : listener::cancelled);
            if (listener != null) listener.log("[Repair] 下载完成，共 " + tasks.size() + " 个文件。");
            return new Result(tasks.size(), totalBytes);
        } finally {
            manager.close();
        }
    }

    private static void addClient(List<DownloadManager.Task> tasks, Set<Path> seen,
                                  JsonObject client, Path destination, String mirror) {
        if (!seen.add(destination.toAbsolutePath().normalize())) return;
        long size = number(client, "size", -1);
        String sha1 = string(client, "sha1");
        String official = string(client, "url");
        if (official.isBlank() && !sha1.isBlank()) official = DownloadSources.clientUrl(sha1);
        List<URI> urls = DownloadSources.resolve(official, mirror);
        if (!urls.isEmpty()) {
            tasks.add(new DownloadManager.Task(urls, destination, size, sha1, 4));
        }
    }

    private static void addLibrary(List<DownloadManager.Task> tasks, Set<Path> seen, Path gameDir,
                                   JsonObject artifact, String mirror) {
        String path = string(artifact, "path");
        if (path.isBlank()) return;
        Path destination = gameDir.resolve("libraries").resolve(path);
        if (!seen.add(destination.toAbsolutePath().normalize())) return;
        long size = number(artifact, "size", -1);
        String sha1 = string(artifact, "sha1");
        String official = string(artifact, "url");
        if (official.isBlank()) official = DownloadSources.libraryUrl(path);
        List<URI> urls = DownloadSources.resolve(official, mirror);
        if (!urls.isEmpty()) {
            tasks.add(new DownloadManager.Task(urls, destination, size, sha1, 2));
        }
    }

    private static void addAssetObjects(List<DownloadManager.Task> tasks, Set<Path> seen,
                                        Path gameDir, Path indexPath, String mirror,
                                        Listener listener) throws IOException {
        JsonObject root;
        try {
            root = JsonParser.parseString(Files.readString(indexPath, StandardCharsets.UTF_8))
                    .getAsJsonObject();
        } catch (Exception ex) {
            if (listener != null) listener.log("[Assets] 无法解析资源索引: " + ex.getMessage());
            return;
        }
        if (!root.has("objects") || !root.get("objects").isJsonObject()) return;
        JsonObject objects = root.getAsJsonObject("objects");
        for (String name : objects.keySet()) {
            if (!objects.get(name).isJsonObject()) continue;
            JsonObject object = objects.getAsJsonObject(name);
            String hash = string(object, "hash");
            if (hash.length() < 2) continue;
            long size = number(object, "size", -1);
            Path destination = gameDir.resolve("assets").resolve("objects")
                    .resolve(hash.substring(0, 2)).resolve(hash);
            if (!seen.add(destination.toAbsolutePath().normalize())) continue;
            List<URI> urls = DownloadSources.resolve(DownloadSources.assetObjectUrl(hash), mirror);
            if (!urls.isEmpty()) {
                tasks.add(new DownloadManager.Task(urls, destination, size, hash, 1));
            }
        }
    }

    private static List<URI> assetIndexUrls(JsonObject info, String assetId, String mirror) {
        String official = string(info, "url");
        if (official.isBlank()) {
            String sha1 = string(info, "sha1");
            if (sha1.isBlank()) return List.of();
            official = DownloadSources.packageUrl(sha1, assetId + ".json");
        }
        return DownloadSources.resolve(official, mirror);
    }

    private static JsonObject readJson(Path path) {
        try {
            return JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8))
                    .getAsJsonObject();
        } catch (Exception ex) {
            return null;
        }
    }

    private static String string(JsonObject object, String key) {
        if (object == null || !object.has(key) || object.get(key).isJsonNull()) return "";
        try {
            return object.get(key).getAsString();
        } catch (Exception ex) {
            return "";
        }
    }

    private static long number(JsonObject object, String key, long fallback) {
        if (object == null || !object.has(key) || object.get(key).isJsonNull()) return fallback;
        try {
            return object.get(key).getAsLong();
        } catch (Exception ex) {
            return fallback;
        }
    }

    public static String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024L * 1024) return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) {
            return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024));
        }
        return String.format(Locale.ROOT, "%.2f GB", bytes / (1024.0 * 1024 * 1024));
    }
}
