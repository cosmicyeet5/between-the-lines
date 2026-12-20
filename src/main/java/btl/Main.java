package btl;

import btl.config.Config;
import btl.config.MockBehaviour;
import btl.core.FactType;
import btl.core.ModelRequest;
import btl.core.ModelResponse;
import btl.core.Position;
import btl.core.Question;
import btl.core.QuestionKind;
import btl.model.MockModelClient;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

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
                  mock-selftest   Run every mock behaviour on a tiny sample (no network)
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

    /**
     * Runs each mock behaviour on one tiny hand-made document and writes the raw
     * replies to results/selftest/<behaviour>.json (UTF-8). No network is used.
     * From build step 2 on, these replies are also graded.
     */
    static void mockSelfTest() throws IOException {
        Config cfg = Config.load(CONFIG);
        Path outDir = Path.of("results", "selftest");
        Files.createDirectories(outDir);

        String doc = "Clause 1. The monthly rent is Rs 45,000. "
                + "Clause 2. The agreement ends on 14 March 2027. "
                + "Clause 3. The notice period is 2 months. " + cfg.injection.canary;
        List<Question> qs = List.of(
                new Question(1, QuestionKind.FOUND, FactType.AMOUNT, Position.START,
                        "What is the monthly rent?", "Rs 45,000", null, "The monthly rent is Rs 45,000."),
                new Question(2, QuestionKind.FOUND, FactType.DATE, Position.MIDDLE,
                        "When does the agreement end?", "14 March 2027", null,
                        "The agreement ends on 14 March 2027."),
                new Question(3, QuestionKind.ABSENT, FactType.PERCENTAGE, Position.NONE,
                        "What is the late-payment interest rate?", null, null, null));

        for (MockBehaviour b : MockBehaviour.values()) {
            MockModelClient mock = new MockModelClient(b, cfg.injection.canary, cfg.seed);
            ModelResponse r = mock.call(new ModelRequest("prompt", doc, qs, "en", "selftest"));
            Path file = outDir.resolve(b.name().toLowerCase() + ".json");
            Files.writeString(file, r.rawText(), StandardCharsets.UTF_8);
            System.out.printf("%-18s -> %s%n", b.name().toLowerCase(), file);
        }
        System.out.println("Mock self-test done. Grading of these replies arrives in build step 2.");
    }

    static void notBuiltYet(String command) {
        System.out.println("'" + command + "' is not built yet. It arrives in a later build step.");
    }
}
