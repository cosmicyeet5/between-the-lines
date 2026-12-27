package btl.run;

import btl.config.Config;
import btl.config.MockBehaviour;
import btl.model.ClaudeClient;
import btl.model.GeminiClient;
import btl.model.LocalServerClient;
import btl.model.MockModelClient;
import btl.model.ModelClient;
import btl.model.OllamaClient;
import btl.model.OpenAICompatClient;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Builds the model clients a run will use, from the config and environment variables.
 * Keys are read ONLY from the environment and only handed to the client objects.
 */
public final class Targets {

    private Targets() {
    }

    /** A client plus the limits the runner must respect for it. */
    public record Target(ModelClient client, int rpm, int tpm, int rpd, int dailyCallBudget) {
        public String usageKey() {
            return client.name() + "/" + client.model();
        }

        /** Calls allowed per day: the smaller of rpd and the budget (0 = no limit). */
        public int perDay() {
            if (rpd > 0 && dailyCallBudget > 0) return Math.min(rpd, dailyCallBudget);
            return Math.max(rpd, dailyCallBudget);
        }
    }

    public static String env(String name) {
        String v = System.getenv(name);
        return v == null || v.isBlank() ? null : v.trim();
    }

    /**
     * Enabled providers (mock excluded unless named in only). A cloud provider whose key
     * is missing is skipped with a message unless allowMissingKeys (dry-run) is set.
     *
     * @param only  provider names to keep, or empty for all enabled
     * @param pilot use the Gemini pilot model instead of the main one
     */
    public static List<Target> build(Config cfg, Set<String> only, boolean allowMissingKeys, boolean pilot) {
        List<Target> out = new ArrayList<>();
        Config.Output o = cfg.output;
        boolean all = only.isEmpty();

        Config.Provider g = pilot && cfg.models.gemini.pilot != null ? cfg.models.gemini.pilot : cfg.models.gemini;
        if ((all && cfg.models.gemini.enabled) || only.contains("gemini")) {
            String key = env("GEMINI_API_KEY");
            if (key != null || allowMissingKeys) {
                out.add(new Target(new GeminiClient(g.model, key == null ? "" : key, o.temperature,
                        o.maxOutputTokens, o.jsonMode, g.thinking), g.rpm, g.tpm, g.rpd, g.dailyCallBudget));
            } else {
                System.out.println("  gemini: skipped, GEMINI_API_KEY is not set.");
            }
        }
        Config.Provider oc = cfg.models.openaiCompat;
        if (!pilot && ((all && oc.enabled) || only.contains("openaiCompat"))) {
            String key = env("OPENAI_API_KEY");
            if (key != null || allowMissingKeys) {
                out.add(new Target(new OpenAICompatClient(oc.baseUrl, oc.model, key == null ? "" : key, o.temperature,
                        o.maxOutputTokens, oc.maxInputTokens), oc.rpm, oc.tpm, oc.rpd, oc.dailyCallBudget));
            } else {
                System.out.println("  openaiCompat: skipped, OPENAI_API_KEY is not set.");
            }
        }
        Config.Provider ol = cfg.models.ollama;
        if (!pilot && ((all && ol.enabled) || only.contains("ollama"))) {
            out.add(new Target(new OllamaClient(ol.baseUrl, ol.model, o.temperature, o.maxOutputTokens,
                    ol.numCtx > 0 ? ol.numCtx : 16384, cfg.seed, o.jsonMode), ol.rpm, ol.tpm, ol.rpd, ol.dailyCallBudget));
        }
        Config.Provider lo = cfg.models.local;
        if (!pilot && ((all && lo.enabled) || only.contains("local"))) {
            out.add(new Target(new LocalServerClient(lo.baseUrl, lo.model, o.temperature, o.maxOutputTokens,
                    lo.numCtx > 0 ? lo.numCtx : 32768, cfg.seed), lo.rpm, lo.tpm, lo.rpd, lo.dailyCallBudget));
        }
        Config.Provider cl = cfg.models.claude;
        if (!pilot && ((all && cl.enabled) || only.contains("claude"))) {
            String key = env("ANTHROPIC_API_KEY");
            if (key != null || allowMissingKeys) {
                out.add(new Target(new ClaudeClient(cl.model, key == null ? "" : key, o.maxOutputTokens),
                        cl.rpm, cl.tpm, cl.rpd, cl.dailyCallBudget));
            } else {
                System.out.println("  claude: skipped, ANTHROPIC_API_KEY is not set.");
            }
        }
        if (only.contains("mock")) {
            out.add(mock(cfg));
        }
        return out;
    }

    public static Target mock(Config cfg) {
        return new Target(new MockModelClient(MockBehaviour.fromConfig(cfg.models.mock.behaviour),
                cfg.injection.canary, cfg.seed), 0, 0, 0, 0);
    }
}
