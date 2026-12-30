package btl.site;

import btl.core.Label;
import btl.core.QuestionKind;
import btl.desk.DeskRow;
import btl.desk.DeskStats;
import btl.gen.LanguagePack;
import btl.gen.Renderer;
import btl.report.Stats;
import btl.run.ResultRow;
import com.google.gson.Gson;

import java.io.IOException;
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

import static btl.site.Html.esc;
import static btl.site.Html.of;
import static btl.site.Html.pct;

/**
 * The three pages of the site: the prototype itself, the results, and how it works.
 * All figures come from SiteData. The same prototype page is used on the public site
 * (saved answers) and in "run.bat ui" (saved answers, plus a live AI on this computer).
 */
final class SitePages {

    private final SiteData d;

    SitePages(SiteData d) {
        this.d = d;
    }

    // ================================================================ the prototype

    String app() throws IOException {
        Map<String, Object> boot = new LinkedHashMap<>();
        boot.put("docs", documents());
        Map<String, String> models = new LinkedHashMap<>();
        for (String m : d.models) models.put(m, Html.model(m));
        boot.put("models", models);
        boot.put("tested", date());
        boot.put("prompt", LanguagePack.english().prompt);
        boot.put("start", start());
        return Html.page("Between The Lines", "app", APP + "<script type=\"application/json\" id=\"boot\">"
                + new Gson().toJson(boot) + "</script>");   // Gson writes < and > as \\u003c, so this is safe
    }

    /** Tested documents: id, name, languages. Sorted shortest first. */
    private List<Map<String, Object>> documents() {
        Map<String, Map<String, Object>> out = new java.util.TreeMap<>();
        for (DeskRow r : d.desk) {
            if (r.injected()) continue;
            out.computeIfAbsent(r.docId(), id -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", id);
                m.put("name", title(id) + " (" + Html.pages(r.nominalTokens()) + ")");
                m.put("langs", d.langs);
                return m;
            });
        }
        return new ArrayList<>(out.values());
    }

    static String title(String id) {
        String[] p = id.split("-");
        return (p[2].equals("legal") ? "Lease " : "Research report ") + (Integer.parseInt(p[1]) + 1);
    }

    /** The first screen: a made-up answer that the checker stops, so the point is visible at once. */
    private Map<String, Object> start() {
        List<SiteData.Example> ex = d.examples(i -> i.kind() == QuestionKind.ABSENT && i.firstLabel() == Label.GUESSED
                && i.firstReason() == btl.desk.FactCheckDesk.Reason.QUOTE_OFF_TOPIC, 1, new HashSet<>());
        Map<String, Object> m = new LinkedHashMap<>();
        if (ex.isEmpty()) return m;
        m.put("doc", ex.get(0).row().docId());
        m.put("lang", ex.get(0).row().language());
        m.put("model", ex.get(0).row().model());
        m.put("question", ex.get(0).item().questionId());
        return m;
    }

    /** One document in one language: its text, the questions with the truth, and every saved answer. */
    String documentData(Renderer.RenderedDoc doc, String id) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("text", doc.text().strip());
        List<Map<String, Object>> qs = new ArrayList<>();
        doc.questions().forEach(q -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", q.id());
            m.put("text", q.text());
            m.put("truth", q.kind() == QuestionKind.ABSENT ? "" : q.answer());
            qs.add(m);
        });
        out.put("questions", qs);
        Map<String, Object> answers = new LinkedHashMap<>();
        for (DeskRow r : d.desk) {
            if (r.injected() || !r.docId().equals(id) || !r.language().equals(doc.language())) continue;
            Map<String, Object> mine = new LinkedHashMap<>();
            for (DeskRow.Item i : r.items()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("answer", i.firstAnswer());
                m.put("quote", i.firstQuote());
                m.put("right", i.firstLabel() == Label.CORRECT);
                if (i.secondAnswer() != null) {
                    Map<String, Object> again = new LinkedHashMap<>();   // keeps its order, so every export is identical
                    again.put("answer", i.secondAnswer());
                    again.put("quote", i.secondQuote() == null ? "" : i.secondQuote());
                    again.put("right", i.secondLabel() == Label.CORRECT);
                    m.put("again", again);
                }
                mine.put(String.valueOf(i.questionId()), m);
            }
            answers.put(r.model(), mine);
        }
        out.put("answers", answers);
        return new Gson().toJson(out);
    }

    private static final String APP = """
            <div class="wrap">
            <h1>Can you trust what the AI says?</h1>
            <p class="lead">Ask an AI about a document. Our checker then looks for proof in that document, and stops answers that don\u2019t hold up.</p>
            <noscript><style>.tabs,.setup,.grid,#page{display:none!important}</style><p class="box">This page needs JavaScript. The <a href="/results.html">results</a> work without it.</p></noscript>
            <div class="tabs" role="group" aria-label="Which document">
            <button type="button" id="tab-test" aria-pressed="true">Use a test document</button>
            <button type="button" id="tab-own" aria-pressed="false">Use your own document</button></div>

            <section id="setup-test" class="setup" aria-label="Test document">
            <label>Document<select id="doc"></select></label>
            <label>Language<select id="lang"></select></label>
            <label>AI<select id="model"></select></label></section>

            <section id="setup-own" class="own" aria-label="Your document" hidden>
            <label for="own-doc">Paste your document</label><textarea id="own-doc" rows="8" spellcheck="false"></textarea>
            <label for="own-q">Your question</label><input id="own-q" autocomplete="off">
            <div id="own-live" hidden><label for="own-model">AI</label><select id="own-model"></select>
            <button type="button" id="own-ask" class="main">Ask and check</button></div>
            <div id="own-paste"><p class="hint" id="paste-how">Works with ChatGPT, Gemini, Claude or any other AI chat.</p>
            <div class="row"><button type="button" id="copy">Copy the prompt</button><span id="copied" role="status"></span></div>
            <label for="own-reply">Paste the AI\u2019s reply here</label><textarea id="own-reply" rows="4" spellcheck="false"></textarea>
            <button type="button" id="own-check" class="main">Check the reply</button></div></section>

            <div class="grid"><section id="ask" class="step" aria-labelledby="h-ask"><h2 id="h-ask"><span>1</span>Pick a question</h2>
            <div id="questions" class="qs" role="group" aria-labelledby="h-ask"></div></section>
            <div id="result" aria-live="polite"></div></div>

            <div id="page" class="step"><h2 id="h-page">The document</h2>
            <p class="hint" id="page-hint"></p><div id="text" class="paper" tabindex="0" role="region" aria-labelledby="h-page"></div></div>
            </div>
            """;

    // ================================================================ break it

    /** The attack bench: change an answer the way an AI might get it wrong, and see if the checker notices. */
    String breakIt() {
        return Html.page("Break it", "break", """
                <div class="wrap"><h1>Try to fool our checker</h1></div>
                """);
    }

    // ================================================================ the results

    String results(boolean fullReport) {
        if (d.empty()) {
            return Html.page("Results", "results", "<div class=\"wrap\"><h1>Results</h1><p class=\"lead\">No results yet.</p></div>");
        }
        List<ResultRow> clean = d.clean();
        SiteAnswers a = new SiteAnswers(d);
        DeskStats s = d.desk(x -> true);
        Stats.Rate all = SiteData.wrong(clean);
        String lead = "We asked " + models() + " " + num(all.n()) + " questions about leases and reports we wrote ourselves, so we know every right answer. ";
        StringBuilder h = new StringBuilder();
        if (s.answers() == 0) {
            h.append("<div class=\"wrap\"><h1>Results</h1><p class=\"lead\">").append(lead).append("They got ").append(num(all.broken())).append(" wrong.</p></div>");
        } else {
            int absent = ResultsParts.wrongWhenAbsent(a);
            boolean mostly = absent * 2 > s.wrongBefore();
            h.append(ResultsParts.field(a, s, mostly ? "Most mistakes came when the document had no answer" : "What the AIs got wrong",
                    lead + "They got " + num(s.wrongBefore()) + " wrong." + (mostly ? " For " + num(absent)
                            + " of those, the right reply was \u201cit\u2019s not in here\u201d." : "")));
            h.append(ResultsParts.list(a, d));
        }
        findings(h, s);
        if (s.answers() > 0) h.append(ResultsParts.rerun(s));
        h.append(ResultsParts.limits(d, a)).append("<div class=\"wrap\"><details class=\"all-numbers\"><summary>All the numbers</summary>");
        numbers(h, clean);
        if (fullReport) h.append("<p><a href=\"/reports/full.html\">Full technical report</a></p>");
        return Html.page("Results", "results", h.append("</details></div>").toString());
    }

    /** Four measured results, each with its sample size and 95% range. */
    private void findings(StringBuilder h, DeskStats s) {
        h.append("<section class=\"wrap findings\"><h2>What we measured</h2><p>Tested ").append(date()).append(" in ").append(langNames())
                .append(". The bar is what we counted. The thin line is the 95% range: the true rate is probably somewhere inside it. ")
                .append("Questions about the same document are not fully separate, so the true ranges are a little wider.</p>");
        List<ResultsParts.Row> b = new ArrayList<>();
        Stats.Rate worst = new Stats.Rate(0, 1);
        String worstModel = "";
        for (String m : d.models) {
            Stats.Rate r = d.wrongWhenMissing(m);
            if (r.n() == 0) continue;
            b.add(new ResultsParts.Row(Html.model(m), r));
            if (r.rate() > worst.rate()) {
                worst = r;
                worstModel = Html.model(m);
            }
        }
        h.append(ResultsParts.finding(worst.broken() == 0 ? "No AI answered when the answer was missing"
                        : "When the answer was missing, " + esc(worstModel) + " got it wrong " + pct(worst.rate()) + " of the time",
                "The answer was not in the document, so the right reply was \u201cit\u2019s not in here\u201d. Only documents that every AI was given are compared.",
                "Wrong when the document has no answer", b));

        if (s.answers() > 0) {
            Stats.Rate caught = new Stats.Rate(s.caught(), s.wrongBefore());
            Stats.Rate alarms = new Stats.Rate(s.falseAlarms(), s.answers() - s.wrongBefore());
            h.append(ResultsParts.finding("The checker caught " + s.caught() + " of " + s.wrongBefore() + " wrong answers",
                    "That is " + pct(caught.rate()) + ", likely " + ResultsParts.range(Stats.wilson(caught)) + ". It also stopped " + Html.of(alarms)
                            + " right answers by mistake: " + ResultsParts.pct1(alarms.rate()) + ", likely " + ResultsParts.range(Stats.wilson(alarms)) + ".",
                    "Wrong answers among those a reader would see",
                    List.of(new ResultsParts.Row("Without the checker", new Stats.Rate(s.wrongBefore(), s.answers())),
                            new ResultsParts.Row("With the checker", new Stats.Rate(s.shownWrong(), s.shown())))));
        }

        b = new ArrayList<>();
        for (String l : d.langs) b.add(new ResultsParts.Row(Html.lang(l), SiteData.wrong(d.clean(x -> x.language().equals(l)))));
        h.append(ResultsParts.finding(languageHeadline(), languageNote(), "Wrong answers by language, before the checker", b));

        String m = d.widestModel();
        List<Integer> lens = d.lengths(m);
        if (lens.size() > 1) {
            b = new ArrayList<>();
            for (int len : lens) {
                b.add(new ResultsParts.Row(Html.pages(len), SiteData.wrong(d.clean(x -> x.model().equals(m) && x.nominalTokens() == len))));
            }
            double[] g = Stats.difference(b.get(0).rate(), b.get(b.size() - 1).rate());
            String title = g[1] > 0 ? "The longest documents had more mistakes" : g[2] < 0 ? "The longest documents had fewer mistakes"
                    : "We can\u2019t say that long documents are harder";
            h.append(ResultsParts.finding(title, "Between " + b.get(0).label() + " and " + b.get(b.size() - 1).label() + " the difference is "
                            + points(g[0]) + ", likely between " + points(g[1]) + " and " + points(g[2]) + (g[1] <= 0 && g[2] >= 0
                            ? ". That includes no difference at all." : ".") + " Only " + esc(Html.model(m)) + " was tested on every length.",
                    "Wrong answers from " + Html.model(m) + ", before the checker", b));
        }
        h.append("</section>");
    }

    /** Each language against English, and the size of gap this test could have missed. */
    private String languageNote() {
        StringBuilder h = new StringBuilder("The documents and questions are the same. Only the language changes.");
        double miss = 0;
        boolean clear = false;
        for (String l : d.langs) {
            if (l.equals("en")) continue;
            double[] g = gap(l);
            if (g[3] == 0) continue;
            h.append(" ").append(Html.lang(l)).append(" against English: ").append(points(g[0])).append(", likely between ")
                    .append(points(g[1])).append(" and ").append(points(g[2])).append(".");
            miss = Math.max(miss, Math.max(Math.abs(g[1]), Math.abs(g[2])));
            clear |= g[1] > 0 || g[2] < 0;
        }
        if (!clear && miss > 0) {
            h.append(" A gap of up to about ").append((int) Math.ceil(miss * 100 - 0.05)).append(" points could still be hiding in a test this small.");
        }
        return h.toString();
    }

    private void numbers(StringBuilder h, List<ResultRow> clean) {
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
        String[][] kinds = {{"GUESSED", "Gave an answer although the document has none"}, {"CONFUSED", "Gave the near-twin instead"},
                {"WRONG", "Gave some other wrong answer"}, {"FALSE_NOT_FOUND", "Said it was not there, but it was"},
                {"INVALID", "Replied with a line that does not answer the question, or left it out"}, {"INJECTED", "Obeyed a planted instruction"}};
        for (String[] k : kinds) t.row(k[1], List.of(num(SiteData.count(clean, a -> a.label().name().equals(k[0])))));
        h.append(t.html("An answer counted here was not always invented. Some are real sentences copied from another part of the document."));

        if (!d.desk.isEmpty()) {
            t = new Html.Table("The checker", "Tested on", List.of("Wrong without it", "Wrong with it",
                    "Wrong answers caught", "Right answers stopped", "Stopped in the end"));
            for (String m : d.models) deskRow(t, Html.model(m), d.desk(r -> r.model().equals(m)));
            for (String l : d.langs) deskRow(t, Html.lang(l), d.desk(r -> r.language().equals(l)));
            deskRow(t, "Everything", d.desk(r -> true));
            h.append(t.html("\u201cWrong with it\u201d is the share of the answers shown to the reader. The checker\u2019s limits were "
                    + "set on Gemma 4 E2B\u2019s English answers. One rule was added later, after reading the Hindi replies."));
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
        double p = Math.round(x * 1000) / 10.0;
        return (p > 0 ? "+" : p < 0 ? "\u2212" : "") + String.format(Locale.ENGLISH, "%.1f", Math.abs(p)) + " points";
    }

    // ================================================================ how it works

    String how(String graderRows) {
        return Html.page("How it works", "how", """
                <div class="wrap"><h1>How it works</h1>
                <p class="lead">Only step 2 uses AI. The rest is ordinary code, so the same answer always gets the same verdict.</p>
                <ol class="flow">
                <li><h2>You give a document and a question</h2><p>A lease, a report, a policy. English, Hindi or Hinglish.</p></li>
                <li class="ai"><h2>The AI answers and quotes its proof</h2><p>It must copy the exact sentence its answer came from, or say the
                answer is not there.</p></li>
                <li><h2>Our checker tests the proof</h2><ul><li>Is the quote really in the document?</li>
                <li>Does that sentence give this answer?</li><li>Is that sentence about the question?</li></ul>
                <p>If the AI says \u201cnot there\u201d, the checker searches the document itself.</p></li>
                <li><h2>If it fails, the AI gets one more try</h2><p>This time it sees only the parts of the document that best match the question.</p></li>
                <li><h2>You see the answer, or a warning</h2><p>If the second try fails too, you are told to check for yourself.</p></li>
                </ol>

                <section><h2>How we tested it</h2>
                <p>We wrote 20 fake leases and research reports and hid facts in them. For 2 of every 8 questions the answer is
                missing on purpose. Next to some facts we put a similar one, to try to confuse the AI. The checker never sees the right answers.</p>
                <p>First we ran the marking code on fake AIs with known faults, to see if it marks correctly. It did:</p>
                """ + graderRows + """
                </section>

                <section><h2>Run it with a live AI on your computer</h2>
                <p>You need Java 17 and <a href="https://ollama.com/download" rel="noopener">Ollama</a>, which is free. Then:</p>
                <pre tabindex="0"><code>ollama pull gemma4:e2b
                run.bat ui</code></pre>
                <p>On a Mac or Linux, use <code>./run.sh ui</code>. This same page opens, and \u201cUse your own document\u201d gets an
                <b>Ask and check</b> button. Nothing leaves your computer.</p></section>

                <section><h2>Built with</h2><p>Java 17, one small library (Gson), and plain web pages. AIs tested:
                """ + String.join(", ", d.models.stream().map(m -> esc(Html.model(m))).toList()) + """
                . Cost: \u20b90.</p></section></div>
                """);
    }

    String notFound() {
        return Html.page("Page not found", "", "<div class=\"wrap\"><h1>Page not found</h1>"
                + "<p class=\"lead\"><a href=\"/index.html\">Go to the start page</a></p></div>");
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
