package mini.launcher;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Resolves version JSON inheritance (Forge, NeoForge, Fabric, OptiFine...).
 * Child entries override parent entries while argument arrays are appended in
 * the order required by the launcher specification.
 */
public final class VersionResolver {

    private static final Gson GSON = new Gson();

    private VersionResolver() {
    }

    public static final class Resolved {
        public final String id;
        public final Path versionDir;
        public final Path jar;
        public final JsonObject json;
        public final List<String> chain;

        Resolved(String id, Path versionDir, Path jar, JsonObject json, List<String> chain) {
            this.id = id;
            this.versionDir = versionDir;
            this.jar = jar;
            this.json = json;
            this.chain = chain;
        }
    }

    public static Resolved resolve(Path gameDir, String version) throws IOException {
        return resolve(gameDir, version, null);
    }

    public static Resolved resolve(Path gameDir, String version, Consumer<String> log) throws IOException {
        List<String> chain = new ArrayList<>();
        Set<String> visiting = new LinkedHashSet<>();
        JsonObject merged = resolveJson(gameDir, version, visiting, chain, log);
        Path versionDir = gameDir.resolve("versions").resolve(version);
        Path jar = findJar(gameDir, version, chain, merged);
        return new Resolved(version, versionDir, jar, merged, chain);
    }

    private static JsonObject resolveJson(Path gameDir, String version, Set<String> visiting,
                                          List<String> chain, Consumer<String> log) throws IOException {
        if (!visiting.add(version)) {
            throw new IOException("Version inheritance cycle: " + String.join(" -> ", visiting));
        }

        Path jsonPath = gameDir.resolve("versions").resolve(version).resolve(version + ".json");
        if (!Files.isRegularFile(jsonPath)) {
            throw new IOException("Version JSON not found: " + jsonPath);
        }

        JsonObject child;
        try {
            child = JsonParser.parseString(Files.readString(jsonPath, StandardCharsets.UTF_8))
                    .getAsJsonObject();
        } catch (Exception ex) {
            throw new IOException("Invalid version JSON: " + jsonPath + " (" + ex.getMessage() + ")", ex);
        }

        chain.add(version);
        String parentId = child.has("inheritsFrom") && !child.get("inheritsFrom").isJsonNull()
                ? child.get("inheritsFrom").getAsString().trim() : "";
        JsonObject merged;
        if (parentId.isEmpty()) {
            merged = new JsonObject();
        } else {
            if (log != null) log.accept("[Version] " + version + " inherits from " + parentId);
            merged = resolveJson(gameDir, parentId, visiting, chain, log);
        }
        merge(merged, child);
        visiting.remove(version);
        return merged;
    }

    private static void merge(JsonObject parent, JsonObject child) {
        // Libraries are keyed by Maven coordinate so child overrides parent.
        LinkedHashMap<String, JsonObject> libraries = new LinkedHashMap<>();
        collectLibraries(parent, libraries);
        collectLibraries(child, libraries);
        if (!libraries.isEmpty()) {
            JsonArray array = new JsonArray();
            for (JsonObject lib : libraries.values()) array.add(lib.deepCopy());
            parent.add("libraries", array);
        }

        // Argument arrays are appended: parent first, child second.
        JsonObject mergedArgs = parent.has("arguments") && parent.get("arguments").isJsonObject()
                ? parent.getAsJsonObject("arguments").deepCopy() : new JsonObject();
        if (child.has("arguments") && child.get("arguments").isJsonObject()) {
            JsonObject childArgs = child.getAsJsonObject("arguments");
            for (String key : childArgs.keySet()) {
                if (childArgs.get(key).isJsonArray()) {
                    JsonArray target = mergedArgs.has(key) && mergedArgs.get(key).isJsonArray()
                            ? mergedArgs.getAsJsonArray(key) : new JsonArray();
                    for (JsonElement element : childArgs.getAsJsonArray(key)) {
                        target.add(element.deepCopy());
                    }
                    mergedArgs.add(key, target);
                } else {
                    mergedArgs.add(key, childArgs.get(key).deepCopy());
                }
            }
        }
        if (mergedArgs.size() > 0) parent.add("arguments", mergedArgs);

        for (Map.Entry<String, JsonElement> entry : child.entrySet()) {
            String key = entry.getKey();
            if ("libraries".equals(key) || "arguments".equals(key) || "inheritsFrom".equals(key)) {
                continue;
            }
            parent.add(key, entry.getValue().deepCopy());
        }

        if (child.has("id")) {
            parent.addProperty("id", child.get("id").getAsString());
        }
    }

    private static void collectLibraries(JsonObject object, LinkedHashMap<String, JsonObject> out) {
        if (object == null || !object.has("libraries") || !object.get("libraries").isJsonArray()) {
            return;
        }
        for (JsonElement element : object.getAsJsonArray("libraries")) {
            if (!element.isJsonObject()) continue;
            JsonObject library = element.getAsJsonObject();
            String key;
            if (library.has("name")) {
                key = library.get("name").getAsString();
            } else if (library.has("downloads") && library.getAsJsonObject("downloads").has("artifact")) {
                key = library.getAsJsonObject("downloads").getAsJsonObject("artifact")
                        .get("path").getAsString();
            } else {
                key = library.toString();
            }
            out.put(key, library);
        }
    }

    private static Path findJar(Path gameDir, String version, List<String> chain, JsonObject merged)
            throws IOException {
        for (String id : chain) {
            Path candidate = gameDir.resolve("versions").resolve(id).resolve(id + ".jar");
            if (Files.isRegularFile(candidate)) return candidate;
        }

        // Some modded installers use a different jar name inside the version dir.
        if (!chain.isEmpty()) {
            Path versionDir = gameDir.resolve("versions").resolve(chain.get(0));
            if (Files.isDirectory(versionDir)) {
                try (var stream = Files.list(versionDir)) {
                    return stream.filter(Files::isRegularFile)
                            .filter(p -> p.getFileName().toString().endsWith(".jar"))
                            .findFirst().orElse(null);
                }
            }
        }
        return null;
    }
}
