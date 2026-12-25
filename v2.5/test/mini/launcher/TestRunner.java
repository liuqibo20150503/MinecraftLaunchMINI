package mini.launcher;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Properties;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Dependency-free regression suite for the v2.0 engine. Run with:
 * java -cp "out/classes;out/test;lib/*" mini.launcher.TestRunner
 */
public final class TestRunner {

    private static int passed;
    private static int failed;
    private static Path temp;

    public static void main(String[] args) throws Exception {
        temp = Files.createTempDirectory("mlm-tests-");
        try {
            testCryptoAndConfig();
            testJvmArgs();
            testRuleEvaluator();
            testVersionIsolation();
            testNativeExtraction();
            testVersionInheritance();
            testCrashAnalyzer();
            testLaunchCore();
            testJavaVersionHints();
            testLittleSkinNormalize();
            testSkinService();
            testSkinPreview();
            testSingleInstance();
            testDownloads();
            testDownloadSources();
            testManifestParsing();
        } finally {
            deleteTree(temp);
        }
        System.out.println("\nTests: " + (passed + failed) + "  passed=" + passed + "  failed=" + failed);
        if (failed > 0) System.exit(1);
    }

    private static void testCryptoAndConfig() throws Exception {
        section("Crypto + AppConfig");
        Path key = temp.resolve("config/launcher.key");
        String encrypted = Crypto.encrypt("secret-token-123", key);
        check(encrypted.startsWith("enc:v1:"), "ciphertext has prefix");
        check(!encrypted.contains("secret"), "ciphertext does not leak plaintext");
        check("secret-token-123".equals(Crypto.decrypt(encrypted, key)), "roundtrip");

        Path json = temp.resolve("config/launcher.json");
        AppConfig config = AppConfig.load(json, key);
        config.username = "Steve";
        config.littleSkinName = "Alex";
        config.littleSkinUuid = "0123456789abcdef0123456789abcdef";
        config.littleSkinAccessToken = "access-token-value";
        config.memoryMb = 6144;
        config.version = "1.20.1";
        config.accountType = "littleskin";
        config.save();

        String raw = Files.readString(json);
        check(!raw.contains("access-token-value"), "saved JSON does not contain access token");
        AppConfig loaded = AppConfig.load(json, key);
        check("Steve".equals(loaded.username), "username loaded");
        check("access-token-value".equals(loaded.littleSkinAccessToken), "token decrypted");
        check(loaded.memoryMb == 6144, "memory loaded");
        check(loaded.hasLittleSkinSession(), "session detected");
    }

    private static void testJvmArgs() {
        section("JVM args");
        LaunchOptions options = new LaunchOptions(4096, true, "-Dfoo=\"a b\" -XX:+UseZGC", true, null, "");
        List<String> args = JvmArgs.build(options);
        check(args.contains("-Xmx4096M"), "memory max");
        check(args.contains("-Xms2048M"), "memory initial");
        check(args.contains("-XX:+UseG1GC"), "G1 enabled");
        check(args.contains("-XX:G1NewSizePercent=30"), "Aikar under 12G");
        check(args.contains("-XX:+UseZGC"), "extra args tokenized");
        check(args.contains("-Dfoo=a b"), "quoted extra arg");

        List<String> big = JvmArgs.aikarFlags(16384);
        check(big.contains("-XX:G1HeapRegionSize=16M"), "Aikar 12G+ variant");
        check(JvmArgs.tokenize("  -Xmx2G   -Dname='hello world' ").size() == 2, "tokenizer");
    }

    private static void testRuleEvaluator() {
        section("Rule evaluator");
        String os = PathDetector.osKey();
        JsonObject allowCurrent = rules("allow", os);
        check(RuleEvaluator.allows(allowCurrent, null), "allow current OS");
        String other = "windows".equals(os) ? "linux" : "windows";
        check(!RuleEvaluator.allows(rules("allow", other), null), "disallow other OS");

        JsonObject features = new JsonObject();
        JsonObject rule = new JsonObject();
        rule.addProperty("action", "allow");
        JsonObject feature = new JsonObject();
        feature.addProperty("has_custom_resolution", true);
        rule.add("features", feature);
        JsonArray array = new JsonArray();
        array.add(rule);
        features.add("rules", array);
        check(!RuleEvaluator.allows(features, null), "feature false by default");
        check(RuleEvaluator.allows(features, java.util.Map.of("has_custom_resolution", true)),
                "feature matched");
    }

    private static JsonObject rules(String action, String os) {
        JsonObject rule = new JsonObject();
        rule.addProperty("action", action);
        JsonObject osObject = new JsonObject();
        osObject.addProperty("name", os);
        rule.add("os", osObject);
        JsonArray array = new JsonArray();
        array.add(rule);
        JsonObject root = new JsonObject();
        root.add("rules", array);
        return root;
    }

    private static void testVersionIsolation() throws Exception {
        section("Version isolation");
        Path versionDir = temp.resolve("game/versions/1.20.1");
        Path gameDir = VersionIsolation.prepare(versionDir, true);
        check(gameDir.equals(versionDir), "returns version dir");
        for (String dir : VersionIsolation.DIRECTORIES) {
            check(Files.isDirectory(versionDir.resolve(dir)), "created " + dir);
        }
        check(VersionIsolation.prepare(versionDir, false) == null, "disabled returns null");
    }

    private static void testNativeExtraction() throws Exception {
        section("Native extraction");
        Path jar = temp.resolve("natives-test.jar");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            addZip(zip, "lwjgl.dll", new byte[]{1, 2, 3});
            addZip(zip, "META-INF/MANIFEST.MF", new byte[]{4});
            addZip(zip, "nested/other.dll", new byte[]{5});
            addZip(zip, "lib.so", new byte[]{6});
        }
        Path out = temp.resolve("natives");
        Files.createDirectories(out);
        LaunchCore core = new LaunchCore(message -> { });
        int count = core.extractNatives(jar, out);
        check(count == 2, "extracted two root natives");
        check(Files.exists(out.resolve("lwjgl.dll")), "dll extracted");
        check(Files.exists(out.resolve("lib.so")), "so extracted");
        check(!Files.exists(out.resolve("nested/other.dll")), "nested skipped");
        check(core.nativesDirHasLibs(out), "natives dir detected");
    }

    private static void addZip(ZipOutputStream zip, String name, byte[] bytes) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(bytes);
        zip.closeEntry();
    }

    private static void testVersionInheritance() throws Exception {
        section("Version inheritance");
        Path game = temp.resolve("inherit");
        Path parentDir = game.resolve("versions/1.20.1");
        Path childDir = game.resolve("versions/1.20.1-forge");
        Files.createDirectories(parentDir);
        Files.createDirectories(childDir);
        Files.writeString(parentDir.resolve("1.20.1.jar"), "jar");

        JsonObject parent = new JsonObject();
        parent.addProperty("id", "1.20.1");
        parent.addProperty("mainClass", "net.minecraft.client.main.Main");
        parent.addProperty("assetIndex", "5");
        JsonObject assetIndex = new JsonObject();
        assetIndex.addProperty("id", "5");
        parent.add("assetIndex", assetIndex);
        JsonArray parentLibs = new JsonArray();
        parentLibs.add(lib("alpha:one:1.0"));
        parentLibs.add(lib("beta:two:1.0"));
        parent.add("libraries", parentLibs);
        JsonObject parentArgs = new JsonObject();
        JsonArray parentGame = new JsonArray();
        parentGame.add("--old");
        parentArgs.add("game", parentGame);
        parent.add("arguments", parentArgs);

        JsonObject child = new JsonObject();
        child.addProperty("id", "1.20.1-forge");
        child.addProperty("inheritsFrom", "1.20.1");
        child.addProperty("mainClass", "cpw.mods.bootstraplauncher.BootstrapLauncher");
        JsonArray childLibs = new JsonArray();
        childLibs.add(lib("beta:two:1.0"));
        childLibs.add(lib("gamma:three:1.0"));
        child.add("libraries", childLibs);
        JsonObject childArgs = new JsonObject();
        JsonArray childGame = new JsonArray();
        childGame.add("--new");
        childArgs.add("game", childGame);
        child.add("arguments", childArgs);

        Files.writeString(parentDir.resolve("1.20.1.json"), parent.toString());
        Files.writeString(childDir.resolve("1.20.1-forge.json"), child.toString());

        VersionResolver.Resolved resolved = VersionResolver.resolve(game, "1.20.1-forge");
        check(resolved.chain.equals(List.of("1.20.1-forge", "1.20.1")), "parent chain");
        check("cpw.mods.bootstraplauncher.BootstrapLauncher".equals(
                resolved.json.get("mainClass").getAsString()), "child mainClass wins");
        check(resolved.json.getAsJsonArray("libraries").size() == 3, "library merge count");
        check(resolved.json.getAsJsonObject("arguments")
                .getAsJsonArray("game").size() == 2, "argument append");
        check(resolved.jar != null && resolved.jar.getFileName().toString().equals("1.20.1.jar"),
                "parent jar found");
        check("5".equals(resolved.json.getAsJsonObject("assetIndex").get("id").getAsString()),
                "parent asset index inherited");

        // Cycle detection
        Path cycle = temp.resolve("cycle/versions/a");
        Files.createDirectories(cycle);
        Files.writeString(cycle.resolve("a.json"), "{\"id\":\"a\",\"inheritsFrom\":\"b\"}");
        Path cycleB = temp.resolve("cycle/versions/b");
        Files.createDirectories(cycleB);
        Files.writeString(cycleB.resolve("b.json"), "{\"id\":\"b\",\"inheritsFrom\":\"a\"}");
        boolean threw = false;
        try {
            VersionResolver.resolve(temp.resolve("cycle"), "a");
        } catch (IOException ex) {
            threw = true;
        }
        check(threw, "inheritance cycle rejected");
    }

    private static JsonObject lib(String name) {
        JsonObject lib = new JsonObject();
        lib.addProperty("name", name);
        JsonObject downloads = new JsonObject();
        JsonObject artifact = new JsonObject();
        artifact.addProperty("path", name.replace(':', '/') + ".jar");
        downloads.add("artifact", artifact);
        lib.add("downloads", downloads);
        return lib;
    }

    private static void testCrashAnalyzer() throws Exception {
        section("Crash analyzer");
        Path game = temp.resolve("crash");
        Files.createDirectories(game.resolve("logs"));
        String log = """
                [12:00:00] [main/INFO]: Loading Minecraft
                [12:00:01] [Client thread/ERROR]: java.lang.NullPointerException: Cannot invoke "x"
                \tat com.example.mod.TickHandler.tick(TickHandler.java:42)
                \tat net.minecraft.client.Minecraft.run(Minecraft.java:1)
                Caused by: java.lang.OutOfMemoryError: Java heap space
                \tat java.base/java.util.Arrays.copyOf(Arrays.java:1)
                """;
        Files.writeString(game.resolve("logs/latest.log"), log);
        CrashAnalyzer.Report report = CrashAnalyzer.analyze(game);
        check(!report.issues.isEmpty(), "exceptions found");
        check(report.issues.get(0).type.contains("NullPointerException"), "NPE type");
        check(report.suggestions.stream().anyMatch(s -> s.contains("内存")), "OOM suggestion");
        check(CrashAnalyzer.toPlainText(report).contains("TickHandler"), "stack frame included");
    }

    private static void testLaunchCore() throws Exception {
        section("LaunchCore integration");
        Path game = temp.resolve("launch");
        Path versionDir = game.resolve("versions/test");
        Files.createDirectories(versionDir.resolve("natives"));
        Files.write(versionDir.resolve("natives/fake.dll"), new byte[]{1});

        Path classFile = Path.of(FakeGame.class.getProtectionDomain()
                .getCodeSource().getLocation().toURI()).resolve("mini/launcher/FakeGame.class");
        Path jar = versionDir.resolve("test.jar");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            zip.putNextEntry(new ZipEntry("mini/launcher/FakeGame.class"));
            Files.copy(classFile, zip);
            zip.closeEntry();
        }

        String json = """
                {
                  "id": "test",
                  "mainClass": "mini.launcher.FakeGame",
                  "assetIndex": {"id": "legacy"},
                  "libraries": [],
                  "arguments": {
                    "game": ["--username", "${auth_player_name}", "--version", "${version_name}"],
                    "jvm": ["-Dtestprop=${version_name}"]
                  }
                }
                """;
        Files.writeString(versionDir.resolve("test.json"), json);

        List<String> logs = new ArrayList<>();
        String javaExe = Path.of(System.getProperty("java.home"), "bin",
                PathDetector.isWindows() ? "java.exe" : "java").toString();
        LaunchOptions options = new LaunchOptions(1024, false, "", true, null, "");
        int code = new LaunchCore(logs::add).launch(game, "test",
                new AuthProvider.Offline("Steve"), javaExe, options);
        check(code == 0, "fake game exits 0");
        check(logs.stream().anyMatch(line -> line.contains("FAKE_GAME_STARTED")),
                "game stdout captured");
        check(logs.stream().anyMatch(line -> line.contains("ARG=Steve")),
                "username argument passed");
        check(logs.stream().anyMatch(line -> line.contains("-Dtestprop=test")),
                "jvm argument substituted");
        check(Files.isDirectory(versionDir.resolve("mods")), "isolation applied");
    }

    private static void testJavaVersionHints() {
        section("Java version hints");
        check(JavaDetector.parseMajor("1.8.0_392") == 8, "Java 8 parse");
        check(JavaDetector.parseMajor("21.0.2") == 21, "Java 21 parse");
        check(JavaDetector.suggestedMajor("1.20.1") == 17, "1.20 hint");
        check(JavaDetector.suggestedMajor("1.21") == 21, "1.21 hint");
        check(JavaDetector.suggestedMajor("1.16.5") == 8, "1.16 hint");
        check(LittleSkinAuth.normalizeRoot("https://littleskin.cn/api/yggdrasil/")
                .equals("https://littleskin.cn/api/yggdrasil"), "LittleSkin root");
    }

    private static void testLittleSkinNormalize() {
        // Covered by testJavaVersionHints; kept as an explicit smoke check.
    }

    private static void testSkinService() throws Exception {
        section("Skin service");
        check(SkinService.webRoot("https://littleskin.cn/api/yggdrasil/")
                .equals("https://littleskin.cn"), "skin web root");
        check(SkinService.webRoot("https://skin.example.com/api/yggdrasil")
                .equals("https://skin.example.com"), "custom skin web root");

        String hash = "46d1a37c186325a4f157cae1d1348ccabfb4df8832f2031966e68c625afa73b6";
        String csl = "{\"username\":\"Steve\",\"skins\":{\"default\":\"" + hash
                + "\"},\"cape\":null}";
        SkinService.Descriptor cslDescriptor = SkinService.parseCsl(csl, "Steve");
        check(cslDescriptor != null && "Steve".equals(cslDescriptor.name), "csl name");
        check(cslDescriptor != null && hash.equals(cslDescriptor.skinRef), "csl texture hash");
        check((SkinService.webRoot("https://littleskin.cn/api/yggdrasil")
                        + "/textures/" + hash)
                        .equals(SkinService.resolveTextureUrl(
                                "https://littleskin.cn", cslDescriptor.skinRef)),
                "csl texture url");

        String slimCsl = "{\"username\":\"Alex\",\"skins\":{\"default\":\"aaaa\","
                + "\"slim\":\"bbbb\"},\"model\":\"slim\",\"cape\":\"cccc\"}";
        SkinService.Descriptor slimDescriptor = SkinService.parseCsl(slimCsl, "Alex");
        check(slimDescriptor != null && "slim".equals(slimDescriptor.model),
                "slim model selected");
        check(slimDescriptor != null && "bbbb".equals(slimDescriptor.skinRef),
                "slim texture selected");
        check(slimDescriptor != null && "cccc".equals(slimDescriptor.capeRef),
                "csl cape ref");

        String texturesJson = "{\"textures\":{\"SKIN\":{\"url\":"
                + "\"https://example.com/skin.png\",\"metadata\":{\"model\":\"slim\"}},"
                + "\"CAPE\":{\"url\":\"https://example.com/cape.png\"}}}";
        String encoded = Base64.getEncoder().encodeToString(
                texturesJson.getBytes(StandardCharsets.UTF_8));
        String profile = "{\"id\":\"abc\",\"name\":\"Alex\",\"properties\":[{\"name\":"
                + "\"textures\",\"value\":\"" + encoded + "\"}]}";
        SkinService.Descriptor profileDescriptor = SkinService.parseProfile(profile);
        check("Alex".equals(profileDescriptor.name) && "abc".equals(profileDescriptor.uuid),
                "profile identity");
        check("https://example.com/skin.png".equals(profileDescriptor.skinRef),
                "profile skin url");
        check("slim".equals(profileDescriptor.model), "profile slim model");
        check("https://example.com/cape.png".equals(profileDescriptor.capeRef),
                "profile cape url");

        String texturesMap = "{\"username\":\"X\",\"textures\":{\"SKIN\":{\"url\":"
                + "\"https://example.com/x.png\"}}}";
        check("https://example.com/x.png".equals(
                SkinService.parseCsl(texturesMap, "X").skinRef), "textures map form");
        check("a_b".equals(SkinService.sanitizeName("a/b")), "skin file name sanitized");

        BufferedImage classic = makeSkinImage(false);
        BufferedImage slim = makeSkinImage(true);
        check("classic".equals(SkinService.detectModel(classic)), "classic model detection");
        check("slim".equals(SkinService.detectModel(slim)), "slim model detection");

        Path png = temp.resolve("skin/Steve.png");
        SkinService.writePng(classic, png);
        check(SkinService.readSkinImage(Files.readAllBytes(png)) != null, "skin png decode");
        check(SkinService.readSkinImage(pngBytes(classic)).getWidth() == 64, "skin width");
        boolean rejected = false;
        try {
            SkinService.readSkinImage(pngBytes(new BufferedImage(32, 32,
                    BufferedImage.TYPE_INT_ARGB)));
        } catch (IOException ex) {
            rejected = true;
        }
        check(rejected, "bad skin size rejected");

        SkinService.Skin local = SkinService.loadLocal(png, "Steve");
        check(SkinService.SOURCE_LOCAL.equals(local.source), "local source");
        check(local.image.getWidth() == 64 && local.image.getHeight() == 64,
                "local image size");

        BufferedImage cape = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
        Graphics2D capeGraphics = cape.createGraphics();
        capeGraphics.setColor(new java.awt.Color(0xDC, 0x26, 0x26));
        capeGraphics.fillRect(0, 0, 64, 32);
        capeGraphics.dispose();
        SkinService.writePng(cape, temp.resolve("skin/Steve.cape.png"));
        SkinService.Skin localWithCape = SkinService.loadLocal(png, "Steve");
        check(localWithCape.hasCape(), "sibling cape loaded");

        Path game = temp.resolve("skin/game");
        SkinService.ApplyResult applied = SkinService.applyToCustomSkinLoader(
                game, "Steve", localWithCape);
        check(Files.isRegularFile(game.resolve(
                "CustomSkinLoader/LocalSkin/skins/Steve.png")), "csl local skin written");
        check(Files.isRegularFile(game.resolve(
                "CustomSkinLoader/LocalSkin/capes/Steve.png")), "csl local cape written");
        check(applied.skinFile.equals(game.resolve(
                "CustomSkinLoader/LocalSkin/skins/Steve.png")), "apply result path");
        check(SkinService.findLocalSkin(game, "Steve") != null, "csl local skin found");

        Path cache = temp.resolve("skin/cache");
        SkinService.saveCache(cache, localWithCape);
        SkinService.Skin cached = SkinService.loadCached(cache, "Steve");
        check(cached != null && cached.hasCape(), "skin cache roundtrip");
        check(cached != null && "classic".equals(cached.model), "cached model");

        SkinService.Skin fallback = SkinService.defaultSkin("Steve");
        check(fallback.image.getWidth() == 64 && fallback.image.getHeight() == 64,
                "default skin size");
        check(SkinService.SOURCE_DEFAULT.equals(fallback.source), "default source");

        SkinService.Result resolved = SkinService.resolve("Steve", "",
                "https://littleskin.cn/api/yggdrasil", png.toString(), null, null);
        check(SkinService.SOURCE_LOCAL.equals(resolved.skin.source),
                "local skin takes priority");
    }

    private static void testSkinPreview() throws Exception {
        section("Skin preview");
        Path png = temp.resolve("skin/preview-slim.png");
        SkinService.writePng(makeSkinImage(true), png);
        SkinService.Skin skin = SkinService.loadLocal(png, "Alex");
        check(skin.isSlim(), "preview slim skin");

        SkinPreview preview = new SkinPreview();
        preview.setSize(120, 220);
        preview.setSkin(SkinService.defaultSkin("Steve"));
        BufferedImage front = paintPreview(preview);
        preview.setView(SkinPreview.View.BACK);
        BufferedImage back = paintPreview(preview);
        check(!sameImage(front, back), "preview front/back differ");

        preview.setSkin(skin);
        preview.setView(SkinPreview.View.FRONT);
        check(nonTransparent(paintPreview(preview)), "slim skin painted");

        SkinService.Skin legacy = SkinService.loadLocal(
                writePngAndReturn(makeLegacySkin(), temp.resolve("skin/preview-legacy.png")),
                "Steve");
        check(legacy.isLegacy(), "legacy skin detected");
        preview.setSkin(legacy);
        preview.setView(SkinPreview.View.FRONT);
        BufferedImage legacyPixels = paintPreview(preview);
        check(nonTransparent(legacyPixels), "legacy skin painted");

        preview.setSkin(SkinService.defaultSkin("Steve"));
        check(nonTransparent(paintPreview(preview)), "default skin painted");
    }

    private static BufferedImage makeSkinImage(boolean slim) {
        BufferedImage image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.setColor(new java.awt.Color(0x5A, 0x91, 0xF7));
        g.fillRect(0, 0, 64, 64);
        g.dispose();
        if (slim) {
            for (int y = 20; y < 32; y++) image.setRGB(47, y, 0);
            for (int y = 52; y < 64; y++) image.setRGB(39, y, 0);
        }
        return image;
    }

    private static BufferedImage makeLegacySkin() {
        BufferedImage image = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.setColor(new java.awt.Color(0x16, 0xA3, 0x4A));
        g.fillRect(0, 0, 64, 32);
        g.dispose();
        return image;
    }

    private static Path writePngAndReturn(BufferedImage image, Path path) throws IOException {
        SkinService.writePng(image, path);
        return path;
    }

    private static byte[] pngBytes(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    private static BufferedImage paintPreview(SkinPreview preview) {
        BufferedImage image = new BufferedImage(Math.max(1, preview.getWidth()),
                Math.max(1, preview.getHeight()), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        preview.paint(g);
        g.dispose();
        return image;
    }

    private static boolean sameImage(BufferedImage a, BufferedImage b) {
        if (a.getWidth() != b.getWidth() || a.getHeight() != b.getHeight()) return false;
        for (int y = 0; y < a.getHeight(); y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                if (a.getRGB(x, y) != b.getRGB(x, y)) return false;
            }
        }
        return true;
    }

    private static boolean nonTransparent(BufferedImage image) {
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if ((image.getRGB(x, y) >>> 24) != 0) return true;
            }
        }
        return false;
    }

    private static void testSingleInstance() throws Exception {
        section("Single instance");
        Path dir = temp.resolve("single");
        SingleInstance first = SingleInstance.acquire(dir);
        check(first != null, "first instance owns lock");
        check(SingleInstance.acquire(dir) == null, "second instance refused");
        CountDownLatch activated = new CountDownLatch(1);
        first.setActivationHandler(activated::countDown);
        check(SingleInstance.notifyExisting(dir), "notify delivered");
        check(activated.await(3, TimeUnit.SECONDS), "activation callback");
        first.close();
        SingleInstance after = SingleInstance.acquire(dir);
        check(after != null, "lock can be reacquired");
        if (after != null) after.close();
    }

    private static void testDownloads() throws Exception {
        section("Download manager");
        byte[] data = new byte[6 * 1024 * 1024 + 123];
        new Random(42).nextBytes(data);
        AtomicReference<String> lastRange = new AtomicReference<>("");
        List<String> ranges = java.util.Collections.synchronizedList(new ArrayList<>());
        AtomicBoolean flakyFirst = new AtomicBoolean(true);
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/file", exchange -> serve(exchange, data, ranges, lastRange));
        server.createContext("/flaky", exchange -> {
            if (flakyFirst.compareAndSet(true, false)) {
                exchange.getResponseHeaders().set("Accept-Ranges", "bytes");
                exchange.getResponseHeaders().set("Content-Length", Integer.toString(data.length));
                exchange.getResponseHeaders().set("ETag", "\"flaky\"");
                exchange.sendResponseHeaders(200, data.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(data, 0, 1000);
                    out.flush();
                }
                return;
            }
            serve(exchange, data, ranges, lastRange);
        });
        server.start();
        try {
            int port = server.getAddress().getPort();
            URI uri = URI.create("http://127.0.0.1:" + port + "/file");
            Path destination = temp.resolve("download/file.bin");
            String sha1 = hex(MessageDigest.getInstance("SHA-1").digest(data));
            AtomicLong lastProgress = new AtomicLong();
            AtomicBoolean monotonic = new AtomicBoolean(true);
            try (DownloadManager manager = new DownloadManager(4)) {
                manager.download(uri, destination, data.length, sha1, 4, (done, total) -> {
                    if (done < lastProgress.get()) monotonic.set(false);
                    lastProgress.set(done);
                });
            }
            check(Files.size(destination) == data.length, "chunked download size");
            check(sha1.equals(DownloadManager.sha1(destination)), "chunked sha1");
            check(monotonic.get(), "progress is monotonic");
            check(ranges.stream().anyMatch(r -> r.startsWith("bytes=") && r.contains("-")),
                    "range request observed");
            check(!Files.exists(destination.resolveSibling("file.bin.meta")), "meta cleaned");
            check(!Files.exists(destination.resolveSibling("file.bin.part0")), "parts cleaned");

            // Resume from an existing single .part file.
            Path resumed = temp.resolve("download/resumed.bin");
            Files.createDirectories(resumed.getParent());
            int prefix = 1000;
            Files.write(resumed.resolveSibling("resumed.bin.part"),
                    java.util.Arrays.copyOf(data, prefix));
            Properties meta = new Properties();
            meta.setProperty("uri", uri.toString());
            meta.setProperty("size", Long.toString(data.length));
            meta.setProperty("etag", "");
            meta.setProperty("lastModified", "");
            try (OutputStream out = Files.newOutputStream(
                    resumed.resolveSibling("resumed.bin.meta"))) {
                meta.store(out, "test");
            }
            ranges.clear();
            try (DownloadManager manager = new DownloadManager(2)) {
                manager.download(uri, resumed, data.length, sha1, 1, null);
            }
            check(Files.size(resumed) == data.length, "resumed size");
            check(sha1.equals(DownloadManager.sha1(resumed)), "resumed sha1");
            check(ranges.stream().anyMatch(r -> r.equals("bytes=1000-")), "resume range used");

            // A dropped connection must leave a resumable part and meta.
            Path flaky = temp.resolve("download/flaky.bin");
            URI flakyUri = URI.create("http://127.0.0.1:" + port + "/flaky");
            boolean failedOnce = false;
            try (DownloadManager manager = new DownloadManager(1)) {
                manager.download(flakyUri, flaky, data.length, sha1, 1, null);
            } catch (IOException expected) {
                failedOnce = true;
            }
            check(failedOnce, "truncated response reported as failure");
            check(Files.size(flaky.resolveSibling("flaky.bin.part")) == 1000,
                    "partial file preserved");
            ranges.clear();
            try (DownloadManager manager = new DownloadManager(1)) {
                manager.download(flakyUri, flaky, data.length, sha1, 1, null);
            }
            check(sha1.equals(DownloadManager.sha1(flaky)), "flaky retry resumed and verified");
            check(ranges.stream().anyMatch(r -> r.equals("bytes=1000-")),
                    "retry sent resume range");

            // Multi-file download.
            List<DownloadManager.Task> tasks = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                tasks.add(new DownloadManager.Task(uri, temp.resolve("download/multi-" + i + ".bin"),
                        data.length, sha1, 2));
            }
            try (DownloadManager manager = new DownloadManager(3)) {
                manager.downloadAll(tasks, (done, total) -> { }, () -> false);
            }
            for (int i = 0; i < 3; i++) {
                check(Files.size(temp.resolve("download/multi-" + i + ".bin")) == data.length,
                        "multi-file " + i);
            }

            // Mirror fallback: first URI must fail, second must work.
            Path mirrored = temp.resolve("download/mirror.bin");
            URI bad = URI.create("http://127.0.0.1:1/nope");
            try (DownloadManager manager = new DownloadManager(2)) {
                manager.downloadAny(List.of(bad, uri), mirrored, data.length, sha1, 1, null, () -> false);
            }
            check(Files.size(mirrored) == data.length, "mirror fallback");
        } finally {
            server.stop(0);
        }
    }

    private static void serve(HttpExchange exchange, byte[] data, List<String> ranges,
                              AtomicReference<String> lastRange) throws IOException {
        String range = exchange.getRequestHeaders().getFirst("Range");
        if (range == null) {
            exchange.getResponseHeaders().set("Accept-Ranges", "bytes");
            exchange.getResponseHeaders().set("Content-Length", Integer.toString(data.length));
            exchange.getResponseHeaders().set("ETag", "\"test-etag\"");
            exchange.sendResponseHeaders(200, data.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(data);
            }
            return;
        }
        ranges.add(range);
        lastRange.set(range);
        String spec = range.substring("bytes=".length());
        String[] parts = spec.split("-", -1);
        int start = Integer.parseInt(parts[0]);
        int end = parts.length > 1 && !parts[1].isBlank()
                ? Integer.parseInt(parts[1]) : data.length - 1;
        if (start >= data.length || end < start) {
            exchange.sendResponseHeaders(416, -1);
            exchange.close();
            return;
        }
        end = Math.min(end, data.length - 1);
        int length = end - start + 1;
        exchange.getResponseHeaders().set("Accept-Ranges", "bytes");
        exchange.getResponseHeaders().set("Content-Range",
                "bytes " + start + "-" + end + "/" + data.length);
        exchange.getResponseHeaders().set("Content-Length", Integer.toString(length));
        exchange.getResponseHeaders().set("ETag", "\"test-etag\"");
        exchange.sendResponseHeaders(206, length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(data, start, length);
        }
    }

    private static void testDownloadSources() {
        section("Download sources");
        check("https://bmclapi2.bangbang93.com/maven/com/google/gson/gson/2.10.1/gson-2.10.1.jar"
                        .equals(DownloadSources.rewriteToMirror(
                                "https://libraries.minecraft.net/com/google/gson/gson/2.10.1/gson-2.10.1.jar")),
                "library rewritten to /maven/");
        check("https://bmclapi2.bangbang93.com/assets/ab/abcdef"
                        .equals(DownloadSources.rewriteToMirror(
                                "https://resources.download.minecraft.net/ab/abcdef")),
                "asset rewritten to /assets/");
        check("https://bmclapi2.bangbang93.com/v1/objects/abc/client.jar"
                        .equals(DownloadSources.rewriteToMirror(
                                "https://piston-data.mojang.com/v1/objects/abc/client.jar")),
                "client jar rewritten to mirror root");
        check("https://bmclapi2.bangbang93.com/mc/game/version_manifest_v2.json"
                        .equals(DownloadSources.rewriteToMirror(
                                "https://launchermeta.mojang.com/mc/game/version_manifest_v2.json")),
                "version manifest rewritten to mirror root");
        check(DownloadSources.rewriteToMirror("https://example.com/a.jar") == null,
                "unknown host not rewritten");

        List<URI> auto = DownloadSources.resolve("https://libraries.minecraft.net/a/b.jar", "auto");
        check(auto.size() == 2 && "bmclapi2.bangbang93.com".equals(auto.get(0).getHost()),
                "auto puts mirror first");
        check(auto.size() == 2 && "libraries.minecraft.net".equals(auto.get(1).getHost()),
                "auto keeps official fallback");
        List<URI> official = DownloadSources.resolve("https://libraries.minecraft.net/a/b.jar",
                "official");
        check(official.size() == 1 && "libraries.minecraft.net".equals(official.get(0).getHost()),
                "official mode skips mirror");

        List<URI> manifest = DownloadSources.manifestCandidates("auto");
        check(manifest.size() == 2 && manifest.get(0).toString().contains("bmclapi2"),
                "manifest mirror first");
    }

    private static void testManifestParsing() {
        section("Version manifest");
        String valid = "{\"latest\":{\"release\":\"1.20.4\"},\"versions\":["
                + "{\"id\":\"1.20.4\",\"type\":\"release\",\"url\":\"u1\","
                + "\"releaseTime\":\"2023-12-07T10:15:57+00:00\",\"sha1\":\"abc\"},"
                + "{\"id\":\"24w49a\",\"type\":\"snapshot\",\"url\":\"u2\","
                + "\"releaseTime\":\"2023-12-06T12:00:00+00:00\"}]}";
        List<GameInstaller.VersionEntry> entries = GameInstaller.parseManifest(valid);
        check(entries.size() == 2, "manifest entry count");
        check(entries.get(0).isRelease(), "release type detected");
        check("1.20.4".equals(entries.get(0).id), "id parsed");
        check("2023-12-07".equals(entries.get(0).dateLabel()), "release date trimmed");
        check("快照".equals(entries.get(1).typeLabel()), "snapshot label");
        check("abc".equals(entries.get(0).sha1), "sha1 parsed");

        // 模拟镜像返回的响应体在第 935 条 id 处被截断
        String truncated = valid.substring(0, valid.indexOf("\"24w49a\"") + 3);
        check(rejectedByParse(truncated), "truncated manifest rejected");
        check(rejectedByParse(valid.substring(0, valid.length() - 1)),
                "manifest without closing brace rejected");
    }

    private static boolean rejectedByParse(String json) {
        try {
            GameInstaller.parseManifest(json);
            return false;
        } catch (RuntimeException ex) {
            return true;
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder out = new StringBuilder();
        for (byte b : bytes) out.append(String.format("%02x", b));
        return out.toString();
    }

    private static void section(String name) {
        System.out.println("\n== " + name + " ==");
    }

    private static void check(boolean condition, String label) {
        if (condition) {
            passed++;
            System.out.println("  [PASS] " + label);
        } else {
            failed++;
            System.out.println("  [FAIL] " + label);
        }
    }

    private static void deleteTree(Path root) {
        try (var stream = Files.walk(root)) {
            stream.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                }
            });
        } catch (IOException ignored) {
        }
    }
}
