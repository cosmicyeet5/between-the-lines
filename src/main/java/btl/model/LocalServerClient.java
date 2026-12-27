package btl.model;

import btl.core.Label;
import btl.core.ModelRequest;
import btl.core.ModelResponse;
import com.google.gson.JsonObject;

import java.net.URI;
import java.time.Duration;
import java.util.Map;

/**
 * An open model running on THIS computer behind llama.cpp's llama-server
 * (or any other local program with an OpenAI-style API). No key, no internet, no cost.
 *
 * It only accepts a loopback address, so it can never be pointed at a paid cloud API
 * to get around the confirmFreeTier switch.
 */
public class LocalServerClient extends OpenAICompatClient {

    private final String baseUrl;
    private final long seed;

    public LocalServerClient(String baseUrl, String model, double temperature, int maxOutputTokens, int numCtx,
                             long seed) {
        super(requireLoopback(baseUrl), model, "", temperature, maxOutputTokens, Math.max(0, numCtx - maxOutputTokens));
        this.baseUrl = baseUrl;
        this.seed = seed;
    }

    static String requireLoopback(String url) {
        String host = null;
        try {
            host = URI.create(url).getHost();
        } catch (IllegalArgumentException e) {
            // handled below
        }
        if (host == null || !(host.equals("localhost") || host.equals("127.0.0.1") || host.equals("[::1]"))) {
            throw new IllegalArgumentException("models.local.baseUrl must be on this computer (localhost), not: " + url);
        }
        return url;
    }

    @Override public String name() { return "local"; }
    @Override public boolean isCloud() { return false; }
    /** A laptop reading a long document can take many minutes. */
    @Override Duration timeout() { return Duration.ofMinutes(30); }
    @Override Map<String, String> headers() { return Map.of(); }

    @Override
    void addExtras(JsonObject body) {
        body.addProperty("seed", seed);
        // Thinking off: the small models get the same direct-answer setting as the cloud models.
        JsonObject kwargs = new JsonObject();
        kwargs.addProperty("enable_thinking", false);
        body.add("chat_template_kwargs", kwargs);
    }

    @Override
    public ModelResponse call(ModelRequest request) {
        ModelResponse r = super.call(request);
        if (r.infraLabel() == Label.API_ERROR && r.errorMessage() != null && r.errorMessage().startsWith("network")) {
            return ModelResponse.infra(Label.API_ERROR, "no local model server at " + baseUrl
                    + ". Start llama-server first.", r.latencyMs(), true);
        }
        return r;
    }
}
