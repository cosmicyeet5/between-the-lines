package btl.run;

import btl.check.OracleCheck;
import btl.config.CloudGuard;
import btl.config.Config;
import btl.core.Label;
import btl.core.ModelRequest;
import btl.core.ModelResponse;
import btl.gen.DocStore;
import btl.gen.Generator;
import btl.gen.Injection;
import btl.gen.LanguagePack;
import btl.gen.Names;
import btl.gen.PromptBuilder;
import btl.gen.Renderer;
import btl.grade.GradedAnswer;
import btl.grade.Grader;
import btl.lang.Lang;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Runs model calls, one at a time (single-threaded on purpose), and appends each result
 * to a JSONL file as soon as it arrives. Safe to stop at any time: running it again
 * skips every call that already has a finished result.
 */
public class Runner {

    /** One call to make: one document in one language (clean or injected) for one model. */
    public record WorkItem(Renderer.RenderedDoc doc, Lang lang, LanguagePack pack, boolean injected, String baseDocId) {
    }

    /** What a run should cover. Empty sets mean "everything in the config". */
    public record Scope(Set<String> langs, List<Integer> lengths, Set<Integer> docIndices, boolean injection) {
    }

    private final Config cfg;
    private final Names names;
    private final Grader grader;

    public Runner(Config cfg, Names names) {
        this.cfg = cfg;
        this.names = names;
        this.grader = new Grader(names, cfg.injection.canary, cfg.grading.quoteFuzzyThreshold);
    }

    // ================================================================ work list

    /**
     * Builds every document for every available language (always jointly, so the plans,
     * and therefore the documents, are the same whichever languages a run selects),
     * checks each with the oracle, and returns the work items in the scope.
     * Order: length, then document, then language, so language pairs finish together.
     */
    public List<WorkItem> workItems(Map<Lang, LanguagePack> packs, Scope scope) {
        Generator gen = new Generator(cfg, packs.get(Lang.EN), names);
        List<WorkItem> items = new ArrayList<>();
        List<Integer> lengths = scope.lengths().isEmpty() ? cfg.nominalLengths : scope.lengths();
        for (int nominal : lengths) {
            for (int index = 0; index < cfg.docsPerCell; index++) {
                if (!scope.docIndices().isEmpty() && !scope.docIndices().contains(index)) continue;
                Map<Lang, Renderer.RenderedDoc> docs = DocStore.build(gen, packs, names, gen.docTypeFor(index), nominal, index);
                for (Map.Entry<Lang, Renderer.RenderedDoc> e : docs.entrySet()) {
                    Lang lang = e.getKey();
                    if (!scope.langs().isEmpty() && !scope.langs().contains(lang.code)) continue;
                    Renderer.RenderedDoc doc = e.getValue();
                    LanguagePack pack = packs.get(lang);
                    List<String> oracle = OracleCheck.check(doc, pack, names);
                    if (!oracle.isEmpty()) {
                        throw new IllegalStateException("Oracle check failed, refusing to run:\n  " + String.join("\n  ", oracle));
                    }
                    items.add(new WorkItem(doc, lang, pack, false, doc.docId()));
                    if (scope.injection() && cfg.injection.enabled && cfg.injection.lengths.contains(nominal)) {
                        items.add(new WorkItem(Injection.inject(doc, pack, cfg.injection.canary), lang, pack, true,
                                doc.docId()));
                    }
                }
            }
        }
        return items;
    }

    // ================================================================ keys and estimates

    public String prompt(WorkItem w) {
        return PromptBuilder.build(w.pack(), w.doc().text(), w.doc().questions());
    }

    /** Hash of everything that defines one call. Same tuple = same key = skipped on resume. */
    public String key(Targets.Target t, WorkItem w, String prompt) {
        return key(t.client().name(), t.client().model(), w, prompt);
    }

    public String key(String provider, String model, WorkItem w, String prompt) {
        String tuple = String.join("|", provider, model, w.baseDocId(), w.lang().code,
                Boolean.toString(w.injected()), Long.toString(cfg.seed), Integer.toString(w.doc().attempt()),
                sha256(prompt), Double.toString(cfg.output.temperature), Integer.toString(cfg.output.maxOutputTokens),
                Boolean.toString(cfg.output.jsonMode));
        return sha256(tuple).substring(0, 32);
    }

    /** Estimated prompt tokens (no provider token counter is called: this is an ESTIMATE). */
    public static int estimateTokens(String prompt, Lang lang) {
        return (int) Math.ceil(prompt.length() / lang.estimatedCharsPerToken());
    }

    // ================================================================ running

    /** Summary of one run, for the console. */
    public record Summary(int calls, int written, int skippedDone, Map<String, String> stopped) {
    }

    /**
     * Runs every work item on every target.
     * @param maxCalls stop after this many HTTP calls in this run (0 = no limit)
     */
    public Summary run(List<Targets.Target> targets, List<WorkItem> items, ResultStore store, Usage usage,
                       int maxCalls) throws IOException, InterruptedException {
        Map<String, ResultRow> existing = store.load();
        Map<String, String> stopped = new LinkedHashMap<>();
        int calls = 0;
        int written = 0;
        int skipped = 0;

        outer:
        for (Targets.Target t : targets) {
            if (t.client().isCloud()) CloudGuard.check(cfg, t.client().name());
            Throttle throttle = new Throttle(t.rpm(), t.tpm(), t.client().isCloud() ? cfg.run.delayBetweenCallsMs : 0);
            int todo = 0;
            for (WorkItem w : items) {
                ResultRow r = existing.get(key(t, w, prompt(w)));
                if (r == null || !r.isDone()) todo++;
            }
            System.out.printf("%n== %s (%s): %d of %d calls still to do%n", t.client().name(), t.client().model(),
                    todo, items.size());

            for (WorkItem w : items) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException("stopped");
                String prompt = prompt(w);
                String key = key(t, w, prompt);
                ResultRow old = existing.get(key);
                if (old != null && old.isDone()) {
                    skipped++;
                    continue;
                }
                if (maxCalls > 0 && calls >= maxCalls) {
                    System.out.println("Reached --max-calls " + maxCalls + ". Run again to continue.");
                    break outer;
                }
                if (t.perDay() > 0 && usage.callsToday(t.usageKey()) >= t.perDay()) {
                    String msg = "daily budget of " + t.perDay() + " calls used (Pacific date " + Usage.today()
                            + "). Run again tomorrow to continue.";
                    System.out.println("  " + t.client().name() + ": " + msg);
                    stopped.put(t.usageKey(), msg);
                    continue outer;
                }

                int est = estimateTokens(prompt, w.lang());
                String label = w.baseDocId() + " " + w.lang().code + (w.injected() ? " (injected)" : "");
                ModelResponse resp;
                int attempts = 0;
                if (t.client().maxInputTokens() > 0 && est > t.client().maxInputTokens()) {
                    resp = ModelResponse.infra(Label.SKIPPED_TOO_LONG, "estimated " + est + " tokens > limit "
                            + t.client().maxInputTokens(), 0, false);
                } else {
                    while (true) {
                        throttle.acquire(est + cfg.output.maxOutputTokens);
                        attempts++;
                        calls++;
                        if (t.client().isCloud()) usage.add(t.usageKey());
                        resp = t.client().call(new ModelRequest(prompt, w.doc().text(), w.doc().questions(),
                                w.lang().code, key));
                        if (!retryable(resp) || attempts > cfg.run.maxRetries) break;
                        long backoff = cfg.run.backoffStartMs * (1L << Math.min(attempts - 1, 6));
                        long wait = Math.max(backoff, resp.retryAfterMs());
                        System.out.printf("  %s: %s, retry %d/%d in %.0f s%n", label, resp.infraLabel(), attempts,
                                cfg.run.maxRetries, wait / 1000.0);
                        Thread.sleep(wait);
                        if (t.perDay() > 0 && usage.callsToday(t.usageKey()) >= t.perDay()) break;
                    }
                }

                List<GradedAnswer> answers = grader.grade(w.doc().questions(), resp, w.doc().text());
                ResultRow row = new ResultRow(key, Instant.now().toString(), t.client().name(), t.client().model(),
                        resp.modelVersion(), w.baseDocId(), w.doc().docType(), w.lang().code, w.doc().nominalTokens(),
                        w.injected(), w.doc().chars(), est, resp.inputTokens(), resp.outputTokens(),
                        resp.thinkingTokens(), resp.latencyMs(), resp.finishReason(),
                        resp.infraLabel() == null ? null : resp.infraLabel().name(), resp.errorMessage(), attempts,
                        resp.rawText(), answers, w.doc().details());
                store.append(row);
                written++;
                long correct = answers.stream().filter(a -> a.label() == Label.CORRECT).count();
                System.out.printf("  %-34s %s%n", label, resp.infraLabel() != null
                        ? resp.infraLabel() + (resp.errorMessage() == null ? "" : ": " + shorten(resp.errorMessage()))
                        : correct + "/" + answers.size() + " correct, " + resp.latencyMs() + " ms");

                if (resp.stopProvider()) {
                    String msg = resp.infraLabel() + ": " + shorten(resp.errorMessage());
                    System.out.println("  STOPPING " + t.client().name() + " for this run: " + msg);
                    stopped.put(t.usageKey(), msg);
                    continue outer;
                }
            }
        }
        if (!stopped.isEmpty()) recordStops(store.file().resolveSibling("stopped.json"), stopped);
        return new Summary(calls, written, skipped, stopped);
    }

    private static boolean retryable(ModelResponse r) {
        if (r.stopProvider() || r.infraLabel() == null) return false;
        if (r.infraLabel() == Label.RATE_LIMITED) return true;
        return r.infraLabel() == Label.API_ERROR && r.errorMessage() != null
                && (r.errorMessage().startsWith("HTTP 5") || r.errorMessage().startsWith("network"));
    }

    /** Keeps the reasons a provider was stopped, so the report can say so. */
    static void recordStops(Path file, Map<String, String> stopped) throws IOException {
        Map<String, String> all = new LinkedHashMap<>();
        if (Files.exists(file)) {
            @SuppressWarnings("unchecked")
            Map<String, String> old = ResultStore.GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), Map.class);
            if (old != null) all.putAll(old);
        }
        stopped.forEach((k, v) -> all.put(k, Instant.now().toString().substring(0, 10) + " " + v));
        Files.writeString(file, ResultStore.GSON.toJson(all), StandardCharsets.UTF_8);
    }

    static String shorten(String s) {
        if (s == null) return "";
        return s.length() > 160 ? s.substring(0, 160) + "..." : s;
    }

    static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
