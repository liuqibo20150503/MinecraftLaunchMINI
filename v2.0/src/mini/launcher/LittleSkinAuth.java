package mini.launcher;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Minimal Yggdrasil client for LittleSkin / Blessing Skin compatible sites.
 * Passwords are sent only to the configured skin site and never stored.
 */
public final class LittleSkinAuth {

    private static final Gson GSON = new Gson();
    private static final String USER_AGENT = "MinecraftLaunchMINI/2.0";

    private LittleSkinAuth() {
    }

    public static final class Session {
        public final String name;
        public final String uuid;
        public final String accessToken;
        public final String clientToken;
        public final String skinSite;

        Session(String name, String uuid, String accessToken, String clientToken, String skinSite) {
            this.name = name;
            this.uuid = uuid;
            this.accessToken = accessToken;
            this.clientToken = clientToken;
            this.skinSite = skinSite;
        }
    }

    public static final class AuthException extends Exception {
        public final String code;

        public AuthException(String code, String message) {
            super(message);
            this.code = code;
        }
    }

    public static Session login(String apiRoot, String email, String password)
            throws IOException, AuthException {
        JsonObject request = new JsonObject();
        JsonObject agent = new JsonObject();
        agent.addProperty("name", "Minecraft");
        agent.addProperty("version", 1);
        request.add("agent", agent);
        request.addProperty("username", email);
        request.addProperty("password", password);
        request.addProperty("clientToken", UUID.randomUUID().toString());
        request.addProperty("requestUser", true);

        JsonObject response = post(authEndpoint(apiRoot, "authenticate"), request);
        return parseSession(response, apiRoot);
    }

    public static Session refresh(String apiRoot, String accessToken, String clientToken)
            throws IOException, AuthException {
        JsonObject request = new JsonObject();
        request.addProperty("accessToken", accessToken);
        request.addProperty("clientToken", clientToken == null ? "" : clientToken);
        request.addProperty("requestUser", true);

        JsonObject response = post(authEndpoint(apiRoot, "refresh"), request);
        return parseSession(response, apiRoot);
    }

    private static Session parseSession(JsonObject response, String apiRoot) throws AuthException {
        if (response.has("selectedProfile") && response.get("selectedProfile").isJsonObject()) {
            JsonObject profile = response.getAsJsonObject("selectedProfile");
            String name = string(profile, "name");
            String id = string(profile, "id");
            String access = string(response, "accessToken");
            if (name.isBlank() || id.isBlank() || access.isBlank()) {
                throw new AuthException("invalid_response", "皮肤站返回的账户信息不完整。");
            }
            return new Session(name, id, access, string(response, "clientToken"), normalizeRoot(apiRoot));
        }

        String error = string(response, "errorMessage");
        if (error.isBlank()) error = string(response, "error");
        if (error.isBlank()) error = "该账户没有可用的 Minecraft 角色。";
        throw new AuthException(string(response, "error"), error);
    }

    private static JsonObject post(String endpoint, JsonObject payload) throws IOException, AuthException {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(endpoint).openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(12_000);
            connection.setReadTimeout(20_000);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", USER_AGENT);

            byte[] body = GSON.toJson(payload).getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(body.length);
            try (OutputStream out = connection.getOutputStream()) {
                out.write(body);
            }

            int status = connection.getResponseCode();
            InputStream stream = status >= 200 && status < 300
                    ? connection.getInputStream() : connection.getErrorStream();
            String responseText = stream == null ? "" : new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            if (status < 200 || status >= 300) {
                String message = responseText.isBlank()
                        ? "皮肤站返回 HTTP " + status : responseText;
                try {
                    JsonObject error = JsonParser.parseString(responseText).getAsJsonObject();
                    String readable = string(error, "errorMessage");
                    if (!readable.isBlank()) message = readable;
                } catch (Exception ignored) {
                }
                throw new AuthException("http_" + status, message);
            }
            try {
                return JsonParser.parseString(responseText).getAsJsonObject();
            } catch (Exception ex) {
                throw new AuthException("invalid_response", "皮肤站返回了无法解析的响应。");
            }
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static String authEndpoint(String apiRoot, String action) {
        String root = normalizeRoot(apiRoot);
        return root + "/authserver/" + action;
    }

    public static String normalizeRoot(String apiRoot) {
        String root = apiRoot == null || apiRoot.isBlank()
                ? "https://littleskin.cn/api/yggdrasil" : apiRoot.trim();
        while (root.endsWith("/")) root = root.substring(0, root.length() - 1);
        return root;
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
