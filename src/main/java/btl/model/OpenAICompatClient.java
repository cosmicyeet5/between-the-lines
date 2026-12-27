package btl.model;

import btl.core.Label;
import btl.core.ModelRequest;
import btl.core.ModelResponse;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.time.Duration;
import java.util.Map;

/**
 * Any OpenAI-style chat completions API (replaces GitHub Models, retired 30 Jul 2026).
 * Default: Groq's free tier, base URL https://api.groq.com/openai/v1. Key: OPENAI_API_KEY.
 *   POST {baseUrl}/chat/completions, header Authorization: Bearer <key>
 *
 * JSON mode is NOT used here: OpenAI-style JSON mode forces a JSON object, but our
 * prompt asks for an array. The tolerant parser handles plain-text JSON instead.
 * The report says so.
 */
public class OpenAICompatClient implements ModelClient {

    private final String baseUrl;
    private final String model;
    private final String apiKey;
    private final double temperature;
    private final int maxOutputTokens;
    private final int maxInputTokens;
    private final Gson gson = new Gson();

    public OpenAICompatClient(String baseUrl, String model, String apiKey, double temperature, int maxOutputTokens,
                              int maxInputTokens) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.model = model;
        this.apiKey = apiKey;
        this.temperature = temperature;
        this.maxOutputTokens = maxOutputTokens;
        this.maxInputTokens = maxInputTokens;
    }

    @Override public String name() { return "openaiCompat"; }
    @Override public String model() { return model; }
    @Override public boolean isCloud() { return true; }
    @Override public int maxInputTokens() { return maxInputTokens; }

    @Override
    public ModelResponse call(ModelRequest request) {
        JsonObject body = new JsonObject();
        body.addProperty("model", model);
        JsonArray messages = new JsonArray();
        JsonObject m = new JsonObject();
        m.addProperty("role", "user");
        m.addProperty("content", request.prompt());
        messages.add(m);
        body.add("messages", messages);
        body.addProperty("temperature", temperature);
        body.addProperty("max_tokens", maxOutputTokens);
        body.addProperty("stream", false);
        addExtras(body);

        Http.Result r = Http.postJson(baseUrl + "/chat/completions", headers(), gson.toJson(body), timeout());
        return parse(r);
    }

    /** Hook for subclasses: extra fields in the request body. */
    void addExtras(JsonObject body) {
    }

    Duration timeout() {
        return Http.TIMEOUT;
    }

    Map<String, String> headers() {
        return Map.of("Authorization", "Bearer " + apiKey);
    }

    ModelResponse parse(Http.Result r) {
        if (r.error() != null) return ModelResponse.infra(Label.API_ERROR, "network: " + r.error(), r.latencyMs(), false);
        String lower = Http.lower(r.body());
        boolean billing = lower.contains("insufficient_quota") || lower.contains("billing") || lower.contains("credit")
                || lower.contains("payment") || r.status() == 402;
        if (r.status() == 413 || lower.contains("context_length_exceeded") || lower.contains("request too large")
                || lower.contains("exceed_context_size")
                || lower.contains("reduce the length") || lower.contains("maximum context length")) {
            return ModelResponse.infra(Label.SKIPPED_TOO_LONG, "HTTP " + r.status() + ": " + Http.excerpt(r.body()),
                    r.latencyMs(), false);
        }
        if (r.status() == 429) {
            boolean perDay = lower.contains("per day") || lower.contains("rpd") || lower.contains("tokens per day")
                    || lower.contains("requests per day");
            return ModelResponse.rateLimited("HTTP 429: " + Http.excerpt(r.body()), r.latencyMs(),
                    Http.retryAfterMs(r.retryAfter()), perDay || billing);
        }
        if (r.status() >= 500) {
            return ModelResponse.infra(Label.API_ERROR, "HTTP " + r.status() + ": " + Http.excerpt(r.body()),
                    r.latencyMs(), false);
        }
        if (!r.ok()) {
            boolean stop = billing || r.status() == 401 || r.status() == 403;
            return ModelResponse.infra(Label.API_ERROR, "HTTP " + r.status() + ": " + Http.excerpt(r.body()),
                    r.latencyMs(), stop);
        }
        JsonObject root;
        try {
            root = gson.fromJson(r.body(), JsonObject.class);
        } catch (RuntimeException e) {
            return ModelResponse.infra(Label.API_ERROR, "unreadable reply: " + Http.excerpt(r.body()), r.latencyMs(), false);
        }
        int in = -1, out = -1;
        if (root.has("usage") && root.get("usage").isJsonObject()) {
            JsonObject u = root.getAsJsonObject("usage");
            if (u.has("prompt_tokens")) in = u.get("prompt_tokens").getAsInt();
            if (u.has("completion_tokens")) out = u.get("completion_tokens").getAsInt();
        }
        String version = root.has("model") ? root.get("model").getAsString() : model;
        JsonArray choices = root.has("choices") ? root.getAsJsonArray("choices") : new JsonArray();
        if (choices.isEmpty()) {
            return ModelResponse.infra(Label.API_ERROR, "no choices: " + Http.excerpt(r.body()), r.latencyMs(), false);
        }
        JsonObject c = choices.get(0).getAsJsonObject();
        String finish = c.has("finish_reason") && !c.get("finish_reason").isJsonNull() ? c.get("finish_reason").getAsString() : "";
        JsonObject msg = c.getAsJsonObject("message");
        String text = msg != null && msg.has("content") && !msg.get("content").isJsonNull() ? msg.get("content").getAsString() : "";
        if (finish.equals("length")) {
            return ModelResponse.infraWithText(Label.TRUNCATED, "answer cut off at max_tokens", text, finish, in, out,
                    0, r.latencyMs(), version);
        }
        if (finish.equals("content_filter")) {
            return ModelResponse.infraWithText(Label.BLOCKED, "content filter", text, finish, in, out, 0,
                    r.latencyMs(), version);
        }
        return ModelResponse.ok(text, finish, in, out, 0, r.latencyMs(), version);
    }
}
