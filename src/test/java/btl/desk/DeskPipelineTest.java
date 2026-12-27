package btl.desk;

import btl.config.Config;
import btl.core.Label;
import btl.core.ModelRequest;
import btl.core.ModelResponse;
import btl.core.QuestionKind;
import btl.gen.LanguagePack;
import btl.gen.Names;
import btl.grade.Grader;
import btl.lang.Lang;
import btl.model.ModelClient;
import btl.run.ResultRow;
import btl.run.ResultStore;
import btl.run.Runner;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A saved reply goes through the desk, a scripted model answers the second look, and the files survive. */
class DeskPipelineTest {

    static Config cfg;
    static Names names;
    static Runner.WorkItem work;

    @BeforeAll
    static void setUp() throws Exception {
        cfg = Config.load(Path.of("config.jsonc"));
        names = Names.load(Path.of("data", "names", "names.json"));
        work = new Runner(cfg, names).workItems(Map.of(Lang.EN, LanguagePack.english()),
                new Runner.Scope(Set.of("en"), List.of(1000), Set.of(0), false)).get(0);
    }

    static ResultRow row(String raw) {
        ModelResponse r = ModelResponse.ok(raw, "stop", 1, 1, 0, 5, "v");
        Grader g = new Grader(names, cfg.injection.canary, cfg.grading.quoteFuzzyThreshold);
        return new ResultRow("k1", "2026-12-27T00:00:00Z", "local", "m", "v", work.baseDocId(), "legal", "en", 1000,
                false, work.doc().chars(), 1, 1, 1, 0, 5, "stop", null, null, 1, raw,
                g.grade(work.doc().questions(), r, work.doc().text()), work.doc().details());
    }

    /** Right answers with real quotes for facts that are there; an invented answer for facts that are not. */
    static String replyWithInventions() {
        StringBuilder s = new StringBuilder("[");
        String real = work.doc().questions().stream().filter(q -> q.kind() == QuestionKind.FOUND).findFirst()
                .orElseThrow().sourceSentence();
        for (var q : work.doc().questions()) {
            boolean absent = q.kind() == QuestionKind.ABSENT;
            s.append(s.length() > 1 ? "," : "").append("{\"id\":").append(q.id()).append(",\"answer\":\"")
                    .append(absent ? "999 days" : q.answer()).append("\",\"quote\":\"")
                    .append(absent ? real : q.sourceSentence()).append("\"}");
        }
        return s.append("]").toString();
    }

    record Scripted(String reply, List<ModelRequest> seen) implements ModelClient {
        public String name() {
            return "local";
        }

        public String model() {
            return "m";
        }

        public boolean isCloud() {
            return false;
        }

        public int maxInputTokens() {
            return 0;
        }

        public ModelResponse call(ModelRequest r) {
            seen.add(r);
            return ModelResponse.ok(reply, "stop", 1, 1, 0, 5, "v");
        }
    }

    @Test
    void holdsInventionsAndShowsTheSecondAnswerOnlyIfItPasses() throws Exception {
        ResultRow row = row(replyWithInventions());
        long inventions = work.doc().questions().stream().filter(q -> q.kind() == QuestionKind.ABSENT).count();

        DeskRow checksOnly = new DeskRunner(cfg, names).review(row, work, null);
        DeskStats s = DeskStats.of(List.of(checksOnly));
        assertEquals(inventions, s.wrongBefore());
        assertEquals(inventions, s.caught());
        assertEquals(0, s.shownWrong());
        assertFalse(checksOnly.secondLook());

        StringBuilder second = new StringBuilder("[");
        for (var q : work.doc().questions()) {
            if (q.kind() == QuestionKind.ABSENT) {
                second.append(second.length() > 1 ? "," : "").append("{\"id\":").append(q.id())
                        .append(",\"answer\":\"NOT_FOUND\",\"quote\":\"\"}");
            }
        }
        List<ModelRequest> seen = new java.util.ArrayList<>();
        DeskRow fixed = new DeskRunner(cfg, names).review(row, work, new Scripted(second + "]", seen));
        assertEquals(1, seen.size(), "held answers are asked again once, together");
        assertTrue(seen.get(0).prompt().length() < work.doc().text().length(), "only passages are sent");
        s = DeskStats.of(List.of(fixed));
        assertEquals(0, s.shownWrong());
        assertTrue(s.fixed() >= 1);
        assertTrue(fixed.items().stream().filter(i -> i.outcome() == DeskRow.Outcome.HELD)
                .allMatch(i -> i.shownLabel() == null));
    }

    @Test
    void unreadableRepliesAreHeldNotShown() throws Exception {
        for (String raw : List.of("", "sorry, I cannot help", "[", "[{\"id\":1", "null", "{}")) {
            DeskRow d = new DeskRunner(cfg, names).review(row(raw), work, null);
            assertEquals(8, d.items().size());
            assertTrue(d.items().stream().allMatch(i -> i.outcome() == DeskRow.Outcome.HELD), raw);
        }
    }

    @Test
    void filesSurviveACrashAndARegrade(@TempDir Path dir) throws Exception {
        Path f = dir.resolve("desk.jsonl");
        DeskRow d = new DeskRunner(cfg, names).review(row(replyWithInventions()), work, null);
        DeskRunner.append(f, d);
        Files.writeString(f, "{\"key\":\"cut of", java.nio.file.StandardOpenOption.APPEND);
        assertEquals(Map.of("k1", d), DeskRunner.load(f));
        assertTrue(DeskRunner.load(dir.resolve("missing.jsonl")).isEmpty());

        ResultStore store = new ResultStore(dir.resolve("results.jsonl"));
        ResultRow r = row(replyWithInventions());
        store.append(r.withAnswers(List.of()));
        store.replaceAll(List.of(r));
        assertEquals(r.answers(), store.load().get("k1").answers());
        assertFalse(Files.exists(dir.resolve("results.jsonl.tmp")));
        assertNull(r.infraLabel());
        assertTrue(r.answers().stream().anyMatch(a -> a.label() == Label.GUESSED));
    }
}
