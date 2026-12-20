package btl;

import btl.config.Config;
import btl.config.MockBehaviour;
import btl.check.OracleCheck;
import btl.core.ModelRequest;
import btl.core.ModelResponse;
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
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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

    static final Path CONFIG = Path.of("config.jsonc");

    public static void main(String[] args) {
        String command = args.length == 0 ? "help" : args[0];
        try {
            switch (command) {
                case "help", "--help", "-h" -> printHelp();
                case "check-config" -> checkConfig();
                case "generate" -> generate(args);
                case "oracle" -> oracle();
                case "mock-selftest" -> mockSelfTest();
                case "demo", "dry-run", "full", "report", "replay" -> notBuiltYet(command);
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
        }
    }

    static void printHelp() {
        System.out.println("""
                Between The Lines - stress test for long documents across languages

                Commands:
                  check-config    Load config.jsonc and report any problems
                  generate        Make the documents (all available languages) into data/docs/
                                  Optional: --lengths 1000,4000
                  oracle          Check that every saved document is answerable by keyword search
                  mock-selftest   Grade every mock behaviour on English 1K + 4K documents (no network)
                  demo            (build step 3) 1 document, English + Hindi, 1K + 4K
                  dry-run         (build step 3) Estimated calls and tokens per provider per day
                  full            (build step 7) Full resumable run, with --max-calls N
                  report          (build step 7) Build results/report.html and results.csv
                  replay          (build step 7) Rebuild the report from snapshot/, no keys needed
                """);
    }

    static void checkConfig() throws IOException {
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

    static final Path NAMES = Path.of("data", "names", "names.json");
    static final Path TRANSLATIONS = Path.of("data", "translations");
    static final Path DOCS = Path.of("data", "docs");

    /**
     * Loads the language packs for every configured language that is available.
     * English is built in; other languages need their files in data/translations/
     * (made in build step 4). Missing ones are skipped with a warning.
     */
    static Map<Lang, LanguagePack> loadPacks(Config cfg) throws IOException {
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
    static void generate(String[] args) throws IOException {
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
        if (failures > 0) System.exit(1);
    }

    /** oracle: re-runs the keyword-search oracle on every saved document in data/docs/. */
    static void oracle() throws IOException {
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
        if (failures > 0) System.exit(1);
    }

    /**
     * mock-selftest: generates the English 1K and 4K documents in memory (nothing is
     * saved to data/docs), runs every mock behaviour on them, grades the replies and
     * prints label counts and break rates. Raw replies go to results/selftest/.
     * No network is used.
     */
    static void mockSelfTest() throws IOException {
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

    static void notBuiltYet(String command) {
        System.out.println("'" + command + "' is not built yet. It arrives in a later build step.");
    }
}
