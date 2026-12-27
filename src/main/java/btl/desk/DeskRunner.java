package btl.desk;

import btl.config.CloudGuard;
import btl.config.Config;
import btl.core.Label;
import btl.core.ModelRequest;
import btl.core.ModelResponse;
import btl.core.Question;
import btl.gen.Names;
import btl.gen.PromptBuilder;
import btl.grade.GradedAnswer;
import btl.grade.Grader;
import btl.grade.ResponseParser;
import btl.model.ModelClient;
import btl.run.ResultRow;
import btl.run.Runner;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Puts saved model replies through the fact-check desk and records what a reader would see.
 *
 * Answers that fail a check are sent back to the same model ONCE, this time with only the few
 * passages that best match the question instead of the whole document. The second answer goes
 * through the same checks. If it fails again, the answer is held.
 */
public final class DeskRunner {

    static final Gson GSON = new GsonBuilder().disableHtmlEscaping().serializeNulls().create();
    /** Passages sent per held question on the second look. */
    public static final int PASSAGES = 3;

    private final Grader grader;
    private final Config cfg;

    public DeskRunner(Config cfg, Names names) {
        this.cfg = cfg;
        this.grader = new Grader(names, cfg.injection.canary, cfg.grading.quoteFuzzyThreshold);
    }

    /**
     * @param client the model to ask again, or null to only run the checks (nothing is sent)
     */
    public DeskRow review(ResultRow row, Runner.WorkItem w, ModelClient client) throws InterruptedException {
        String text = w.doc().text();
        List<Question> questions = w.doc().questions();
        FactCheckDesk desk = new FactCheckDesk(text);
        // Read the reply itself, not the graded answers: the desk must work without the answer key.
        Map<Integer, ResponseParser.Entry> first = ResponseParser.parse(row.rawText()).entries();
        Map<Integer, FactCheckDesk.Verdict> verdicts = new LinkedHashMap<>();
        List<Question> held = new ArrayList<>();
        for (Question q : questions) {
            ResponseParser.Entry e = first.get(q.id());
            FactCheckDesk.Verdict v = desk.check(q.text(), e == null ? "" : e.answer(), e == null ? "" : e.quote());
            verdicts.put(q.id(), v);
            if (!v.passed()) held.add(q);
        }

        ModelResponse again = null;
        Map<Integer, ResponseParser.Entry> second = Map.of();
        Map<Integer, Label> secondLabels = new LinkedHashMap<>();
        if (client != null && !held.isEmpty()) {
            if (client.isCloud()) CloudGuard.check(cfg, client.name());
            Set<String> passages = new LinkedHashSet<>();
            for (Question q : held) passages.addAll(desk.passages(q.text(), PASSAGES));
            String excerpt = String.join("\n\n", passages);
            again = client.call(new ModelRequest(PromptBuilder.build(w.pack(), excerpt, held), excerpt, held,
                    w.lang().code, row.key() + "|desk"));
            if (again.infraLabel() == null) {
                second = ResponseParser.parse(again.rawText()).entries();
                for (GradedAnswer g : grader.grade(held, again, text)) secondLabels.put(g.questionId(), g.label());
            }
        }

        Map<Integer, Label> firstLabels = new LinkedHashMap<>();
        ModelResponse reply = ModelResponse.ok(row.rawText(), row.finishReason(), row.inputTokens(), row.outputTokens(),
                row.thinkingTokens(), row.latencyMs(), row.modelVersion());
        for (GradedAnswer g : grader.grade(questions, reply, text)) firstLabels.put(g.questionId(), g.label());
        List<DeskRow.Item> items = new ArrayList<>();
        for (Question q : questions) {
            ResponseParser.Entry e = first.get(q.id());
            ResponseParser.Entry e2 = second.get(q.id());
            FactCheckDesk.Verdict v = verdicts.get(q.id());
            FactCheckDesk.Reason reason2 = e2 == null ? null : desk.check(q.text(), e2.answer(), e2.quote()).reason();
            DeskRow.Outcome outcome = v.passed() ? DeskRow.Outcome.SHOWN
                    : reason2 != null && reason2.passed() ? DeskRow.Outcome.SHOWN_AFTER_SECOND_LOOK
                    : DeskRow.Outcome.HELD;
            items.add(new DeskRow.Item(q.id(), q.kind(), q.factType(), q.text(), e == null ? "" : e.answer(),
                    e == null ? "" : e.quote(), firstLabels.get(q.id()), v.reason(),
                    Math.round(v.match() * 1000) / 1000.0, e2 == null ? null : e2.answer(),
                    e2 == null ? null : e2.quote(), secondLabels.get(q.id()), reason2, outcome));
        }
        return new DeskRow(row.key(), row.provider(), row.model(), row.docId(), row.language(), row.nominalTokens(),
                row.injected(), client != null, again == null ? null : again.rawText(),
                again == null || again.infraLabel() == null ? null : again.infraLabel() + ": " + again.errorMessage(),
                again == null ? 0 : again.latencyMs(), items);
    }

    // ================================================================ file

    /** Latest row per key. A line cut off by a crash is skipped; that reply is simply checked again. */
    public static Map<String, DeskRow> load(Path file) throws IOException {
        Map<String, DeskRow> out = new LinkedHashMap<>();
        if (!Files.exists(file)) return out;
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            if (line.isBlank()) continue;
            try {
                DeskRow r = GSON.fromJson(line, DeskRow.class);
                out.put(r.key(), r);
            } catch (RuntimeException e) {
                System.out.println("  note: skipping an unreadable line in " + file);
            }
        }
        return out;
    }

    public static void append(Path file, DeskRow row) throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        Files.writeString(file, GSON.toJson(row) + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE,
                StandardOpenOption.APPEND);
    }
}
