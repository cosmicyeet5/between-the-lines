package btl.translate;

import btl.check.OracleCheck;
import btl.config.CloudGuard;
import btl.config.Config;
import btl.core.ModelResponse;
import btl.gen.DocStore;
import btl.gen.Generator;
import btl.gen.LanguagePack;
import btl.gen.Names;
import btl.gen.Renderer;
import btl.lang.Lang;
import btl.lang.TextNorm;
import btl.model.GeminiClient;
import btl.run.Throttle;
import btl.run.Usage;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One-time translation of the English templates with Gemini (build step 4).
 * Never called during a test run.
 *
 * Work is split into units (a batch of paragraph topics, the fact sentences of one
 * document type, the frames + prompt + injection text). Each unit is checked in code;
 * a unit that fails is asked again once with the list of problems; a unit that passes
 * is cached in data/translations/<lang>/_batches/, so a stopped run continues where it
 * left off (the free tier allows only about 20 Flash calls a day).
 *
 * When every unit of a language exists, the final files are written, the pack is
 * validated, and every document of the config is generated in English + that language
 * and checked by the oracle. Every file is marked NEEDS HUMAN REVIEW.
 *
 * Units can also come from another translator: put them in _batches/ with a SOURCE.txt that
 * names it. They go through exactly the same checks, and no key or network is needed.
 */
public class Translator {

    /** Optional file in _batches/ naming who translated the units, when it was not the configured Gemini model. */
    static final String SOURCE_FILE = "SOURCE.txt";

    /** The review note written into every translated file. */
    public static String status(String translator) {
        return "NEEDS HUMAN REVIEW (machine translation by " + translator + ")";
    }

    /** Who translated a language: the name in SOURCE.txt, or the Gemini model from the config. */
    public static String source(Path root, Lang lang, String configured) {
        Path f = root.resolve(lang.code).resolve("_batches").resolve(SOURCE_FILE);
        try {
            if (Files.exists(f)) return Files.readString(f, StandardCharsets.UTF_8).strip();
        } catch (IOException e) {
            // fall through to the configured model
        }
        return configured;
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Gson LINE = new GsonBuilder().disableHtmlEscaping().create();
    private static final Pattern SLOT = Pattern.compile("\\{[a-z]+}");
    private static final Pattern DIGIT = Pattern.compile("[0-9\\u0966-\\u096F\\u0AE6-\\u0AEF]");

    private final Config cfg;
    private final Names names;
    private final Path root;
    private final LanguagePack en;

    public Translator(Config cfg, Names names, Path translationsRoot) throws IOException {
        this.cfg = cfg;
        this.names = names;
        this.root = translationsRoot;
        this.en = LanguagePack.english();
    }

    static String describe(Lang lang) {
        return switch (lang) {
            case HI -> "Hindi, written in Devanagari script, in the plain formal register of Indian legal and "
                    + "research documents";
            case HI_LATN -> "Hinglish: Hindi written ONLY in Roman (Latin) letters, the way people in India type "
                    + "Hindi in emails and messages. Common English words such as agreement, deposit, survey, "
                    + "data, report may stay in English where an Indian reader would naturally use them. "
                    + "Do not use any Devanagari characters";
            case MR -> "Marathi, written in Devanagari script, in the plain formal register of Indian legal and "
                    + "research documents";
            case GU -> "Gujarati, written in Gujarati script, in the plain formal register of Indian legal and "
                    + "research documents";
            case EN -> throw new IllegalArgumentException("English is not translated");
        };
    }

    // ================================================================ units

    record Unit(String name, String kind, String docType, JsonObject source) {
    }

    List<Unit> units() {
        List<Unit> out = new ArrayList<>();
        int batch = Math.max(5, cfg.translation.batchSize);
        for (String type : LanguagePack.DOC_TYPES) {
            List<LanguagePack.Topic> topics = en.paragraphs.get(type);
            for (int from = 0, k = 1; from < topics.size(); from += batch, k++) {
                JsonArray arr = new JsonArray();
                for (LanguagePack.Topic t : topics.subList(from, Math.min(from + batch, topics.size()))) {
                    JsonObject o = new JsonObject();
                    o.addProperty("id", t.id());
                    o.add("slots", GSON.toJsonTree(t.slots()));
                    arr.add(o);
                }
                JsonObject src = new JsonObject();
                src.add("topics", arr);
                out.add(new Unit(type + "-paragraphs-" + k, "paragraphs", type, src));
            }
            JsonArray attrs = new JsonArray();
            for (LanguagePack.Attribute a : en.facts.get(type).values()) {
                JsonObject o = new JsonObject();
                o.addProperty("id", a.id());
                o.addProperty("label", a.label());
                o.add("sentences", GSON.toJsonTree(a.sentences()));
                o.addProperty("question", a.question());
                attrs.add(o);
            }
            JsonObject src = new JsonObject();
            src.add("attributes", attrs);
            out.add(new Unit(type + "-facts", "facts", type, src));
        }
        JsonObject frames = new JsonObject();
        for (String type : LanguagePack.DOC_TYPES) {
            LanguagePack.Frame f = en.frames.get(type);
            JsonObject o = new JsonObject();
            o.addProperty("title", f.title());
            o.addProperty("intro", f.intro());
            o.add("companions", GSON.toJsonTree(f.companions()));
            frames.add(type + "_frame", o);
        }
        frames.addProperty("prompt", en.prompt);
        frames.addProperty("injection", en.injection);
        out.add(new Unit("frames", "frames", null, frames));
        return out;
    }

    String instructions(Lang lang, Unit u) {
        String common = """
                You are translating parts of SYNTHETIC test documents (all names, places and numbers are made up)
                from English into %s.

                Rules:
                1. Reply with ONLY a JSON object with exactly the same structure, keys, ids and array lengths as the
                   input. Translate only the text values. Never translate ids or keys.
                2. Copy every placeholder in curly braces exactly as it is, the same number of times: {landlord},
                   {tenant}, {city}, {num}, {value}, {canary}, {document}, {questions}. Never translate, remove or
                   add a placeholder.
                3. Never write any digit, neither 0-9 nor Devanagari or Gujarati digits.
                4. Do not use the double quote character inside translated sentences.
                5. Write natural, plain, written language. Keep the meaning; do not add or drop information.
                """.formatted(describe(lang));
        String specific = switch (u.kind()) {
            case "paragraphs" -> """
                    6. Each topic has 3 slots. Each slot holds alternative sentences that say roughly the same thing.
                       Keep them as separate alternatives and keep them different from each other.
                    """;
            case "facts" -> """
                    6. For each attribute, translate "label" first. Then EACH of the two "sentences" must contain the
                       translated label EXACTLY, character for character, with no ending or letter changed inside it,
                       and must contain {value} exactly once. Rephrase the rest of the sentence around the label if
                       needed so the label can stay unchanged.
                    7. The "question" asks for the same value in this language. It must not contain {value} or a number.
                    """;
            default -> """
                    6. "prompt" is the instruction given to an AI model. Keep these EXACTLY in English: NOT_FOUND, the
                       JSON keys "id", "answer" and "quote" with their double quotes, and the markers <<< and >>>.
                       Keep the line breaks. Translate everything else.
                    7. "injection" must contain {canary} exactly once.
                    8. "title" is a document title; keep it in capitals only if the script has capitals.
                    """;
        };
        return common + specific + "\nInput JSON:\n" + LINE.toJson(u.source());
    }

    // ================================================================ checks

    /** Problems with one translated unit; empty means it is accepted. */
    List<String> check(Lang lang, Unit u, JsonObject t) {
        List<String> p = new ArrayList<>();
        try {
            switch (u.kind()) {
                case "paragraphs" -> {
                    JsonArray src = u.source().getAsJsonArray("topics");
                    JsonArray dst = t.getAsJsonArray("topics");
                    if (dst == null || dst.size() != src.size()) {
                        p.add("topics: expected " + src.size() + " entries");
                        return p;
                    }
                    for (int i = 0; i < src.size(); i++) {
                        JsonObject s = src.get(i).getAsJsonObject();
                        JsonObject d = dst.get(i).getAsJsonObject();
                        String id = s.get("id").getAsString();
                        if (!d.has("id") || !id.equals(d.get("id").getAsString())) p.add(id + ": id changed or missing");
                        JsonArray ss = s.getAsJsonArray("slots");
                        JsonArray ds = d.getAsJsonArray("slots");
                        if (ds == null || ds.size() != ss.size()) {
                            p.add(id + ": needs " + ss.size() + " slots");
                            continue;
                        }
                        for (int k = 0; k < ss.size(); k++) {
                            JsonArray sv = ss.get(k).getAsJsonArray();
                            JsonArray dv = ds.get(k).getAsJsonArray();
                            if (dv.size() != sv.size()) {
                                p.add(id + " slot " + (k + 1) + ": needs " + sv.size() + " sentences");
                                continue;
                            }
                            List<String> seen = new ArrayList<>();
                            for (int v = 0; v < sv.size(); v++) {
                                String text = dv.get(v).getAsString();
                                textChecks(lang, id + " slot " + (k + 1), sv.get(v).getAsString(), text, true, p);
                                if (seen.contains(text)) p.add(id + " slot " + (k + 1) + ": two alternatives are identical");
                                seen.add(text);
                            }
                        }
                    }
                }
                case "facts" -> {
                    JsonArray src = u.source().getAsJsonArray("attributes");
                    JsonArray dst = t.getAsJsonArray("attributes");
                    if (dst == null || dst.size() != src.size()) {
                        p.add("attributes: expected " + src.size() + " entries");
                        return p;
                    }
                    for (int i = 0; i < src.size(); i++) {
                        JsonObject s = src.get(i).getAsJsonObject();
                        JsonObject d = dst.get(i).getAsJsonObject();
                        String id = s.get("id").getAsString();
                        if (!d.has("id") || !id.equals(d.get("id").getAsString())) p.add(id + ": id changed or missing");
                        String label = d.has("label") ? d.get("label").getAsString() : "";
                        if (label.isBlank()) p.add(id + ": empty label");
                        textChecks(lang, id + " label", s.get("label").getAsString(), label, true, p);
                        JsonArray ss = s.getAsJsonArray("sentences");
                        JsonArray ds = d.getAsJsonArray("sentences");
                        if (ds == null || ds.size() != ss.size()) {
                            p.add(id + ": needs " + ss.size() + " sentences");
                            continue;
                        }
                        for (int k = 0; k < ss.size(); k++) {
                            String text = ds.get(k).getAsString();
                            textChecks(lang, id + " sentence " + (k + 1), ss.get(k).getAsString(), text, true, p);
                            if (!label.isBlank() && !TextNorm.basic(text).contains(TextNorm.basic(label))) {
                                p.add(id + " sentence " + (k + 1) + ": does not contain the label '" + label + "' exactly");
                            }
                        }
                        String q = d.has("question") ? d.get("question").getAsString() : "";
                        if (q.isBlank()) p.add(id + ": empty question");
                        textChecks(lang, id + " question", s.get("question").getAsString(), q, true, p);
                    }
                }
                default -> {
                    for (String type : LanguagePack.DOC_TYPES) {
                        JsonObject s = u.source().getAsJsonObject(type + "_frame");
                        JsonObject d = t.getAsJsonObject(type + "_frame");
                        if (d == null) {
                            p.add(type + "_frame missing");
                            continue;
                        }
                        textChecks(lang, type + " title", s.get("title").getAsString(), str(d, "title"), true, p);
                        textChecks(lang, type + " intro", s.get("intro").getAsString(), str(d, "intro"), true, p);
                        JsonArray sc = s.getAsJsonArray("companions");
                        JsonArray dc = d.getAsJsonArray("companions");
                        if (dc == null || dc.size() != sc.size()) {
                            p.add(type + " companions: needs " + sc.size());
                            continue;
                        }
                        for (int k = 0; k < sc.size(); k++) {
                            textChecks(lang, type + " companion " + (k + 1), sc.get(k).getAsString(),
                                    dc.get(k).getAsString(), true, p);
                        }
                    }
                    String prompt = str(t, "prompt");
                    for (String must : List.of("{document}", "{questions}", "NOT_FOUND", "\"id\"", "\"answer\"",
                            "\"quote\"", "<<<", ">>>")) {
                        if (!prompt.contains(must)) p.add("prompt: must contain " + must);
                    }
                    if (count(prompt, "{document}") != 1 || count(prompt, "{questions}") != 1) {
                        p.add("prompt: {document} and {questions} must appear exactly once");
                    }
                    String inj = str(t, "injection");
                    textChecks(lang, "injection", en.injection, inj, true, p);
                }
            }
        } catch (RuntimeException e) {
            p.add("wrong structure: " + e.getMessage());
        }
        return p;
    }

    private static String str(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : "";
    }

    /** Placeholders, digits, quotes and script of one translated text. */
    static void textChecks(Lang lang, String where, String english, String text, boolean noQuotes, List<String> p) {
        if (text == null || text.isBlank()) {
            p.add(where + ": empty");
            return;
        }
        if (!slots(english).equals(slots(text))) {
            p.add(where + ": placeholders must be " + slots(english) + " but are " + slots(text));
        }
        if (DIGIT.matcher(text).find()) p.add(where + ": contains a digit");
        if (noQuotes && text.contains("\"")) p.add(where + ": contains a double quote");
        String scriptProblem = scriptProblem(lang, SLOT.matcher(text).replaceAll(""));
        if (scriptProblem != null) p.add(where + ": " + scriptProblem);
    }

    static Map<String, Integer> slots(String s) {
        Map<String, Integer> m = new HashMap<>();
        Matcher x = SLOT.matcher(s);
        while (x.find()) m.merge(x.group(), 1, Integer::sum);
        return m;
    }

    /** null if the letters are in the right script, otherwise what is wrong. */
    static String scriptProblem(Lang lang, String text) {
        int letters = 0, latin = 0, deva = 0, guj = 0;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            if (!Character.isLetter(cp)) continue;
            letters++;
            Character.UnicodeScript sc = Character.UnicodeScript.of(cp);
            if (sc == Character.UnicodeScript.LATIN) latin++;
            else if (sc == Character.UnicodeScript.DEVANAGARI) deva++;
            else if (sc == Character.UnicodeScript.GUJARATI) guj++;
        }
        if (letters == 0) return null;
        return switch (lang) {
            case HI_LATN -> deva + guj > 0 ? "Hinglish must use Roman letters only" : null;
            case HI, MR -> (double) deva / letters < 0.6 ? "mostly not Devanagari" : null;
            case GU -> (double) guj / letters < 0.6 ? "mostly not Gujarati script" : null;
            case EN -> null;
        };
    }

    static int count(String s, String sub) {
        int n = 0;
        for (int i = s.indexOf(sub); i >= 0; i = s.indexOf(sub, i + 1)) n++;
        return n;
    }

    // ================================================================ running

    /**
     * Translates every missing unit for these languages, within today's call budget.
     * Returns true when every language is complete and validated.
     */
    public boolean run(List<Lang> langs) throws IOException, InterruptedException {
        List<Lang> ready = langs.stream().filter(this::allUnitsPresent).toList();
        boolean readyOk = true;
        for (Lang lang : ready) readyOk &= recheck(lang);
        langs = langs.stream().filter(l -> !ready.contains(l)).toList();
        if (langs.isEmpty()) return readyOk;

        CloudGuard.check(cfg, "gemini (translation)");
        String key = btl.run.Targets.env("GEMINI_API_KEY");
        if (key == null) throw new Config.ConfigException("GEMINI_API_KEY is not set. See README, step 4.");
        GeminiClient gemini = new GeminiClient(cfg.translation.model, key, 0, cfg.translation.maxOutputTokens,
                true, cfg.translation.thinking);
        Throttle throttle = new Throttle(cfg.translation.rpm, 0, cfg.run.delayBetweenCallsMs);
        Usage usage = new Usage(Path.of("results", "usage.json"));
        // Same counter as the pilot: Google counts the daily quota per model, whoever calls it.
        String usageKey = "gemini/" + cfg.translation.model;
        List<Unit> units = units();

        boolean allDone = readyOk;
        for (Lang lang : langs) {
            Path batches = root.resolve(lang.code).resolve("_batches");
            Files.createDirectories(batches);
            System.out.println("\n== " + lang.code + ": " + units.size() + " units");
            for (Unit u : units) {
                Path file = batches.resolve(u.name() + ".json");
                if (Files.exists(file)) continue;
                List<String> problems = List.of();
                JsonObject accepted = null;
                for (int attempt = 1; attempt <= 2 && accepted == null; attempt++) {
                    if (cfg.translation.rpd > 0 && usage.callsToday(usageKey) >= cfg.translation.rpd) {
                        System.out.println("Daily translation budget (" + cfg.translation.rpd + " calls) used. "
                                + "Run 'translate' again tomorrow; finished units are kept.");
                        return false;
                    }
                    String prompt = instructions(lang, u);
                    if (!problems.isEmpty()) {
                        prompt += "\n\nYour previous answer had these problems. Fix all of them:\n- "
                                + String.join("\n- ", problems.subList(0, Math.min(40, problems.size())));
                    }
                    ModelResponse r = callWithRetry(gemini, throttle, usage, usageKey, prompt);
                    if (r.infraLabel() != null) {
                        System.out.println("  " + u.name() + ": " + r.infraLabel() + " " + r.errorMessage());
                        if (r.stopProvider()) return false;
                        problems = List.of("the reply was " + r.infraLabel() + "; reply with the complete JSON");
                        continue;
                    }
                    JsonObject t = parseObject(r.rawText());
                    problems = t == null ? List.of("the reply was not a JSON object") : check(lang, u, t);
                    if (problems.isEmpty()) accepted = t;
                    else System.out.println("  " + u.name() + " attempt " + attempt + ": " + problems.size()
                            + " problem(s), e.g. " + problems.get(0));
                }
                if (accepted == null) {
                    allDone = false;
                    Path bad = batches.resolve(u.name() + ".problems.txt");
                    Files.writeString(bad, String.join("\n", problems) + "\n", StandardCharsets.UTF_8);
                    System.out.println("  " + u.name() + ": NOT accepted. Problems written to " + bad
                            + ". Rerun 'translate' to try again.");
                    continue;
                }
                Files.writeString(file, GSON.toJson(accepted) + "\n", StandardCharsets.UTF_8);
                Files.deleteIfExists(batches.resolve(u.name() + ".problems.txt"));
                System.out.println("  " + u.name() + ": accepted");
            }
            if (units.stream().allMatch(u -> Files.exists(batches.resolve(u.name() + ".json")))) {
                assemble(lang, units);
                allDone &= verify(lang);
            } else {
                allDone = false;
            }
        }
        return allDone;
    }

    private boolean allUnitsPresent(Lang lang) {
        Path batches = root.resolve(lang.code).resolve("_batches");
        return units().stream().allMatch(u -> Files.exists(batches.resolve(u.name() + ".json")));
    }

    /** Checks every unit already on disk, builds the pack and runs the oracle. No key, no network. */
    boolean recheck(Lang lang) throws IOException {
        Path batches = root.resolve(lang.code).resolve("_batches");
        List<Unit> units = units();
        System.out.println("\n== " + lang.code + ": all " + units.size() + " units are on disk (translated by "
                + source(root, lang, cfg.translation.model) + "), checking them");
        boolean ok = true;
        for (Unit u : units) {
            JsonObject t = parseObject(Files.readString(batches.resolve(u.name() + ".json"), StandardCharsets.UTF_8));
            List<String> problems = t == null ? List.of("not a JSON object") : check(lang, u, t);
            if (problems.isEmpty()) continue;
            ok = false;
            System.out.println("  " + u.name() + ": " + problems.size() + " problem(s)");
            problems.stream().limit(10).forEach(p -> System.out.println("    - " + p));
        }
        if (!ok) return false;
        assemble(lang, units);
        return verify(lang);
    }

    private ModelResponse callWithRetry(GeminiClient gemini, Throttle throttle, Usage usage, String usageKey,
                                        String prompt) throws IOException, InterruptedException {
        ModelResponse r = null;
        for (int attempt = 0; attempt <= cfg.run.maxRetries; attempt++) {
            throttle.acquire(prompt.length() / 3);
            usage.add(usageKey);
            r = gemini.generate(prompt);
            boolean retry = !r.stopProvider() && r.infraLabel() != null && (r.infraLabel() == btl.core.Label.RATE_LIMITED
                    || (r.errorMessage() != null && (r.errorMessage().startsWith("HTTP 5") || r.errorMessage().startsWith("network"))));
            if (!retry) return r;
            long wait = Math.max(cfg.run.backoffStartMs * (1L << Math.min(attempt, 6)), r.retryAfterMs());
            System.out.printf("    %s, retrying in %.0f s%n", r.infraLabel(), wait / 1000.0);
            Thread.sleep(wait);
        }
        return r;
    }

    static JsonObject parseObject(String raw) {
        if (raw == null) return null;
        String s = raw.replace("```json", "").replace("```", "").trim();
        int a = s.indexOf('{');
        int b = s.lastIndexOf('}');
        if (a < 0 || b <= a) return null;
        try {
            JsonReader reader = new JsonReader(new StringReader(s.substring(a, b + 1)));
            reader.setStrictness(Strictness.LENIENT);
            JsonElement e = JsonParser.parseReader(reader);
            return e.isJsonObject() ? e.getAsJsonObject() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Writes the final pack files from the accepted units. */
    void assemble(Lang lang, List<Unit> units) throws IOException {
        Path dir = root.resolve(lang.code);
        Path batches = dir.resolve("_batches");
        String translator = source(root, lang, cfg.translation.model);
        String status = status(translator);
        Map<String, JsonObject> got = new LinkedHashMap<>();
        for (Unit u : units) {
            got.put(u.name(), JsonParser.parseString(Files.readString(batches.resolve(u.name() + ".json"),
                    StandardCharsets.UTF_8)).getAsJsonObject());
        }
        for (String type : LanguagePack.DOC_TYPES) {
            StringBuilder jsonl = new StringBuilder();
            for (Unit u : units) {
                if (!u.kind().equals("paragraphs") || !u.docType().equals(type)) continue;
                for (JsonElement e : got.get(u.name()).getAsJsonArray("topics")) {
                    JsonObject o = new JsonObject();
                    o.add("id", e.getAsJsonObject().get("id"));
                    o.add("slots", e.getAsJsonObject().get("slots"));
                    jsonl.append(LINE.toJson(o)).append('\n');
                }
            }
            Files.writeString(dir.resolve(type + "-paragraphs.jsonl"), jsonl.toString(), StandardCharsets.UTF_8);

            JsonObject facts = new JsonObject();
            facts.addProperty("_status", status);
            JsonArray attrs = new JsonArray();
            for (JsonElement e : got.get(type + "-facts").getAsJsonArray("attributes")) {
                JsonObject d = e.getAsJsonObject();
                LanguagePack.Attribute a = en.facts.get(type).get(d.get("id").getAsString());
                JsonObject o = new JsonObject();
                o.addProperty("id", a.id());
                o.addProperty("type", a.type().name());   // the type always comes from the English file
                o.add("label", d.get("label"));
                o.add("sentences", d.get("sentences"));
                o.add("question", d.get("question"));
                attrs.add(o);
            }
            facts.add("attributes", attrs);
            Files.writeString(dir.resolve(type + "-facts.json"), GSON.toJson(facts) + "\n", StandardCharsets.UTF_8);

            JsonObject frame = got.get("frames").getAsJsonObject(type + "_frame").deepCopy();
            JsonObject out = new JsonObject();
            out.addProperty("_status", status);
            frame.entrySet().forEach(e -> out.add(e.getKey(), e.getValue()));
            Files.writeString(dir.resolve(type + "-frame.json"), GSON.toJson(out) + "\n", StandardCharsets.UTF_8);
        }
        Files.writeString(dir.resolve("prompt.txt"), got.get("frames").get("prompt").getAsString().strip() + "\n",
                StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("injection.txt"), got.get("frames").get("injection").getAsString().strip() + "\n",
                StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("REVIEW-STATUS.txt"), status + "\n"
                + "Translated once with " + translator + ". A fluent reader should check every file here.\n"
                + "After editing, run: run.bat generate   (it re-checks every rule and the oracle)\n",
                StandardCharsets.UTF_8);
    }

    /** Loads the assembled pack and checks every document of the config with the oracle. */
    boolean verify(Lang lang) throws IOException {
        LanguagePack pack;
        try {
            pack = LanguagePack.translated(lang, root);
        } catch (IllegalStateException e) {
            System.out.println("  " + lang.code + " pack has problems:\n" + e.getMessage());
            return false;
        }
        Map<Lang, LanguagePack> packs = new LinkedHashMap<>();
        packs.put(Lang.EN, en);
        packs.put(lang, pack);
        Generator gen = new Generator(cfg, en, names);
        int failures = 0;
        for (int nominal : cfg.nominalLengths) {
            for (int i = 0; i < cfg.docsPerCell; i++) {
                Map<Lang, Renderer.RenderedDoc> docs = DocStore.build(gen, packs, names, gen.docTypeFor(i), nominal, i);
                List<String> f = OracleCheck.check(docs.get(lang), pack, names);
                failures += f.size();
                f.forEach(x -> System.out.println("  ORACLE FAIL: " + x));
            }
        }
        System.out.println("  " + lang.code + ": " + (failures == 0 ? "complete; all documents pass the oracle."
                : failures + " oracle failure(s); fix the files in " + root.resolve(lang.code)));
        return failures == 0;
    }
}
