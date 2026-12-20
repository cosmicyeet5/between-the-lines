package btl.gen;

import btl.core.FactType;
import btl.core.Question;
import btl.core.QuestionKind;
import btl.grade.Matchers;
import btl.model.MockModelClient;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The generator's promises, checked on every rendered document:
 *
 * 1. Every planted value (targets, lookalikes, neighbours) appears EXACTLY once.
 * 2. Each lookalike appears only in its own sentence (so only where intended).
 * 3. The value of every ABSENT question appears NOWHERE, including filler numbers.
 * 4. The mock model's invented answers never appear (so a mock guess can't be "right").
 * 5. No unfilled {slot} is left in the text.
 *
 * If any check fails, the generator throws the plan away and tries the next attempt.
 */
public final class Invariants {

    private Invariants() {
    }

    public static List<String> check(Renderer.RenderedDoc doc, DocPlan plan, Names names) {
        List<String> problems = new ArrayList<>();
        String text = doc.text();

        for (Renderer.Placed f : doc.facts()) {
            FactType type = FactType.valueOf(f.type());
            int count = count(type, text, f.canonical(), names);
            if (count != 1) {
                problems.add(f.role() + " " + f.attributeId() + " value " + f.canonical()
                        + " appears " + count + " times (must be exactly 1)");
            }
            int inSentence = count(type, f.sentence(), f.canonical(), names);
            if (inSentence != 1) {
                problems.add(f.attributeId() + " value " + f.canonical() + " is not in its own sentence");
            }
        }
        for (DocPlan.QuestionPlan q : plan.questions()) {
            if (q.kind() == QuestionKind.ABSENT) {
                int count = count(q.type(), text, q.absentValue().canonical(), names);
                if (count != 0) {
                    problems.add("ABSENT " + q.attributeId() + " value " + q.absentValue().canonical()
                            + " appears " + count + " times (must be 0)");
                }
            }
        }
        for (FactType type : FactType.values()) {
            String invented = MockModelClient.invented(type);
            if (type == FactType.NAME) {
                if (Matchers.norm(text).contains(Matchers.norm(invented))) {
                    problems.add("reserved mock name appears in the document");
                }
                continue;
            }
            String canonical = Matchers.parseAnswer(type, invented, ' ');
            if (canonical != null && count(type, text, canonical, names) != 0) {
                problems.add("reserved mock value " + invented + " appears in the document");
            }
        }
        for (Question q : doc.questions()) {
            if (q.kind() != QuestionKind.ABSENT && (q.answer() == null || q.sourceSentence() == null)) {
                problems.add("question " + q.id() + " has no answer in the document");
            }
            if (q.kind() == QuestionKind.LOOKALIKE && q.lookalikeCanonical() == null) {
                problems.add("lookalike question " + q.id() + " has no lookalike");
            }
        }
        if (text.matches("(?s).*\\{[a-z]+}.*")) problems.add("unfilled {slot} left in the text");
        return problems;
    }

    /** How many times this canonical value occurs in the text. */
    static int count(FactType type, String text, String canonical, Names names) {
        if (type == FactType.NAME) return Matchers.countPerson(text, canonical, names);
        return Collections.frequency(Matchers.scanDocument(type, text), canonical);
    }
}
