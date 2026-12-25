package mini.launcher;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Base64;
import java.util.Locale;

/**
 * Skin lookup for offline and LittleSkin / Blessing Skin accounts.
 *
 * <p>Two public skin-site APIs are used:</p>
 * <ul>
 *   <li>{@code /csl/<name>.json} (CustomSkinLoader) for model + texture hash;</li>
 *   <li>{@code /skin/<name>.png} and {@code /cape/<name>.png} as a fallback.</li>
 * </ul>
 *
 * <p>For a logged-in LittleSkin account the Yggdrasil session profile is used
 * first, so the signed texture metadata (including the slim model) is kept.</p>
 *
 * <p>The class has no UI dependencies and is safe to call from a worker thread.</p>
 */
public final class SkinService {

    public static final String SOURCE_SITE = "皮肤站";
    public static final String SOURCE_LOCAL = "本地文件";
    public static final String SOURCE_CSL = "本地皮肤";
    public static final String SOURCE_CACHE = "本地缓存";
    public static final String SOURCE_DEFAULT = "MINI 默认";

    private static final String USER_AGENT = "MinecraftLaunchMINI/2.5";
    private static final int CONNECT_TIMEOUT_MS = 6_000;
    private static final int READ_TIMEOUT_MS = 12_000;
    private static final int MAX_IMAGE_BYTES = 8 * 1024 * 1024;
    private static final int MAX_JSON_BYTES = 1024 * 1024;

    private SkinService() {
    }

    /** A decoded skin plus cape, model and source metadata. */
    public static final class Skin {
        public final String playerName;
        public final String uuid;
        public final BufferedImage image;
        public final BufferedImage cape;
        public final String model;
        public final String source;
        public final String skinUrl;
        public final String capeUrl;

        Skin(String playerName, String uuid, BufferedImage image, BufferedImage cape,
             String model, String source, String skinUrl, String capeUrl) {
            this.playerName = playerName == null || playerName.isBlank() ? "Player" : playerName;
            this.uuid = uuid == null ? "" : uuid;
            this.image = image;
            this.cape = cape;
            this.model = normalizeModel(model).isBlank() ? "classic" : normalizeModel(model);
            this.source = source == null ? "" : source;
            this.skinUrl = skinUrl == null ? "" : skinUrl;
            this.capeUrl = capeUrl == null ? "" : capeUrl;
        }

        public boolean isSlim() {
            return "slim".equals(model);
        }

        public boolean hasCape() {
            return cape != null;
        }

        /** 64x32 legacy layout (left limbs are mirrored from the right limbs). */
        public boolean isLegacy() {
            return image != null && image.getWidth() == image.getHeight() * 2;
        }

        public String modelLabel() {
            return isSlim() ? "纤细模型" : "经典模型";
        }

        public String sizeLabel() {
            return image == null ? "" : image.getWidth() + " × " + image.getHeight();
        }
    }

    /** Parsed texture references before the images are downloaded. */
    public static final class Descriptor {
        public final String name;
        public final String uuid;
        public final String skinRef;
        public final String capeRef;
        public final String model;

        Descriptor(String name, String uuid, String skinRef, String capeRef, String model) {
            this.name = name == null ? "" : name;
            this.uuid = uuid == null ? "" : uuid;
            this.skinRef = skinRef == null ? "" : skinRef;
            this.capeRef = capeRef == null ? "" : capeRef;
            this.model = normalizeModel(model);
        }
    }

    /** The best available skin plus an optional user-facing fallback note. */
    public static final class Result {
        public final Skin skin;
        public final String warning;

        public Result(Skin skin, String warning) {
            this.skin = skin;
            this.warning = warning;
        }
    }

    /** Files written by {@link #applyToCustomSkinLoader(Path, String, Skin)}. */
    public static final class ApplyResult {
        public final Path skinFile;
        public final Path capeFile;
        public final Path root;

        ApplyResult(Path skinFile, Path capeFile, Path root) {
            this.skinFile = skinFile;
            this.capeFile = capeFile;
            this.root = root;
        }
    }

    /**
     * Resolve the best skin for an account without throwing: a local override is
     * used first, then the logged-in profile, then the skin site, then a
     * CustomSkinLoader local file, then the last cache, then the built-in avatar.
     */
    public static Result resolve(String playerName, String uuid, String skinSite,
                                 String localSkinPath, Path gameDir, Path cacheDir) {
        String name = cleanName(playerName);
        String warning = null;

        if (localSkinPath != null && !localSkinPath.isBlank()) {
            Path local = safePath(localSkinPath);
            if (local != null && Files.isRegularFile(local)) {
                try {
                    return new Result(loadLocal(local, name, SOURCE_LOCAL), null);
                } catch (IOException ex) {
                    warning = "本地皮肤无法读取：" + ex.getMessage();
                }
            } else {
                warning = "本地皮肤文件已不存在，已尝试皮肤站。";
            }
        }

        Skin fetched = null;
        String fetchError = null;
        if (uuid != null && !uuid.isBlank()) {
            try {
                fetched = fetchProfile(skinSite, name, uuid);
            } catch (IOException ex) {
                fetchError = ex.getMessage();
            }
        }
        if (fetched == null) {
            try {
                fetched = fetchFromSite(skinSite, name);
                fetchError = null;
            } catch (IOException ex) {
                if (fetchError == null) fetchError = ex.getMessage();
            }
        }

        if (fetched != null) {
            saveCache(cacheDir, fetched);
            return new Result(fetched, warning);
        }

        Path csl = findLocalSkin(gameDir, name);
        if (csl != null) {
            try {
                Skin local = loadLocal(csl, name, SOURCE_CSL);
                String note = warning;
                if (fetchError != null) {
                    note = (note == null ? "" : note + " ")
                            + "皮肤站暂不可用，显示 CustomSkinLoader 本地皮肤。";
                }
                return new Result(local, note);
            } catch (IOException ignored) {
                // Fall through to the cache.
            }
        }

        Skin cached = loadCached(cacheDir, name);
        if (cached != null) {
            String note = "皮肤站暂不可用，显示本地缓存" + explain(fetchError);
            if (warning != null) note = warning + " " + note;
            return new Result(cached, note);
        }

        String note = "未能获取皮肤，显示默认皮肤" + explain(fetchError);
        if (warning != null) note = warning + " " + note;
        return new Result(defaultSkin(name), note);
    }

    /** Fetch a LittleSkin / Yggdrasil profile and its texture property. */
    public static Skin fetchProfile(String apiRoot, String fallbackName, String uuid)
            throws IOException {
        String root = LittleSkinAuth.normalizeRoot(apiRoot);
        String id = normalizeUuid(uuid);
        if (id.isBlank()) throw new IOException("缺少账户 UUID");
        String endpoint = root + "/sessionserver/session/minecraft/profile/" + id;
        Descriptor descriptor = parseProfile(getText(endpoint, MAX_JSON_BYTES));
        if (descriptor.skinRef.isBlank()) {
            throw new IOException("该账户尚未设置皮肤");
        }
        return download(descriptor, root, SOURCE_SITE, fallbackName);
    }

    /** Fetch a skin by player name from a Blessing Skin / LittleSkin website. */
    public static Skin fetchFromSite(String apiRoot, String playerName) throws IOException {
        String webRoot = webRoot(apiRoot);
        String name = cleanName(playerName);
        String encoded = encode(name);

        String cslJson = null;
        IOException cslError = null;
        try {
            cslJson = getText(webRoot + "/csl/" + encoded + ".json", MAX_JSON_BYTES);
        } catch (IOException ex) {
            cslError = ex;
        }

        Descriptor descriptor = cslJson == null ? null : parseCsl(cslJson, name);
        if (descriptor != null && !descriptor.skinRef.isBlank()) {
            return download(descriptor, webRoot, SOURCE_SITE, name);
        }

        // Some sites disable the CSL JSON route; the direct texture endpoints
        // still work and are enough to render a preview.
        String skinUrl = webRoot + "/skin/" + encoded + ".png";
        byte[] skinBytes;
        try {
            skinBytes = getBytes(skinUrl, MAX_IMAGE_BYTES);
        } catch (IOException ex) {
            if (cslError != null) {
                throw new IOException("皮肤站查询失败：" + cslError.getMessage(), ex);
            }
            throw new IOException("未找到 " + name + " 的皮肤", ex);
        }
        BufferedImage image = readSkinImage(skinBytes);
        String capeUrl = webRoot + "/cape/" + encoded + ".png";
        BufferedImage cape = null;
        try {
            cape = readCapeImage(getBytes(capeUrl, MAX_IMAGE_BYTES));
        } catch (IOException ignored) {
            capeUrl = "";
        }
        return new Skin(name, "", image, cape, detectModel(image), SOURCE_SITE,
                skinUrl, capeUrl);
    }

    private static Skin download(Descriptor descriptor, String webRoot, String source,
                                 String fallbackName) throws IOException {
        String skinUrl = resolveTextureUrl(webRoot, descriptor.skinRef);
        if (skinUrl == null) throw new IOException("皮肤地址无效");
        byte[] skinBytes = fetchTexture(skinUrl, webRoot, descriptor.skinRef);
        BufferedImage image = readSkinImage(skinBytes);

        BufferedImage cape = null;
        String capeUrl = "";
        if (!descriptor.capeRef.isBlank()) {
            try {
                capeUrl = resolveTextureUrl(webRoot, descriptor.capeRef);
                if (capeUrl != null) {
                    cape = readCapeImage(fetchTexture(capeUrl, webRoot, descriptor.capeRef));
                }
            } catch (IOException ignored) {
                cape = null;
                capeUrl = "";
            }
        }
        String model = descriptor.model.isBlank() ? detectModel(image) : descriptor.model;
        String name = descriptor.name.isBlank() ? fallbackName : descriptor.name;
        return new Skin(name, descriptor.uuid, image, cape, model, source, skinUrl, capeUrl);
    }

    private static byte[] fetchTexture(String url, String webRoot, String reference)
            throws IOException {
        try {
            return getBytes(url, MAX_IMAGE_BYTES);
        } catch (IOException first) {
            // Blessing Skin accepts both /textures/<hash> and /csl/textures/<hash>.
            if (isHash(reference)) {
                String alternate = webRoot + "/csl/textures/" + reference;
                if (!alternate.equals(url)) return getBytes(alternate, MAX_IMAGE_BYTES);
            }
            throw first;
        }
    }

    /** Parse a CustomSkinLoader / CustomSkinAPI response. */
    public static Descriptor parseCsl(String json, String requestedName) {
        JsonObject root = parseObject(json);
        if (root == null) return null;

        String name = text(root, "username");
        if (name.isBlank()) name = requestedName;
        String model = normalizeModel(firstText(root, "model", "skinModel"));

        String skinRef = "";
        JsonObject skins = object(root, "skins");
        if (skins != null) {
            JsonElement element = null;
            if ("slim".equals(model) && skins.has("slim")) {
                element = skins.get("slim");
            }
            if (element == null) element = skins.get("default");
            if (element == null) element = skins.get("slim");
            Ref ref = ref(element);
            skinRef = ref.value;
            if (model.isBlank()) model = normalizeModel(ref.model);
        }
        if (skinRef.isBlank()) {
            Ref ref = ref(root.get("skin"));
            skinRef = ref.value;
            if (model.isBlank()) model = normalizeModel(ref.model);
        }

        JsonObject textures = object(root, "textures");
        if (skinRef.isBlank() && textures != null) {
            Ref ref = ref(firstElement(textures, "SKIN", "skin"));
            skinRef = ref.value;
            if (model.isBlank()) model = normalizeModel(ref.model);
        }

        String capeRef = ref(root.get("cape")).value;
        if (capeRef.isBlank() && textures != null) {
            capeRef = ref(firstElement(textures, "CAPE", "cape")).value;
        }

        if (model.isBlank() && skins != null && skins.has("slim") && !skins.has("default")) {
            model = "slim";
        }
        return new Descriptor(name, "", skinRef, capeRef, model);
    }

    /** Parse a Yggdrasil session profile and decode the Base64 textures property. */
    public static Descriptor parseProfile(String json) throws IOException {
        JsonObject root = parseObject(json);
        if (root == null) throw new IOException("皮肤站返回的资料无法解析");
        String name = text(root, "name");
        String uuid = text(root, "id");
        JsonArray properties = array(root, "properties");
        if (properties != null) {
            for (JsonElement element : properties) {
                if (!element.isJsonObject()) continue;
                JsonObject property = element.getAsJsonObject();
                if (!"textures".equalsIgnoreCase(text(property, "name"))) continue;
                String value = text(property, "value");
                if (value.isBlank()) continue;
                String decoded;
                try {
                    decoded = new String(Base64.getDecoder().decode(value), StandardCharsets.UTF_8);
                } catch (IllegalArgumentException ex) {
                    throw new IOException("材质数据不是有效的 Base64");
                }
                JsonObject texturesRoot = parseObject(decoded);
                JsonObject textures = object(texturesRoot, "textures");
                if (textures == null) continue;
                JsonObject skin = object(firstElement(textures, "SKIN", "skin"));
                JsonObject cape = object(firstElement(textures, "CAPE", "cape"));
                String model = "";
                if (skin != null) {
                    JsonObject metadata = object(skin, "metadata");
                    if (metadata != null) model = text(metadata, "model");
                }
                return new Descriptor(name, uuid, text(skin, "url"), text(cape, "url"), model);
            }
        }
        return new Descriptor(name, uuid, "", "", "");
    }

    /** Convert a CSL texture reference (URL, hash or data URI) to a fetchable URL. */
    public static String resolveTextureUrl(String webRoot, String reference) {
        if (reference == null) return null;
        String value = reference.trim();
        if (value.isEmpty()) return null;
        String lower = value.toLowerCase(Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://")
                || lower.startsWith("data:")) {
            return value;
        }
        String root = webRoot == null || webRoot.isBlank() ? "https://littleskin.cn" : webRoot;
        if (isHash(value)) return root + "/textures/" + value;
        if (value.startsWith("/")) return root + value;
        if (lower.startsWith("textures/") || lower.startsWith("csl/")) return root + "/" + value;
        return root + "/" + value;
    }

    /** A user-facing directory where fetched skins are cached. */
    public static Path cacheDir(AppConfig config) {
        if (config == null) return null;
        Path file = config.getConfigFile();
        Path parent = file == null ? null : file.toAbsolutePath().getParent();
        return parent == null ? null : parent.resolve("skins");
    }

    /** Parse and validate a skin PNG (64x32, 64x64 or an integral HD multiple). */
    public static BufferedImage readSkinImage(byte[] bytes) throws IOException {
        BufferedImage image = decodeImage(bytes, "皮肤");
        validateTexture(image, "皮肤");
        return image;
    }

    /** Parse and validate a cape PNG (normally 64x32, HD multiples allowed). */
    public static BufferedImage readCapeImage(byte[] bytes) throws IOException {
        BufferedImage image = decodeImage(bytes, "披风");
        validateTexture(image, "披风");
        return image;
    }

    /** Classic skins are 4px wide arms; slim skins leave the last arm column empty. */
    public static String detectModel(BufferedImage image) {
        if (image == null) return "classic";
        if (isLegacyImage(image)) return "classic";
        int u = Math.max(1, image.getWidth() / 64);
        int v = Math.max(1, image.getHeight() / 64);
        boolean right = columnEmpty(image, 47, 20, 12, u, v);
        boolean left = columnEmpty(image, 39, 52, 12, u, v);
        return right && left ? "slim" : "classic";
    }

    /** Load a skin (and an optional sibling cape) from disk. */
    public static Skin loadLocal(Path png, String playerName) throws IOException {
        return loadLocal(png, playerName, SOURCE_LOCAL);
    }

    static Skin loadLocal(Path png, String playerName, String source) throws IOException {
        if (png == null || !Files.isRegularFile(png)) {
            throw new IOException("皮肤文件不存在");
        }
        BufferedImage image = readSkinImage(Files.readAllBytes(png));
        BufferedImage cape = null;
        Path capeFile = siblingCape(png);
        if (capeFile != null) {
            try {
                cape = readCapeImage(Files.readAllBytes(capeFile));
            } catch (IOException ignored) {
                cape = null;
            }
        }
        return new Skin(cleanName(playerName), "", image, cape, detectModel(image),
                source, png.toUri().toString(),
                capeFile == null ? "" : capeFile.toUri().toString());
    }

    /** Find `CustomSkinLoader/LocalSkin/skins/<name>.png` in a game directory. */
    public static Path findLocalSkin(Path gameDir, String playerName) {
        if (gameDir == null) return null;
        Path dir = gameDir.resolve("CustomSkinLoader").resolve("LocalSkin").resolve("skins");
        String file = sanitizeName(playerName) + ".png";
        Path exact = dir.resolve(file);
        if (Files.isRegularFile(exact)) return exact;
        if (!Files.isDirectory(dir)) return null;
        try (var stream = Files.list(dir)) {
            return stream.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().equalsIgnoreCase(file))
                    .findFirst()
                    .orElse(null);
        } catch (IOException ex) {
            return null;
        }
    }

    /** Write the skin (and cape) where CustomSkinLoader looks for local textures. */
    public static ApplyResult applyToCustomSkinLoader(Path gameDir, String playerName, Skin skin)
            throws IOException {
        if (gameDir == null) throw new IOException("未选择游戏目录");
        if (skin == null || skin.image == null) throw new IOException("没有可应用的皮肤");
        Path root = gameDir.resolve("CustomSkinLoader").resolve("LocalSkin");
        Path skins = root.resolve("skins");
        Files.createDirectories(skins);
        String name = sanitizeName(playerName);
        Path skinFile = skins.resolve(name + ".png");
        writePng(skin.image, skinFile);

        Path capeFile = null;
        Path capes = root.resolve("capes");
        if (skin.cape != null) {
            Files.createDirectories(capes);
            capeFile = capes.resolve(name + ".png");
            writePng(skin.cape, capeFile);
        } else {
            Files.deleteIfExists(capes.resolve(name + ".png"));
        }
        return new ApplyResult(skinFile, capeFile, root);
    }

    public static void writePng(BufferedImage image, Path file) throws IOException {
        if (image == null) throw new IOException("没有可写入的图片");
        Path target = file.toAbsolutePath().normalize();
        Path parent = target.getParent();
        if (parent != null) Files.createDirectories(parent);
        Path temp = Files.createTempFile(parent, "skin-", ".png.tmp");
        try {
            if (!ImageIO.write(image, "png", temp.toFile())) {
                throw new IOException("无法编码 PNG");
            }
            try {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException ex) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    public static void saveCache(Path cacheDir, Skin skin) {
        if (cacheDir == null || skin == null || skin.image == null) return;
        if (SOURCE_DEFAULT.equals(skin.source)) return;
        try {
            Files.createDirectories(cacheDir);
            String base = sanitizeName(skin.playerName);
            writePng(skin.image, cacheDir.resolve(base + ".png"));
            if (skin.cape != null) {
                writePng(skin.cape, cacheDir.resolve(base + ".cape.png"));
            } else {
                Files.deleteIfExists(cacheDir.resolve(base + ".cape.png"));
            }
            Files.writeString(cacheDir.resolve(base + ".model"), skin.model,
                    StandardCharsets.UTF_8);
        } catch (Exception ignored) {
            // Caching is best effort; the next online refresh still works.
        }
    }

    public static Skin loadCached(Path cacheDir, String playerName) {
        if (cacheDir == null) return null;
        String base = sanitizeName(playerName);
        Path png = cacheDir.resolve(base + ".png");
        if (!Files.isRegularFile(png)) return null;
        try {
            BufferedImage image = readSkinImage(Files.readAllBytes(png));
            BufferedImage cape = null;
            Path capeFile = cacheDir.resolve(base + ".cape.png");
            if (Files.isRegularFile(capeFile)) {
                try {
                    cape = readCapeImage(Files.readAllBytes(capeFile));
                } catch (IOException ignored) {
                    cape = null;
                }
            }
            String model = "";
            Path modelFile = cacheDir.resolve(base + ".model");
            if (Files.isRegularFile(modelFile)) {
                model = Files.readString(modelFile, StandardCharsets.UTF_8).trim();
            }
            if (normalizeModel(model).isBlank()) model = detectModel(image);
            return new Skin(base, "", image, cape, model, SOURCE_CACHE, "", "");
        } catch (IOException ex) {
            return null;
        }
    }

    /** The built-in avatar used when no skin can be resolved. */
    public static Skin defaultSkin(String playerName) {
        BufferedImage image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();

        Color skin = new Color(0xC6, 0x8B, 0x62);
        Color skinShade = new Color(0xA9, 0x6F, 0x4A);
        Color hair = new Color(0x2F, 0x24, 0x1C);
        Color hairLight = new Color(0x4A, 0x36, 0x28);
        Color shirt = new Color(0x2F, 0x6F, 0xED);
        Color shirtDark = new Color(0x24, 0x56, 0xC4);
        Color shirtLight = new Color(0x5A, 0x91, 0xF7);
        Color pants = new Color(0x2B, 0x3A, 0x55);
        Color pantsDark = new Color(0x21, 0x2E, 0x45);
        Color pantsLight = new Color(0x34, 0x46, 0x66);
        Color shoe = new Color(0x17, 0x20, 0x33);
        Color eye = new Color(0x1B, 0x2A, 0x44);
        Color mouth = new Color(0x8A, 0x5A, 0x3F);

        // Head box: (0,0) 32x16. Front face is (8,8).
        rect(g, 0, 0, 32, 16, skin);
        rect(g, 8, 0, 8, 8, hair);
        rect(g, 0, 8, 8, 8, hair);
        rect(g, 16, 8, 8, 8, hair);
        rect(g, 24, 8, 8, 8, hair);
        rect(g, 24, 8, 8, 4, hairLight);
        rect(g, 8, 8, 8, 8, skin);
        rect(g, 8, 8, 8, 2, hair);
        rect(g, 8, 10, 1, 2, hair);
        rect(g, 15, 10, 1, 2, hair);
        rect(g, 10, 12, 1, 1, eye);
        rect(g, 13, 12, 1, 1, eye);
        rect(g, 11, 13, 1, 1, skinShade);
        rect(g, 11, 15, 2, 1, mouth);

        // Body box: (16,16) 24x16. Front face is (20,20).
        rect(g, 16, 16, 24, 16, shirt);
        rect(g, 16, 20, 4, 12, shirtDark);
        rect(g, 28, 20, 4, 12, shirtDark);
        rect(g, 32, 20, 8, 12, shirt);
        rect(g, 20, 20, 8, 12, shirt);
        rect(g, 20, 20, 8, 2, shirtDark);
        rect(g, 23, 22, 2, 8, shirtLight);

        // Right arm box: (40,16) 16x16. Front face is (44,20).
        arm(g, 40, 16, 44, 20, shirt, shirtDark, skin);
        // Left arm box: (32,48) 16x16. Front face is (36,52).
        arm(g, 32, 48, 36, 52, shirt, shirtDark, skin);

        // Right leg box: (0,16) 16x16. Front face is (4,20).
        leg(g, 0, 16, 4, 20, pants, pantsDark, shoe);
        // Left leg box: (16,48) 16x16. Front face is (20,52).
        leg(g, 16, 48, 20, 52, pantsLight, pantsDark, shoe);
        // Keep the legs readable at small preview sizes.
        rect(g, 20, 52, 1, 12, pantsDark);

        g.dispose();
        return new Skin(cleanName(playerName), "", image, null, "classic",
                SOURCE_DEFAULT, "", "");
    }

    private static void arm(Graphics2D g, int boxX, int boxY, int frontX, int frontY,
                            Color shirt, Color shirtDark, Color skin) {
        rect(g, boxX, boxY, 16, 16, shirt);
        rect(g, frontX, boxY, 4, 4, shirtDark);
        rect(g, boxX, frontY, 4, 12, shirtDark);
        rect(g, frontX + 4, frontY, 4, 12, shirtDark);
        rect(g, frontX + 8, frontY, 4, 12, shirt);
        rect(g, frontX, frontY, 4, 12, shirt);
        rect(g, frontX, frontY + 4, 4, 8, skin);
        rect(g, frontX + 8, frontY + 4, 4, 8, skin);
    }

    private static void leg(Graphics2D g, int boxX, int boxY, int frontX, int frontY,
                            Color pants, Color pantsDark, Color shoe) {
        rect(g, boxX, boxY, 16, 16, pants);
        rect(g, frontX, boxY, 4, 4, pantsDark);
        rect(g, boxX, frontY, 4, 12, pantsDark);
        rect(g, frontX + 4, frontY, 4, 12, pantsDark);
        rect(g, frontX + 8, frontY, 4, 12, pants);
        rect(g, frontX, frontY, 4, 12, pants);
        rect(g, frontX, frontY + 10, 4, 2, shoe);
        rect(g, frontX + 8, frontY + 10, 4, 2, shoe);
    }

    private static void rect(Graphics2D g, int x, int y, int width, int height, Color color) {
        g.setColor(color);
        g.fillRect(x, y, width, height);
    }

    /** Make a player name safe for a file name on every supported platform. */
    public static String sanitizeName(String playerName) {
        String value = playerName == null ? "" : playerName.trim();
        if (value.isEmpty()) value = "Player";
        value = value.replaceAll("[^\\p{L}\\p{N}_.-]", "_");
        return value.isEmpty() ? "Player" : value;
    }

    /** Derive the web root that serves /csl, /skin and /textures. */
    public static String webRoot(String apiRoot) {
        String root = LittleSkinAuth.normalizeRoot(apiRoot);
        int index = root.toLowerCase(Locale.ROOT).indexOf("/api/yggdrasil");
        if (index > 0) root = root.substring(0, index);
        while (root.endsWith("/")) root = root.substring(0, root.length() - 1);
        return root.isBlank() ? "https://littleskin.cn" : root;
    }

    public static String normalizeUuid(String uuid) {
        if (uuid == null) return "";
        return uuid.replace("-", "").trim();
    }

    private static String normalizeModel(String model) {
        if (model == null) return "";
        String value = model.trim().toLowerCase(Locale.ROOT);
        if ("slim".equals(value) || "alex".equals(value)) return "slim";
        if ("classic".equals(value) || "default".equals(value) || "steve".equals(value)) {
            return "classic";
        }
        return "";
    }

    private static boolean isLegacyImage(BufferedImage image) {
        return image.getWidth() == image.getHeight() * 2;
    }

    private static boolean columnEmpty(BufferedImage image, int sx, int sy, int height,
                                       int u, int v) {
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < u; x++) {
                if ((image.getRGB(sx * u + x, (sy + y) * v) >>> 24) != 0) return false;
            }
        }
        return true;
    }

    private static void validateTexture(BufferedImage image, String kind) throws IOException {
        int width = image.getWidth();
        int height = image.getHeight();
        boolean valid = width >= 64 && width % 64 == 0
                && (height == width || height * 2 == width);
        if (!valid) {
            throw new IOException(kind + "尺寸应为 64×32、64×64 或对应的高清倍数（当前 "
                    + width + "×" + height + "）");
        }
    }

    private static BufferedImage decodeImage(byte[] bytes, String kind) throws IOException {
        if (bytes == null || bytes.length == 0) throw new IOException(kind + "图片为空");
        try (InputStream in = new ByteArrayInputStream(bytes)) {
            BufferedImage image = ImageIO.read(in);
            if (image == null) throw new IOException("不是有效的 PNG " + kind + "图片");
            return image;
        }
    }

    private static Path siblingCape(Path png) {
        String file = png.getFileName().toString();
        String base = file.toLowerCase(Locale.ROOT).endsWith(".png")
                ? file.substring(0, file.length() - 4) : file;
        for (String suffix : new String[]{".cape.png", "-cape.png", "_cape.png"}) {
            Path candidate = png.resolveSibling(base + suffix);
            if (Files.isRegularFile(candidate)) return candidate;
        }
        return null;
    }

    private static byte[] getBytes(String endpoint, int maxBytes) throws IOException {
        if (endpoint == null || endpoint.isBlank()) throw new IOException("地址为空");
        String value = endpoint.trim();
        if (value.startsWith("data:")) {
            int comma = value.indexOf(',');
            if (comma < 0) throw new IOException("数据地址无效");
            String header = value.substring(5, comma);
            String payload = value.substring(comma + 1);
            if (header.endsWith(";base64")) {
                try {
                    return Base64.getDecoder().decode(payload);
                } catch (IllegalArgumentException ex) {
                    throw new IOException("皮肤图片数据无效");
                }
            }
            return payload.getBytes(StandardCharsets.ISO_8859_1);
        }

        HttpURLConnection connection = null;
        try {
            URL url = URI.create(value).toURL();
            connection = (HttpURLConnection) url.openConnection();
            connection.setInstanceFollowRedirects(true);
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setRequestMethod("GET");
            connection.setRequestProperty("User-Agent", USER_AGENT);
            connection.setRequestProperty("Accept",
                    "image/png,image/*;q=0.9,application/json;q=0.8,*/*;q=0.5");
            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) {
                String detail = "";
                InputStream error = connection.getErrorStream();
                if (error != null) {
                    byte[] prefix = error.readNBytes(240);
                    detail = new String(prefix, StandardCharsets.UTF_8).strip();
                }
                throw new IOException("HTTP " + status
                        + (detail.isEmpty() ? "" : " · " + detail));
            }
            try (InputStream in = connection.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int total = 0;
                int read;
                while ((read = in.read(buffer)) != -1) {
                    total += read;
                    if (total > maxBytes) throw new IOException("响应内容过大");
                    out.write(buffer, 0, read);
                }
                return out.toByteArray();
            }
        } catch (IllegalArgumentException ex) {
            throw new IOException("地址无效：" + value, ex);
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static String getText(String endpoint, int maxBytes) throws IOException {
        return new String(getBytes(endpoint, maxBytes), StandardCharsets.UTF_8);
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static String cleanName(String name) {
        String value = name == null ? "" : name.trim();
        if (value.isEmpty()) return "Player";
        return value.length() > 32 ? value.substring(0, 32) : value;
    }

    private static Path safePath(String text) {
        if (text == null || text.isBlank()) return null;
        try {
            return Paths.get(text.trim()).toAbsolutePath().normalize();
        } catch (InvalidPathException ex) {
            return null;
        }
    }

    private static String explain(String error) {
        return error == null || error.isBlank() ? "。" : "（" + error + "）。";
    }

    private static boolean isHash(String value) {
        if (value == null || value.length() != 64) return false;
        for (int i = 0; i < value.length(); i++) {
            if (Character.digit(value.charAt(i), 16) < 0) return false;
        }
        return true;
    }

    private static JsonObject parseObject(String json) {
        if (json == null || json.isBlank()) return null;
        try {
            JsonElement element = JsonParser.parseString(json);
            return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
        } catch (Exception ex) {
            return null;
        }
    }

    private static JsonObject object(JsonObject parent, String key) {
        return object(parent == null ? null : parent.get(key));
    }

    private static JsonObject object(JsonElement element) {
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
    }

    private static JsonArray array(JsonObject parent, String key) {
        if (parent == null || !parent.has(key) || !parent.get(key).isJsonArray()) return null;
        return parent.getAsJsonArray(key);
    }

    private static String text(JsonObject parent, String key) {
        if (parent == null || !parent.has(key) || parent.get(key).isJsonNull()) return "";
        try {
            JsonElement element = parent.get(key);
            return element.isJsonPrimitive() ? element.getAsString() : "";
        } catch (Exception ex) {
            return "";
        }
    }

    private static String firstText(JsonObject parent, String... keys) {
        for (String key : keys) {
            String value = text(parent, key);
            if (!value.isBlank()) return value;
        }
        return "";
    }

    private static JsonElement firstElement(JsonObject parent, String... keys) {
        if (parent == null) return null;
        for (String key : keys) {
            if (parent.has(key) && !parent.get(key).isJsonNull()) return parent.get(key);
        }
        return null;
    }

    private static final class Ref {
        final String value;
        final String model;

        Ref(String value, String model) {
            this.value = value == null ? "" : value;
            this.model = model == null ? "" : model;
        }
    }

    private static Ref ref(JsonElement element) {
        if (element == null || element.isJsonNull()) return new Ref("", "");
        if (element.isJsonPrimitive()) return new Ref(element.getAsString(), "");
        if (!element.isJsonObject()) return new Ref("", "");
        JsonObject object = element.getAsJsonObject();
        String value = firstText(object, "url", "texture", "hash", "value");
        String model = text(object, "model");
        JsonObject metadata = object(object, "metadata");
        if (model.isBlank() && metadata != null) model = text(metadata, "model");
        return new Ref(value, model);
    }
}
