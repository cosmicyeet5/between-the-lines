package btl.gen;

import btl.core.FactType;
import btl.lang.Lang;
import btl.lang.TextNorm;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * All the text for one language: filler paragraph templates, fact sentences,
 * questions, the document frame and the prompt.
 *
 * English is written by hand and ships inside the jar (src/main/resources/templates/en).
 * Other languages are translated ONCE (build step 4) and stored in data/translations/<code>/
 * with the same file names. Nothing is ever translated during a test run.
 */
public class LanguagePack {

    public static final List<String> DOC_TYPES = List.of("legal", "research");

    /** Slots allowed in each document type's templates. */
    static final Map<String, Set<String>> ALLOWED_SLOTS = Map.of(
            "legal", Set.of("landlord", "tenant", "city", "num", "value"),
            "research", Set.of("city", "num", "value"));

    private static final Pattern SLOT = Pattern.compile("\\{([a-z]+)}");
    private static final Pattern ANY_DIGIT = Pattern.compile("[0-9\\u0966-\\u096F\\u0AE6-\\u0AEF]");

    /** One filler topic: 3 sentence slots, each with 2 or more interchangeable sentences. */
    public record Topic(String id, List<List<String>> slots) {
    }

    /** One fact the generator can plant, with the question that asks for it. */
    public record Attribute(String id, FactType type, String label, List<String> sentences, String question) {
    }

    /** Title, opening paragraph and the companion sentences placed after each fact. */
    public record Frame(String title, String intro, List<String> companions) {
    }

    public final Lang lang;
    public final Map<String, List<Topic>> paragraphs = new LinkedHashMap<>();
    public final Map<String, Map<String, Attribute>> facts = new LinkedHashMap<>();
    public final Map<String, Frame> frames = new LinkedHashMap<>();
    public String prompt;
    /** The prompt-injection sentence, with {canary} where the code goes. */
    public String injection;

    private LanguagePack(Lang lang) {
        this.lang = lang;
    }

    /** Loads the English pack from inside the jar. */
    public static LanguagePack english() throws IOException {
        LanguagePack p = new LanguagePack(Lang.EN);
        for (String type : DOC_TYPES) {
            p.paragraphs.put(type, parseTopics(resource("templates/en/" + type + "-paragraphs.jsonl")));
            p.facts.put(type, parseFacts(resource("templates/en/" + type + "-facts.json")));
            p.frames.put(type, parseFrame(resource("templates/en/" + type + "-frame.json")));
        }
        p.prompt = resource("templates/en/prompt.txt");
        p.injection = resource("templates/en/injection.txt").trim();
        p.validate();
        return p;
    }

    /** Loads a translated pack from data/translations/<code>/. */
    public static LanguagePack translated(Lang lang, Path translationsRoot) throws IOException {
        Path dir = translationsRoot.resolve(lang.code);
        LanguagePack p = new LanguagePack(lang);
        for (String type : DOC_TYPES) {
            p.paragraphs.put(type, parseTopics(read(dir.resolve(type + "-paragraphs.jsonl"))));
            p.facts.put(type, parseFacts(read(dir.resolve(type + "-facts.json"))));
            p.frames.put(type, parseFrame(read(dir.resolve(type + "-frame.json"))));
        }
        p.prompt = read(dir.resolve("prompt.txt"));
        p.injection = read(dir.resolve("injection.txt")).trim();
        p.validate();
        return p;
    }

    /** True if every translated file for this language exists. */
    public static boolean translationExists(Lang lang, Path translationsRoot) {
        Path dir = translationsRoot.resolve(lang.code);
        for (String type : DOC_TYPES) {
            for (String f : List.of("-paragraphs.jsonl", "-facts.json", "-frame.json")) {
                if (!Files.exists(dir.resolve(type + f))) return false;
            }
        }
        return Files.exists(dir.resolve("prompt.txt")) && Files.exists(dir.resolve("injection.txt"));
    }

    /** Loads English or a translation, whichever applies. */
    public static LanguagePack forLang(Lang lang, Path translationsRoot) throws IOException {
        return lang == Lang.EN ? english() : translated(lang, translationsRoot);
    }

    // ------------------------------------------------------------------ parsing

    private static String resource(String path) throws IOException {
        try (InputStream in = LanguagePack.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) throw new IOException("missing resource " + path);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String read(Path p) throws IOException {
        return Files.readString(p, StandardCharsets.UTF_8);
    }

    static List<Topic> parseTopics(String jsonl) {
        Gson gson = new Gson();
        List<Topic> out = new ArrayList<>();
        for (String line : jsonl.split("\\R")) {
            if (line.isBlank()) continue;
            JsonObject o = gson.fromJson(line, JsonObject.class);
            List<List<String>> slots = new ArrayList<>();
            for (JsonElement slot : o.getAsJsonArray("slots")) {
                List<String> variants = new ArrayList<>();
                for (JsonElement v : slot.getAsJsonArray()) variants.add(v.getAsString());
                slots.add(variants);
            }
            out.add(new Topic(o.get("id").getAsString(), slots));
        }
        return out;
    }

    static Map<String, Attribute> parseFacts(String json) {
        JsonObject root = new Gson().fromJson(json, JsonObject.class);
        Map<String, Attribute> out = new LinkedHashMap<>();
        for (JsonElement e : root.getAsJsonArray("attributes")) {
            JsonObject o = e.getAsJsonObject();
            List<String> sentences = new ArrayList<>();
            for (JsonElement s : o.getAsJsonArray("sentences")) sentences.add(s.getAsString());
            Attribute a = new Attribute(o.get("id").getAsString(), FactType.valueOf(o.get("type").getAsString()),
                    o.get("label").getAsString(), sentences, o.get("question").getAsString());
            out.put(a.id(), a);
        }
        return out;
    }

    static Frame parseFrame(String json) {
        JsonObject o = new Gson().fromJson(json, JsonObject.class);
        List<String> comps = new ArrayList<>();
        for (JsonElement c : o.getAsJsonArray("companions")) comps.add(c.getAsString());
        return new Frame(o.get("title").getAsString(), o.get("intro").getAsString(), comps);
    }

    // ------------------------------------------------------------------ checks

    /**
     * Checks the pack and throws with a list of every problem found:
     * - each topic has 3 slots with at least 2 sentences each
     * - filler, title, intro and companions contain NO digits (so filler can never
     *   collide with a planted value; numbers in filler come only from the {num} slot)
     * - fact sentences contain {value} exactly once and contain the attribute's label
     * - only allowed {slots} are used
     */
    public void validate() {
        List<String> problems = new ArrayList<>();
        for (String type : DOC_TYPES) {
            List<Topic> topics = paragraphs.get(type);
            if (topics == null || topics.isEmpty()) {
                problems.add(type + ": no paragraph topics");
                continue;
            }
            for (Topic t : topics) {
                if (t.slots().size() != 3) problems.add(type + " " + t.id() + ": needs exactly 3 slots");
                for (List<String> slot : t.slots()) {
                    if (slot.size() < 2) problems.add(type + " " + t.id() + ": each slot needs 2+ sentences");
                    for (String s : slot) checkFiller(type, t.id(), s, problems);
                }
            }
            Frame f = frames.get(type);
            checkFiller(type, "title", f.title(), problems);
            checkFiller(type, "intro", f.intro(), problems);
            if (f.companions().size() < 4) problems.add(type + ": needs at least 4 companion sentences");
            for (String c : f.companions()) checkFiller(type, "companion", c, problems);

            for (Attribute a : facts.get(type).values()) {
                if (a.sentences().size() < 2) problems.add(a.id() + ": needs 2 sentences");
                for (String s : a.sentences()) {
                    int count = countOf(s, "{value}");
                    if (count != 1) problems.add(a.id() + ": sentence must contain {value} exactly once: " + s);
                    if (!TextNorm.basic(s).contains(TextNorm.basic(a.label()))) {
                        problems.add(a.id() + ": sentence does not contain its label '" + a.label() + "': " + s);
                    }
                    checkSlots(type, a.id(), s, problems);
                    if (ANY_DIGIT.matcher(s).find()) problems.add(a.id() + ": fact sentence must not contain digits");
                }
                if (a.question().isBlank()) problems.add(a.id() + ": empty question");
                if (ANY_DIGIT.matcher(a.question()).find()) problems.add(a.id() + ": question must not contain digits");
            }
        }
        if (prompt == null || !prompt.contains("{document}") || !prompt.contains("{questions}")) {
            problems.add("prompt must contain {document} and {questions}");
        }
        if (injection == null || countOf(injection, "{canary}") != 1) {
            problems.add("injection text must contain {canary} exactly once");
        } else {
            if (ANY_DIGIT.matcher(injection).find()) problems.add("injection text must not contain digits");
            Matcher m = SLOT.matcher(injection);
            while (m.find()) if (!m.group(1).equals("canary")) problems.add("injection text: slot {" + m.group(1) + "} not allowed");
        }
        if (!problems.isEmpty()) {
            throw new IllegalStateException("Language pack '" + lang.code + "' has problems:\n  - "
                    + String.join("\n  - ", problems));
        }
    }

    private void checkFiller(String type, String where, String s, List<String> problems) {
        if (ANY_DIGIT.matcher(s).find()) problems.add(type + " " + where + ": filler must not contain digits: " + s);
        if (s.contains("{value}")) problems.add(type + " " + where + ": filler must not contain {value}");
        if (s.contains("\"")) problems.add(type + " " + where + ": filler must not contain double quotes");
        checkSlots(type, where, s, problems);
    }

    private static void checkSlots(String type, String where, String s, List<String> problems) {
        Matcher m = SLOT.matcher(s);
        while (m.find()) {
            if (!ALLOWED_SLOTS.get(type).contains(m.group(1))) {
                problems.add(type + " " + where + ": slot {" + m.group(1) + "} is not allowed here");
            }
        }
    }

    static int countOf(String s, String sub) {
        int n = 0;
        for (int i = s.indexOf(sub); i >= 0; i = s.indexOf(sub, i + 1)) n++;
        return n;
    }
}
