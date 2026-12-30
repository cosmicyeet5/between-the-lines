package btl.ui;

import btl.config.Config;
import btl.lang.Lang;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Asks a fake Ollama one question and checks what the page would get. No model and no network. */
class LiveAskTest {

    private static final String DOC = "Library rules.\n\nThe fine for a late book is $2 per day.\n\nThe library closes at 9 pm.";

    private HttpServer server;
    private LiveAsk live;
    private final Deque<String> replies = new ArrayDeque<>();
    private final List<String> prompts = new ArrayList<>();

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", ex -> {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String out = switch (ex.getRequestURI().getPath()) {
                case "/api/tags" -> "{\"models\":[{\"name\":\"tiny:1b\"}]}";
                case "/api/chat" -> {
                    prompts.add(JsonParser.parseString(body).getAsJsonObject().getAsJsonArray("messages").get(0)
                            .getAsJsonObject().get("content").getAsString());
                    JsonObject message = new JsonObject();
                    message.addProperty("content", replies.remove());
                    yield "{\"message\":" + new Gson().toJson(message) + ",\"done_reason\":\"stop\"}";
                }
                default -> "{}";
            };
            byte[] b = out.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        server.start();
        Config cfg = new Config();
        cfg.models.ollama.baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        cfg.models.local.baseUrl = "http://127.0.0.1:1/v1";
        live = new LiveAsk(() -> cfg);
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private Map<String, Object> ask(String question, String text) {
        return live.ask("ollama:tiny:1b", "", question, text);
    }

    @Test
    void listsInstalledModelsAndNoCloudWithoutTheSwitch() throws Exception {
        assertEquals(List.of(new LiveAsk.Ai("ollama:tiny:1b", "tiny:1b (on this computer)")), live.available());
    }

    @Test
    void goodAnswerNeedsOneCall() {
        replies.add("[{\"id\":1,\"answer\":\"$2 per day\",\"quote\":\"The fine for a late book is $2 per day.\"}]");
        Map<String, Object> r = ask("What is the fine for a late book?", DOC);
        assertEquals("$2 per day", r.get("answer"));
        assertFalse(r.containsKey("again"));
        assertTrue(prompts.get(0).contains(DOC) && prompts.get(0).contains("1. What is the fine for a late book?"));
    }

    @Test
    void answerWithoutListBracketsIsRead() {
        replies.add("{\"id\": 1, \"answer\": \"9 pm\", \"quote\": \"The library closes at 9 pm.\"}");
        assertEquals("9 pm", ask("When does the library close?", DOC).get("answer"));
    }

    @Test
    void madeUpAnswerGetsASecondTry() {
        replies.add("[{\"id\":1,\"answer\":\"$90\",\"quote\":\"The fine for a late book is $90.\"}]");
        replies.add("[{\"id\":1,\"answer\":\"$2 per day\",\"quote\":\"The fine for a late book is $2 per day.\"}]");
        Map<?, ?> again = (Map<?, ?>) ask("What is the fine for a late book?", DOC).get("again");
        assertEquals("$2 per day", again.get("answer"));
        assertEquals(2, prompts.size());
    }

    @Test
    void badInputGivesAMessageAndNoCall() {
        assertTrue(ask("", DOC).containsKey("error"));
        assertTrue(ask("Why?", " ").containsKey("error"));
        assertTrue(ask("Why?", "a".repeat(LiveAsk.MAX_CHARS + 1)).get("error").toString().contains("too long"));
        assertEquals("This document is too long for this AI. Try up to about 40 pages.", ask("Why?", "a".repeat(200_000)).get("error"));
        assertTrue(live.ask("ollama:other", "", "Why?", DOC).get("error").toString().contains("not available"));
        assertTrue(live.ask("gemini", "", "Why?", DOC).containsKey("error"), "the free-tier switch is off");
        assertTrue(prompts.isEmpty());
    }

    @Test
    void replyThatIsNotJsonIsNoAnswer() {
        replies.add("I am not sure.");
        replies.add("Sorry.");
        assertEquals("", ask("What is the fine for a late book?", DOC).get("answer"));
    }

    @Test
    void picksThePromptLanguage() {
        assertEquals(Lang.HI, LiveAsk.language("", "\u0905\u0924\u093f\u0925\u093f \u0924\u0940\u0928 \u0930\u093e\u0924 \u0930\u0941\u0915 \u0938\u0915\u0924\u0947 \u0939\u0948\u0902"));
        assertEquals(Lang.EN, LiveAsk.language("", DOC));
        assertEquals(Lang.HI_LATN, LiveAsk.language("hi-Latn", DOC));
        assertEquals(Lang.EN, LiveAsk.language("xx", DOC));
    }

    @Test
    void shortAndMiddleDocumentsShareOneModelLoad() {
        int answer = 2048;                                     // maxOutputTokens in config.jsonc
        assertEquals(8192, LiveAsk.context(0, answer));
        assertEquals(8192, LiveAsk.context(1000, answer));     // 2 pages
        assertEquals(8192, LiveAsk.context(4300, answer));     // 6 pages in English
        assertEquals(16384, LiveAsk.context(6000, answer));    // 6 pages in Hindi: more tokens for the same text
        assertEquals(32768, LiveAsk.context(16000, answer));   // 20 pages
        assertEquals(32768, LiveAsk.context(90000, answer));   // never more than this
    }
}
