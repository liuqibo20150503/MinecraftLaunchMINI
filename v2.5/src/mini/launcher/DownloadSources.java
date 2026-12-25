package mini.launcher;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * 下载源解析层：把 Mojang 官方地址改写成 BMCLAPI 镜像地址，并生成候选列表。
 *
 * <p>候选列表默认镜像优先、官方兜底；下载器按顺序尝试，第一个成功即用。
 * 镜像只改地址、不改校验值，{@code sha1} 仍来自版本 JSON。</p>
 */
public final class DownloadSources {

    public static final String MIRROR = "https://bmclapi2.bangbang93.com";

    public static final String LAUNCHER_META = "https://launchermeta.mojang.com/";
    public static final String PISTON_META = "https://piston-meta.mojang.com/";
    public static final String PISTON_DATA = "https://piston-data.mojang.com/";
    public static final String LIBRARIES = "https://libraries.minecraft.net/";
    public static final String RESOURCES = "https://resources.download.minecraft.net/";

    public static final String MANIFEST_OFFICIAL = LAUNCHER_META + "mc/game/version_manifest_v2.json";
    public static final String MANIFEST_MIRROR = MIRROR + "/mc/game/version_manifest_v2.json";

    private DownloadSources() {
    }

    /**
     * 把官方地址改写成 BMCLAPI 地址；无法镜像的地址返回 {@code null}。
     *
     * <p>libraries 与 assets 不只是换主机，路径前缀也不同：
     * {@code libraries.minecraft.net/x} → {@code bmclapi2/maven/x}、
     * {@code resources.download.minecraft.net/x} → {@code bmclapi2/assets/x}。</p>
     */
    public static String rewriteToMirror(String officialUrl) {
        if (officialUrl == null) return null;
        String url = officialUrl.trim();
        if (url.isEmpty()) return null;
        for (String prefix : new String[]{LIBRARIES, "http://libraries.minecraft.net/"}) {
            if (startsWithIgnoreCase(url, prefix)) {
                return MIRROR + "/maven/" + url.substring(prefix.length());
            }
        }
        for (String prefix : new String[]{RESOURCES, "http://resources.download.minecraft.net/"}) {
            if (startsWithIgnoreCase(url, prefix)) {
                return MIRROR + "/assets/" + url.substring(prefix.length());
            }
        }
        for (String prefix : new String[]{LAUNCHER_META, PISTON_META, PISTON_DATA,
                "http://launchermeta.mojang.com/", "http://piston-meta.mojang.com/",
                "http://piston-data.mojang.com/"}) {
            if (startsWithIgnoreCase(url, prefix)) {
                return MIRROR + "/" + url.substring(prefix.length());
            }
        }
        return null;
    }

    /**
     * 候选下载地址：默认镜像优先、官方兜底；{@code mode} 为 {@code official}
     * 时只用官方源。
     */
    public static List<URI> resolve(String officialUrl, String mode) {
        String url = officialUrl == null ? "" : officialUrl.trim();
        LinkedHashSet<String> candidates = new LinkedHashSet<>();
        if (!isOfficialOnly(mode)) {
            String mirror = rewriteToMirror(url);
            if (mirror != null) candidates.add(mirror);
        }
        if (!url.isEmpty()) candidates.add(url);
        return toUris(candidates);
    }

    /** version_manifest_v2.json 的候选地址：镜像优先、官方兜底。 */
    public static List<URI> manifestCandidates(String mode) {
        LinkedHashSet<String> candidates = new LinkedHashSet<>();
        if (!isOfficialOnly(mode)) candidates.add(MANIFEST_MIRROR);
        candidates.add(MANIFEST_OFFICIAL);
        return toUris(candidates);
    }

    public static String libraryUrl(String path) {
        return LIBRARIES + path;
    }

    public static String assetObjectUrl(String hash) {
        return RESOURCES + hash.substring(0, 2) + "/" + hash;
    }

    public static String clientUrl(String sha1) {
        return PISTON_DATA + "v1/objects/" + sha1 + "/client.jar";
    }

    /** piston-meta 的 v1/packages 路径，版本 JSON 与资源索引都用它。 */
    public static String packageUrl(String sha1, String fileName) {
        return PISTON_META + "v1/packages/" + sha1 + "/" + fileName;
    }

    private static boolean isOfficialOnly(String mode) {
        return mode != null && "official".equals(mode.trim().toLowerCase(Locale.ROOT));
    }

    private static List<URI> toUris(Collection<String> values) {
        List<URI> result = new ArrayList<>(values.size());
        for (String value : values) {
            try {
                result.add(URI.create(value));
            } catch (Exception ignored) {
            }
        }
        return result;
    }

    private static boolean startsWithIgnoreCase(String text, String prefix) {
        return text.regionMatches(true, 0, prefix, 0, prefix.length());
    }
}
