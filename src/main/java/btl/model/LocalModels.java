package btl.model;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** Finds the AI models that are ready to use on this computer. An empty list means none, never an error. */
public final class LocalModels {

    private LocalModels() {
    }

    /** Models installed in Ollama, without the ones that cannot chat or that run in Ollama's cloud. */
    public static List<String> ollama(String baseUrl) {
        List<String> out = new ArrayList<>();
        JsonObject root = isLocal(baseUrl) ? get(baseUrl, "/api/tags") : null;
        if (root == null) return out;
        for (JsonElement e : array(root, "models")) {
            JsonObject m = e.getAsJsonObject();
            String name = m.has("name") ? m.get("name").getAsString() : "";
            String low = Http.lower(name);
            boolean remote = m.has("remote_host") || low.endsWith("-cloud") || low.endsWith(":cloud");
            if (!name.isEmpty() && !remote && !low.contains("embed")) out.add(name);
        }
        return out;
    }

    /** The model behind llama-server (or another OpenAI-style server on this computer). */
    public static List<String> server(String baseUrl) {
        List<String> out = new ArrayList<>();
        JsonObject root = isLocal(baseUrl) ? get(baseUrl, "/models") : null;
        if (root == null) return out;
        for (JsonElement e : array(root, "data")) {
            JsonObject m = e.getAsJsonObject();
            if (m.has("id")) out.add(m.get("id").getAsString());
        }
        return out;
    }

    private static boolean isLocal(String url) {
        try {
            LocalServerClient.requireLoopback(url);
            return true;
        } catch (IllegalArgumentException e) {
            return false;   // set to another machine: not offered, so nothing leaves this computer
        }
    }

    private static JsonArray array(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonArray() ? o.getAsJsonArray(key) : new JsonArray();
    }

    private static JsonObject get(String baseUrl, String path) {
        String base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        try {
            HttpRequest r = HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(3)).GET().build();
            HttpResponse<String> a = Http.CLIENT.send(r, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return a.statusCode() == 200 ? new Gson().fromJson(a.body(), JsonObject.class) : null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception e) {
            return null;   // nothing is running there
        }
    }
}
