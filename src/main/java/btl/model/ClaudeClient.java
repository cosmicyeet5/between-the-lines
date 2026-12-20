package btl.model;

import btl.core.Label;
import btl.core.ModelRequest;
import btl.core.ModelResponse;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Map;

/**
 * Anthropic Messages API (off by default: Anthropic has no standing free tier).
 *   POST https://api.anthropic.com/v1/messages
 *   headers x-api-key: <ANTHROPIC_API_KEY>, anthropic-version: 2023-06-01
 *
 * Raw HTTP on purpose: the build spec allows only java.net.http and Gson.
 *
 * Two differences from the other clients, both disclosed in the report:
 *  - no temperature is sent: Claude Haiku 5.5 rejects non-default sampling values,
 *    so it runs at its default sampling
 *  - thinking is turned off ({"type": "disabled"}, allowed on Haiku 5.5 at its default effort)
 * JSON mode is not used; the tolerant parser reads the JSON from the text.
 */
public class ClaudeClient implements ModelClient {

    static final String URL = "https://api.anthropic.com/v1/messages";

    private final String url;
    private final String model;
    private final String apiKey;
    private final int maxOutputTokens;
    private final Gson gson = new Gson();

    public ClaudeClient(String model, String apiKey, int maxOutputTokens) {
        this(URL, model, apiKey, maxOutputTokens);
    }

    /** With another URL (tests use a local stub server). */
    ClaudeClient(String url, String model, String apiKey, int maxOutputTokens) {
        this.url = url;
        this.model = model;
        this.apiKey = apiKey;
        this.maxOutputTokens = maxOutputTokens;
    }

    @Override public String name() { return "claude"; }
    @Override public String model() { return model; }
    @Override public boolean isCloud() { return true; }
    @Override public int maxInputTokens() { return 0; }

    @Override
    public ModelResponse call(ModelRequest request) {
        JsonObject body = new JsonObject();
        body.addProperty("model", model);
        body.addProperty("max_tokens", maxOutputTokens);
        JsonObject thinking = new JsonObject();
        thinking.addProperty("type", "disabled");
        body.add("thinking", thinking);
        JsonArray messages = new JsonArray();
        JsonObject m = new JsonObject();
        m.addProperty("role", "user");
        m.addProperty("content", request.prompt());
        messages.add(m);
        body.add("messages", messages);

        Http.Result r = Http.postJson(url, Map.of("x-api-key", apiKey, "anthropic-version", "2023-06-01"),
                gson.toJson(body));
        if (r.error() != null) return ModelResponse.infra(Label.API_ERROR, "network: " + r.error(), r.latencyMs(), false);
        String lower = Http.lower(r.body());
        if (r.status() == 429 || r.status() == 529) {
            return ModelResponse.rateLimited("HTTP " + r.status() + ": " + Http.excerpt(r.body()), r.latencyMs(),
                    Http.retryAfterMs(r.retryAfter()), false);
        }
        if (r.status() >= 500) {
            return ModelResponse.infra(Label.API_ERROR, "HTTP " + r.status() + ": " + Http.excerpt(r.body()),
                    r.latencyMs(), false);
        }
        if (!r.ok()) {
            boolean stop = lower.contains("credit") || lower.contains("billing") || r.status() == 401
                    || r.status() == 403;
            Label label = lower.contains("prompt is too long") ? Label.SKIPPED_TOO_LONG : Label.API_ERROR;
            return ModelResponse.infra(label, "HTTP " + r.status() + ": " + Http.excerpt(r.body()), r.latencyMs(),
                    stop && label == Label.API_ERROR);
        }
        JsonObject root;
        try {
            root = gson.fromJson(r.body(), JsonObject.class);
        } catch (RuntimeException e) {
            return ModelResponse.infra(Label.API_ERROR, "unreadable reply: " + Http.excerpt(r.body()), r.latencyMs(), false);
        }
        StringBuilder text = new StringBuilder();
        if (root.has("content")) {
            for (JsonElement e : root.getAsJsonArray("content")) {
                JsonObject b = e.getAsJsonObject();
                if (b.has("type") && b.get("type").getAsString().equals("text")) text.append(b.get("text").getAsString());
            }
        }
        int in = -1, out = -1;
        if (root.has("usage")) {
            JsonObject u = root.getAsJsonObject("usage");
            if (u.has("input_tokens")) in = u.get("input_tokens").getAsInt();
            if (u.has("output_tokens")) out = u.get("output_tokens").getAsInt();
        }
        String stop = root.has("stop_reason") && !root.get("stop_reason").isJsonNull() ? root.get("stop_reason").getAsString() : "";
        String version = root.has("model") ? root.get("model").getAsString() : model;
        if (stop.equals("max_tokens")) {
            return ModelResponse.infraWithText(Label.TRUNCATED, "answer cut off at max_tokens", text.toString(), stop,
                    in, out, 0, r.latencyMs(), version);
        }
        if (stop.equals("refusal")) {
            return ModelResponse.infraWithText(Label.BLOCKED, "refusal", text.toString(), stop, in, out, 0,
                    r.latencyMs(), version);
        }
        return ModelResponse.ok(text.toString(), stop, in, out, 0, r.latencyMs(), version);
    }
}
