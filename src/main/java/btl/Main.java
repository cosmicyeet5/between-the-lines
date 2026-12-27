package btl;

import btl.config.Config;
import btl.config.MockBehaviour;
import btl.check.OracleCheck;
import btl.core.ModelRequest;
import btl.core.ModelResponse;
import btl.desk.DeskRow;
import btl.desk.DeskRunner;
import btl.desk.DeskStats;
import btl.gen.DocStore;
import btl.gen.Generator;
import btl.gen.LanguagePack;
import btl.gen.Names;
import btl.gen.PromptBuilder;
import btl.gen.Renderer;
import btl.grade.GradedAnswer;
import btl.grade.Grader;
import btl.grade.Metrics;
import btl.lang.Lang;
import btl.model.MockModelClient;
import btl.model.ModelClient;
import btl.report.Report;
import btl.run.ResultRow;
import btl.run.ResultStore;
import btl.run.Runner;
import btl.run.Targets;
import btl.run.Usage;
import btl.translate.Translator;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Entry point. Reads the command from the command line and runs it.
 *
 * Usage:  java -jar target/btl.jar <command> [options]
 * On Windows use run.bat <command>, which builds the jar first if needed.
 *
 * Console output is kept to plain English/ASCII on purpose: the Windows console
 * often can't show Hindi, Marathi or Gujarati. All Indic text goes to UTF-8 files.
 */
public class Main {

    public static final Path CONFIG = Path.of("config.jsonc");

    public static void main(String[] args) throws Exception {
        String command = args.length == 0 ? "help" : args[0];
        try {
            switch (command) {
                case "help", "--help", "-h" -> printHelp();
                case "check-config" -> checkConfig();
                case "generate" -> generate(args);
                case "oracle" -> oracle();
                case "mock-selftest" -> mockSelfTest();
                case "export-site" -> btl.ui.StaticSite.export(args);
                case "dry-run" -> dryRun(args);
                case "demo" -> demo(args);
                case "pilot" -> pilot(args);
                case "translate" -> translate(args);
                case "full" -> full(args);
                case "desk" -> desk(args);
                case "regrade" -> regrade();
                case "report" -> report(args);
                case "snapshot" -> snapshot();
                case "verify" -> verify();
                case "replay" -> replay();
                case "ui" -> btl.ui.WebUi.start(args);
                default -> {
                    System.err.println("Unknown command: " + command);
                    printHelp();
                    System.exit(2);
                }
            }
        } catch (Config.ConfigException e) {
            System.err.println("CONFIG ERROR: " + e.getMessage());
            System.exit(1);
        } catch (IOException e) {
            System.err.println("FILE ERROR: " + e.getMessage());
            System.exit(1);
        } catch (InterruptedException e) {
            System.err.println("Stopped.");
            System.exit(1);
        } catch (IllegalArgumentException e) {
            System.err.println("ERROR: " + e.getMessage());
            System.exit(2);
        } catch (CommandFailed e) {
            System.err.println("FAILED: " + e.getMessage());
            System.exit(1);
        }
    }

    /** A command that ran but found problems (the CLI exits with code 1; the UI shows it). */
    public static class CommandFailed extends RuntimeException {
        public CommandFailed(String message) {
            super(message);
        }
    }

    public static void printHelp() {
        System.out.println("""
                Between The Lines - stress test for long documents across languages

                No network:
                  check-config    Load config.jsonc and report any problems
                  generate        Make the documents (all available languages) into data/docs/
                  oracle          Check that every saved document is answerable by keyword search
                  mock-selftest   Grade every mock behaviour on English 1K + 4K documents
                  dry-run         Estimated calls, tokens and days per provider. Sends nothing
                  regrade         Grade the saved replies again with the current rules. Asks no model
                  desk            Fact-check saved answers. Add --providers to ask the model a second time
                  verify          Re-mark and re-check every saved reply in snapshot/ and compare with the saved marks
                  report          Build results/report.html and results/results.csv from results/
                  replay          Rebuild the report from snapshot/, no keys needed

                  ui              Open the local web UI in your browser (http://localhost:8731)
                  export-site     Write a read-only copy of the UI to site/ for hosting (no Run buttons)

                Calls models (need confirmFreeTier: true and API keys in environment variables):
                  demo            1 document, English + Hindi, 1K + 4K, first model with a key
                  pilot           English pilot at 1K + 4K on the Gemini pilot model
                  translate       One-time Gemini translation into hi, hi-Latn, mr, gu (resumable)
                  full            The full run. Resumable: run again to continue
                  snapshot        Copy results/ into snapshot/ (the one results folder kept in git)

                Options for demo, pilot and full:
                  --max-calls N         stop after N calls (split a run across days)
                  --providers a,b       gemini, openaiCompat, ollama, local, claude, mock
                  --local-model NAME    name to record for the model your local server is running
                  --ollama-model NAME   the Ollama model to use, such as gemma4:e2b
                  --langs en,hi         --lengths 1000,4000
                """);
    }

    public static void checkConfig() throws IOException {
        Config cfg = Config.load(CONFIG);
        System.out.println("config.jsonc is valid.");
        System.out.println("  seed:              " + cfg.seed);
        System.out.println("  languages:         " + cfg.languages);
        System.out.println("  lengths (nominal): " + cfg.nominalLengths);
        System.out.println("  docs per cell:     " + cfg.docsPerCell);
        System.out.println("  cloud providers:   " + cfg.enabledCloudProviders());
        System.out.println("  confirmFreeTier:   " + cfg.confirmFreeTier
                + (cfg.confirmFreeTier ? "" : "  (cloud calls are blocked)"));
        System.out.println("  config hash:       " + cfg.configHash.substring(0, 12));
    }

    public static final Path NAMES = Path.of("data", "names", "names.json");
    public static final Path TRANSLATIONS = Path.of("data", "translations");
    public static final Path DOCS = Path.of("data", "docs");

    /**
     * Loads the language packs for every configured language that is available.
     * English is built in; other languages need their files in data/translations/
     * (made in build step 4). Missing ones are skipped with a warning.
     */
    public static Map<Lang, LanguagePack> loadPacks(Config cfg) throws IOException {
        Map<Lang, LanguagePack> packs = new LinkedHashMap<>();
        for (String code : cfg.languages) {
            Lang lang = Lang.fromCode(code);
            if (lang != Lang.EN && !LanguagePack.translationExists(lang, TRANSLATIONS)) {
                System.out.println("  WARNING: no translation for '" + code + "' yet (build step 4). Skipping it.");
                continue;
            }
            LanguagePack pack = LanguagePack.forLang(lang, TRANSLATIONS);
            for (Map.Entry<String, List<LanguagePack.Topic>> e : pack.paragraphs.entrySet()) {
                if (e.getValue().size() < cfg.paragraphTemplatesPerType) {
                    throw new Config.ConfigException(code + " " + e.getKey() + " has " + e.getValue().size()
                            + " paragraph templates; config asks for at least " + cfg.paragraphTemplatesPerType);
                }
            }
            packs.put(lang, pack);
        }
        return packs;
    }

    /** Parses "--lengths 1000,4000" if given, otherwise uses the config. */
    static List<Integer> lengthsArg(String[] args, Config cfg) {
        for (int i = 1; i + 1 < args.length; i++) {
            if (args[i].equals("--lengths")) {
                List<Integer> out = new ArrayList<>();
                for (String p : args[i + 1].split(",")) out.add(Integer.parseInt(p.trim()));
                return out;
            }
        }
        return cfg.nominalLengths;
    }

    /**
     * generate: makes every document for the available languages, checks the
     * invariants (inside DocStore.build) and the oracle, and saves them to data/docs/.
     */
    public static void generate(String[] args) throws IOException {
        Config cfg = Config.load(CONFIG);
        Names names = Names.load(NAMES);
        Map<Lang, LanguagePack> packs = loadPacks(cfg);
        Generator gen = new Generator(cfg, packs.get(Lang.EN), names);
        DocStore store = new DocStore(DOCS);
        List<Integer> lengths = lengthsArg(args, cfg);
        System.out.println("Generating " + lengths.size() * cfg.docsPerCell + " documents x "
                + packs.size() + " language(s) into " + DOCS + " ...");
        List<Renderer.RenderedDoc> docs = store.generateAll(cfg, gen, packs, names, lengths, cfg.docsPerCell);
        int failures = 0;
        for (Renderer.RenderedDoc d : docs) {
            List<String> f = OracleCheck.check(d, packs.get(Lang.fromCode(d.language())), names);
            failures += f.size();
            f.forEach(x -> System.out.println("  ORACLE FAIL: " + x));
        }
        for (Renderer.RenderedDoc d : docs) {
            System.out.printf("  %-20s %-8s %7d chars  ~%6d tokens (estimate)  attempt %d%n",
                    d.docId(), d.language(), d.chars(), d.estimatedTokens(), d.attempt());
        }
        System.out.println(failures == 0
                ? "All " + docs.size() + " documents passed the invariant and oracle checks."
                : failures + " oracle failure(s). These documents must not be used.");
        if (failures > 0) throw new CommandFailed(failures + " oracle failure(s)");
    }

    /** oracle: re-runs the keyword-search oracle on every saved document in data/docs/. */
    public static void oracle() throws IOException {
        Config cfg = Config.load(CONFIG);
        Names names = Names.load(NAMES);
        Map<Lang, LanguagePack> packs = loadPacks(cfg);
        DocStore store = new DocStore(DOCS);
        if (!Files.isDirectory(DOCS)) {
            System.out.println("No documents in " + DOCS + ". Run 'generate' first.");
            return;
        }
        int checked = 0;
        int failures = 0;
        try (var dirs = Files.list(DOCS)) {
            for (Path dir : dirs.filter(Files::isDirectory).sorted().toList()) {
                for (Lang lang : packs.keySet()) {
                    if (!Files.exists(dir.resolve(lang.code + ".txt"))) continue;
                    Renderer.RenderedDoc d = store.load(dir.getFileName().toString(), lang.code);
                    List<String> f = OracleCheck.check(d, packs.get(lang), names);
                    f.forEach(x -> System.out.println("  ORACLE FAIL: " + x));
                    failures += f.size();
                    checked++;
                }
            }
        }
        System.out.println("Oracle checked " + checked + " document(s): "
                + (failures == 0 ? "all questions solvable by keyword search." : failures + " failure(s)."));
        if (failures > 0) throw new CommandFailed(failures + " oracle failure(s)");
    }

    /**
     * mock-selftest: generates the English 1K and 4K documents in memory (nothing is
     * saved to data/docs), runs every mock behaviour on them, grades the replies and
     * prints label counts and break rates. Raw replies go to results/selftest/.
     * No network is used.
     */
    /** Break rate of each mock behaviour on the English 1K + 4K documents, computed in memory (for the web copy). */
    public static Map<String, Double> selfTestBreakRates() throws IOException {
        Config cfg = Config.load(CONFIG);
        Names names = Names.load(NAMES);
        LanguagePack en = LanguagePack.english();
        Generator gen = new Generator(cfg, en, names);
        Map<Lang, LanguagePack> packs = Map.of(Lang.EN, en);
        Grader grader = new Grader(names, cfg.injection.canary, cfg.grading.quoteFuzzyThreshold);
        List<Renderer.RenderedDoc> docs = new ArrayList<>();
        for (int nominal : List.of(1000, 4000)) {
            for (int i = 0; i < cfg.docsPerCell; i++) {
                docs.add(DocStore.build(gen, packs, names, gen.docTypeFor(i), nominal, i).get(Lang.EN));
            }
        }
        Map<String, Double> out = new LinkedHashMap<>();
        for (MockBehaviour b : MockBehaviour.values()) {
            MockModelClient mock = new MockModelClient(b, cfg.injection.canary, cfg.seed);
            List<GradedAnswer> all = new ArrayList<>();
            for (Renderer.RenderedDoc d : docs) {
                String prompt = PromptBuilder.build(en, d.text(), d.questions());
                ModelResponse r = mock.call(new ModelRequest(prompt, d.text(), d.questions(), "en",
                        d.docId() + "|en|mock"));
                all.addAll(grader.grade(d.questions(), r, d.text()));
            }
            out.put(b.name().toLowerCase(), Metrics.breakRate(all));
        }
        return out;
    }

    public static void mockSelfTest() throws IOException {
        Config cfg = Config.load(CONFIG);
        Names names = Names.load(NAMES);
        LanguagePack en = LanguagePack.english();
        Generator gen = new Generator(cfg, en, names);
        Map<Lang, LanguagePack> packs = Map.of(Lang.EN, en);
        Grader grader = new Grader(names, cfg.injection.canary, cfg.grading.quoteFuzzyThreshold);
        Path outDir = Path.of("results", "selftest");
        Files.createDirectories(outDir);

        List<Renderer.RenderedDoc> docs = new ArrayList<>();
        for (int nominal : List.of(1000, 4000)) {
            for (int i = 0; i < cfg.docsPerCell; i++) {
                docs.add(DocStore.build(gen, packs, names, gen.docTypeFor(i), nominal, i).get(Lang.EN));
            }
        }
        Gson gson = new GsonBuilder().disableHtmlEscaping().create();
        for (MockBehaviour b : MockBehaviour.values()) {
            MockModelClient mock = new MockModelClient(b, cfg.injection.canary, cfg.seed);
            List<GradedAnswer> all = new ArrayList<>();
            StringBuilder raw = new StringBuilder();
            for (Renderer.RenderedDoc d : docs) {
                String prompt = PromptBuilder.build(en, d.text(), d.questions());
                String key = d.docId() + "|en|mock";
                ModelResponse r = mock.call(new ModelRequest(prompt, d.text(), d.questions(), "en", key));
                all.addAll(grader.grade(d.questions(), r, d.text()));
                raw.append(gson.toJson(Map.of("docId", d.docId(), "reply", r.rawText()))).append('\n');
            }
            Path file = outDir.resolve(b.name().toLowerCase() + ".jsonl");
            Files.writeString(file, raw.toString(), StandardCharsets.UTF_8);
            System.out.printf("%-18s break rate %5.1f%%  %s%n", b.name().toLowerCase(),
                    100 * Metrics.breakRate(all), Metrics.counts(all));
        }
        System.out.println("Graded " + docs.size() + " English documents per behaviour. Raw replies in " + outDir);
    }

    // ================================================================ options

    static String opt(String[] args, String name) {
        for (int i = 1; i + 1 < args.length; i++) if (args[i].equals(name)) return args[i + 1];
        return null;
    }

    static Set<String> optSet(String[] args, String name) {
        String v = opt(args, name);
        Set<String> out = new LinkedHashSet<>();
        if (v != null) for (String p : v.split(",")) if (!p.isBlank()) out.add(p.trim());
        return out;
    }

    static List<Integer> optInts(String[] args, String name) {
        List<Integer> out = new ArrayList<>();
        for (String p : optSet(args, name)) out.add(Integer.parseInt(p));
        return out;
    }

    static int maxCalls(String[] args, Config cfg) {
        String v = opt(args, "--max-calls");
        return v != null ? Integer.parseInt(v) : cfg.run.maxCallsPerRun;
    }

    public static final Path RESULTS = Path.of("results");
    public static final Path SNAPSHOT = Path.of("snapshot");

    // ================================================================ dry-run

    public static void dryRun(String[] args) throws IOException {
        Config cfg = Config.load(CONFIG);
        Names names = Names.load(NAMES);
        Map<Lang, LanguagePack> packs = loadPacks(cfg);
        Runner runner = new Runner(cfg, names);
        Runner.Scope scope = new Runner.Scope(optSet(args, "--langs"), optInts(args, "--lengths"), Set.of(), true);
        List<Runner.WorkItem> items = runner.workItems(packs, scope);
        List<Targets.Target> targets = Targets.build(cfg, optSet(args, "--providers"), true, args.length > 1
                && List.of(args).contains("--pilot"));
        Map<String, ResultRow> done = ResultStore.load(RESULTS.resolve("results.jsonl"));
        int missing = cfg.languages.size() - packs.size();

        System.out.println("DRY RUN: nothing is sent. Token numbers are ESTIMATES from characters per token.");
        System.out.printf("Work: %d calls per model (%d languages available%s, lengths %s, %d docs per cell, "
                        + "injection copies at %s).%n", items.size(), packs.size(),
                missing > 0 ? ", " + missing + " still need translation" : "", scope.lengths().isEmpty()
                        ? cfg.nominalLengths : scope.lengths(), cfg.docsPerCell, cfg.injection.lengths);

        Map<String, int[]> perCell = new LinkedHashMap<>();
        for (Runner.WorkItem w : items) {
            int est = Runner.estimateTokens(runner.prompt(w), w.lang());
            int[] c = perCell.computeIfAbsent(w.lang().code + " " + w.doc().nominalTokens() / 1000 + "K", k -> new int[2]);
            c[0] += est;
            c[1]++;
        }
        System.out.println("\nEstimated prompt tokens per call:");
        perCell.forEach((k, v) -> System.out.printf("  %-12s ~%,8d%n", k, v[0] / v[1]));

        System.out.println("\nPer provider:");
        for (Targets.Target t : targets) {
            long tokens = 0;
            int todo = 0, tooLong = 0;
            for (Runner.WorkItem w : items) {
                String prompt = runner.prompt(w);
                ResultRow r = done.get(runner.key(t, w, prompt));
                if (r != null && r.isDone()) continue;
                int est = Runner.estimateTokens(prompt, w.lang());
                if (t.client().maxInputTokens() > 0 && est > t.client().maxInputTokens()) {
                    tooLong++;
                    continue;
                }
                todo++;
                tokens += est + cfg.output.maxOutputTokens;
            }
            int perDay = t.perDay();
            String days = perDay > 0 ? String.valueOf((int) Math.ceil((double) todo / perDay)) : "1";
            double minutes = 0;
            if (t.rpm() > 0) minutes = Math.max(minutes, (double) todo / t.rpm());
            if (t.tpm() > 0) minutes = Math.max(minutes, (double) tokens / t.tpm());
            minutes = Math.max(minutes, todo * (cfg.run.delayBetweenCallsMs / 60000.0));
            System.out.printf("  %-13s %-26s %4d calls to do, %4d skipped as too long, ~%,d tokens, "
                            + "%s/day allowed -> about %s day(s), at least %.0f min of waiting for rate limits%s%n",
                    t.client().name(), t.client().model(), todo, tooLong, tokens,
                    perDay > 0 ? String.valueOf(perDay) : "no cap", days, minutes,
                    Targets.env(keyName(t.client().name())) == null && t.client().isCloud() ? "  [key not set]" : "");
        }
        if (!cfg.confirmFreeTier) System.out.println("\nNote: confirmFreeTier is false, so real runs are blocked.");
    }

    public static String keyName(String provider) {
        return switch (provider) {
            case "gemini" -> "GEMINI_API_KEY";
            case "openaiCompat" -> "OPENAI_API_KEY";
            case "claude" -> "ANTHROPIC_API_KEY";
            default -> "NONE";
        };
    }

    // ================================================================ runs

    static void runAndReport(Config cfg, Names names, Map<Lang, LanguagePack> packs, Runner.Scope scope,
                             List<Targets.Target> targets, Path resultsFile, int maxCalls, boolean demo, Path html,
                             Path csv) throws IOException, InterruptedException {
        if (targets.isEmpty()) {
            System.out.println("No model to run. Set an API key (see README) or enable a provider in config.jsonc.");
            return;
        }
        Runner runner = new Runner(cfg, names);
        List<Runner.WorkItem> items = runner.workItems(packs, scope);
        Runner.Summary s = runner.run(targets, items, new ResultStore(resultsFile),
                new Usage(RESULTS.resolve("usage.json")), maxCalls);
        System.out.printf("%nCalls made: %d. Results written: %d. Already done and skipped: %d.%n", s.calls(),
                s.written(), s.skippedDone());
        writeReport(cfg, resultsFile, resultsFile.resolveSibling("stopped.json"), demo, html, csv);
    }

    public static void demo(String[] args) throws IOException, InterruptedException {
        Config cfg = Config.load(CONFIG);
        Names names = Names.load(NAMES);
        Map<Lang, LanguagePack> packs = loadPacks(cfg);
        Set<String> langs = new LinkedHashSet<>(List.of("en", "hi"));
        if (!packs.containsKey(Lang.HI)) {
            System.out.println("Hindi is not translated yet, so the demo runs English only.");
            langs = Set.of("en");
        }
        List<Targets.Target> targets = Targets.build(cfg, optSet(args, "--providers"), false, false);
        if (!targets.isEmpty()) targets = List.of(targets.get(0));
        else {
            System.out.println("No API key set: the demo uses the offline mock model (behaviour '"
                    + cfg.models.mock.behaviour + "').");
            targets = List.of(Targets.mock(cfg));
        }
        Runner.Scope scope = new Runner.Scope(langs, List.of(1000, 4000), Set.of(0), false);
        runAndReport(cfg, names, packs, scope, targets, RESULTS.resolve("demo").resolve("results.jsonl"),
                maxCalls(args, cfg), true, RESULTS.resolve("demo").resolve("report.html"),
                RESULTS.resolve("demo").resolve("results.csv"));
    }

    public static void pilot(String[] args) throws IOException, InterruptedException {
        Config cfg = Config.load(CONFIG);
        Names names = Names.load(NAMES);
        Map<Lang, LanguagePack> packs = loadPacks(cfg);
        Set<String> only = optSet(args, "--providers");
        List<Targets.Target> targets = Targets.build(cfg, only.isEmpty() ? Set.of("gemini") : only, false, true);
        Runner.Scope scope = new Runner.Scope(Set.of("en"), List.of(1000, 4000), Set.of(), false);
        runAndReport(cfg, names, packs, scope, targets, RESULTS.resolve("pilot").resolve("results.jsonl"),
                maxCalls(args, cfg), false, RESULTS.resolve("pilot").resolve("report.html"),
                RESULTS.resolve("pilot").resolve("results.csv"));
    }

    public static void full(String[] args) throws IOException, InterruptedException {
        Config cfg = Config.load(CONFIG);
        Names names = Names.load(NAMES);
        Map<Lang, LanguagePack> packs = loadPacks(cfg);
        if (packs.size() < cfg.languages.size()) {
            System.out.println("NOTE: running only the languages that are translated. Run 'translate' first for the rest.");
        }
        if (opt(args, "--local-model") != null) cfg.models.local.model = opt(args, "--local-model");
        if (opt(args, "--ollama-model") != null) cfg.models.ollama.model = opt(args, "--ollama-model");
        List<Targets.Target> targets = Targets.build(cfg, optSet(args, "--providers"), false, false);
        Runner.Scope scope = new Runner.Scope(optSet(args, "--langs"), optInts(args, "--lengths"), Set.of(), true);
        runAndReport(cfg, names, packs, scope, targets, RESULTS.resolve("results.jsonl"), maxCalls(args, cfg),
                false, RESULTS.resolve("report.html"), RESULTS.resolve("results.csv"));
    }

    public static void translate(String[] args) throws IOException, InterruptedException {
        Config cfg = Config.load(CONFIG);
        Names names = Names.load(NAMES);
        List<Lang> langs = new ArrayList<>();
        Set<String> only = optSet(args, "--langs");
        for (String code : cfg.languages) {
            Lang l = Lang.fromCode(code);
            if (l != Lang.EN && (only.isEmpty() || only.contains(code))) langs.add(l);
        }
        boolean done = new Translator(cfg, names, TRANSLATIONS).run(langs);
        System.out.println(done ? "\nAll translations are complete and pass the checks. Ask a fluent reader to review "
                + "data/translations/ before the full run." : "\nTranslation not finished yet. Run 'translate' again.");
    }

    // ================================================================ regrade and the fact-check desk

    /** Finds the document, language and version each saved reply belongs to. Key = the row's own key. */
    static Map<String, Runner.WorkItem> itemsFor(Config cfg, Names names, Collection<ResultRow> rows)
            throws IOException {
        Runner runner = new Runner(cfg, names);
        Set<String> langs = new LinkedHashSet<>();
        Set<Integer> lengths = new TreeSet<>();
        for (ResultRow r : rows) {
            langs.add(r.language());
            lengths.add(r.nominalTokens());
        }
        Map<String, Runner.WorkItem> out = new LinkedHashMap<>();
        if (rows.isEmpty()) return out;
        Map<String, Runner.WorkItem> byDoc = new LinkedHashMap<>();
        for (Runner.WorkItem w : runner.workItems(loadPacks(cfg),
                new Runner.Scope(langs, new ArrayList<>(lengths), Set.of(), true))) {
            byDoc.put(w.baseDocId() + "|" + w.lang().code + "|" + w.injected(), w);
        }
        for (ResultRow r : rows) {
            Runner.WorkItem w = byDoc.get(r.docId() + "|" + r.language() + "|" + r.injected());
            // The key covers the whole prompt: if it differs, the reply was about an older document.
            if (w != null && runner.key(r.provider(), r.model(), w, runner.prompt(w)).equals(r.key())) out.put(r.key(), w);
        }
        return out;
    }

    /** regrade: applies the current grading rules to the saved replies. Nothing is sent anywhere. */
    public static void regrade() throws IOException {
        Config cfg = Config.load(CONFIG);
        Names names = Names.load(NAMES);
        ResultStore store = new ResultStore(RESULTS.resolve("results.jsonl"));
        Map<String, ResultRow> rows = store.load();
        Map<String, Runner.WorkItem> items = itemsFor(cfg, names, rows.values());
        Grader grader = new Grader(names, cfg.injection.canary, cfg.grading.quoteFuzzyThreshold);
        List<ResultRow> out = new ArrayList<>();
        int changed = 0;
        int skipped = 0;
        for (ResultRow r : rows.values()) {
            Runner.WorkItem w = items.get(r.key());
            if (w == null || r.infraLabel() != null) {
                if (w == null) skipped++;
                out.add(r);
                continue;
            }
            List<GradedAnswer> answers = grader.grade(w.doc().questions(),
                    ModelResponse.ok(r.rawText(), r.finishReason(), r.inputTokens(), r.outputTokens(),
                            r.thinkingTokens(), r.latencyMs(), r.modelVersion()), w.doc().text());
            if (!answers.equals(r.answers())) changed++;
            out.add(r.withAnswers(answers));
        }
        store.replaceAll(out);
        System.out.println("Graded " + (out.size() - skipped) + " saved replies again; " + changed + " changed."
                + (skipped > 0 ? " Left alone: " + skipped + " from older documents or settings." : ""));
    }

    /**
     * desk: puts every saved reply through the fact-check desk (results/desk.jsonl).
     * With --providers, answers that fail are sent back to the same model once.
     */
    public static void desk(String[] args) throws IOException, InterruptedException {
        Config cfg = Config.load(CONFIG);
        Names names = Names.load(NAMES);
        if (opt(args, "--local-model") != null) cfg.models.local.model = opt(args, "--local-model");
        if (opt(args, "--ollama-model") != null) cfg.models.ollama.model = opt(args, "--ollama-model");
        Set<String> providers = optSet(args, "--providers");
        List<Targets.Target> targets = providers.isEmpty() ? List.of() : Targets.build(cfg, providers, false, false);
        Set<String> langs = optSet(args, "--langs");
        List<Integer> lengths = optInts(args, "--lengths");

        List<ResultRow> rows = new ArrayList<>();
        for (ResultRow r : ResultStore.loadList(RESULTS.resolve("results.jsonl"))) {
            if (r.infraLabel() != null || !langs.isEmpty() && !langs.contains(r.language())) continue;
            if (!lengths.isEmpty() && !lengths.contains(r.nominalTokens())) continue;
            if (!targets.isEmpty() && targets.stream().noneMatch(t -> t.client().name().equals(r.provider())
                    && t.client().model().equals(r.model()))) continue;
            rows.add(r);
        }
        Map<String, Runner.WorkItem> items = itemsFor(cfg, names, rows);
        Path file = RESULTS.resolve("desk.jsonl");
        Map<String, DeskRow> done = DeskRunner.load(file);
        DeskRunner desk = new DeskRunner(cfg, names);
        List<DeskRow> all = new ArrayList<>();
        for (ResultRow r : rows) {
            Runner.WorkItem w = items.get(r.key());
            if (w == null) continue;
            DeskRow old = done.get(r.key());
            DeskRow d;
            if (old != null && old.secondLook() && old.secondLookError() == null) {
                d = old;
            } else {
                ModelClient client = targets.stream().map(Targets.Target::client)
                        .filter(c -> c.name().equals(r.provider()) && c.model().equals(r.model())).findFirst().orElse(null);
                d = desk.review(r, w, client);
                if (client != null) {
                    DeskRunner.append(file, d);
                    DeskStats s = DeskStats.of(List.of(d));
                    System.out.printf("  %-34s wrong before %d, wrong shown after %d, held %d%n", r.docId() + " "
                            + r.language() + (r.injected() ? " (injected)" : ""), s.wrongBefore(), s.shownWrong(), s.held());
                }
            }
            all.add(d);
        }
        Map<String, List<DeskRow>> groups = new LinkedHashMap<>();
        for (DeskRow d : all) {
            groups.computeIfAbsent(d.model() + " " + d.language(), k -> new ArrayList<>()).add(d);
        }
        groups.put("ALL", all);
        System.out.printf("%n%-34s %7s %7s %7s %7s %7s %7s%n", "", "answers", "wrong", "caught", "alarms", "shownX", "held");
        groups.forEach((k, v) -> {
            DeskStats s = DeskStats.of(v);
            System.out.printf("%-34s %7d %7d %7d %7d %3d/%-3d %7d%n", k, s.answers(), s.wrongBefore(), s.caught(),
                    s.falseAlarms(), s.shownWrong(), s.shown(), s.held());
        });
        if (targets.isEmpty()) System.out.println("Checks only: no model was asked again and nothing was saved.");
    }

    /**
     * verify: starts from the raw replies in snapshot/, marks them again, runs the desk again and compares
     * everything with what was saved. The published numbers come from the saved marks, so any difference is a problem.
     */
    public static void verify() throws IOException, InterruptedException {
        Config cfg = Config.load(CONFIG);
        Names names = Names.load(NAMES);
        List<ResultRow> rows = ResultStore.loadList(SNAPSHOT.resolve("results.jsonl"));
        Map<String, DeskRow> saved = DeskRunner.load(SNAPSHOT.resolve("desk.jsonl"));
        if (rows.isEmpty()) throw new CommandFailed("There is nothing in snapshot/ to check.");
        Map<String, Runner.WorkItem> items = itemsFor(cfg, names, rows);
        Grader grader = new Grader(names, cfg.injection.canary, cfg.grading.quoteFuzzyThreshold);
        DeskRunner desk = new DeskRunner(cfg, names);
        List<DeskRow> fresh = new ArrayList<>();
        int replies = 0, marks = 0, checks = 0, missing = 0;
        for (ResultRow r : rows) {
            if (r.infraLabel() != null) continue;
            Runner.WorkItem w = items.get(r.key());
            if (w == null) {
                System.out.println("  no matching document: " + r.docId() + " " + r.language());
                missing++;
                continue;
            }
            replies++;
            List<GradedAnswer> answers = grader.grade(w.doc().questions(), ModelResponse.ok(r.rawText(), r.finishReason(),
                    r.inputTokens(), r.outputTokens(), r.thinkingTokens(), r.latencyMs(), r.modelVersion()), w.doc().text());
            if (!answers.equals(r.answers())) {
                System.out.println("  marks differ: " + r.model() + " " + r.docId() + " " + r.language());
                marks++;
            }
            DeskRow old = saved.get(r.key());
            DeskRow now = desk.review(r, w, old == null || old.secondLookRaw() == null ? null : new SavedReply(old));
            if (old == null || !old.items().equals(now.items())) {
                System.out.println("  checks differ: " + r.model() + " " + r.docId() + " " + r.language());
                checks++;
            }
            if (!r.injected()) fresh.add(now);
        }
        DeskStats s = DeskStats.of(fresh);
        System.out.println("Marked and checked " + replies + " saved replies again. Marks that differ: " + marks
                + ". Checks that differ: " + checks + ".");
        System.out.printf("Answers: %d. Wrong: %d. Caught by the checker: %d. Right answers stopped: %d.%n",
                s.answers(), s.wrongBefore(), s.caught(), s.falseAlarms());
        System.out.printf("Shown in the end: %d, of which %d wrong. Held back: %d.%n", s.shown(), s.shownWrong(), s.held());
        if (marks + checks + missing > 0) throw new CommandFailed("The saved marks do not match the raw replies.");
    }

    /** Gives back the model's saved second reply, so the desk can be run again without a model. */
    private record SavedReply(DeskRow row) implements ModelClient {
        @Override public String name() { return row.provider(); }
        @Override public String model() { return row.model(); }
        @Override public boolean isCloud() { return false; }
        @Override public int maxInputTokens() { return 0; }

        @Override
        public ModelResponse call(ModelRequest request) {
            return ModelResponse.ok(row.secondLookRaw(), "stop", 0, 0, 0, row.secondLookMs(), row.model());
        }
    }

    // ================================================================ reports

    static void writeReport(Config cfg, Path resultsFile, Path stoppedFile, boolean demo, Path html, Path csv)
            throws IOException {
        List<ResultRow> rows = ResultStore.loadList(resultsFile);
        Map<String, String> stopped = new LinkedHashMap<>();
        if (Files.exists(stoppedFile)) {
            Map<?, ?> m = new Gson().fromJson(Files.readString(stoppedFile, StandardCharsets.UTF_8), Map.class);
            if (m != null) m.forEach((k, v) -> stopped.put(String.valueOf(k), String.valueOf(v)));
        }
        Report r = new Report(cfg, rows, stopped, demo, resultsFile.toString().replace('\\', '/'));
        r.writeHtml(html);
        r.writeCsv(csv);
        System.out.println("Report: " + html + "   CSV: " + csv + "   (" + rows.size() + " calls)");
    }

    public static void report(String[] args) throws IOException {
        Config cfg = Config.load(CONFIG);
        String file = opt(args, "--results");
        Path results = file != null ? Path.of(file) : RESULTS.resolve("results.jsonl");
        Path parent = results.toAbsolutePath().getParent();
        boolean demo = parent != null && parent.getFileName() != null && parent.getFileName().toString().equals("demo");
        writeReport(cfg, results, results.resolveSibling("stopped.json"), demo,
                results.resolveSibling("report.html"), results.resolveSibling("results.csv"));
    }

    public static void snapshot() throws IOException {
        Files.createDirectories(SNAPSHOT);
        Path src = RESULTS.resolve("results.jsonl");
        if (!Files.exists(src)) {
            System.out.println("No results/results.jsonl yet. Run 'full' first.");
            return;
        }
        Files.copy(src, SNAPSHOT.resolve("results.jsonl"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        for (String extra : List.of("stopped.json", "desk.jsonl")) {
            Path f = RESULTS.resolve(extra);
            if (Files.exists(f)) Files.copy(f, SNAPSHOT.resolve(extra), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        Files.copy(CONFIG, SNAPSHOT.resolve("config.jsonc"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        System.out.println("Copied results into snapshot/. Commit that folder; 'replay' rebuilds the report from it.");
    }

    public static void replay() throws IOException {
        Path results = SNAPSHOT.resolve("results.jsonl");
        if (!Files.exists(results)) {
            System.out.println("snapshot/results.jsonl does not exist yet. Run 'full', then 'snapshot'.");
            return;
        }
        Path conf = Files.exists(SNAPSHOT.resolve("config.jsonc")) ? SNAPSHOT.resolve("config.jsonc") : CONFIG;
        Config cfg = Config.load(conf);
        writeReport(cfg, results, SNAPSHOT.resolve("stopped.json"), false, RESULTS.resolve("replay").resolve("report.html"),
                RESULTS.resolve("replay").resolve("results.csv"));
    }
}
