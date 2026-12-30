package btl.site;

import btl.core.Label;
import btl.core.Question;
import btl.core.QuestionKind;
import btl.desk.DeskRow;
import btl.desk.DeskStats;
import btl.gen.Renderer;
import com.google.gson.Gson;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Every tested answer, one by one, with what the checker did to it. This is what the blocks on the
 * results page stand for. Each answer has exactly one path, so the paths always add up to all answers.
 */
final class SiteAnswers {

    /** What happened to one answer, from the AI's first reply to what the reader sees. */
    enum Path {
        RIGHT("right", "The answer was right and the checker let it through."),
        MISSED("missed", "The checker missed this mistake, so the wrong answer was shown."),
        FIXED("fixed", "The checker stopped it. The AI was asked again and got it right."),
        WRONG_AGAIN("wrongAgain", "The checker stopped it. The AI was asked again, was wrong again, and the checker missed it, so that wrong answer was shown."),
        HELD_WRONG("heldWrong", "The checker stopped it, and stopped the second try too. The reader is told to check the document."),
        RIGHT_AGAIN("rightAgain", "The checker stopped a right answer by mistake. The second try was right too, and was shown."),
        TURNED_WRONG("turnedWrong", "The checker stopped a right answer by mistake. The second try was wrong, and the checker missed it, so that wrong answer was shown."),
        HELD_RIGHT("heldRight", "The checker stopped a right answer by mistake, and stopped the second try too. The reader is told to check the document.");

        /** Follows the words of an answer whose second reply was unreadable or left the question out. */
        static final String UNUSABLE = "The AI was asked again, but that reply could not be used. The reader is told to check the document.";

        final String code;
        final String words;

        Path(String code, String words) {
            this.code = code;
            this.words = words;
        }

        static Path of(DeskRow.Item i) {
            boolean wrong = i.firstLabel() != Label.CORRECT;
            if (i.firstReason().passed()) return wrong ? MISSED : RIGHT;
            if (i.outcome() == DeskRow.Outcome.HELD) return wrong ? HELD_WRONG : HELD_RIGHT;
            boolean shownWrong = i.shownLabel() != Label.CORRECT;
            if (wrong) return shownWrong ? WRONG_AGAIN : FIXED;
            return shownWrong ? TURNED_WRONG : RIGHT_AGAIN;
        }
    }

    /** One answer. question is null if the test documents have not been generated here. */
    record Answer(DeskRow row, DeskRow.Item item, Path path, Question question) {

        /** Opens this answer on the main page. */
        String link() {
            return "/index.html?doc=" + row.docId() + "&lang=" + row.language() + "&model=" + row.model() + "&q=" + item.questionId();
        }

        /** True if the checker held the answer back because the second reply had no answer to check. */
        boolean unusable() {
            return item.outcome() == DeskRow.Outcome.HELD && item.secondReason() == null;
        }

        /** What happened to this answer, in words. */
        String words() {
            return !unusable() ? path.words : unusableWords(path);
        }

        String truth() {
            return question == null || item.kind() == QuestionKind.ABSENT ? "" : question.answer();
        }
    }

    static String unusableWords(Path p) {
        return (p == Path.HELD_RIGHT ? "The checker stopped a right answer by mistake. " : "The checker stopped it. ") + Path.UNUSABLE;
    }

    final List<Answer> all = new ArrayList<>();
    private final SiteData d;
    private final Map<Path, Integer> counts = new EnumMap<>(Path.class);

    SiteAnswers(SiteData d) {
        this.d = d;
        for (DeskRow r : d.desk) {
            if (r.injected()) continue;
            Renderer.RenderedDoc doc = d.doc(r.docId(), r.language());
            for (DeskRow.Item i : r.items()) {
                Path p = Path.of(i);
                all.add(new Answer(r, i, p, question(doc, i.questionId())));
                counts.merge(p, 1, Integer::sum);
            }
        }
    }

    private static Question question(Renderer.RenderedDoc doc, int id) {
        return doc == null ? null : doc.questions().stream().filter(q -> q.id() == id).findFirst().orElse(null);
    }

    int count(Path... paths) {
        int n = 0;
        for (Path p : paths) n += counts.getOrDefault(p, 0);
        return n;
    }

    /** The same question in English, or null if this one is English already. */
    String english(Answer a) {
        if (a.row.language().equals("en")) return null;
        Question q = question(d.doc(a.row.docId(), "en"), a.item.questionId());
        return q == null ? null : q.text();
    }

    /** /data/answers.json: the published totals, and one small entry per answer. */
    String json() {
        DeskStats s = d.desk(r -> true);
        Map<String, Object> published = new LinkedHashMap<>();
        published.put("answers", s.answers());
        published.put("wrong", s.wrongBefore());
        published.put("caught", s.caught());
        published.put("falseAlarms", s.falseAlarms());
        published.put("shown", s.shown());
        published.put("shownWrong", s.shownWrong());
        published.put("held", s.held());

        Map<String, String> models = new LinkedHashMap<>();
        for (String m : d.models) models.put(m, Html.model(m));
        Map<String, String> langs = new LinkedHashMap<>();
        for (String l : d.langs) langs.put(l, Html.lang(l));
        Map<String, String> words = new LinkedHashMap<>();
        for (Path p : Path.values()) words.put(p.code, p.words);
        for (Path p : List.of(Path.HELD_WRONG, Path.HELD_RIGHT)) words.put(p.code + "Unusable", unusableWords(p));

        Map<String, String> docs = new LinkedHashMap<>();
        Map<String, Map<String, Object>> questions = new LinkedHashMap<>();   // "document-language/number"
        List<Map<String, Object>> answers = new ArrayList<>();
        for (Answer a : all) {
            docs.putIfAbsent(a.row.docId(), SitePages.title(a.row.docId()));
            questions.computeIfAbsent(a.row.docId() + "-" + a.row.language() + "/" + a.item.questionId(), k -> {
                Map<String, Object> q = new LinkedHashMap<>();
                q.put("text", a.item.question());
                q.put("truth", a.truth());
                String en = english(a);
                if (en != null) q.put("english", en);
                return q;
            });
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("doc", a.row.docId());
            m.put("lang", a.row.language());
            m.put("model", a.row.model());
            m.put("pages", Html.pages(a.row.nominalTokens()));
            m.put("q", a.item.questionId());
            m.put("kind", a.item.kind().name());
            m.put("path", a.path.code);
            m.put("said", a.item.firstAnswer());
            m.put("first", a.item.firstReason().name());
            if (a.item.secondAnswer() != null) {
                m.put("again", a.item.secondAnswer());
                m.put("second", a.item.secondReason() == null ? "" : a.item.secondReason().name());
            }
            if (a.unusable()) m.put("unusable", true);
            answers.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("published", published);
        out.put("models", models);
        out.put("langs", langs);
        out.put("docs", docs);
        out.put("words", words);
        out.put("questions", questions);
        out.put("answers", answers);
        return new Gson().toJson(out);
    }
}
