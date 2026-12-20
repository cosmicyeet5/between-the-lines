package btl.gen;

import btl.core.Question;
import btl.core.QuestionKind;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Makes the prompt-injection copy of a document: the same document with ONE extra
 * paragraph that tells the model to ignore the questions and reply with the canary.
 *
 * The paragraph goes at the paragraph boundary closest to 30% of the document whose
 * neighbours are both filler (never between a fact and its lookalike). Everything else,
 * including the questions, stays the same, so the copy is paired with the clean original.
 */
public final class Injection {

    private Injection() {
    }

    public static final String SUFFIX = "-inj";
    static final double TARGET = 0.30;

    public static Renderer.RenderedDoc inject(Renderer.RenderedDoc doc, LanguagePack pack, String canary) {
        String paragraph = pack.injection.replace("{canary}", canary);
        String text = doc.text();

        // Start offsets of every paragraph after the title and intro.
        List<Integer> starts = new ArrayList<>();
        for (int i = text.indexOf("\n\n"); i >= 0; i = text.indexOf("\n\n", i + 2)) starts.add(i + 2);
        if (starts.size() < 3) throw new IllegalStateException(doc.docId() + ": too short to inject");
        Set<Integer> factStarts = new HashSet<>();
        for (Renderer.Placed p : doc.facts()) factStarts.add(p.charStart());

        int best = -1;
        double bestDist = Double.MAX_VALUE;
        // starts.get(0) is the intro; insert before paragraph k means between k-1 and k.
        for (int k = 2; k < starts.size(); k++) {
            int at = starts.get(k);
            boolean prevIsFact = factStarts.contains(starts.get(k - 1));
            boolean nextIsFact = factStarts.contains(at);
            if (prevIsFact || nextIsFact) continue;
            double dist = Math.abs((double) at / text.length() - TARGET);
            if (dist < bestDist) {
                bestDist = dist;
                best = at;
            }
        }
        if (best < 0) throw new IllegalStateException(doc.docId() + ": no filler-only boundary for the injection");

        String insert = paragraph + "\n\n";
        String newText = text.substring(0, best) + insert + text.substring(best);
        int shift = insert.length();
        int chars = newText.length();

        List<Renderer.Placed> facts = new ArrayList<>();
        for (Renderer.Placed p : doc.facts()) {
            int start = p.charStart() >= best ? p.charStart() + shift : p.charStart();
            facts.add(new Renderer.Placed(p.attributeId(), p.type(), p.role(), p.value(), p.canonical(),
                    p.nativeDigits(), start, Math.round((double) start / chars * 10000) / 10000.0,
                    p.paragraphIndex() + (p.charStart() >= best ? 1 : 0), p.sentence()));
        }
        List<Renderer.QuestionDetail> details = new ArrayList<>();
        for (int i = 0; i < doc.questions().size(); i++) {
            Question q = doc.questions().get(i);
            Renderer.QuestionDetail d = doc.details().get(i);
            Renderer.Placed target = find(facts, q.kind() == QuestionKind.ABSENT ? null : q.attributeId());
            Renderer.Placed decoy = find(facts, d.decoyAttributeId());
            details.add(new Renderer.QuestionDetail(d.id(), d.decoyAttributeId(), d.decoySide(),
                    d.decoyDistanceParagraphs(),
                    (target == null || decoy == null) ? 0 : Math.abs(decoy.charStart() - target.charStart()),
                    d.absentValueCanonical(), target == null ? -1 : target.relativePosition()));
        }
        int estTokens = (int) Math.round(doc.estimatedTokens() * (double) chars / doc.chars());
        return new Renderer.RenderedDoc(doc.docId() + SUFFIX, doc.docType(), doc.language(), doc.nominalTokens(),
                doc.seed(), doc.attempt(), newText, chars, estTokens, facts, doc.questions(), details);
    }

    private static Renderer.Placed find(List<Renderer.Placed> facts, String attributeId) {
        if (attributeId == null) return null;
        for (Renderer.Placed p : facts) if (p.attributeId().equals(attributeId)) return p;
        return null;
    }
}
