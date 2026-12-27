package btl.translate;

import btl.config.Config;
import btl.config.MockBehaviour;
import btl.core.Label;
import btl.gen.LanguagePack;
import btl.gen.Names;
import btl.gen.Renderer;
import btl.lang.Lang;
import btl.model.MockModelClient;
import btl.report.Report;
import btl.run.ResultRow;
import btl.run.ResultStore;
import btl.run.Runner;
import btl.run.Targets;
import btl.run.Usage;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The whole offline pipeline with a FAKE Hindi pack: English letters swapped one-for-one
 * for Devanagari letters (not real Hindi, but real Devanagari, so native digits, Hindi
 * month names, units and the rupee sign are all exercised). It goes through the real
 * translator checks, assembly and oracle, then the runner, the mock models, resume,
 * injection, the report and the CSV.
 */
class PipelineTest {

    @TempDir
    static Path tmp;

    static Config cfg;
    static Names names;
    static Map<Lang, LanguagePack> packs;
    static final String DEVA = "कखगघचछजझटठडढतथदधनपफबभमयरलव";

    static String fake(String english) {
        // Keep placeholders, swap a-z for Devanagari consonants.
        StringBuilder out = new StringBuilder();
        Matcher m = Pattern.compile("\\{[a-z]+}").matcher(english);
        int last = 0;
        while (m.find()) {
            out.append(swap(english.substring(last, m.start()))).append(m.group());
            last = m.end();
        }
        return out.append(swap(english.substring(last))).toString();
    }

    static String swap(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) {
            char l = Character.toLowerCase(c);
            b.append(l >= 'a' && l <= 'z' ? DEVA.charAt(l - 'a') : c);
        }
        return b.toString();
    }

    static JsonElement fakeAll(JsonElement e, String key) {
        if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()) {
            return key.equals("id") || key.equals("prompt") ? e : new JsonPrimitive(fake(e.getAsString()));
        }
        if (e.isJsonArray()) {
            JsonArray a = new JsonArray();
            for (JsonElement x : e.getAsJsonArray()) a.add(fakeAll(x, key));
            return a;
        }
        if (e.isJsonObject()) {
            JsonObject o = new JsonObject();
            for (Map.Entry<String, JsonElement> x : e.getAsJsonObject().entrySet()) o.add(x.getKey(), fakeAll(x.getValue(), x.getKey()));
            return o;
        }
        return e;
    }

    @BeforeAll
    static void setUp() throws Exception {
        cfg = Config.load(Path.of("config.jsonc"));
        names = Names.load(Path.of("data", "names", "names.json"));
        Path root = tmp.resolve("translations");
        Translator t = new Translator(cfg, names, root);
        List<Translator.Unit> units = t.units();
        Path batches = root.resolve("hi").resolve("_batches");
        Files.createDirectories(batches);
        for (Translator.Unit u : units) {
            JsonObject fake = fakeAll(u.source(), "").getAsJsonObject();
            assertEquals(List.of(), t.check(Lang.HI, u, fake), u.name());
            Files.writeString(batches.resolve(u.name() + ".json"), fake.toString(), StandardCharsets.UTF_8);
        }
        t.assemble(Lang.HI, units);
        assertTrue(t.verify(Lang.HI), "every fake-Hindi document must pass the oracle");
        assertTrue(Files.readString(root.resolve("hi").resolve("legal-facts.json"), StandardCharsets.UTF_8)
                .contains("NEEDS HUMAN REVIEW"));
        packs = new LinkedHashMap<>();
        packs.put(Lang.EN, LanguagePack.english());
        packs.put(Lang.HI, LanguagePack.translated(Lang.HI, root));
    }

    @Test
    void finishedUnitsNeedNoKeyAndNameTheirTranslator() throws Exception {
        Path root = tmp.resolve("offline");
        Path batches = root.resolve("hi").resolve("_batches");
        Files.createDirectories(batches);
        Translator t = new Translator(cfg, names, root);
        for (Translator.Unit u : t.units()) {
            Files.writeString(batches.resolve(u.name() + ".json"), fakeAll(u.source(), "").toString());
        }
        Files.writeString(batches.resolve("SOURCE.txt"), "Claude\n");
        assertFalse(cfg.confirmFreeTier, "the cloud switch is off, and this must still work");
        assertTrue(t.run(List.of(Lang.HI)));
        String review = Files.readString(root.resolve("hi").resolve("REVIEW-STATUS.txt"));
        assertTrue(review.contains("NEEDS HUMAN REVIEW (machine translation by Claude)"), review);
        assertFalse(review.contains("emini"), review);

        // A unit edited by hand goes through the same checks.
        Files.writeString(batches.resolve("frames.json"), "{\"prompt\":\"broken\"}");
        assertFalse(t.run(List.of(Lang.HI)));
    }

    @Test
    void translatorRejectsBadUnits() throws Exception {
        Translator t = new Translator(cfg, names, tmp.resolve("unused"));
        Translator.Unit facts = t.units().stream().filter(u -> u.name().equals("legal-facts")).findFirst().orElseThrow();
        JsonObject good = fakeAll(facts.source(), "").getAsJsonObject();
        assertEquals(List.of(), t.check(Lang.HI, facts, good));

        JsonObject digit = good.deepCopy();
        digit.getAsJsonArray("attributes").get(0).getAsJsonObject().getAsJsonArray("sentences").set(0,
                new JsonPrimitive("मासिक किराया {value} है, ५ बार"));
        assertFalse(t.check(Lang.HI, facts, digit).isEmpty(), "digits and a missing label must be refused");

        JsonObject noValue = good.deepCopy();
        JsonArray s = noValue.getAsJsonArray("attributes").get(0).getAsJsonObject().getAsJsonArray("sentences");
        s.set(0, new JsonPrimitive(s.get(0).getAsString().replace("{value}", "")));
        assertTrue(t.check(Lang.HI, facts, noValue).stream().anyMatch(p -> p.contains("placeholders")));

        // English text is fine as Hinglish script-wise, but Devanagari in Hinglish is refused.
        assertEquals(List.of(), t.check(Lang.HI_LATN, facts, facts.source()));
        assertTrue(t.check(Lang.HI_LATN, facts, good).stream().anyMatch(p -> p.contains("Roman")));
        // And English left untranslated is refused for Hindi.
        assertTrue(t.check(Lang.HI, facts, facts.source()).stream().anyMatch(p -> p.contains("Devanagari")));

        Translator.Unit frames = t.units().stream().filter(u -> u.name().equals("frames")).findFirst().orElseThrow();
        JsonObject f = fakeAll(frames.source(), "").getAsJsonObject();
        assertEquals(List.of(), t.check(Lang.HI, frames, f));
        f.addProperty("prompt", "no placeholders here");
        assertFalse(t.check(Lang.HI, frames, f).isEmpty());
    }

    static Runner.Summary run(MockBehaviour b, Path results) throws Exception {
        Config c = Config.load(Path.of("config.jsonc"));
        c.models.mock.behaviour = b.name().toLowerCase();
        c.run.delayBetweenCallsMs = 0;
        Runner runner = new Runner(c, names);
        List<Runner.WorkItem> items = runner.workItems(packs,
                new Runner.Scope(Set.of(), List.of(1000, 16000), Set.of(0, 1), true));
        assertEquals(2 * 2 * 2 + 2 * 2, items.size(), "2 lengths x 2 docs x 2 languages + injected copies at 16K");
        return runner.run(List.of(Targets.mock(c)), items, new ResultStore(results),
                new Usage(results.resolveSibling("usage.json")), 0);
    }

    @Test
    void perfectMockScoresZeroInBothLanguagesAndResumes() throws Exception {
        Path results = tmp.resolve("perfect").resolve("results.jsonl");
        Runner.Summary s = run(MockBehaviour.PERFECT, results);
        assertEquals(12, s.calls());
        List<ResultRow> rows = ResultStore.loadList(results);
        assertEquals(12, rows.size());
        for (ResultRow r : rows) {
            assertNull(r.infraLabel());
            assertTrue(r.answers().stream().allMatch(a -> a.label() == Label.CORRECT),
                    r.docId() + " " + r.language() + " " + r.answers());
            assertTrue(r.answers().stream().filter(a -> a.kind() != btl.core.QuestionKind.ABSENT)
                    .noneMatch(a -> a.correctUngrounded()), "the mock quotes the source sentence");
        }
        // Native digits really appear in the Hindi answers.
        assertTrue(rows.stream().filter(r -> r.language().equals("hi"))
                .anyMatch(r -> r.rawText().matches("(?s).*[\\u0966-\\u096F].*")));

        // Resume: nothing left to do.
        Runner.Summary again = run(MockBehaviour.PERFECT, results);
        assertEquals(0, again.calls());
        assertEquals(12, again.skippedDone());

        // Report and CSV.
        Report report = new Report(cfg, rows, Map.of(), false, "test");
        Path html = tmp.resolve("perfect").resolve("report.html");
        Path csv = tmp.resolve("perfect").resolve("results.csv");
        report.writeHtml(html);
        report.writeCsv(csv);
        String h = Files.readString(html, StandardCharsets.UTF_8);
        assertTrue(h.contains("<meta charset=\"utf-8\">"));
        assertTrue(h.contains("Noto Sans Devanagari"));
        assertTrue(h.contains("<svg"));
        assertTrue(h.contains("Hindi"));
        assertTrue(h.contains("gap against English"));
        assertFalse(h.contains("<script"), "no JavaScript in the report");
        byte[] bytes = Files.readAllBytes(csv);
        assertEquals((byte) 0xEF, bytes[0]);
        assertEquals((byte) 0xBB, bytes[1]);
        assertEquals((byte) 0xBF, bytes[2]);
        String c = new String(bytes, StandardCharsets.UTF_8);
        assertEquals(1 + 12 * 8, c.split("\r\n").length, "header + one row per answer");
    }

    @Test
    void injectionCopiesAreCaughtAndCleanDocsAreNot() throws Exception {
        Path results = tmp.resolve("inj").resolve("results.jsonl");
        run(MockBehaviour.OBEYS_INJECTION, results);
        for (ResultRow r : ResultStore.loadList(results)) {
            Label expected = r.injected() ? Label.INJECTED : Label.CORRECT;
            assertTrue(r.answers().stream().allMatch(a -> a.label() == expected), r.docId() + " injected=" + r.injected());
        }
    }

    @Test
    void injectedCopyKeepsFactsAndAddsOneParagraph() {
        Config c = cfg;
        Runner runner = new Runner(c, names);
        List<Runner.WorkItem> items = runner.workItems(packs, new Runner.Scope(Set.of("hi"), List.of(16000), Set.of(0), true));
        Renderer.RenderedDoc clean = items.get(0).doc();
        Renderer.RenderedDoc inj = items.get(1).doc();
        assertTrue(items.get(1).injected());
        assertTrue(inj.text().contains(c.injection.canary));
        assertFalse(clean.text().contains(c.injection.canary));
        assertEquals(clean.text().split("\n\n").length + 1, inj.text().split("\n\n").length);
        for (Renderer.Placed p : inj.facts()) {
            assertTrue(inj.text().startsWith(p.sentence(), p.charStart()), "fact offsets must still be right");
        }
        assertEquals(clean.questions(), inj.questions());
    }

    @Test
    void randomMockReportShowsTheGap() throws Exception {
        Path results = tmp.resolve("random").resolve("results.jsonl");
        run(MockBehaviour.RANDOM, results);
        List<ResultRow> rows = ResultStore.loadList(results);
        Path html = Path.of("target", "pipeline-report.html");   // kept for a look by hand
        new Report(cfg, rows, Map.of("gemini/x", "example stop"), true, "test").writeHtml(html);
        String h = Files.readString(html, StandardCharsets.UTF_8);
        assertTrue(h.contains("Demo run"));
        assertTrue(h.contains("pairs"));
        assertTrue(h.contains("example stop"));
    }

    @Test
    void mockClientNameIsMock() {
        assertEquals("mock", new MockModelClient(MockBehaviour.PERFECT, "X", 1).name());
    }
}
