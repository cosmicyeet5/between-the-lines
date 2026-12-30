package btl.ui;

import btl.config.CloudGuard;
import btl.config.Config;
import btl.core.FactType;
import btl.core.ModelRequest;
import btl.core.ModelResponse;
import btl.core.Position;
import btl.core.Question;
import btl.core.QuestionKind;
import btl.desk.DeskRunner;
import btl.desk.FactCheckDesk;
import btl.gen.LanguagePack;
import btl.gen.PromptBuilder;
import btl.grade.ResponseParser;
import btl.lang.Lang;
import btl.Main;
import btl.model.LocalModels;
import btl.model.LocalServerClient;
import btl.model.ModelClient;
import btl.model.OllamaClient;
import btl.run.Targets;
import btl.run.Usage;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Asks a live AI one question about one document, for the prototype page in "run.bat ui".
 *
 * Same steps as a test run: ask, check, and if the check fails ask once more with only the
 * best-matching passages. The page then shows the checker's verdict on each answer.
 *
 * It offers the models already installed on this computer (Ollama or llama-server). Gemini is
 * offered only if its key is set AND confirmFreeTier is true, and its calls count towards the
 * same daily budget as a test run.
 */
final class LiveAsk {

    /** One AI the page can offer. */
    record Ai(String id, String name) {
    }

    /** About 80 pages. Longer than any small model can read. */
    static final int MAX_CHARS = 250_000;
    private static final int MIN_CONTEXT = 8192;
    private static final int MAX_CONTEXT = 32768;

    /** One question at a time: two would only slow each other down on a laptop. */
    private final ReentrantLock busy = new ReentrantLock();

    /** Read again for every question, so a change to config.jsonc works without a restart. */
    interface Settings {
        Config load() throws IOException;
    }

    private final Settings settings;

    LiveAsk() {
        this(() -> Config.load(Main.CONFIG));
    }

    LiveAsk(Settings settings) {
        this.settings = settings;
    }

    List<Ai> available() throws IOException {
        Config cfg = settings.load();
        List<Ai> out = new ArrayList<>();
        for (String m : LocalModels.ollama(cfg.models.ollama.baseUrl)) out.add(new Ai("ollama:" + m, m + " (on this computer)"));
        for (String m : LocalModels.server(cfg.models.local.baseUrl)) out.add(new Ai("local:" + m, m + " (on this computer)"));
        if (cfg.confirmFreeTier && Targets.env("GEMINI_API_KEY") != null) {
            out.add(new Ai("gemini", cfg.models.gemini.model + " (sends the document to Google)"));
        }
        return out;
    }

    /** Returns what the page needs, or {"error": "..."} in plain words. */
    Map<String, Object> ask(String ai, String langCode, String question, String text) {
        if (question == null || question.isBlank() || text == null || text.isBlank()) {
            return error("Add a document and a question first.");
        }
        if (text.length() > MAX_CHARS) return error("This document is too long. Try up to about 80 pages.");
        if (!busy.tryLock()) return error("The AI is still working on the last question. Try again in a moment.");
        try {
            Config cfg = settings.load();
            Lang lang = language(langCode, text + question);
            LanguagePack pack = LanguagePack.forLang(lang, Main.TRANSLATIONS);
            Question q = new Question(1, QuestionKind.FOUND, FactType.NAME, Position.NONE, "live", question.strip(),
                    null, null, null, null, null);
            String prompt = PromptBuilder.build(pack, text, List.of(q));
            ModelClient client = client(cfg, ai, (int) (prompt.length() / lang.estimatedCharsPerToken()));
            if (client == null) return error("That AI is not available any more. Reload the page.");
            if (client.maxInputTokens() > 0 && prompt.length() / lang.estimatedCharsPerToken() > client.maxInputTokens()) {
                double room = client.maxInputTokens() * lang.estimatedCharsPerToken() - (prompt.length() - text.length());
                return error("This document is too long for this AI. Try up to about " + pages(room) + " pages.");
            }

            ModelResponse r = call(cfg, client, new ModelRequest(prompt, text, List.of(q), lang.code, "live"));
            if (r.infraLabel() != null) return error(plain(r));
            Map<String, Object> out = answer(r);
            long ms = r.latencyMs();
            FactCheckDesk desk = new FactCheckDesk(text);
            if (!desk.check(q.text(), (String) out.get("answer"), (String) out.get("quote")).passed()) {
                String excerpt = String.join("\n\n", desk.passages(q.text(), DeskRunner.PASSAGES));
                if (!excerpt.isEmpty()) {
                    ModelResponse again = call(cfg, client, new ModelRequest(PromptBuilder.build(pack, excerpt, List.of(q)),
                            excerpt, List.of(q), lang.code, "live|desk"));
                    ms += again.latencyMs();
                    if (again.infraLabel() == null) out.put("again", answer(again));
                }
            }
            out.put("model", client.model());
            out.put("ms", ms);
            return out;
        } catch (IOException | RuntimeException e) {
            return error(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        } finally {
            busy.unlock();
        }
    }

    // ================================================================ parts

    /** The same page size as MAX_CHARS above, rounded down to 5 because the token count is an estimate. */
    static int pages(double chars) {
        int n = (int) (chars / (MAX_CHARS / 80));
        return Math.max(1, n > 10 ? n / 5 * 5 : n);
    }

    private static ModelClient client(Config cfg, String ai, int estimatedTokens) throws IOException {
        if (ai == null) return null;
        Config.Output o = cfg.output;
        String name = ai.substring(ai.indexOf(':') + 1);
        if (ai.startsWith("ollama:") && LocalModels.ollama(cfg.models.ollama.baseUrl).contains(name)) {
            return new OllamaClient(cfg.models.ollama.baseUrl, name, o.temperature, o.maxOutputTokens,
                    context(estimatedTokens, o.maxOutputTokens), cfg.seed, o.jsonMode);
        }
        if (ai.startsWith("local:") && LocalModels.server(cfg.models.local.baseUrl).contains(name)) {
            int ctx = cfg.models.local.numCtx > 0 ? cfg.models.local.numCtx : MAX_CONTEXT;
            return new LocalServerClient(cfg.models.local.baseUrl, name, o.temperature, o.maxOutputTokens, ctx, cfg.seed);
        }
        if (ai.equals("gemini")) {
            List<Targets.Target> t = Targets.build(cfg, Set.of("gemini"), false, false);
            return t.isEmpty() ? null : t.get(0).client();
        }
        return null;
    }

    /**
     * Only as much memory as this document needs: room for the prompt, a safety margin and the answer.
     * Ollama loads the model again whenever this number changes, which takes far longer than an answer. So it starts
     * at a size that also holds a 6-page English document, and questions about short and middle ones share one load.
     */
    static int context(int estimatedTokens, int maxOutputTokens) {
        int ctx = MIN_CONTEXT;
        while (ctx < MAX_CONTEXT && ctx < estimatedTokens * 1.4 + maxOutputTokens) ctx *= 2;
        return ctx;
    }

    private static ModelResponse call(Config cfg, ModelClient client, ModelRequest request) throws IOException {
        if (client.isCloud()) {
            CloudGuard.check(cfg, client.name());
            Usage usage = new Usage(Main.RESULTS.resolve("usage.json"));
            String key = client.name() + "/" + client.model();
            int limit = cfg.models.gemini.dailyCallBudget;
            if (limit > 0 && usage.callsToday(key) >= limit) {
                throw new IllegalStateException("Today\u2019s free calls are used up. Try again tomorrow, or use an AI on this computer.");
            }
            usage.add(key);
        }
        return client.call(request);
    }

    private static Map<String, Object> answer(ModelResponse r) {
        String raw = r.rawText() == null ? "" : r.rawText();
        ResponseParser.Parsed parsed = ResponseParser.parse(raw);
        int from = raw.indexOf('{'), to = raw.lastIndexOf('}');
        // With a single question, some models leave out the list brackets.
        if (!parsed.parsed() && from >= 0 && to > from) parsed = ResponseParser.parse("[" + raw.substring(from, to + 1) + "]");
        ResponseParser.Entry e = parsed.entries().get(1);
        if (e == null && !parsed.entries().isEmpty()) e = parsed.entries().values().iterator().next();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("answer", e == null ? "" : e.answer());
        m.put("quote", e == null || e.quote() == null ? "" : e.quote());
        return m;
    }

    /** The page's language if we have a prompt for it; otherwise Hindi for Devanagari text, else English. */
    static Lang language(String code, String sample) {
        if (code != null && !code.isEmpty()) {
            for (Lang l : Lang.values()) if (l.code.equals(code) && WebUi.translated(l)) return l;
        }
        long letters = sample.codePoints().filter(Character::isLetter).count();
        long hindi = sample.codePoints().filter(c -> c >= 0x0900 && c <= 0x097F).count();
        return hindi * 3 > letters && WebUi.translated(Lang.HI) ? Lang.HI : Lang.EN;
    }

    private static String plain(ModelResponse r) {
        return switch (r.infraLabel()) {
            case TRUNCATED -> "This document is too long for this AI, so it may not have read all of it.";
            case RATE_LIMITED -> "This AI has had too many questions. Wait a minute and try again.";
            case BLOCKED -> "This AI refused to answer.";
            default -> "The AI did not reply: " + r.errorMessage();
        };
    }

    private static Map<String, Object> error(String message) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("error", message);
        return m;
    }
}
