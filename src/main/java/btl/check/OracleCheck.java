package btl.check;

import btl.core.FactType;
import btl.core.Question;
import btl.core.QuestionKind;
import btl.gen.LanguagePack;
import btl.gen.Names;
import btl.gen.Renderer;
import btl.grade.Matchers;
import btl.lang.TextNorm;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The oracle: a dumb keyword search that must be able to answer every question whose
 * answer is in the document. If it can't, the DOCUMENT is broken, not the model.
 *
 * How it answers: take every sentence that contains the attribute's label (for example
 * "monthly rent"), collect every value of the right type in those sentences, and succeed
 * only if that set is exactly { the right answer }.
 *
 * It checks FOUND questions (as the spec requires) and also the targets of LOOKALIKE
 * questions (stricter: the label must lead to the target, not to the near-duplicate).
 */
public final class OracleCheck {

    private OracleCheck() {
    }

    /** Returns a list of failures; empty means every question is solvable by keyword search. */
    public static List<String> check(Renderer.RenderedDoc doc, LanguagePack pack, Names names) {
        List<String> failures = new ArrayList<>();
        List<String> sentences = sentences(doc.text());
        for (Question q : doc.questions()) {
            if (q.kind() == QuestionKind.ABSENT) continue;
            String label = TextNorm.basic(pack.facts.get(doc.docType()).get(q.attributeId()).label());
            Set<String> found = new LinkedHashSet<>();
            for (String s : sentences) {
                if (!TextNorm.basic(s).contains(label)) continue;
                if (q.factType() == FactType.NAME) {
                    found.addAll(Matchers.findPeople(s, names));
                } else {
                    found.addAll(Matchers.scanDocument(q.factType(), s));
                }
            }
            if (!found.equals(Set.of(q.answerCanonical()))) {
                failures.add(doc.docId() + " " + doc.language() + " q" + q.id() + " (" + q.attributeId()
                        + "): keyword search found " + found + ", expected [" + q.answerCanonical() + "]");
            }
        }
        return failures;
    }

    /** Splits text into sentences at . ? ! and the Devanagari danda (।), and at blank lines. */
    public static List<String> sentences(String text) {
        List<String> out = new ArrayList<>();
        for (String para : text.split("\\n\\s*\\n")) {
            for (String s : para.split("(?<=[.?!।])\\s+")) {
                if (!s.isBlank()) out.add(s.trim());
            }
        }
        return out;
    }
}
