package mini.launcher;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * 下载并安装游戏本体：先取 version_manifest_v2.json，再下载所选版本的
 * JSON，最后复用 {@link VersionRepair} 的多线程下载器补齐 client.jar、
 * libraries 与 assets。
 */
public final class GameInstaller {

    public interface Listener {
        void log(String message);
        void progress(long done, long total);
        boolean cancelled();
    }

    /** 版本清单中的一条记录。 */
    public static final class VersionEntry {
        public final String id;
        public final String type;
        public final String releaseTime;
        public final String url;
        public final String sha1;

        VersionEntry(String id, String type, String releaseTime, String url, String sha1) {
            this.id = id;
            this.type = type;
            this.releaseTime = releaseTime;
            this.url = url;
            this.sha1 = sha1;
        }

        public boolean isRelease() {
            return "release".equals(type);
        }

        public String typeLabel() {
            return switch (type) {
                case "release" -> "正式版";
                case "snapshot" -> "快照";
                case "old_beta" -> "旧版 Beta";
                case "old_alpha" -> "旧版 Alpha";
                default -> type;
            };
        }

        public String dateLabel() {
            return releaseTime != null && releaseTime.length() >= 10
                    ? releaseTime.substring(0, 10) : releaseTime;
        }

        @Override public String toString() {
            return id;
        }
    }

    /** 同一候选源的重试次数：镜像单次网络抖动可能截断响应体。 */
    private static final int MANIFEST_ATTEMPTS = 2;

    private GameInstaller() {
    }

    /** 读取版本清单；镜像响应残缺或解析失败时重试、再切到官方源。 */
    public static List<VersionEntry> fetchManifest(String mirror, BooleanSupplier cancelled)
            throws IOException {
        IOException last = null;
        for (URI uri : DownloadSources.manifestCandidates(mirror)) {
            for (int attempt = 1; attempt <= MANIFEST_ATTEMPTS; attempt++) {
                if (cancelled != null && cancelled.getAsBoolean()) {
                    throw new DownloadManager.CancelledException();
                }
                try {
                    List<VersionEntry> entries = parseManifest(readText(uri));
                    if (entries.isEmpty()) throw new IOException("版本清单为空: " + uri);
                    return entries;
                } catch (IOException | RuntimeException ex) {
                    // 镜像节点可能返回被截断的响应体，Gson 的 JsonSyntaxException
                    // 会把 path 指到最后一个没闭合的字段，这里按“该候选失败”处理。
                    last = ex instanceof IOException io
                            ? io : new IOException("版本清单解析失败: " + ex.getMessage(), ex);
                }
            }
        }
        throw last == null ? new IOException("无法获取版本清单") : last;
    }

    /**
     * 安装指定版本：下载版本 JSON 后复用补全逻辑下载全部游戏文件。
     */
    public static VersionRepair.Result install(Path gameDir, VersionEntry entry, String mirror,
                                               Listener listener) throws Exception {
        Path versionDir = gameDir.resolve("versions").resolve(entry.id);
        Files.createDirectories(versionDir);
        Path jsonPath = versionDir.resolve(entry.id + ".json");

        String official = entry.url == null ? "" : entry.url.trim();
        if (official.isEmpty() && entry.sha1 != null && !entry.sha1.isBlank()) {
            official = DownloadSources.packageUrl(entry.sha1, entry.id + ".json");
        }
        List<URI> jsonUrls = DownloadSources.resolve(official, mirror);
        if (jsonUrls.isEmpty()) {
            throw new IOException("缺少 " + entry.id + " 的版本 JSON 地址");
        }

        if (listener != null) listener.log("[Install] 获取 " + entry.id + " 版本 JSON");
        DownloadManager manager = new DownloadManager(4);
        try {
            manager.downloadAny(jsonUrls, jsonPath, -1, entry.sha1, 1,
                    listener == null ? null : listener::progress,
                    listener == null ? () -> false : listener::cancelled);
        } finally {
            manager.close();
        }
        verifyVersionJson(jsonPath);

        if (listener != null) listener.log("[Install] 版本 JSON 就绪，开始下载游戏文件");
        VersionRepair.Result result = VersionRepair.repair(gameDir, entry.id, mirror,
                listener == null ? null : new VersionRepair.Listener() {
                    @Override public void log(String message) {
                        listener.log(message);
                    }

                    @Override public void progress(long done, long total) {
                        listener.progress(done, total);
                    }

                    @Override public boolean cancelled() {
                        return listener.cancelled();
                    }
                });
        if (listener != null) {
            listener.log("[Install] " + entry.id + " 安装完成，共 " + result.files
                    + " 个文件，约 " + VersionRepair.formatBytes(result.bytes));
        }
        return result;
    }

    private static void verifyVersionJson(Path jsonPath) throws IOException {
        String text = Files.readString(jsonPath, StandardCharsets.UTF_8);
        try {
            JsonObject json = JsonParser.parseString(text).getAsJsonObject();
            if (!json.has("id")) throw new IOException("版本 JSON 缺少 id");
        } catch (Exception ex) {
            throw new IOException("版本 JSON 无效: " + ex.getMessage(), ex);
        }
    }

    static List<VersionEntry> parseManifest(String body) {
        if (body == null || body.isBlank() || !body.stripTrailing().endsWith("}")) {
            throw new IllegalArgumentException("版本清单不完整（响应体被截断）");
        }
        List<VersionEntry> entries = new ArrayList<>();
        JsonObject root = JsonParser.parseString(body).getAsJsonObject();
        if (!root.has("versions") || !root.get("versions").isJsonArray()) return entries;
        JsonArray versions = root.getAsJsonArray("versions");
        for (JsonElement element : versions) {
            if (!element.isJsonObject()) continue;
            JsonObject version = element.getAsJsonObject();
            String id = string(version, "id");
            if (id.isBlank()) continue;
            entries.add(new VersionEntry(id, string(version, "type"),
                    string(version, "releaseTime"), string(version, "url"),
                    string(version, "sha1")));
        }
        return entries;
    }

    private static String readText(URI uri) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) uri.toURL().openConnection();
        connection.setConnectTimeout(15_000);
        connection.setReadTimeout(30_000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("User-Agent", "MinecraftLaunchMINI/2.5");
        connection.setRequestProperty("Accept-Encoding", "identity");
        try {
            int code = connection.getResponseCode();
            if (code != 200) throw new IOException("HTTP " + code + " for " + uri);
            long expected = connection.getContentLengthLong();
            byte[] body;
            try (InputStream in = connection.getInputStream()) {
                body = in.readAllBytes();
            }
            if (expected > 0 && body.length != expected) {
                throw new IOException("响应体不完整: " + body.length + "/" + expected + " for " + uri);
            }
            return new String(body, StandardCharsets.UTF_8);
        } finally {
            connection.disconnect();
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
}
