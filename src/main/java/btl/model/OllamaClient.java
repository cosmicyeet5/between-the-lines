package btl.model;

import btl.core.Label;
import btl.core.ModelRequest;
import btl.core.ModelResponse;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.Map;

/**
 * A local model through Ollama (no internet, no key). POST {baseUrl}/api/chat with
 * stream false, format "json", options temperature 0, seed, num_ctx and num_predict.
 *
 * Ollama silently drops the start of a prompt that is longer than num_ctx. So:
 *  - documents whose estimate is too long are skipped before the call (SKIPPED_TOO_LONG)
 *  - if the reported prompt size reached the context limit, the answer is labelled
 *    TRUNCATED rather than graded, because the model may not have seen the whole document.
 */
public class OllamaClient implements ModelClient {

    private final String baseUrl;
    private final String model;
    private final double temperature;
    private final int maxOutputTokens;
    private final int numCtx;
    private final long seed;
    private final boolean jsonMode;
    private final Gson gson = new Gson();

    public OllamaClient(String baseUrl, String model, double temperature, int maxOutputTokens, int numCtx, long seed,
                        boolean jsonMode) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.model = model;
        this.temperature = temperature;
        this.maxOutputTokens = maxOutputTokens;
        this.numCtx = numCtx;
        this.seed = seed;
        this.jsonMode = jsonMode;
    }

    @Override public String name() { return "ollama"; }
    @Override public String model() { return model; }
    @Override public boolean isCloud() { return false; }
    @Override public int maxInputTokens() { return Math.max(0, numCtx - maxOutputTokens); }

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
        body.addProperty("stream", false);
        if (jsonMode) body.addProperty("format", "json");
        JsonObject options = new JsonObject();
        options.addProperty("temperature", temperature);
        options.addProperty("seed", seed);
        options.addProperty("num_ctx", numCtx);
        options.addProperty("num_predict", maxOutputTokens);
        body.add("options", options);

        Http.Result r = Http.postJson(baseUrl + "/api/chat", Map.of(), gson.toJson(body));
        if (r.error() != null) {
            return ModelResponse.infra(Label.API_ERROR, "Ollama not reachable at " + baseUrl + " (" + r.error()
                    + "). Is 'ollama serve' running?", r.latencyMs(), true);
        }
        if (!r.ok()) {
            boolean stop = r.status() == 404;   // model not pulled
            return ModelResponse.infra(Label.API_ERROR, "HTTP " + r.status() + ": " + Http.excerpt(r.body()),
                    r.latencyMs(), stop);
        }
        JsonObject root;
        try {
            root = gson.fromJson(r.body(), JsonObject.class);
        } catch (RuntimeException e) {
            return ModelResponse.infra(Label.API_ERROR, "unreadable reply: " + Http.excerpt(r.body()), r.latencyMs(), false);
        }
        String text = root.has("message") && root.getAsJsonObject("message").has("content")
                ? root.getAsJsonObject("message").get("content").getAsString() : "";
        int in = root.has("prompt_eval_count") ? root.get("prompt_eval_count").getAsInt() : -1;
        int out = root.has("eval_count") ? root.get("eval_count").getAsInt() : -1;
        String finish = root.has("done_reason") ? root.get("done_reason").getAsString() : "";
        String version = root.has("model") ? root.get("model").getAsString() : model;
        if (in >= 0 && in >= numCtx - maxOutputTokens - 8) {
            return ModelResponse.infraWithText(Label.TRUNCATED, "prompt filled the " + numCtx
                    + "-token context; the document may have been cut", text, finish, in, out, 0, r.latencyMs(), version);
        }
        if (finish.equals("length")) {
            return ModelResponse.infraWithText(Label.TRUNCATED, "answer cut off at num_predict", text, finish, in, out,
                    0, r.latencyMs(), version);
        }
        return ModelResponse.ok(text, finish, in, out, 0, r.latencyMs(), version);
    }
}
