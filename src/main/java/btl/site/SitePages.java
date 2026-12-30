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
            <button type="button" id="tab-own" aria-pressed="false" data-t="tabOwn">Your document</button></div>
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
            <div class="chips" role="group" aria-label="Sample documents" data-t-label="samples"><span class="tip" data-t="noDoc">Or try our sample:</span>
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
            <p class="tip" data-t="pasteHow">Paste it into ChatGPT, Gemini, Claude or any other AI chat.</p>
            <div class="ask"><button type="button" id="copy"><span data-icon="copy"></span><span data-t="copyPrompt">Copy the prompt</span></button><span id="copied" class="tip" role="status"></span></div>
            <div class="head"><label for="own-reply" data-t="ownReply">Paste the AI\u2019s reply here</label>
            <button type="button" id="own-practice" class="quiet" hidden data-t="practice">Use a practice reply</button></div>
            <textarea id="own-reply" rows="3" spellcheck="false" aria-describedby="err-reply"></textarea>
            <p class="err" id="err-reply" hidden></p><p class="tip" id="practice-note" hidden data-t="practiceNote">We wrote this reply to show how the check works. It did not come from an AI.</p>
            <button type="button" id="own-check" class="main" data-t="checkReply">Check the reply</button></details>
            <p class="tip" id="own-public" data-t="publicNote">Want to ask an AI from this page? Run this project on your own computer and an AI on it can answer here.</p></div>
            </div>

            <div class="stage"><div class="slip-area"><div id="slip" class="slip" role="group" tabindex="-1" aria-label="The answer and its check" data-t-label="slipLabel"></div>
            <div class="tools"><button type="button" id="prev" class="quiet"><span data-icon="prev"></span><span data-t="prev">Previous</span></button>
            <span id="where" class="tip"></span>
            <button type="button" id="next" class="quiet"><span data-t="next">Next</span><span data-icon="next"></span></button>
            <button type="button" id="mistake" class="quiet"><span data-t="mistake">Another mistake it caught</span></button>
            <button type="button" id="share" class="quiet"><span data-icon="link"></span><span id="share-text" data-t="share">Copy link</span></button></div></div>
            <div class="view" id="view"><div id="scene" class="scene" aria-hidden="true"></div><div id="sheet" class="sheet" aria-hidden="true"></div>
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
        List<Map<String, Object>> docs = new ArrayList<>();
        Map<String, Set<String>> names = new java.util.TreeMap<>();
        Set<String> seen = new HashSet<>();
        for (DeskRow r : d.desk) {
            Renderer.RenderedDoc doc = r.injected() || !seen.add(r.docId() + r.language()) ? null : d.doc(r.docId(), r.language());
            if (doc == null) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", r.docId());
            m.put("lang", r.language());
            m.put("name", title(r.docId()));
            m.put("pages", Html.pages(r.nominalTokens()));
            docs.add(m);
            // A right answer with no number in it is a person's name. The "change the name" attack picks from these.
            for (var q : doc.questions()) {
                if (q.kind() != QuestionKind.ABSENT && q.answer().chars().noneMatch(Character::isDigit)) {
                    names.computeIfAbsent(r.language(), l -> new java.util.TreeSet<>()).add(q.answer());
                }
            }
        }
        docs.sort(java.util.Comparator.comparing((Map<String, Object> m) -> (String) m.get("id")).thenComparing(m -> (String) m.get("lang")));
        Map<String, Object> boot = new LinkedHashMap<>();
        boot.put("docs", docs);
        boot.put("names", names);
        Map<String, String> langs = new LinkedHashMap<>();
        for (String l : d.langs) langs.put(l, Html.lang(l));
        boot.put("langs", langs);
        return Html.page("Break it", "break", BREAK + "<script type=\"application/json\" id=\"boot\">" + new Gson().toJson(boot)
                + "</script>");
    }

    private static final String BREAK = """
            <div class="bench" id="bench"><div class="wrap">
            <div class="bench-top"><div><h1>Try to fool our checker</h1>
            <p class="lead">You play the AI that lies. Spoil a right answer and see if the checker notices.</p></div>
            <div class="picks" id="picks" role="group" aria-label="Which document"></div></div>
            <noscript><style>.desk,.batch{display:none!important}</style><p class="lead">This page needs JavaScript. The <a href="/results.html">results</a> work without it.</p></noscript>

            <div class="desk" id="desk">
            <section class="slip" id="slip" aria-label="The AI\u2019s answer slip">
            <label for="question">Question</label><select id="question"></select>
            <p class="truth" id="truth"></p>
            <label for="answer">The AI\u2019s answer</label><textarea id="answer" rows="1" spellcheck="false" autocomplete="off"></textarea>
            <label for="quote">The sentence it quotes as proof</label><textarea id="quote" rows="2" spellcheck="false" autocomplete="off"></textarea>
            <div class="slip-row"><button type="button" class="main" id="check">Check it</button>
            <button type="button" id="undo">Put the right answer back</button></div>
            <span class="inked" id="inked" aria-hidden="true"></span></section>

            <section class="tools" id="tools" aria-labelledby="h-tools"><h2 id="h-tools">Ways to lie</h2>
            <p class="hint" id="tools-hint">Press or drag to the slip.</p>
            <ul id="tool-list"></ul><p class="tool-note" id="tool-note" role="status"></p><div class="pad" id="pad" aria-hidden="true"></div></section>

            <section class="verdict" id="verdict" aria-live="polite" aria-label="What the checker says"></section>

            <section class="sheet" id="sheet" aria-labelledby="h-sheet"><h2 id="h-sheet">The document</h2>
            <div class="sheet-text" id="sheet-text" tabindex="0" role="region" aria-labelledby="h-sheet"></div></section>
            </div>

            <div class="score"><p id="score" role="status"></p><button type="button" id="score-reset" hidden>Clear my score</button></div>
            </div></div>

            <div class="wrap batch"><section aria-labelledby="h-batch"><h2 id="h-batch">Fire every attack at once</h2>
            <p>This runs every attack on every question in every test document, here in your browser. It gives the same numbers every time.</p>
            <p class="batch-label">These are attacks we wrote, not mistakes the AIs made, so it is a different number from the <a href="/results.html">results page</a>. We also made the checker stricter after seeing some of them get through.</p>
            <div class="row"><button type="button" class="main" id="fire">Fire all attacks</button><span id="fire-note" role="status"></span></div>
            <progress id="fire-bar" max="1" value="0" aria-label="Attacks fired" hidden></progress>
            <div id="fired" hidden></div></section></div>
            """;

    // ================================================================ the results

    String results(boolean fullReport) {
        if (d.empty()) {
            return Html.page("Results", "results", "<div class=\"wrap\"><h1>Results</h1><p class=\"lead\">No results yet.</p></div>");
        }
        List<ResultRow> clean = d.clean();
        SiteAnswers a = new SiteAnswers(d);
        DeskStats s = d.desk(x -> true);
        Stats.Rate all = SiteData.wrong(clean);
        String lead = "We asked " + models() + " about leases and reports that our own program made up, so we know every right answer. We got "
                + num(all.n()) + " answers. ";
        StringBuilder h = new StringBuilder();
        if (s.answers() == 0) {
            h.append("<div class=\"wrap\"><h1>Results</h1><p class=\"lead\">").append(lead).append(num(all.broken())).append(" were wrong.</p></div>");
        } else {
            int absent = ResultsParts.wrongWhenAbsent(a);
            boolean mostly = absent * 2 > s.wrongBefore();
            h.append(ResultsParts.field(a, s, mostly ? "Most mistakes came when the document had no answer" : "What the AIs got wrong",
                    lead + num(s.wrongBefore()) + " were wrong." + (mostly ? " For " + num(absent)
                            + " of those, the right reply was \u201cit\u2019s not in here\u201d." : ""), caughtMostlyOn(s)));
            h.append(ResultsParts.list(a, d));
        }
        findings(h, s, a);
        if (s.answers() > 0) h.append(ResultsParts.rerun(s));
        h.append(ResultsParts.limits(d, a)).append("<div class=\"wrap\"><details class=\"all-numbers\"><summary>All the numbers</summary>");
        numbers(h, clean);
        if (fullReport) h.append("<p><a href=\"/reports/full.html\">Full technical report</a></p>");
        return Html.page("Results", "results", h.append("</details></div>").toString());
    }

    /** Four measured results, each with its sample size and 95% range. */
    private void findings(StringBuilder h, DeskStats s, SiteAnswers a) {
        h.append("<section class=\"wrap findings\" id=\"measured\" tabindex=\"-1\"><h2>What we measured</h2><p>Tested ").append(date()).append(" in ").append(langNames())
                .append(". The bar is what we counted. The thin line is the 95% range: the true rate is probably somewhere inside it. ")
                .append(s.answers() > 0 ? ResultsParts.repeats(a) : "").append("</p>");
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
            caughtByModel(h, s);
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

    /** The AI whose English answers the checker's limits were set on. */
    private static final String TUNED_ON = "gemma-4-e2b-q4_K_M";
    /** With fewer wrong answers than this, a catch rate says next to nothing. */
    private static final int TOO_FEW = 20;

    /** One sentence for the key: how many of the catches come from the AI the checker was tuned on. */
    private String caughtMostlyOn(DeskStats s) {
        DeskStats t = d.desk(r -> r.model().equals(TUNED_ON));
        return d.models.size() < 2 || t.caught() * 2 <= s.caught() ? "" : " " + num(t.caught()) + " of the " + num(s.caught())
                + " were from " + esc(Html.model(TUNED_ON)) + ", which we tuned it on.";
    }

    /** The catch rate split by AI, because the total hides that nearly all of it comes from one. */
    private void caughtByModel(StringBuilder h, DeskStats all) {
        if (d.models.size() < 2) return;
        List<ResultsParts.Row> rows = new ArrayList<>();
        List<String> few = new ArrayList<>(), counts = new ArrayList<>();
        DeskStats most = null;
        String mostModel = "";
        for (String m : d.models) {
            DeskStats s = d.desk(r -> r.model().equals(m));
            if (s.wrongBefore() == 0) continue;
            rows.add(new ResultsParts.Row(Html.model(m), new Stats.Rate(s.caught(), s.wrongBefore())));
            if (most == null || s.caught() > most.caught()) {
                most = s;
                mostModel = m;
            }
            if (s.wrongBefore() < TOO_FEW) {
                few.add(esc(Html.model(m)));
                counts.add(num(s.wrongBefore()));
            }
        }
        if (most == null) return;
        String note = mostModel.equals(TUNED_ON) ? "This is the AI we tuned the checker on." : "";
        if (!few.isEmpty()) {
            boolean same = counts.stream().distinct().count() == 1;
            note += " " + and(few) + " gave only " + (same ? counts.get(0) + (few.size() > 1 ? " wrong answers each" : " wrong answers")
                    : and(counts) + " wrong answers") + ". That is far too few to judge how well the checker works on "
                    + (few.size() > 1 ? "them." : "it.");
        }
        h.append(ResultsParts.finding(num(most.caught()) + " of the " + num(all.caught()) + " catches came from " + esc(Html.model(mostModel)),
                note.strip(), "Wrong answers the checker caught, by AI", "Caught", rows));
    }

    private static String and(List<String> x) {
        return x.size() < 2 ? String.join("", x) : String.join(", ", x.subList(0, x.size() - 1)) + " and " + x.get(x.size() - 1);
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
                    "Wrong answers caught", "Right answers stopped", "Held back"));
            for (String m : d.models) deskRow(t, Html.model(m), d.desk(r -> r.model().equals(m)));
            for (String l : d.langs) deskRow(t, Html.lang(l), d.desk(r -> r.language().equals(l)));
            deskRow(t, "Everything", d.desk(r -> true));
            h.append(t.html("\u201cWrong with it\u201d is the share of the answers shown to the reader. The checker\u2019s limits were "
                    + "set on Gemma 4 E2B\u2019s English answers. One rule was added after reading the Hindi replies. The rules added on 30 December 2026 changed none of these numbers."));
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
            Stats.Rate every = SiteData.wrong(d.rows), planted = SiteData.wrong(inj), normal = SiteData.wrong(clean);
            h.append(t.html("The same documents with and without the planted line. Our technical report and the program\u2019s control page count " + num(every.n()) + " answers, "
                    + ResultsParts.pct1(every.rate()) + " of them wrong, because they add the " + num(planted.n())
                    + " answers on these planted copies. The rest of this page leaves them out: " + num(normal.n()) + " answers, "
                    + ResultsParts.pct1(normal.rate()) + " wrong."));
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

    String how(String graderRows) throws IOException {
        return Html.page("How it works", "how", new HowPage(d).html(graderRows));
    }

    String notFound() {
        return Html.page("Page not found", "", HowPage.NOT_FOUND);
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
