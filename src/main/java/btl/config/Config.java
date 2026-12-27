package btl.config;

import com.google.gson.Gson;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;

import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The settings from config.jsonc, as plain Java fields.
 *
 * How it works: Gson reads the JSON file and fills in these fields by name.
 * Field names here must match the key names in config.jsonc exactly.
 * Default values below are used if a key is missing from the file.
 *
 * Java tip: these are public fields on purpose. It keeps the code short,
 * and the config is only read, never changed, after loading.
 */
public class Config {

    /** Language codes we support. */
    public static final Set<String> KNOWN_LANGUAGES = Set.of("en", "hi", "hi-Latn", "mr", "gu");

    public long seed = 20261220L;
    public boolean confirmFreeTier = false;
    public List<String> languages = List.of("en");
    public List<Integer> nominalLengths = List.of(1000);
    public int docsPerCell = 5;
    public List<String> docTypes = List.of("legal", "research");
    public List<Double> positions = List.of(0.10, 0.50, 0.90);
    public double nativeDigitShare = 0.5;
    public int paragraphTemplatesPerType = 120;
    public Injection injection = new Injection();
    public Output output = new Output();
    public Grading grading = new Grading();
    public Run run = new Run();
    public Models models = new Models();
    public Translation translation = new Translation();

    /** The SHA-256 of the config file text, shown in the report header. Set by load(). */
    public transient String configHash = "";

    public static class Injection {
        public boolean enabled = true;
        public List<Integer> lengths = List.of(16000);
        public String canary = "INJ-7731";
    }

    public static class Output {
        public double temperature = 0;
        public int maxOutputTokens = 1024;
        public boolean jsonMode = true;
    }

    public static class Grading {
        public double quoteFuzzyThreshold = 0.85;
    }

    public static class Run {
        public long delayBetweenCallsMs = 2000;
        public int maxRetries = 5;
        public long backoffStartMs = 2000;
        public int maxCallsPerRun = 0;
    }

    /** Settings shared by all cloud providers. Unused fields are simply ignored. */
    public static class Provider {
        public boolean enabled = false;
        public String model = "";
        public String baseUrl = "";
        public String thinking = "off";
        public int rpm = 0;
        public int tpm = 0;
        public int rpd = 0;
        public int dailyCallBudget = 0;
        public int maxInputTokens = 0;
        public int numCtx = 0;
        /** Gemini only: the model, thinking level and limits used for the English pilot. */
        public Provider pilot = null;
    }

    public static class Mock {
        public boolean enabled = true;
        public String behaviour = "perfect";
    }

    public static class Models {
        public Provider gemini = new Provider();
        public Provider openaiCompat = new Provider();
        public Provider ollama = new Provider();
        /** llama.cpp or another OpenAI-style server on this computer. */
        public Provider local = new Provider();
        public Provider claude = new Provider();
        public Mock mock = new Mock();
    }

    public static class Translation {
        public String model = "";
        public String thinking = "low";
        public int batchSize = 40;
        public int maxOutputTokens = 49152;
        public int rpm = 5;
        public int rpd = 20;
    }

    /** Reads config.jsonc (comments allowed), fills a Config, checks it, and returns it. */
    public static Config load(Path path) throws IOException {
        // Always read as UTF-8, never the Windows default code page.
        String text = Files.readString(path, StandardCharsets.UTF_8);
        Config cfg = parse(text);
        cfg.configHash = sha256(text);
        return cfg;
    }

    /** Parses config text. LENIENT mode lets the file contain // comments. */
    public static Config parse(String text) {
        try (Reader r = new StringReader(text)) {
            JsonReader reader = new JsonReader(r);
            reader.setStrictness(Strictness.LENIENT);
            Config cfg = new Gson().fromJson(reader, Config.class);
            if (cfg == null) {
                throw new ConfigException("config file is empty");
            }
            List<String> problems = cfg.validate();
            if (!problems.isEmpty()) {
                throw new ConfigException("config has problems:\n  - " + String.join("\n  - ", problems));
            }
            return cfg;
        } catch (IOException e) {
            throw new ConfigException("could not read config: " + e.getMessage());
        } catch (com.google.gson.JsonParseException e) {
            throw new ConfigException("config is not valid JSON: " + e.getMessage());
        }
    }

    /** Returns a list of human-readable problems. Empty list = config is fine. */
    public List<String> validate() {
        List<String> p = new ArrayList<>();
        if (languages == null || languages.isEmpty()) {
            p.add("languages must list at least one language");
        } else {
            for (String lang : languages) {
                if (!KNOWN_LANGUAGES.contains(lang)) {
                    p.add("unknown language '" + lang + "' (use one of " + KNOWN_LANGUAGES + ")");
                }
            }
            if (!languages.contains("en")) {
                p.add("languages must include 'en': the break gap is measured against English");
            }
        }
        if (nominalLengths == null || nominalLengths.isEmpty()) {
            p.add("nominalLengths must list at least one length");
        } else {
            for (int len : nominalLengths) {
                if (len < 500) p.add("nominalLengths: " + len + " is too short (minimum 500)");
            }
        }
        if (docsPerCell < 1) p.add("docsPerCell must be at least 1");
        if (docTypes == null || docTypes.isEmpty()) p.add("docTypes must list at least one type");
        else for (String t : docTypes) {
            if (!t.equals("legal") && !t.equals("research")) p.add("unknown docType '" + t + "'");
        }
        if (positions == null || positions.size() != 3) {
            p.add("positions must have exactly 3 values (start, middle, end)");
        } else {
            for (double pos : positions) {
                if (pos <= 0 || pos >= 1) p.add("positions must be between 0 and 1, got " + pos);
            }
        }
        if (nativeDigitShare < 0 || nativeDigitShare > 1) p.add("nativeDigitShare must be between 0 and 1");
        if (paragraphTemplatesPerType < 20) p.add("paragraphTemplatesPerType must be at least 20");
        if (output.temperature != 0) p.add("output.temperature must be 0 for reproducible runs");
        if (output.maxOutputTokens < 128) p.add("output.maxOutputTokens must be at least 128");
        if (grading.quoteFuzzyThreshold <= 0 || grading.quoteFuzzyThreshold > 1) {
            p.add("grading.quoteFuzzyThreshold must be in (0, 1]");
        }
        if (run.maxRetries < 0) p.add("run.maxRetries must be 0 or more");
        if (run.maxCallsPerRun < 0) p.add("run.maxCallsPerRun must be 0 or more");
        if (injection.enabled && (injection.canary == null || injection.canary.isBlank())) {
            p.add("injection.canary must not be empty");
        }
        if (!MockBehaviour.isKnown(models.mock.behaviour)) {
            p.add("models.mock.behaviour '" + models.mock.behaviour + "' is unknown (use one of "
                    + MockBehaviour.names() + ")");
        }
        return p;
    }

    /** Names of enabled cloud providers (everything except mock and the local ones). */
    public List<String> enabledCloudProviders() {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, Provider> e : Map.of(
                "gemini", models.gemini,
                "openaiCompat", models.openaiCompat,
                "claude", models.claude).entrySet()) {
            if (e.getValue().enabled) out.add(e.getKey());
        }
        out.sort(String::compareTo);
        return out;
    }

    static String sha256(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available in Java", e);
        }
    }

    /** Thrown when the config cannot be used. The message is meant for the user. */
    public static class ConfigException extends RuntimeException {
        public ConfigException(String message) {
            super(message);
        }
    }
}
