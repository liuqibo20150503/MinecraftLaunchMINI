package mini.launcher;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Map;
import java.util.regex.Pattern;

/** Mojang rule evaluator shared by libraries and game/JVM arguments. */
public final class RuleEvaluator {

    private RuleEvaluator() {
    }

    public static boolean allows(JsonObject element, Map<String, Boolean> features) {
        return allows(element, features, PathDetector.osKey());
    }

    public static boolean allows(JsonObject element, Map<String, Boolean> features, String osKey) {
        if (element == null) return true;
        JsonArray rules = element.has("rules") && element.get("rules").isJsonArray()
                ? element.getAsJsonArray("rules") : null;
        if (rules == null) return true;

        boolean allowed = false;
        for (JsonElement entry : rules) {
            if (!entry.isJsonObject()) continue;
            JsonObject rule = entry.getAsJsonObject();
            if (matches(rule, features, osKey)) {
                allowed = "allow".equalsIgnoreCase(string(rule, "action", "allow"));
            }
        }
        return allowed;
    }

    private static boolean matches(JsonObject rule, Map<String, Boolean> features, String osKey) {
        if (rule.has("os") && rule.get("os").isJsonObject()) {
            JsonObject os = rule.getAsJsonObject("os");
            String wanted = string(os, "name", "");
            if (!wanted.isEmpty() && !wanted.equalsIgnoreCase(osKey)) return false;

            String arch = string(os, "arch", "");
            if (!arch.isEmpty() && !archMatches(arch)) return false;

            String version = string(os, "version", "");
            if (!version.isEmpty()) {
                String actual = System.getProperty("os.version", "");
                try {
                    if (!Pattern.compile(version).matcher(actual).find()) return false;
                } catch (Exception ex) {
                    if (!actual.contains(version)) return false;
                }
            }
        }

        if (rule.has("features") && rule.get("features").isJsonObject()) {
            JsonObject required = rule.getAsJsonObject("features");
            for (String key : required.keySet()) {
                boolean expected = required.get(key).isJsonPrimitive()
                        && required.get(key).getAsBoolean();
                boolean actual = features != null && Boolean.TRUE.equals(features.get(key));
                if (expected != actual) return false;
            }
        }
        return true;
    }

    private static boolean archMatches(String wanted) {
        String actual = System.getProperty("os.arch", "").toLowerCase();
        return switch (wanted.toLowerCase()) {
            case "x86" -> (actual.contains("x86") || actual.contains("i386") || actual.contains("i686"))
                    && !actual.contains("64");
            case "x86_64", "amd64" -> actual.contains("64") && !actual.contains("aarch64");
            case "arm64", "aarch64" -> actual.contains("aarch64") || actual.contains("arm64");
            default -> actual.contains(wanted.toLowerCase());
        };
    }

    private static String string(JsonObject object, String key, String fallback) {
        if (object == null || !object.has(key) || object.get(key).isJsonNull()) return fallback;
        try {
            return object.get(key).getAsString();
        } catch (Exception ex) {
            return fallback;
        }
    }
}
