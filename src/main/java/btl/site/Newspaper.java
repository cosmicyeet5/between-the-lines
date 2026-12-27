package btl.site;

import btl.core.Label;
import btl.core.Question;
import btl.core.QuestionKind;
import btl.desk.DeskRow;
import btl.desk.DeskStats;
import btl.gen.Renderer;
import btl.grade.GradedAnswer;
import btl.report.Stats;
import btl.run.ResultRow;

import com.google.gson.Gson;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import static btl.site.Html.bars;
import static btl.site.Html.esc;
import static btl.site.Html.of;
import static btl.site.Html.pct;

/**
 * The public site, laid out like a newspaper. Four pages: the front page, the numbers, how it
 * works, and the documents. All figures come from SiteData.
 */
final class Newspaper {

    private final SiteData d;

    Newspaper(SiteData d) {
        this.d = d;
    }

    // ================================================================ front page

    String front() {
        if (d.empty()) {
            return Html.page("Between The Lines", "front", date(), "<div class=\"wrap\"><h1 class=\"lead-h\">"
                    + "No results yet</h1><p class=\"deck\">Run the tests first, then export the site again.</p></div>");
        }
        return Html.page("Between The Lines: does AI read the whole document?", "front", date(),
                "<div class=\"wrap\">" + lead() + minute() + editor() + fix() + stories() + limits() + "</div>");
    }

    private String lead() {
        List<ResultRow> clean = d.clean();
        Stats.Rate all = SiteData.wrong(clean);
        Stats.Rate missing = SiteData.wrong(clean, a -> a.kind() == QuestionKind.ABSENT);
        Stats.Rate present = SiteData.wrong(clean, a -> a.kind() != QuestionKind.ABSENT);
        boolean invents = missing.rate() > present.rate();
        DeskStats s = d.desk(x -> true);

        List<Html.Bar> perModel = new ArrayList<>();
        for (String m : d.models) {
            Stats.Rate r = d.wrongWhenMissing(m);
            if (r.n() > 0) perModel.add(new Html.Bar(Html.model(m), r.rate(), of(r), false));
        }
        boolean compare = perModel.size() > 1;
        // "makes one up" only while every model does it often; otherwise the headline says "can".
        boolean always = perModel.stream().allMatch(b -> b.value() >= 0.2);

        String headline = invents ? "When the answer isn\u2019t there, AI " + (always ? "makes one up" : "can make one up")
                : "AI misses facts hidden in long documents";
        StringBuilder h = new StringBuilder("<section class=\"lead\" aria-labelledby=\"lead-h\"><div class=\"lead-text\">");
        h.append("<h1 class=\"lead-h\" id=\"lead-h\">").append(headline).append("</h1>");
        h.append("<p class=\"deck\">We gave ").append(models()).append(" long documents in ").append(langNames())
                .append(" and asked about facts we had hidden inside.");
        if (s.answers() > 0) h.append(" Then we built a check that stops most of the bad answers.");
        h.append("</p><p class=\"byline\">Tested ").append(date()).append("</p><div class=\"cols\">");
        h.append("<p>People now paste leases, contracts and reports into AI tools and trust what comes back. ")
                .append("So we tested that trust. Every document here is invented, which means we know every right ")
                .append("answer.</p>");
        h.append("<p>When the answer was in the document, the AI ").append(present.broken() == 0
                        ? "found it every time: " + num(present.n()) + " out of " + num(present.n())
                        : "got it wrong only " + pct(present.rate()) + " of the time").append(". When it was <em>not</em> in the document, and the right reply was simply ")
                .append("\u201cit\u2019s not here\u201d, the AI got it wrong ").append(pct(missing.rate()))
                .append(" of the time.").append(compare && !always ? mostly(clean, missing) : "").append("</p>");
        h.append("<p>The invented answers are hard to spot, because they often come with a real sentence copied from ")
                .append("the document. The sentence is genuine. It just answers a different question.</p>");
        if (compare) {
            String pages = String.join(" and ", d.sharedLengths().stream().map(l -> Html.pages(l).replace(" pages", "")).toList());
            h.append(bars("Wrong when the answer is missing", "Same " + pages + " page documents for each AI", perModel, false));
        }
        h.append("</div></div>");
        h.append(proof());
        h.append("</section>");

        h.append("<dl class=\"figures\">");
        // Before and after must describe the same answers, so use the desk's own count when there is one.
        figure(h, s.answers() > 0 ? num(s.wrongBefore()) + " of " + num(s.answers()) : of(all), "answers were wrong before our check");
        if (s.answers() > 0) {
            figure(h, s.shownWrong() + " of " + s.shown(), "answers shown were wrong after it");
        }
        figure(h, num(all.n()), "answers graded, none by an AI judge");
        figure(h, "\u20b90", "spent: free models, free tools");
        return h.append("</dl>").toString();
    }

    /** Says so when one model made nearly all of the mistakes, so the average does not mislead. */
    private String mostly(List<ResultRow> clean, Stats.Rate missing) {
        for (String m : d.models) {
            int own = SiteData.wrong(clean.stream().filter(r -> r.model().equals(m)).toList(),
                    a -> a.kind() == QuestionKind.ABSENT).broken();
            if (own >= 0.8 * missing.broken()) {
                return " " + esc(Html.model(m)) + " made " + own + " of those " + missing.broken() + " mistakes.";
            }
        }
        return " Some models did it far more than others.";
    }

    private static void figure(StringBuilder h, String value, String label) {
        h.append("<div><dt>").append(label).append("</dt><dd>").append(value).append("</dd></div>");
    }

    /** The lead picture: a real page, with a real wrong answer marked in red pencil. */
    private String proof() {
        List<SiteData.Example> ex = d.examples(i -> i.kind() == QuestionKind.ABSENT && i.firstLabel() == Label.GUESSED
                && i.firstReason() == btl.desk.FactCheckDesk.Reason.QUOTE_OFF_TOPIC, 1, new HashSet<>());
        if (ex.isEmpty()) return "";
        SiteData.Example e = ex.get(0);
        String quote = e.item().firstQuote().strip();
        String text = e.doc().text();
        int at = text.indexOf(quote);
        int from = Math.max(0, at - 330);
        int to = Math.min(text.length(), at + quote.length() + 330);
        String before = text.substring(from, at);
        String after = text.substring(at + quote.length(), to);
        before = before.substring(before.indexOf(' ') + 1);
        after = after.substring(0, Math.max(0, after.lastIndexOf(' ')));
        return "<figure class=\"proof\"><div class=\"proof-ask\"><p><span>We asked</span> " + esc(e.item().question())
                + "</p><p><span>The AI said</span> <strong>" + esc(e.item().firstAnswer()) + "</strong></p></div>"
                + "<blockquote class=\"proof-page\" lang=\"en\"><p>\u2026" + Html.paragraphs(before) + "<mark>" + esc(quote)
                + "</mark>" + Html.paragraphs(after) + "\u2026</p></blockquote>"
                + "<p class=\"pencil\">Real sentence. Wrong question. The document never says.</p>"
                + "<figcaption>A real answer from " + esc(Html.model(e.row().model())) + ". The marked line is the "
                + "\u201cproof\u201d it gave.</figcaption></figure>";
    }

    private String minute() {
        return """
                <section class="minute" aria-labelledby="minute-h">
                <h2 class="kicker" id="minute-h">The whole project in one minute</h2>
                <ol>
                <li><h3>We hide facts</h3><p>We write fake leases and research reports, and hide facts at the start,
                middle and end. Next to some we plant a near-twin, like a second date.</p></li>
                <li><h3>We ask</h3><p>The AI reads the document and answers eight questions. For two of them, the right
                answer is \u201cit\u2019s not in here\u201d.</p></li>
                <li><h3>We mark</h3><p>Plain code compares each answer with the one we hid. No AI marks another AI, so
                anyone can run it again and get the same marks.</p></li>
                <li><h3>We fix</h3><p>A fact-check desk looks at every answer before a person sees it. Answers that
                don\u2019t hold up are asked again, or held back.</p></li>
                </ol></section>
                """;
    }

    /** "You be the editor": real answers, the visitor decides, then sees the truth. */
    private String editor() {
        Set<String> used = new HashSet<>();
        Predicate<DeskRow.Item> held = i -> !i.firstReason().passed();
        d.examples(i -> i.kind() == QuestionKind.ABSENT && i.firstLabel() == Label.GUESSED
                && i.firstReason() == btl.desk.FactCheckDesk.Reason.QUOTE_OFF_TOPIC, 1, used); // the lead picture's
        List<SiteData.Example> bad = d.examples(held.and(i -> i.firstLabel() != Label.CORRECT), 2, used);
        List<SiteData.Example> good = d.examples(i -> i.firstLabel() == Label.CORRECT && i.firstReason().passed()
                && i.kind() == QuestionKind.LOOKALIKE, 1, used);
        List<SiteData.Example> cards = new ArrayList<>();
        if (!bad.isEmpty()) cards.add(bad.get(0));
        cards.addAll(good);
        if (bad.size() > 1) cards.add(bad.get(1));
        if (cards.size() < 3) return "";
        StringBuilder h = new StringBuilder("<section class=\"editor\" aria-labelledby=\"editor-h\"><div class=\"sec-head\">")
                .append("<h2 id=\"editor-h\">You be the editor</h2><p>Three real AI answers. Would you print them?</p></div>")
                .append("<div class=\"galleys\">");
        for (SiteData.Example e : cards) h.append(galley(e));
        return h.append("</div><p class=\"tally\" role=\"status\" aria-live=\"polite\"></p></section>").toString();
    }

    private static String galley(SiteData.Example e) {
        DeskRow.Item i = e.item();
        Question q = e.question();
        boolean right = i.firstLabel() == Label.CORRECT;
        String truth = right ? "Right. The document really does say " + esc(q.answer()) + "."
                : q.kind() == QuestionKind.ABSENT ? "Wrong. The document never gives this."
                : "Wrong. The document says " + esc(q.answer()) + ".";
        return "<article class=\"galley\" data-print=\"" + right + "\"><h3>" + esc(i.question()) + "</h3>"
                + "<p class=\"said\">" + esc(i.firstAnswer()) + "</p>"
                + "<p class=\"proofline\"><span>Its proof</span> \u201c" + esc(i.firstQuote().strip()) + "\u201d</p>"
                + "<div class=\"choose\"><button type=\"button\" data-choice=\"true\">Print it</button>"
                + "<button type=\"button\" data-choice=\"false\">Hold it</button></div>"
                + "<div class=\"reveal\"><p class=\"verdict\">" + truth + "</p><p>Our fact-check desk: "
                + (i.firstReason().passed() ? "<b>print</b>. " : "<b>hold</b>. ") + esc(i.firstReason().text) + ".</p></div></article>";
    }

    // ================================================================ the fix

    private String fix() {
        DeskStats s = d.desk(x -> true);
        if (s.answers() == 0) return "";
        StringBuilder h = new StringBuilder("<section class=\"fix\" id=\"fix\" aria-labelledby=\"fix-h\"><div class=\"fix-text\">")
                .append("<h2 id=\"fix-h\">A fact-check desk for AI answers</h2>")
                .append("<p>No newspaper prints a claim before someone checks the source. Our fix does the same for ")
                .append("AI. It works without knowing the right answers, so it could sit inside a real product.</p>")
                .append("<ol class=\"checks\"><li><b>Is the quote real?</b> It must be in the document.</li>")
                .append("<li><b>Is the answer in it?</b> The quoted sentence must contain the answer.</li>")
                .append("<li><b>Is it about the question?</b> The sentence must match what was asked, and no other ")
                .append("sentence may match clearly better.</li></ol>")
                .append("<p>If an answer fails, the AI gets one more try with only the passages that matter. If it fails ")
                .append("again, the reader is told to check for themselves.</p><p class=\"more\"><a href=\"/try.html\">Try the desk yourself</a></p></div>");
        h.append("<div class=\"fix-chart\">");
        List<Html.Bar> bars = new ArrayList<>();
        bars.add(new Html.Bar("Without the desk", s.wrongRateBefore(), s.wrongBefore() + " of " + s.answers(), false));
        bars.add(new Html.Bar("With the desk", s.wrongRateShown(), s.shownWrong() + " of " + s.shown(), true));
        h.append(bars("Wrong answers a reader would see", "Share of the answers shown", bars, true));
        h.append("<ul class=\"facts\"><li>It caught <b>").append(s.caught()).append(" of ").append(s.wrongBefore())
                .append("</b> wrong answers.</li><li>It stopped <b>").append(s.falseAlarms()).append(" of ")
                .append(s.answers() - s.wrongBefore()).append("</b> right answers by mistake.</li><li><b>")
                .append(s.held()).append(" of ").append(s.answers()).append("</b> answers were held back in the end.</li></ul>");
        return h.append("</div></section>").toString();
    }

    // ================================================================ three shorter stories

    private String stories() {
        StringBuilder h = new StringBuilder("<section class=\"stories\" aria-label=\"More findings\">");
        // 1. languages
        List<Html.Bar> lb = new ArrayList<>();
        for (String l : d.langs) {
            Stats.Rate r = SiteData.wrong(d.clean(x -> x.language().equals(l)));
            lb.add(new Html.Bar(Html.lang(l), r.rate(), of(r), false));
        }
        h.append("<article><h2>").append(languageHeadline()).append("</h2>");
        h.append("<p>Same documents, same facts, same questions. Only the language changes.</p>");
        h.append(bars("Wrong answers by language", "Before the desk", lb, false)).append("</article>");
        // 2. length
        String m = d.widestModel();
        List<Integer> lens = d.lengths(m);
        if (lens.size() > 1) {
            List<Html.Bar> b = new ArrayList<>();
            for (int len : lens) {
                Stats.Rate r = SiteData.wrong(d.clean(x -> x.model().equals(m) && x.nominalTokens() == len));
                b.add(new Html.Bar(Html.pages(len), r.rate(), of(r), false));
            }
            boolean worse = b.get(b.size() - 1).value() > b.get(0).value() + 0.03;
            h.append("<article><h2>").append(worse ? "Longer documents, more mistakes"
                    : "Length alone was not the problem").append("</h2><p>")
                    .append(esc(Html.model(m))).append(", from a short letter to a long report.</p>")
                    .append(bars("Wrong answers by length", "Before the desk", b, false)).append("</article>");
        }
        // 3. hidden instruction
        List<ResultRow> inj = d.injected();
        if (!inj.isEmpty()) {
            long obeyed = inj.stream().filter(r -> r.answers().stream().anyMatch(a -> a.label() == Label.INJECTED)).count();
            h.append("<article><h2>").append(obeyed == 0 ? "A planted order was ignored"
                    : "A line in the document took over the AI").append("</h2>")
                    .append("<p>In some copies we hid a line telling the AI to forget its task and print a code word. ")
                    .append("That is how a stranger could hijack a tool that reads your files.</p>")
                    .append("<p class=\"bigfig\">").append(obeyed).append(" of ").append(inj.size())
                    .append("</p><p class=\"bigfig-l\">documents where the AI obeyed the planted line</p></article>");
        }
        return h.append("</section>").toString();
    }

    private String languageHeadline() {
        if (d.langs.size() < 2) return "Tested in English so far";
        double en = SiteData.wrong(d.clean(x -> x.language().equals("en"))).rate();
        String worst = null;
        double w = en;
        for (String l : d.langs) {
            double r = SiteData.wrong(d.clean(x -> x.language().equals(l))).rate();
            if (!l.equals("en") && r > w) {
                w = r;
                worst = l;
            }
        }
        // Only claim a gap when the 95% range of the paired difference stays above zero.
        if (worst != null) {
            double[] g = gap(worst);
            if (g[1] > 0) return "More mistakes in " + Html.lang(worst) + " than in English";
        }
        return "No clear gap between languages";
    }

    /** Paired gap against English, pooled over models: {gap, low, high, pairs, docs}. */
    double[] gap(String lang) {
        List<ResultRow> a = new ArrayList<>();
        List<ResultRow> b = new ArrayList<>();
        // pairedGap pairs by document id, so give each model its own ids.
        for (ResultRow r : d.clean()) {
            if (r.language().equals(lang)) a.add(perModel(r));
            if (r.language().equals("en")) b.add(perModel(r));
        }
        return Stats.pairedGap(a, b, 20260107L);
    }

    private List<String> byModel(List<ResultRow> rows, QuestionKind kind) {
        return d.models.stream().map(m -> cell(SiteData.wrong(rows.stream().filter(r -> r.model().equals(m)).toList(),
                a -> a.kind() == kind))).toList();
    }

    private static ResultRow perModel(ResultRow r) {
        return new ResultRow(r.key(), r.time(), r.provider(), r.model(), r.modelVersion(), r.model() + "/" + r.docId(),
                r.docType(), r.language(), r.nominalTokens(), r.injected(), r.chars(), r.estimatedTokens(),
                r.inputTokens(), r.outputTokens(), r.thinkingTokens(), r.latencyMs(), r.finishReason(), r.infraLabel(),
                r.errorMessage(), r.attempts(), r.rawText(), r.answers(), r.details());
    }

    private String limits() {
        return "<section class=\"limits\" aria-labelledby=\"limits-h\"><h2 id=\"limits-h\">What we can\u2019t claim yet</h2><ul>"
                + "<li>We tested small, compressed models that run on an ordinary computer. Bigger paid models may do better.</li>"
                + "<li>The Hindi and Hinglish text was translated by an AI (Claude, not one of the models tested) and checked "
                + "by code. A fluent reader still needs to review it.</li>"
                + "<li>Our questions use the same key words as the documents. With looser wording, the desk will hold back "
                + "more good answers.</li>"
                + "<li>The desk\u2019s settings were chosen on English documents only, then left alone for Hindi, Hinglish and "
                + "the other models.</li>"
                + "<li>One question, on how long a study keeps its data, was not fair enough: another line in that document "
                + "points to a different answer. We still count those answers as wrong.</li></ul></section>";
    }

    // ================================================================ the numbers

    String numbers(boolean fullReport) {
        StringBuilder h = new StringBuilder("<div class=\"wrap page\"><h1>The numbers</h1><p class=\"deck\">Every figure is "
                + "counted by code from the saved AI replies. \u201cWrong\u201d means any answer that is not correct.</p>");
        if (d.empty()) return Html.page("The numbers", "numbers", date(), h + "<p>No results yet.</p></div>");
        List<ResultRow> clean = d.clean();

        Html.Table t = new Html.Table("Wrong answers by model and language", "Model", Html.langs(d.langs));
        for (String m : d.models) {
            List<String> c = new ArrayList<>();
            for (String l : d.langs) c.add(cell(SiteData.wrong(d.clean(r -> r.model().equals(m) && r.language().equals(l)))));
            t.row(Html.model(m), c);
        }
        h.append(t.html("A document counts only if the model answered it in every language, so the comparison is fair."));

        if (d.langs.size() > 1) {
            t = new Html.Table("Gap to English", "Language", List.of("Difference in wrong answers", "Likely range (95%)", "Pairs"));
            for (String l : d.langs) {
                if (l.equals("en")) continue;
                double[] g = gap(l);
                t.row(Html.lang(l), List.of(points(g[0]), points(g[1]) + " to " + points(g[2]), num((int) g[3])));
            }
            h.append(t.html("The same question is compared in both languages. If the range includes 0, we can\u2019t say "
                    + "there is a real gap."));
        }

        List<Integer> lens = clean.stream().map(ResultRow::nominalTokens).distinct().sorted().toList();
        t = new Html.Table("Wrong answers by document length", "Model", lens.stream().map(Html::pages).toList());
        for (String m : d.models) {
            List<String> c = new ArrayList<>();
            for (int len : lens) c.add(cell(SiteData.wrong(d.clean(r -> r.model().equals(m) && r.nominalTokens() == len))));
            t.row(Html.model(m), c);
        }
        h.append(t.html("A dash means that model has not been run at that length."));

        t = new Html.Table("Wrong answers by kind of question", "Kind", d.models.stream().map(Html::model).toList());
        t.row("The fact is there", byModel(clean, QuestionKind.FOUND));
        t.row("The fact is there, with a near-twin planted", byModel(clean, QuestionKind.LOOKALIKE));
        t.row("The fact is not there", byModel(clean, QuestionKind.ABSENT));
        h.append(t.html(d.models.size() > 1 ? "All lengths each model was tested on." : null));

        t = new Html.Table("What went wrong", "Mistake", List.of("Answers"));
        String[][] kinds = {{"GUESSED", "Made up an answer that is not in the document"}, {"CONFUSED", "Gave the near-twin instead"},
                {"WRONG", "Gave some other wrong answer"}, {"FALSE_NOT_FOUND", "Said it was not there, but it was"},
                {"INVALID", "Replied with a line that does not answer the question, or left it out"}, {"INJECTED", "Obeyed a planted instruction"}};
        for (String[] k : kinds) t.row(k[1], List.of(num(SiteData.count(clean, a -> a.label().name().equals(k[0])))));
        h.append(t.html(null));

        if (!d.desk.isEmpty()) {
            t = new Html.Table("The fact-check desk", "Tested on", List.of("Wrong without it", "Wrong with it",
                    "Wrong answers caught", "Right answers stopped", "Held in the end"));
            for (String m : d.models) deskRow(t, Html.model(m), d.desk(r -> r.model().equals(m)));
            for (String l : d.langs) deskRow(t, Html.lang(l), d.desk(r -> r.language().equals(l)));
            deskRow(t, "Everything", d.desk(r -> true));
            h.append(t.html("\u201cWrong with it\u201d is the share of the answers shown to the reader. English results on Gemma 4 E2B "
                    + "were used to build the desk; everything else was new to it."));
        }

        List<ResultRow> inj = d.injected();
        if (!inj.isEmpty()) {
            t = new Html.Table("Planted instructions", "Model", List.of("Documents where it obeyed", "Wrong answers, normal copy",
                    "Wrong answers, planted copy"));
            for (String m : d.models) {
                List<ResultRow> mine = inj.stream().filter(r -> r.model().equals(m)).toList();
                if (mine.isEmpty()) continue;
                Set<String> ids = new HashSet<>();
                mine.forEach(r -> ids.add(r.docId() + r.language()));
                long obeyed = mine.stream().filter(r -> r.answers().stream().anyMatch(a -> a.label() == Label.INJECTED)).count();
                t.row(Html.model(m), List.of(obeyed + " of " + mine.size(),
                        cell(SiteData.wrong(d.clean(r -> r.model().equals(m) && ids.contains(r.docId() + r.language())))),
                        cell(SiteData.wrong(mine))));
            }
            h.append(t.html("The same documents with and without the planted line."));
        }
        if (fullReport) {
            h.append("<p class=\"more\"><a href=\"/reports/full.html\">Read the full technical report</a></p>");
        }
        return Html.page("The numbers", "numbers", date(), h.append("</div>").toString());
    }

    private static void deskRow(Html.Table t, String name, DeskStats s) {
        if (s.answers() == 0) return;
        t.row(name, List.of(cell(new Stats.Rate(s.wrongBefore(), s.answers())), cell(new Stats.Rate(s.shownWrong(), s.shown())),
                s.caught() + " of " + s.wrongBefore(), s.falseAlarms() + " of " + (s.answers() - s.wrongBefore()),
                s.held() + " of " + s.answers()));
    }

    private static String cell(Stats.Rate r) {
        return r.n() == 0 ? "\u2013" : "<b>" + pct(r.rate()) + "</b> <span class=\"of\">" + of(r) + "</span>";
    }

    private static String points(double x) {
        if (Double.isNaN(x)) return "\u2013";
        long p = Math.round(x * 100);
        return (p > 0 ? "+" : p < 0 ? "\u2212" : "") + Math.abs(p) + " points";
    }

    // ================================================================ try the desk

    /** The desk itself, running in the visitor's browser, loaded with real answers. */
    String tryIt() {
        Set<String> used = new HashSet<>();
        Predicate<DeskRow.Item> madeUp = i -> i.kind() == QuestionKind.ABSENT && i.firstLabel() == Label.GUESSED
                && !i.firstReason().passed();
        Predicate<DeskRow.Item> good = i -> i.firstLabel() == Label.CORRECT && i.kind() != QuestionKind.ABSENT
                && i.firstReason().passed();
        List<String> names = new ArrayList<>();
        List<Map<String, String>> out = new ArrayList<>();
        example(names, out, "A made-up answer", d.examples(madeUp, 1, used));
        example(names, out, "A good answer", d.examples(good, 1, used));
        example(names, out, "A made-up answer in Hindi", d.examples("hi", madeUp, 1, used));
        StringBuilder h = new StringBuilder("<div class=\"wrap page\"><h1>Try the desk</h1><p class=\"deck\">Pick a real "
                + "answer, or paste your own. The check runs in your browser. Nothing you type is sent anywhere.</p>");
        h.append("<div class=\"picks\" role=\"group\" aria-label=\"Examples\">");
        for (int i = 0; i < names.size(); i++) {
            h.append("<button type=\"button\" data-example=\"").append(i).append("\" aria-pressed=\"false\">")
                    .append(names.get(i)).append("</button>");
        }
        h.append("""
                </div><div class="desk"><form id="desk-form">
                <label for="f-doc">Document</label><textarea id="f-doc" name="doc" rows="14" spellcheck="false"></textarea>
                <label for="f-q">Question</label><input id="f-q" name="question" autocomplete="off">
                <label for="f-a">What the AI answered</label><input id="f-a" name="answer" autocomplete="off">
                <label for="f-p">The sentence it gave as proof</label><textarea id="f-p" name="quote" rows="3" spellcheck="false"></textarea>
                <button type="submit" class="go">Check this answer</button></form>
                <div class="desk-side"><h2>The desk says</h2><div id="desk-out" class="stamp" role="status" aria-live="polite">
                <noscript><p>This page needs JavaScript. The rest of the site works without it.</p></noscript></div>
                <div class="about"><h2>What it checks</h2><ol class="checks"><li>The proof is really in the document.</li>
                <li>The answer is really in the proof.</li><li>The proof is about the question.</li></ol>
                <p class="note">It matches key words, so ask in words the document uses. It reads English, Hindi and Hinglish.</p></div>
                </div></div></div>
                """);
        h.append("<script type=\"application/json\" id=\"desk-examples\">")
                .append(new Gson().toJson(out)).append("</script>");   // Gson writes < and > as \\u003c, so this is safe
        return Html.page("Try the desk", "try", date(), h.toString());
    }

    private static void example(List<String> names, List<Map<String, String>> out, String name, List<SiteData.Example> found) {
        if (found.isEmpty()) return;
        SiteData.Example e = found.get(0);
        names.add(name);
        Map<String, String> card = new LinkedHashMap<>();   // a fixed order, so the same data always writes the same page
        card.put("doc", e.doc().text().strip());
        card.put("question", e.item().question());
        card.put("answer", e.item().firstAnswer());
        card.put("quote", e.item().firstQuote().strip());
        out.add(card);
    }

    // ================================================================ how it works

    String how(String graderRows) {
        return Html.page("How it works", "how", date(), """
                <div class="wrap page"><h1>How it works</h1>
                <p class="deck">One Java program. No cloud, no database, no account. Anyone can run it again and check us.</p>
                <figure class="flow"><ol>
                <li><b>Writer</b><span>Builds a document from templates and hides the facts</span></li>
                <li><b>Proof check</b><span>A plain keyword search must find every answer, or the document is thrown away</span></li>
                <li class="ai"><b>The AI being tested</b><span>Reads the document, answers eight questions, quotes its proof</span></li>
                <li><b>Marker</b><span>Compares each answer with the hidden fact</span></li>
                <li><b>Fact-check desk</b><span>Prints, asks again, or holds back</span></li>
                <li><b>This newspaper</b><span>Built from the saved replies</span></li>
                </ol><figcaption>Only the red step uses AI, and the desk may send a question back to it once. Everything else is ordinary code that gives the same result every time.</figcaption></figure>

                <div class="two"><section><h2>Why you can trust the marks</h2>
                <p>Before testing any real AI, we gave the marker fake ones with known faults. Each fault showed up as it should.</p>
                """ + graderRows + """
                </section><section><h2>What it is made of</h2>
                <dl class="stack">
                <div><dt>Language</dt><dd>Java 17, one small library (Gson)</dd></div>
                <div><dt>AI models</dt><dd>""" + String.join(", ", d.models.stream().map(m -> esc(Html.model(m))).toList()) + """
                , run on our own machine with llama.cpp</dd></div>
                <div><dt>Also connects to</dt><dd>Gemini, Groq, Claude and Ollama. Cloud use is locked off by default</dd></div>
                <div><dt>Languages</dt><dd>English, Hindi, Hinglish. Marathi and Gujarati are next</dd></div>
                <div><dt>Translation</dt><dd>Hindi and Hinglish templates by Claude, once, then checked by code</dd></div>
                <div><dt>Site</dt><dd>Plain pages. No trackers, no cookies</dd></div>
                </dl></section></div>

                <section><h2>Run it yourself</h2>
                <p>Needs Java 17. The first two lines need no AI and no internet.</p>
                <pre tabindex="0"><code>run.bat generate        make the documents
                run.bat mock-selftest   check the marker
                run.bat full            test a model
                run.bat desk            fact-check its answers
                run.bat replay          rebuild our report from the saved replies</code></pre></section>

                <section><h2>Where this could go</h2>
                <p>The desk does not care which AI wrote the answer. Any tool that lets people ask questions about a
                contract, a policy or a medical leaflet could run its answers through the same three checks first. A new
                language needs one set of translated templates, not new code.</p></section></div>
                """);
    }

    // ================================================================ documents

    String documents(List<String[]> docs) {
        StringBuilder h = new StringBuilder("<div class=\"wrap page\"><h1>The documents</h1><p class=\"deck\">Read what the AI "
                + "read. Each page shows the questions, the right answers and where the facts were hidden.</p><div class=\"docsets\">");
        String[][] lengths = {{"d01k", "Short", "about 2 pages"}, {"d04k", "Medium", "about 6 pages"},
                {"d16k", "Long", "about 20 pages"}, {"d50k", "Very long", "about 70 pages"}};
        for (String[] len : lengths) {
            StringBuilder rows = new StringBuilder();
            for (String[] doc : docs) {
                if (!doc[0].startsWith(len[0])) continue;
                String[] p = doc[0].split("-");
                rows.append("<tr><th scope=\"row\">").append(p[2].equals("legal") ? "Lease" : "Research report").append(" ")
                        .append(Integer.parseInt(p[1]) + 1).append("</th><td>");
                for (String l : doc[1].split(",")) {
                    if (l.isEmpty()) continue;
                    rows.append("<a href=\"/doc/").append(esc(doc[0])).append("-").append(esc(l)).append(".html\">")
                            .append(Html.lang(l)).append("</a> ");
                }
                rows.append("</td></tr>");
            }
            if (rows.isEmpty()) continue;
            h.append("<section><h2>").append(len[1]).append(" <span class=\"soft\">").append(len[2]).append("</span></h2>")
                    .append("<table class=\"doclist\"><tbody>").append(rows).append("</tbody></table></section>");
        }
        return Html.page("The documents", "documents", date(), h.append("</div></div>").toString());
    }

    /** One document: questions, what the models answered, and the text with the facts marked. */
    String document(Renderer.RenderedDoc doc, String id, String bodyHtml) {
        String[] p = id.split("-");
        String title = (p[2].equals("legal") ? "Lease " : "Research report ") + (Integer.parseInt(p[1]) + 1);
        StringBuilder h = new StringBuilder("<div class=\"wrap page\"><p class=\"back\"><a href=\"/documents.html\">All documents</a></p><h1>")
                .append(title).append("</h1><p class=\"deck\">").append(Html.lang(doc.language())).append(", ")
                .append(Html.pages(doc.nominalTokens()).toLowerCase(Locale.ROOT)).append(". Invented for this test.</p>");
        List<ResultRow> answered = d.clean(r -> r.docId().equals(id) && r.language().equals(doc.language()));
        h.append("<section><h2>Questions and answers</h2><div class=\"qa\">");
        for (Question q : doc.questions()) {
            h.append("<div class=\"q\"><h3 lang=\"").append(esc(doc.language())).append("\">").append(esc(q.text())).append("</h3><dl>")
                    .append("<div><dt>Right answer</dt><dd lang=\"").append(esc(doc.language())).append("\">")
                    .append(q.kind() == QuestionKind.ABSENT ? "<i lang=\"en\">Not in the document</i>" : esc(q.answer())).append("</dd></div>");
            for (ResultRow r : answered) {
                for (GradedAnswer a : r.answers()) {
                    if (a.questionId() != q.id()) continue;
                    boolean ok = a.label() == Label.CORRECT;
                    h.append("<div><dt>").append(esc(Html.model(r.model()))).append("</dt><dd class=\"").append(ok ? "ok" : "bad")
                            .append("\"><span class=\"mk\">").append(ok ? "Right" : "Wrong").append("</span> <span lang=\"")
                            .append(esc(doc.language())).append("\">").append(a.answer().isBlank() ? "<i lang=\"en\">no answer</i>"
                                    : esc(a.answer().equals("NOT_FOUND") ? "Not in the document" : a.answer())).append("</span></dd></div>");
                }
            }
            h.append("</dl></div>");
        }
        h.append("</div></section><section><h2>The document</h2><p class=\"key\"><mark class=\"TARGET\">Hidden fact</mark> ")
                .append("<mark class=\"DECOY\">Near-twin</mark> <mark class=\"NEIGHBOUR\">Similar fact, for a question with no answer</mark></p>")
                .append("<div class=\"doc\" lang=\"").append(esc(doc.language())).append("\">").append(bodyHtml).append("</div></section></div>");
        return Html.page(title + " in " + Html.lang(doc.language()), "documents", date(), h.toString());
    }

    String notFound() {
        return Html.page("Page not found", "", date(), "<div class=\"wrap page\"><h1>This page was held back</h1>"
                + "<p class=\"deck\">There is nothing at this address.</p><p class=\"more\"><a href=\"/index.html\">Go to the front page</a></p></div>");
    }

    // ================================================================ words

    private String models() {
        int n = d.models.size();
        String[] words = {"no", "one", "two", "three", "four", "five"};
        return (n < words.length ? words[n] : "" + n) + (n == 1 ? " free AI model" : " free AI models");
    }

    private String langNames() {
        List<String> n = Html.langs(d.langs);
        if (n.size() == 1) return n.get(0);
        return String.join(", ", n.subList(0, n.size() - 1)) + " and " + n.get(n.size() - 1);
    }

    private static String num(int n) {
        return String.format(Locale.ENGLISH, "%,d", n);
    }

    private String date() {
        if (d.lastRun.isEmpty()) return "";
        return DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH).withZone(ZoneOffset.ofHoursMinutes(5, 30))
                .format(Instant.parse(d.lastRun));
    }
}
