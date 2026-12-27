package btl.grade;

import btl.check.OracleCheck;
import btl.lang.TextNorm;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Checks whether the quote a model gave really is in the document.
 *
 * Both texts are normalised (TextNorm.forQuote: no punctuation, native digits to 0-9,
 * lower case). Then:
 *  - quote found as-is inside the document: score 1.0
 *  - quote shorter than 10 characters: exact match only (short strings match by chance)
 *  - otherwise: best Levenshtein similarity against document sentences, pairs of
 *    sentences, and same-length word windows inside them. Only candidates that share
 *    enough words with the quote (the 25 best) are compared, to keep it fast on 50K documents.
 *
 * quote_in_document = score >= threshold (0.85 by default).
 */
public final class QuoteCheck {

    private QuoteCheck() {
    }

    public static final int MIN_FUZZY_CHARS = 10;
    /** How many best-overlapping passages get the (slow) edit-distance comparison. */
    static final int MAX_CANDIDATES = 25;

    /** Pre-normalised sentences of one document, so a document is split only once per call. */
    public static final class Index {
        final String whole;
        final List<String> candidates = new ArrayList<>();
        final List<Set<String>> candidateWords = new ArrayList<>();

        public Index(String documentText) {
            this.whole = " " + TextNorm.forQuote(documentText) + " ";
            List<String> sentences = new ArrayList<>();
            for (String s : OracleCheck.sentences(documentText)) {
                String n = TextNorm.forQuote(s);
                if (!n.isEmpty()) sentences.add(n);
            }
            for (int i = 0; i < sentences.size(); i++) {
                add(sentences.get(i));
                if (i + 1 < sentences.size()) add(sentences.get(i) + " " + sentences.get(i + 1));
            }
        }

        private void add(String c) {
            candidates.add(c);
            candidateWords.add(new HashSet<>(Arrays.asList(c.split(" "))));
        }
    }

    /**
     * True if this text is a passage of the document, word for word (20 characters or more).
     * A sentence copied from the document is never a way of saying "not found", even when it
     * happens to contain words like "is not" ("The witnesses are not parties to this agreement").
     */
    public static boolean isCopied(String text, Index doc) {
        String t = TextNorm.forQuote(text);
        return t.length() >= 20 && doc.whole.contains(" " + t + " ");
    }

    /** Similarity in [0, 1] between the quote and the closest passage of the document. 0 for an empty quote. */
    public static double score(String quote, Index doc) {
        String q = TextNorm.forQuote(quote);
        if (q.isEmpty()) return 0.0;
        if (doc.whole.contains(" " + q + " ")) return 1.0;
        if (q.length() < MIN_FUZZY_CHARS) return 0.0;

        String[] qWords = q.split(" ");
        Set<String> qSet = new HashSet<>(Arrays.asList(qWords));
        // Keep the candidates sharing the most words with the quote (at least half of them).
        List<double[]> ranked = new ArrayList<>();   // {overlap, candidate index}
        for (int i = 0; i < doc.candidates.size(); i++) {
            double o = overlap(qSet, doc.candidateWords.get(i));
            if (o >= 0.5) ranked.add(new double[]{o, i});
        }
        ranked.sort((x, y) -> x[0] != y[0] ? Double.compare(y[0], x[0]) : Double.compare(x[1], y[1]));
        double best = 0.0;
        for (double[] r : ranked.subList(0, Math.min(MAX_CANDIDATES, ranked.size()))) {
            String c = doc.candidates.get((int) r[1]);
            best = Math.max(best, similarity(q, c));
            // The quote may be only part of the sentence: also compare word windows of similar size.
            String[] cWords = c.split(" ");
            if (cWords.length > qWords.length) {
                for (int size = Math.max(1, qWords.length - 1); size <= qWords.length + 1; size++) {
                    for (int start = 0; start + size <= cWords.length; start++) {
                        String window = String.join(" ", Arrays.copyOfRange(cWords, start, start + size));
                        best = Math.max(best, similarity(q, window));
                    }
                }
            }
            if (best >= 0.999) return 1.0;
        }
        return best;
    }

    public static double score(String quote, String documentText) {
        return score(quote, new Index(documentText));
    }

    /** Share of the quote's distinct words that also appear in the candidate. */
    private static double overlap(Set<String> q, Set<String> c) {
        int hit = 0;
        for (String w : q) if (c.contains(w)) hit++;
        return (double) hit / q.size();
    }

    /** 1 - (edit distance / length of the longer string). */
    static double similarity(String a, String b) {
        int max = Math.max(a.length(), b.length());
        if (max == 0) return 1.0;
        return 1.0 - (double) levenshtein(a, b) / max;
    }

    static int levenshtein(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            char ca = a.charAt(i - 1);
            for (int j = 1; j <= b.length(); j++) {
                int cost = ca == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[b.length()];
    }
}
