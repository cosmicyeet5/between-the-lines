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

import static btl.site.Html.bars;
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
        boot.put("mistakes", mistakes());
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

    /** Every wrong answer the checker stopped, as {document, language, AI, question}, for "show another mistake". */
    private List<List<String>> mistakes() {
        List<List<String>> out = new ArrayList<>();
        for (DeskRow r : d.desk) {
            if (r.injected() || d.doc(r.docId(), r.language()) == null) continue;
            for (DeskRow.Item i : r.items()) {
                if (i.firstLabel() == Label.CORRECT || i.firstReason().name().startsWith("PASSED")) continue;
                out.add(List.of(r.docId(), r.language(), r.model(), String.valueOf(i.questionId())));
            }
        }
        return out;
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
            <div class="desk baize"><div class="side">
            <h1 data-t="h1">Can you trust what the AI says?</h1>
            <p class="sub" data-t="lead">Ask an AI about a document. Our checker looks for proof in that document, and stops answers that don\u2019t hold up.</p>
            <noscript><style>.bar,.pickers,.qsheet,.stage,.below{display:none!important}</style><p class="alert">This page needs JavaScript. The <a href="/results.html">results</a> work without it.</p></noscript>
            <div class="bar"><div class="mode" role="group" aria-label="Which document" data-t-label="modeLabel">
            <button type="button" id="tab-test" aria-pressed="true" data-t="tabTest">Test document</button>
            <button type="button" id="tab-own" aria-pressed="false" data-t="tabOwn">Your own document</button></div>
            <button type="button" id="ui-lang" class="quiet"></button></div>

            <div id="setup-test">
            <div class="pickers">
            <label class="wide"><span data-t="doc">Document</span><select id="doc"></select></label>
            <label><span data-t="lang">Language</span><select id="lang"></select></label>
            <label><span data-t="model">AI</span><select id="model"></select></label></div>
            <div class="qsheet"><h2 id="h-ask" data-t="pick">Pick a question</h2>
            <div id="questions" class="qs" role="group" aria-labelledby="h-ask"></div></div>
            <p class="tip" id="keys" data-t="keys">The up and down arrow keys move through the questions.</p></div>

            <div id="setup-own" class="own-form" hidden>
            <div class="field"><div class="head"><label for="own-doc" data-t="ownDoc">Your document</label>
            <button type="button" id="own-open" class="quiet"><span data-icon="file"></span><span data-t="openFile">Open a .txt file</span></button></div>
            <input type="file" id="own-file" accept=".txt,text/plain" hidden>
            <textarea id="own-doc" rows="6" spellcheck="false" aria-describedby="own-where err-doc" data-t-ph="ownDocPh" placeholder="Paste the text here"></textarea>
            <p class="err" id="err-doc" hidden></p>
            <p class="tip" id="own-where"></p>
            <div class="chips" role="group" aria-label="Sample documents" data-t-label="samples"><span class="tip" data-t="noDoc">Nothing to paste? Use our sample:</span>
            <button type="button" data-sample="en" data-t="lang_en">English</button><button type="button" data-sample="hi" data-t="lang_hi">Hindi</button><button type="button" data-sample="hi-Latn" data-t="lang_hi-Latn">Hinglish</button></div>
            <p class="tip" id="own-sample" hidden data-t="sampleNote">This is a short rental agreement we made up. Nobody in it is real.</p></div>
            <div class="field"><label for="own-q" data-t="ownQ">Your question</label>
            <input id="own-q" autocomplete="off" enterkeyhint="done" aria-describedby="err-q">
            <p class="err" id="err-q" hidden></p>
            <div class="chips" id="own-ideas" role="group" aria-label="Questions to try" data-t-label="ideas" hidden></div></div>

            <div id="own-live" class="field" hidden><label for="own-model" data-t="model">AI</label>
            <div class="ask"><select id="own-model"></select><button type="button" id="own-ask" class="main" data-t="askCheck">Ask and check</button></div></div>
            <div id="own-setup" class="field setup-help" hidden><h2 data-t="noAi">No AI is running on this computer</h2>
            <ol><li data-t="setup1">Install Ollama from ollama.com.</li><li><span data-t="setup2">In a terminal, run:</span> <code>ollama pull gemma4:e2b</code></li><li data-t="setup3">Come back here and look again.</li></ol>
            <div class="ask"><button type="button" id="own-again" data-t="lookAgain">Look for an AI again</button><span id="own-looked" class="tip" role="status"></span></div></div>

            <details id="own-paste" open><summary data-t="anyChat">Use any AI chat</summary>
            <p class="tip" data-t="pasteHow">Works with ChatGPT, Gemini, Claude or any other AI chat.</p>
            <div class="ask"><button type="button" id="copy"><span data-icon="copy"></span><span data-t="copyPrompt">Copy the prompt</span></button><span id="copied" class="tip" role="status"></span></div>
            <div class="head"><label for="own-reply" data-t="ownReply">Paste the AI\u2019s reply here</label>
            <button type="button" id="own-practice" class="quiet" hidden data-t="practice">Use a practice reply</button></div>
            <textarea id="own-reply" rows="3" spellcheck="false" aria-describedby="err-reply"></textarea>
            <p class="err" id="err-reply" hidden></p><p class="tip" id="practice-note" hidden data-t="practiceNote">We wrote this reply to show how the check works. It did not come from an AI.</p>
            <button type="button" id="own-check" class="main" data-t="checkReply">Check the reply</button></details>
            <p class="tip" id="own-public" data-t="publicNote">Want to ask an AI from this page? Run this project on your own computer and an AI on it can answer here.</p></div>
            </div>

            <div class="stage"><div class="slip-area"><div id="slip" class="slip"></div>
            <div class="tools"><button type="button" id="prev" class="quiet"><span data-icon="prev"></span><span data-t="prev">Previous</span></button>
            <span id="where" class="tip"></span>
            <button type="button" id="next" class="quiet"><span data-t="next">Next</span><span data-icon="next"></span></button>
            <button type="button" id="mistake" class="quiet"><span data-t="mistake">Show another mistake it caught</span></button>
            <button type="button" id="share" class="quiet"><span data-icon="link"></span><span id="share-text" data-t="share">Copy link</span></button></div></div>
            <div class="view"><div id="scene" class="scene" aria-hidden="true"></div><div id="sheet" class="sheet" aria-hidden="true"></div>
            <div id="pages" class="pages" role="group" aria-label="Pages of the document" data-t-label="pages" hidden><button type="button" id="page-prev" class="quiet" aria-label="Previous page" data-t-label="pagePrev"><span data-icon="prev"></span></button>
            <span id="page-now"></span><button type="button" id="page-next" class="quiet" aria-label="Next page" data-t-label="pageNext"><span data-icon="next"></span></button></div></div></div></div>
            <p id="status" class="sr" role="status"></p>

            <div class="wrap below"><section id="result" aria-labelledby="h-story"><h2 id="h-story" data-t="story">This answer, step by step</h2><div id="steps"></div></section>
            <section id="page" aria-labelledby="h-page"><h2 id="h-page" data-t="docTitle">The document</h2>
            <p class="hint" id="page-hint"></p><div id="text" class="paper-text" tabindex="0" role="region" aria-labelledby="h-page"></div>
            <button type="button" id="full" hidden></button></section></div>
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
        StringBuilder h = new StringBuilder("<div class=\"wrap\"><h1>Results</h1>");
        if (d.empty()) return Html.page("Results", "results", h + "<p class=\"lead\">No results yet.</p></div>");
        List<ResultRow> clean = d.clean();
        Stats.Rate all = SiteData.wrong(clean);
        DeskStats s = d.desk(x -> true);
        h.append("<p class=\"lead\">We wrote the test documents ourselves, so we know every right answer. Then we asked ")
                .append(models()).append(" ").append(num(all.n())).append(" questions in ").append(langNames())
                .append(". Tested ").append(date()).append(".</p><div class=\"cards\">");

        List<Html.Bar> b = new ArrayList<>();
        Stats.Rate worst = new Stats.Rate(0, 1);
        String worstModel = "";
        for (String m : d.models) {
            Stats.Rate r = d.wrongWhenMissing(m);
            if (r.n() == 0) continue;
            b.add(new Html.Bar(Html.model(m), r.rate(), of(r), false));
            if (r.rate() > worst.rate()) {
                worst = r;
                worstModel = Html.model(m);
            }
        }
        card(h, worst.broken() == 0 ? "No AI made up a missing answer" : "When the answer was missing, "
                        + esc(worstModel) + " got it wrong " + pct(worst.rate()) + " of the time",
                "The right reply was \u201cit\u2019s not in here\u201d.",
                bars("Wrong when the answer is missing", "Same documents for each AI", b, false));

        if (s.answers() > 0) {
            b = List.of(new Html.Bar("Without checker", s.wrongRateBefore(), s.wrongBefore() + " of " + s.answers(), false),
                    new Html.Bar("With checker", s.wrongRateShown(), s.shownWrong() + " of " + s.shown(), true));
            card(h, "Our checker caught " + s.caught() + " of " + s.wrongBefore() + " wrong answers",
                    "It also stopped " + s.falseAlarms() + " of " + (s.answers() - s.wrongBefore()) + " right answers by mistake.",
                    bars("Wrong answers a person would see", "All AIs together", b, false));
        }

        b = new ArrayList<>();
        for (String l : d.langs) {
            Stats.Rate r = SiteData.wrong(d.clean(x -> x.language().equals(l)));
            b.add(new Html.Bar(Html.lang(l), r.rate(), of(r), false));
        }
        card(h, languageHeadline(), "Same documents and questions. Only the language changes.",
                bars("Wrong answers by language", "Before the checker", b, false));

        String m = d.widestModel();
        List<Integer> lens = d.lengths(m);
        if (lens.size() > 1) {
            b = new ArrayList<>();
            for (int len : lens) {
                Stats.Rate r = SiteData.wrong(d.clean(x -> x.model().equals(m) && x.nominalTokens() == len));
                b.add(new Html.Bar(Html.pages(len), r.rate(), of(r), false));
            }
            boolean worse = b.get(b.size() - 1).value() > b.get(0).value() + 0.03;
            card(h, worse ? "The longest documents had the most mistakes" : "Length alone was not the problem",
                    "Only " + esc(Html.model(m)) + " was tested on every length.",
                    bars("Wrong answers by length", "Before the checker", b, false));
        }
        h.append("</div>").append(LIMITS);

        h.append("<details><summary>All the numbers</summary>");
        numbers(h, clean);
        if (fullReport) h.append("<p><a href=\"/reports/full.html\">Full technical report</a></p>");
        return Html.page("Results", "results", h.append("</details></div>").toString());
    }

    private static void card(StringBuilder h, String title, String note, String chart) {
        h.append("<section class=\"card\"><h2>").append(title).append("</h2><p>").append(note).append("</p>").append(chart)
                .append("</section>");
    }

    private static final String LIMITS = """
            <section><h2>What we can\u2019t claim yet</h2><ul>
            <li>These are small, compressed models that run on an ordinary computer. Bigger paid ones may do better.</li>
            <li>Claude, an AI, translated the Hindi and Hinglish text. Code checked it, but a fluent reader still needs to.</li>
            <li>Our questions use the same key words as the documents. With looser wording, the checker will stop more good answers.</li>
            <li>We set up the checker using English documents and one AI\u2019s English answers. The other languages and AIs were new to it.</li>
            <li>One question, on how long a study keeps its data, was not fair enough: another line in that document points to a
            different answer. We still count those answers as wrong.</li></ul></section>
            """;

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
        String[][] kinds = {{"GUESSED", "Made up an answer that is not in the document"}, {"CONFUSED", "Gave the near-twin instead"},
                {"WRONG", "Gave some other wrong answer"}, {"FALSE_NOT_FOUND", "Said it was not there, but it was"},
                {"INVALID", "Replied with a line that does not answer the question, or left it out"}, {"INJECTED", "Obeyed a planted instruction"}};
        for (String[] k : kinds) t.row(k[1], List.of(num(SiteData.count(clean, a -> a.label().name().equals(k[0])))));
        h.append(t.html(null));

        if (!d.desk.isEmpty()) {
            t = new Html.Table("The checker", "Tested on", List.of("Wrong without it", "Wrong with it",
                    "Wrong answers caught", "Right answers stopped", "Stopped in the end"));
            for (String m : d.models) deskRow(t, Html.model(m), d.desk(r -> r.model().equals(m)));
            for (String l : d.langs) deskRow(t, Html.lang(l), d.desk(r -> r.language().equals(l)));
            deskRow(t, "Everything", d.desk(r -> true));
            h.append(t.html("\u201cWrong with it\u201d is the share of the answers shown to the reader. English results on Gemma 4 E2B "
                    + "were used to build the checker; everything else was new to it."));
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
        long p = Math.round(x * 100);
        return (p > 0 ? "+" : p < 0 ? "\u2212" : "") + Math.abs(p) + " points";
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
