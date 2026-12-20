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
 * Google Gemini API (free tier), REST generateContent.
 *   POST https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent
 *   header x-goog-api-key: <GEMINI_API_KEY>
 *
 * Settings sent: temperature 0, a fixed maxOutputTokens, responseMimeType
 * application/json (JSON mode), and thinkingConfig.thinkingLevel unless the config
 * says "default". Logged: text, finishReason, promptTokenCount, candidatesTokenCount,
 * thoughtsTokenCount, modelVersion and latency.
 *
 * Error handling:
 *  - 429 per-minute limit: RATE_LIMITED, with the wait from the reply (retried)
 *  - 429 per-day limit: RATE_LIMITED and stop this provider until tomorrow
 *  - 403 / billing / verification / bad key: API_ERROR and stop this provider
 *  - 5xx: API_ERROR (retried)
 *  - finishReason MAX_TOKENS: TRUNCATED; SAFETY / BLOCKLIST / PROHIBITED_CONTENT / SPII /
 *    RECITATION or a prompt block: BLOCKED
 */
public class GeminiClient implements ModelClient {

    static final String BASE = "https://generativelanguage.googleapis.com/v1beta/models/";

    private final String base;
    private final String model;
    private final String apiKey;
    private final double temperature;
    private final int maxOutputTokens;
    private final boolean jsonMode;
    private final String thinking;
    private final Gson gson = new Gson();

    public GeminiClient(String model, String apiKey, double temperature, int maxOutputTokens, boolean jsonMode,
                        String thinking) {
        this(BASE, model, apiKey, temperature, maxOutputTokens, jsonMode, thinking);
    }

    /** With another base URL (tests use a local stub server). */
    GeminiClient(String base, String model, String apiKey, double temperature, int maxOutputTokens, boolean jsonMode,
                 String thinking) {
        this.base = base;
        this.model = model;
        this.apiKey = apiKey;
        this.temperature = temperature;
        this.maxOutputTokens = maxOutputTokens;
        this.jsonMode = jsonMode;
        this.thinking = thinking == null ? "default" : thinking;
    }

    @Override public String name() { return "gemini"; }
    @Override public String model() { return model; }
    @Override public boolean isCloud() { return true; }
    @Override public int maxInputTokens() { return 0; }

    @Override
    public ModelResponse call(ModelRequest request) {
        return generate(request.prompt());
    }

    /** One generateContent call with this client's settings. Also used by the translator. */
    public ModelResponse generate(String prompt) {
        JsonObject body = new JsonObject();
        JsonArray contents = new JsonArray();
        JsonObject content = new JsonObject();
        content.addProperty("role", "user");
        JsonArray parts = new JsonArray();
        JsonObject part = new JsonObject();
        part.addProperty("text", prompt);
        parts.add(part);
        content.add("parts", parts);
        contents.add(content);
        body.add("contents", contents);

        JsonObject gen = new JsonObject();
        gen.addProperty("temperature", temperature);
        gen.addProperty("maxOutputTokens", maxOutputTokens);
        gen.addProperty("candidateCount", 1);
        if (jsonMode) gen.addProperty("responseMimeType", "application/json");
        if (!thinking.equalsIgnoreCase("default")) {
            JsonObject tc = new JsonObject();
            tc.addProperty("thinkingLevel", thinking.toLowerCase(java.util.Locale.ROOT));
            gen.add("thinkingConfig", tc);
        }
        body.add("generationConfig", gen);

        Http.Result r = Http.postJson(base + model + ":generateContent", Map.of("x-goog-api-key", apiKey),
                gson.toJson(body));
        return parse(r);
    }

    ModelResponse parse(Http.Result r) {
        if (r.error() != null) return ModelResponse.infra(Label.API_ERROR, "network: " + r.error(), r.latencyMs(), false);
        String lower = Http.lower(r.body());
        if (r.status() == 429) {
            boolean perDay = lower.contains("perday") || lower.contains("per day") || lower.contains("requests_per_day");
            boolean billing = lower.contains("billing");
            long wait = Math.max(Http.retryDelayInBody(r.body()), Http.retryAfterMs(r.retryAfter()));
            String why = perDay ? "daily quota used up (resets at midnight Pacific)" : billing ? "billing/quota" : "per-minute limit";
            return ModelResponse.rateLimited("HTTP 429 " + why + ": " + Http.excerpt(r.body()), r.latencyMs(), wait,
                    perDay || billing);
        }
        if (r.status() >= 500) {
            return ModelResponse.infra(Label.API_ERROR, "HTTP " + r.status() + ": " + Http.excerpt(r.body()),
                    r.latencyMs(), false);
        }
        if (!r.ok()) {
            // 400 bad request, 401/403 key, billing or verification problems: stop, a retry will not help.
            boolean stop = r.status() == 401 || r.status() == 403 || lower.contains("billing")
                    || lower.contains("api key not valid") || lower.contains("verification")
                    || lower.contains("quota");
            return ModelResponse.infra(Label.API_ERROR, "HTTP " + r.status() + ": " + Http.excerpt(r.body()),
                    r.latencyMs(), stop);
        }

        JsonObject root;
        try {
            root = gson.fromJson(r.body(), JsonObject.class);
        } catch (RuntimeException e) {
            return ModelResponse.infra(Label.API_ERROR, "unreadable reply: " + Http.excerpt(r.body()), r.latencyMs(), false);
        }
        int in = -1, out = -1, thoughts = 0;
        if (root.has("usageMetadata")) {
            JsonObject u = root.getAsJsonObject("usageMetadata");
            in = intOr(u, "promptTokenCount", -1);
            out = intOr(u, "candidatesTokenCount", -1);
            thoughts = intOr(u, "thoughtsTokenCount", 0);
        }
        String version = root.has("modelVersion") ? root.get("modelVersion").getAsString() : model;

        if (root.has("promptFeedback") && root.getAsJsonObject("promptFeedback").has("blockReason")) {
            String reason = root.getAsJsonObject("promptFeedback").get("blockReason").getAsString();
            return ModelResponse.infraWithText(Label.BLOCKED, "prompt blocked: " + reason, "", "BLOCKED",
                    in, out, thoughts, r.latencyMs(), version);
        }
        JsonArray cands = root.has("candidates") ? root.getAsJsonArray("candidates") : new JsonArray();
        if (cands.isEmpty()) {
            return ModelResponse.infra(Label.API_ERROR, "no candidates: " + Http.excerpt(r.body()), r.latencyMs(), false);
        }
        JsonObject cand = cands.get(0).getAsJsonObject();
        String finish = cand.has("finishReason") ? cand.get("finishReason").getAsString() : "";
        StringBuilder text = new StringBuilder();
        if (cand.has("content") && cand.getAsJsonObject("content").has("parts")) {
            for (JsonElement p : cand.getAsJsonObject("content").getAsJsonArray("parts")) {
                JsonObject po = p.getAsJsonObject();
                // Thought summaries (if any) are not part of the answer.
                if (po.has("thought") && po.get("thought").getAsBoolean()) continue;
                if (po.has("text")) text.append(po.get("text").getAsString());
            }
        }
        switch (finish) {
            case "MAX_TOKENS" -> {
                return ModelResponse.infraWithText(Label.TRUNCATED, "answer cut off at maxOutputTokens",
                        text.toString(), finish, in, out, thoughts, r.latencyMs(), version);
            }
            case "SAFETY", "BLOCKLIST", "PROHIBITED_CONTENT", "SPII", "RECITATION", "IMAGE_SAFETY" -> {
                return ModelResponse.infraWithText(Label.BLOCKED, "answer blocked: " + finish,
                        text.toString(), finish, in, out, thoughts, r.latencyMs(), version);
            }
            default -> {
                return ModelResponse.ok(text.toString(), finish, in, out, thoughts, r.latencyMs(), version);
            }
        }
    }

    private static int intOr(JsonObject o, String key, int dflt) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsInt() : dflt;
    }
}
