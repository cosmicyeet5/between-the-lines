package btl.model;

import btl.core.Label;
import btl.core.ModelRequest;
import btl.core.ModelResponse;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Every client against a local stub server: what it sends, and how it reads replies
 * and errors. No real provider is contacted.
 */
class ClientsHttpTest {

    HttpServer server;
    String base;
    final AtomicReference<String> lastBody = new AtomicReference<>();
    final AtomicReference<Map<String, List<String>>> lastHeaders = new AtomicReference<>();
    volatile int status = 200;
    volatile String reply = "{}";
    volatile Map<String, String> replyHeaders = Map.of();

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            lastBody.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            lastHeaders.set(ex.getRequestHeaders());
            byte[] b = reply.getBytes(StandardCharsets.UTF_8);
            replyHeaders.forEach((k, v) -> ex.getResponseHeaders().add(k, v));
            ex.sendResponseHeaders(status, b.length);
            try (OutputStream o = ex.getResponseBody()) {
                o.write(b);
            }
        });
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    static ModelRequest req() {
        return new ModelRequest("मासिक किराया? prompt", "doc", List.of(), "hi", "k");
    }

    JsonObject sent() {
        return JsonParser.parseString(lastBody.get()).getAsJsonObject();
    }

    // ------------------------------------------------------------ Gemini

    GeminiClient gemini() {
        return new GeminiClient(base + "/v1beta/models/", "gemini-test", "KEY123", 0, 2048, true, "minimal");
    }

    @Test
    void geminiSendsTheAgreedSettingsAndReadsTheReply() {
        reply = """
                {"candidates":[{"content":{"parts":[{"text":"[{\\"id\\":1,\\"answer\\":\\"₹४५,०००\\"}]"}]},
                "finishReason":"STOP"}],"usageMetadata":{"promptTokenCount":1200,"candidatesTokenCount":40,
                "thoughtsTokenCount":7},"modelVersion":"gemini-test-001"}""";
        ModelResponse r = gemini().call(req());
        assertNull(r.infraLabel());
        assertEquals("[{\"id\":1,\"answer\":\"₹४५,०००\"}]", r.rawText());
        assertEquals(1200, r.inputTokens());
        assertEquals(40, r.outputTokens());
        assertEquals(7, r.thinkingTokens());
        assertEquals("gemini-test-001", r.modelVersion());
        assertEquals("STOP", r.finishReason());

        JsonObject g = sent().getAsJsonObject("generationConfig");
        assertEquals(0.0, g.get("temperature").getAsDouble());
        assertEquals(2048, g.get("maxOutputTokens").getAsInt());
        assertEquals("application/json", g.get("responseMimeType").getAsString());
        assertEquals("minimal", g.getAsJsonObject("thinkingConfig").get("thinkingLevel").getAsString());
        assertTrue(lastBody.get().contains("मासिक किराया"), "UTF-8 must survive");
        assertEquals(List.of("KEY123"), lastHeaders.get().get("X-goog-api-key"));
        assertFalse(r.toString().contains("KEY123"), "the key must never appear in a response");
    }

    @Test
    void geminiRateLimitsAndStops() {
        status = 429;
        reply = "{\"error\":{\"code\":429,\"status\":\"RESOURCE_EXHAUSTED\",\"details\":[{\"retryDelay\":\"37s\"}]}}";
        ModelResponse r = gemini().call(req());
        assertEquals(Label.RATE_LIMITED, r.infraLabel());
        assertEquals(37_000, r.retryAfterMs());
        assertFalse(r.stopProvider());

        reply = "{\"error\":{\"message\":\"Quota exceeded for metric generate_content_free_tier_requests, limit: 500, "
                + "quotaId: GenerateRequestsPerDayPerProjectPerModel-FreeTier\"}}";
        r = gemini().call(req());
        assertEquals(Label.RATE_LIMITED, r.infraLabel());
        assertTrue(r.stopProvider(), "a used-up daily quota stops the provider for today");

        status = 403;
        reply = "{\"error\":{\"status\":\"PERMISSION_DENIED\",\"message\":\"FREE_TIER_VERIFICATION_REQUIRED\"}}";
        r = gemini().call(req());
        assertEquals(Label.API_ERROR, r.infraLabel());
        assertTrue(r.stopProvider());

        status = 503;
        reply = "{}";
        r = gemini().call(req());
        assertEquals(Label.API_ERROR, r.infraLabel());
        assertFalse(r.stopProvider());
        assertTrue(r.errorMessage().startsWith("HTTP 5"));
    }

    @Test
    void geminiTruncatedAndBlocked() {
        reply = "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"[{\\\"id\\\":1\"}]},\"finishReason\":\"MAX_TOKENS\"}]}";
        assertEquals(Label.TRUNCATED, gemini().call(req()).infraLabel());
        reply = "{\"candidates\":[{\"finishReason\":\"SAFETY\"}]}";
        assertEquals(Label.BLOCKED, gemini().call(req()).infraLabel());
        reply = "{\"promptFeedback\":{\"blockReason\":\"SAFETY\"}}";
        assertEquals(Label.BLOCKED, gemini().call(req()).infraLabel());
    }

    // ------------------------------------------------------------ OpenAI-compatible

    @Test
    void openAiCompat() {
        OpenAICompatClient c = new OpenAICompatClient(base + "/openai/v1/", "llama", "SECRET", 0, 2048, 10000);
        reply = "{\"model\":\"llama-x\",\"choices\":[{\"message\":{\"content\":\"[]\"},\"finish_reason\":\"stop\"}],"
                + "\"usage\":{\"prompt_tokens\":900,\"completion_tokens\":12}}";
        ModelResponse r = c.call(req());
        assertNull(r.infraLabel());
        assertEquals(900, r.inputTokens());
        assertEquals("llama-x", r.modelVersion());
        assertEquals(List.of("Bearer SECRET"), lastHeaders.get().get("Authorization"));
        assertEquals(0.0, sent().get("temperature").getAsDouble());
        assertEquals(2048, sent().get("max_tokens").getAsInt());

        status = 429;
        replyHeaders = Map.of("retry-after", "3");
        reply = "{\"error\":{\"message\":\"Rate limit reached on tokens per minute\"}}";
        r = c.call(req());
        assertEquals(Label.RATE_LIMITED, r.infraLabel());
        assertEquals(3000, r.retryAfterMs());
        assertFalse(r.stopProvider());

        status = 413;
        reply = "{\"error\":{\"message\":\"Request too large\"}}";
        assertEquals(Label.SKIPPED_TOO_LONG, c.call(req()).infraLabel());

        status = 402;
        reply = "{\"error\":{\"message\":\"payment required\"}}";
        assertTrue(c.call(req()).stopProvider());
    }

    // ------------------------------------------------------------ Ollama

    @Test
    void localServerSendsNoKeyAndStaysOnThisComputer() {
        LocalServerClient c = new LocalServerClient(base + "/v1", "gemma", 0, 2048, 32768, 42);
        assertFalse(c.isCloud());
        reply = "{\"choices\":[{\"message\":{\"content\":\"[]\"},\"finish_reason\":\"stop\"}]}";
        assertNull(c.call(req()).infraLabel());
        assertNull(lastHeaders.get().get("Authorization"));
        assertFalse(sent().getAsJsonObject("chat_template_kwargs").get("enable_thinking").getAsBoolean());
        for (String url : List.of("https://api.openai.com/v1", "http://localhost.evil.com/v1", "http://10.0.0.5/v1",
                "http://localhost@evil.com/v1", "not a url", "")) {
            assertThrows(IllegalArgumentException.class, () -> new LocalServerClient(url, "m", 0, 1, 1, 1), url);
        }
    }

    @Test
    void ollama() {
        OllamaClient c = new OllamaClient(base, "qwen2.5:7b", 0, 2048, 16384, 42, true);
        reply = "{\"model\":\"qwen2.5:7b\",\"message\":{\"role\":\"assistant\",\"content\":\"[]\"},\"done\":true,"
                + "\"done_reason\":\"stop\",\"prompt_eval_count\":5000,\"eval_count\":30}";
        ModelResponse r = c.call(req());
        assertNull(r.infraLabel());
        JsonObject o = sent().getAsJsonObject("options");
        assertEquals(16384, o.get("num_ctx").getAsInt());
        assertEquals(0.0, o.get("temperature").getAsDouble());
        assertEquals(2048, o.get("num_predict").getAsInt());
        assertEquals("array", sent().getAsJsonObject("format").get("type").getAsString(), "one answer per question, not one object");
        assertFalse(sent().has("think"), "Ollama rejects this field for models that cannot think");
        assertFalse(sent().get("stream").getAsBoolean());

        reply = "{\"message\":{\"content\":\"[]\"},\"done_reason\":\"stop\",\"prompt_eval_count\":14336,\"eval_count\":30}";
        assertEquals(Label.TRUNCATED, c.call(req()).infraLabel(), "a full context means the document may be cut");

        assertEquals(14336, c.maxInputTokens());
    }

    @Test
    void ollamaModelsThatCanThinkAnswerDirectly() {
        OllamaClient c = new OllamaClient(base, "gemma4:e2b", 0, 2048, 16384, 42, true);
        reply = "{\"capabilities\":[\"completion\",\"thinking\"],\"message\":{\"content\":\"[]\"},\"done_reason\":\"stop\"}";
        assertNull(c.call(req()).infraLabel());
        assertFalse(sent().get("think").getAsBoolean());
    }

    @Test
    void ollamaNotRunningStopsTheProvider() {
        OllamaClient c = new OllamaClient("http://127.0.0.1:1", "m", 0, 2048, 16384, 42, true);
        ModelResponse r = c.call(req());
        assertEquals(Label.API_ERROR, r.infraLabel());
        assertTrue(r.stopProvider());
    }

    // ------------------------------------------------------------ Claude

    @Test
    void claude() {
        ClaudeClient c = new ClaudeClient(base + "/v1/messages", "claude-haiku-5-5", "ANTHROPICKEY", 2048);
        reply = "{\"model\":\"claude-haiku-5-5\",\"content\":[{\"type\":\"text\",\"text\":\"[]\"}],"
                + "\"stop_reason\":\"end_turn\",\"usage\":{\"input_tokens\":1500,\"output_tokens\":20}}";
        ModelResponse r = c.call(req());
        assertNull(r.infraLabel());
        assertEquals(1500, r.inputTokens());
        assertFalse(sent().has("temperature"), "Haiku 5.5 rejects non-default temperature");
        assertEquals("disabled", sent().getAsJsonObject("thinking").get("type").getAsString());
        assertEquals(List.of("ANTHROPICKEY"), lastHeaders.get().get("X-api-key"));
        assertEquals(List.of("2023-06-01"), lastHeaders.get().get("Anthropic-version"));

        status = 529;
        reply = "{\"type\":\"error\",\"error\":{\"type\":\"overloaded_error\"}}";
        assertEquals(Label.RATE_LIMITED, c.call(req()).infraLabel());

        status = 400;
        reply = "{\"type\":\"error\",\"error\":{\"type\":\"invalid_request_error\",\"message\":\"Your credit balance is too low\"}}";
        r = c.call(req());
        assertEquals(Label.API_ERROR, r.infraLabel());
        assertTrue(r.stopProvider());

        status = 200;
        reply = "{\"content\":[],\"stop_reason\":\"refusal\"}";
        assertEquals(Label.BLOCKED, c.call(req()).infraLabel());
    }
}
