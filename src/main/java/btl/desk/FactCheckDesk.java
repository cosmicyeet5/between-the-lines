package btl.desk;

import btl.check.OracleCheck;
import btl.grade.Grader;
import btl.grade.QuoteCheck;
import btl.lang.TextNorm;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The fact-check desk: decides whether an answer may be shown to a reader.
 *
 * It sees only what a real product would have: the document, the question, the model's
 * answer and the model's quote. It NEVER sees the answer key. It uses no AI either, so it
 * costs nothing and gives the same verdict every time.
 *
 * Checks, in order:
 *  1. there is an answer at all
 *  2. "not in the document" is accepted only if no sentence closely matches the question
 *  3. the quote really is in the document
 *  4. the answer really is in the quoted sentence
 *  5. the quoted sentence is about what was asked, and no other sentence fits clearly better
 *  6. the details agree: units, currency, period, sign, date, names and "not", in the quote and in the
 *     answer (see {@link Details}). This only stops a definite conflict, never a detail that is left out
 *
 * "Closely matches" means: the sentence contains most of the question's words, where rare
 * words count for more than common ones. This is plain keyword matching, so a question that
 * uses completely different words from the document will be held back for a person.
 */
public final class FactCheckDesk {

    /** Share of the question (by word weight) the quoted sentence must cover. Set on English documents only. */
    public static final double MIN_MATCH = 0.55;
    /** Another sentence must beat the quoted one by this much before we say "better sentence exists". */
    public static final double CLEARLY_BETTER = 0.20;
    static final double QUOTE_THRESHOLD = 0.85;

    /** Why an answer was passed or held. */
    public enum Reason {
        PASSED("Passed every check"),
        PASSED_NOT_FOUND("\"Not in the document\" agrees with our own search"),
        NO_ANSWER("No usable answer"),
        MISSED_SENTENCE("Says it is not there, but a sentence matches the question"),
        QUOTE_NOT_IN_DOCUMENT("The quote is not in the document"),
        ANSWER_NOT_IN_QUOTE("The answer is not in the sentence it quotes"),
        QUOTE_OFF_TOPIC("The quote is real but about something else"),
        BETTER_SENTENCE("Another sentence fits the question better"),
        NUMBER_OR_UNIT_DIFFERS("The number, date or unit is different in the document"),
        QUOTE_CHANGED("The quote leaves out or changes words that matter");

        public final String text;

        Reason(String text) {
            this.text = text;
        }

        public boolean passed() {
            return this == PASSED || this == PASSED_NOT_FOUND;
        }
    }

    /** The desk's verdict on one answer. match is how well the quoted (or best) sentence fits, 0 to 1. */
    public record Verdict(Reason reason, double match) {
        public boolean passed() {
            return reason.passed();
        }
    }

    /** Small grammar words in English, Hindi and Hinglish. They say nothing about the topic of a question. */
    public static final Set<String> SMALL_WORDS = normalisedSet(
            "a an the is are was were be been of for to in on at by from with and or that this it its which who whom "
                    + "whose what when where how much many long will shall must may can does do did has have had up "
                    + "under as any "
                    + "क्या है हैं था थी थे का की के को में से पर और या यह वह इस उस कितना कितनी कितने कब कौन किस किसने "
                    + "किसका कहाँ तक लिए ने हो होगा होगी जो एक गया गई गए दिया दी किया ही भी कोई नाम "
                    + "kya hai hain tha thi ka ki ke ko me mein se par aur ya yeh woh vah us kitna kitni kitne kab "
                    + "kaun kis kisne kiska kahan tak liye ne ho hoga hogi jo ek gaya gai gaye diya di kiya hi bhi "
                    + "koi naam");

    /** Words that show a question asks for a person. */
    public static final Set<String> WHO = normalisedSet("who whom whose कौन किसने किसे kaun kisne kise");
    private static final Pattern HAS_DIGIT = Pattern.compile("\\d");

    private final List<String> sentences = new ArrayList<>();
    private final List<String> normalised = new ArrayList<>();
    private final List<Set<String>> sentenceWords = new ArrayList<>();
    private final QuoteCheck.Index index;
    /** Every word of the document in order, and the sentence each one is in. */
    private final List<String> documentWords = new ArrayList<>();
    private final List<Integer> sentenceOf = new ArrayList<>();
    private final Map<Integer, Details.Read> reads = new HashMap<>();

    public FactCheckDesk(String documentText) {
        this.index = new QuoteCheck.Index(documentText);
        for (String s : OracleCheck.sentences(documentText)) {
            String n = TextNorm.forQuote(s);
            if (n.isEmpty()) continue;
            sentences.add(s);
            normalised.add(n);
            sentenceWords.add(normalisedSet(n));
            for (String w : n.split(" ")) {
                documentWords.add(w);
                sentenceOf.add(sentences.size() - 1);
            }
        }
    }

    // ================================================================ the verdict

    public Verdict check(String question, String answer, String quote) {
        Set<String> asked = topicWords(question);
        double[] match = matches(asked);
        int best = argMax(match);
        double bestMatch = best < 0 ? 0 : match[best];

        if (answer == null || answer.isBlank()) return new Verdict(Reason.NO_ANSWER, bestMatch);
        String a = TextNorm.forQuote(answer);
        if (a.isEmpty()) return new Verdict(Reason.NO_ANSWER, bestMatch);
        if (Grader.saysNotFound(answer) && !QuoteCheck.isCopied(answer, index)) {
            // Unless the question asks for a person, only a sentence with a number in it could hold the answer.
            // Neither does a yes or no: "Can the tenant keep pets?"
            Set<String> words = normalisedSet(question);
            boolean anySentence = words.stream().anyMatch(WHO::contains)
                    || !words.isEmpty() && DeskWords.YES_NO.contains(words.iterator().next());
            double missed = 0;
            for (int i = 0; i < match.length; i++) {
                if (anySentence || HAS_DIGIT.matcher(normalised.get(i)).find()) missed = Math.max(missed, match[i]);
            }
            if (missed >= MIN_MATCH) return new Verdict(Reason.MISSED_SENTENCE, missed);
            return new Verdict(inventsFigure(question, answer) ? Reason.ANSWER_NOT_IN_QUOTE : Reason.PASSED_NOT_FOUND, missed);
        }

        String q = TextNorm.forQuote(quote);
        if (q.isEmpty() || QuoteCheck.score(quote, index) < QUOTE_THRESHOLD) {
            return new Verdict(Reason.QUOTE_NOT_IN_DOCUMENT, 0);
        }
        // The document's own sentence is what counts from here on, not the model's copy of it.
        List<Integer> quoted = quotedSentences(q);
        List<Integer> holding = new ArrayList<>();
        for (int i : quoted) if (contains(normalised.get(i), a)) holding.add(i);
        Details.Read said = Details.read(answer);
        if (holding.isEmpty()) {
            for (int i : quoted) if (Details.containsReworded(said, answer, read(i), sentences.get(i))) holding.add(i);
        }
        double quotedMatch = -1;
        for (int i : holding) quotedMatch = Math.max(quotedMatch, match[i]);
        if (quotedMatch < 0) return new Verdict(Reason.ANSWER_NOT_IN_QUOTE, 0);
        if (quotedMatch < MIN_MATCH) return new Verdict(Reason.QUOTE_OFF_TOPIC, quotedMatch);
        if (bestMatch - quotedMatch >= CLEARLY_BETTER) return new Verdict(Reason.BETTER_SENTENCE, quotedMatch);
        if (!quoteAgrees(quote)) return new Verdict(Reason.QUOTE_CHANGED, quotedMatch);
        holding.sort(Comparator.comparingDouble(i -> -match[i]));   // the best fit first
        Reason reason = null;
        for (int i : holding) {
            if (match[i] < MIN_MATCH || bestMatch - match[i] >= CLEARLY_BETTER) continue;
            Reason r = detailsAgree(question, answer, said, i);
            if (r == Reason.PASSED) return new Verdict(r, quotedMatch);
            if (reason == null) reason = r;
        }
        return new Verdict(reason, quotedMatch);
    }

    private Reason detailsAgree(String question, String answer, Details.Read said, int i) {
        if (!Details.numbersAgree(said, read(i))) return Reason.NUMBER_OR_UNIT_DIFFERS;
        boolean differs = Details.nameDiffers(answer, sentences.get(i), question)
                || Details.notDiffers(answer, sentences.get(i));
        return differs ? Reason.ANSWER_NOT_IN_QUOTE : Reason.PASSED;
    }

    /** "It is not mentioned, but it is Rs 99,999": a figure that is neither in the document nor in the question. */
    private boolean inventsFigure(String question, String answer) {
        List<Details.Read> known = new ArrayList<>();
        known.add(Details.read(question));
        for (int i = 0; i < sentences.size(); i++) known.add(read(i));
        return Details.inventsFigure(Details.read(answer), known);
    }

    /** The passages that fit the question best, in document order: each is one sentence with its neighbours. */
    public List<String> passages(String question, int count) {
        double[] match = matches(topicWords(question));
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < match.length; i++) if (match[i] > 0) order.add(i);
        order.sort(Comparator.comparingDouble((Integer i) -> -match[i]).thenComparingInt(i -> i));
        List<Integer> top = new ArrayList<>(order.subList(0, Math.min(count, order.size())));
        top.sort(Comparator.naturalOrder());
        List<String> out = new ArrayList<>();
        for (int i : top) {
            out.add(String.join(" ", sentences.subList(Math.max(0, i - 1), Math.min(sentences.size(), i + 2))));
        }
        return out;
    }

    /** How well the best sentence in the document fits the question, 0 to 1. */
    public double bestMatch(String question) {
        double[] m = matches(topicWords(question));
        int best = argMax(m);
        return best < 0 ? 0 : m[best];
    }

    // ================================================================ matching

    /** For every sentence: the share of the question's words it contains, rare words weighing more. */
    private double[] matches(Set<String> asked) {
        double[] score = new double[sentences.size()];
        double total = 0;
        for (String w : asked) {
            List<Integer> hits = new ArrayList<>();
            for (int i = 0; i < sentenceWords.size(); i++) if (hasWord(sentenceWords.get(i), w)) hits.add(i);
            double weight = Math.log((sentences.size() + 1.0) / (hits.size() + 1.0)) + 0.1;
            total += weight;
            for (int i : hits) score[i] += weight;
        }
        if (total > 0) for (int i = 0; i < score.length; i++) score[i] /= total;
        return score;
    }

    private static Set<String> topicWords(String question) {
        Set<String> out = normalisedSet(question);
        out.removeAll(SMALL_WORDS);
        return out;
    }

    private static Set<String> normalisedSet(String text) {
        Set<String> out = new LinkedHashSet<>(Arrays.asList(TextNorm.forQuote(text).split(" ")));
        out.remove("");
        return out;
    }

    private static boolean hasWord(Set<String> words, String w) {
        if (words.contains(w)) return true;
        for (String x : words) if (sameStem(x, w)) return true;
        return false;
    }

    /** "ending" and "end", "किराया" and "किराए": same start, and only the ending differs. */
    static boolean sameStem(String a, String b) {
        int shorter = Math.min(a.length(), b.length());
        int same = 0;
        while (same < shorter && a.charAt(same) == b.charAt(same)) same++;
        return same >= 3 && same >= shorter - 1 && Math.max(a.length(), b.length()) - same <= 3
                && !Character.isDigit(a.charAt(0));
    }

    // ================================================================ quote and answer

    /** The document sentences the quote covers: contained in it, containing it, or the closest one. */
    private List<Integer> quotedSentences(String quote) {
        List<Integer> out = new ArrayList<>();
        String padded = " " + quote + " ";
        for (int i = 0; i < normalised.size(); i++) {
            String s = " " + normalised.get(i) + " ";
            if (s.contains(padded) || (s.length() > 12 && padded.contains(s))) out.add(i);
        }
        if (!out.isEmpty()) return out;
        Set<String> words = normalisedSet(quote);
        int best = -1;
        double bestShare = 0;
        for (int i = 0; i < sentenceWords.size(); i++) {
            int hit = 0;
            for (String w : words) if (sentenceWords.get(i).contains(w)) hit++;
            double share = (double) hit / Math.max(words.size(), sentenceWords.get(i).size());
            if (share > bestShare) {
                bestShare = share;
                best = i;
            }
        }
        return best < 0 ? List.of() : List.of(best);
    }

    /**
     * True if the quote keeps the document's numbers, units, names and "not". Small copying slips are fine.
     * A word-for-word quote can still change a sign that normalising removes, such as ₹ to $.
     */
    private boolean quoteAgrees(String quote) {
        List<String> words = Arrays.asList(TextNorm.forQuote(quote).split(" "));
        Details.Read said = Details.read(quote);
        boolean exact = false;
        for (int from = 0; from + words.size() <= documentWords.size(); from++) {
            if (!documentWords.subList(from, from + words.size()).equals(words)) continue;
            exact = true;
            if (Details.numbersAgree(said, Details.read(passage(from, from + words.size())))) return true;
        }
        if (exact) return false;
        Details.Place p = Details.place(words, documentWords);
        if (p == null) return true;
        String passage = passage(p.from(), p.to());
        return p.sameInside() && p.sameEnds() && Details.numbersAgree(said, Details.read(passage))
                && !Details.nameDiffers(quote, passage, "");
    }

    /** The whole sentences that hold these words of the document. */
    private String passage(int from, int to) {
        return String.join(" ", sentences.subList(sentenceOf.get(from), sentenceOf.get(to - 1) + 1));
    }

    private Details.Read read(int sentence) {
        return reads.computeIfAbsent(sentence, i -> Details.read(sentences.get(i)));
    }

    /** Every number in the answer must be in the sentence; with no number, most of its words must be. */
    private static boolean contains(String sentence, String answer) {
        Set<String> s = normalisedSet(sentence);
        int words = 0;
        int hits = 0;
        boolean numbers = false;
        for (String w : normalisedSet(answer)) {
            if (w.chars().anyMatch(Character::isDigit)) {
                numbers = true;
                if (!s.contains(w)) return false;
            } else {
                words++;
                if (s.contains(w)) hits++;
            }
        }
        return numbers || (words > 0 && hits >= Math.ceil(words * 0.6));
    }

    private static int argMax(double[] v) {
        int best = -1;
        for (int i = 0; i < v.length; i++) if (best < 0 || v[i] > v[best]) best = i;
        return best;
    }
}
