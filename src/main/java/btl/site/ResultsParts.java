package btl.site;

import btl.core.QuestionKind;
import btl.desk.DeskStats;
import btl.report.Stats;
import btl.site.SiteAnswers.Answer;
import btl.site.SiteAnswers.Path;

import java.util.List;
import java.util.Locale;

import static btl.site.Html.esc;
import static btl.site.Html.pct;

/** Building blocks of the results page. Every number is counted from the saved answers. */
final class ResultsParts {

    /** The question we found to be unfair after the tests: how long a study keeps its data. See README. */
    static final String UNFAIR_DOC = "d01k-1-research";
    static final int UNFAIR_QUESTION = 8;

    private ResultsParts() {
    }

    static String num(int n) {
        return String.format(Locale.ENGLISH, "%,d", n);
    }

    /** "1 was" or "4 were". */
    private static String were(int n) {
        return num(n) + (n == 1 ? " was" : " were");
    }

    // ================================================================ the field of answers

    static final String CHEVRON = "<svg class=\"ico\" viewBox=\"0 0 24 24\" aria-hidden=\"true\"><path d=\"%s\"/></svg>";

    /** The green desk: the finding in words, the switch, the key, and the space for the blocks. */
    static String field(SiteAnswers a, DeskStats s, String title, String lead, String byModel) {
        int right = s.answers() - s.wrongBefore();
        int missed = a.count(Path.MISSED), again = a.count(Path.WRONG_AGAIN), turned = a.count(Path.TURNED_WRONG);
        String stillWrong = num(missed) + " got past the checker. " + were(again) + " stopped, but the second try was wrong again."
                + (turned == 0 ? "" : " " + were(turned) + " right until our second try changed " + (turned == 1 ? "it." : "them."));
        return "<div class=\"baize field\"><div class=\"field-in\"><div class=\"field-text\"><h1>" + title + "</h1><p class=\"lead\">" + lead + "</p>"
                + "<fieldset class=\"switch\" id=\"mode\"><legend>What a reader would see</legend>"
                + "<label><input type=\"radio\" name=\"mode\" value=\"without\" checked><span>Without the checker</span></label>"
                + "<label><input type=\"radio\" name=\"mode\" value=\"with\"><span>With the checker</span></label></fieldset>"

                + "<div class=\"keys\"><div class=\"key\" id=\"key-without\"><h2>Without the checker, all " + num(s.answers()) + " are shown</h2><ul>"
                + key("tile", right, "right", "")
                + key("block", s.wrongBefore(), "wrong", "")
                + "</ul></div>"

                + "<div class=\"key\" id=\"key-with\"><h2>With the checker, " + num(s.shown()) + " are shown</h2><ul>"
                + key("tile", a.count(Path.RIGHT, Path.RIGHT_AGAIN), "right", "")
                + key("tile fixed", a.count(Path.FIXED), "wrong at first, right on the second try", "")
                + key("block", s.shownWrong(), "still wrong", stillWrong)
                + key("held", s.held(), "held back, with a note to check the document",
                        num(a.count(Path.HELD_WRONG)) + " were wrong. " + num(a.count(Path.HELD_RIGHT)) + " were right.")
                + "</ul><p>The checker first stopped " + num(s.caught() + s.falseAlarms()) + ": <b>" + num(s.caught()) + " of the "
                + num(s.wrongBefore()) + " wrong answers</b>, and " + num(s.falseAlarms()) + " of the " + num(right)
                + " right ones by mistake." + byModel + "</p></div></div></div>"

                + "<div class=\"stage-col\"><div class=\"stage\" id=\"stage\"><p class=\"stage-note\" id=\"stage-note\">One block for each answer. "
                + "The blocks need JavaScript and WebGL. Every wrong or stopped answer is also in the list below.</p></div>"
                + "<div class=\"stage-bar\" id=\"stage-bar\" hidden><label class=\"group-by\" for=\"group\">Group by"
                + "<select id=\"group\"><option value=\"model\">AI and language</option><option value=\"pages\">Document length</option>"
                + "<option value=\"kind\">Kind of question</option></select></label>"
                + "<div class=\"stepper\" role=\"group\" aria-label=\"Step through the wrong and stopped answers\">"
                + "<button type=\"button\" id=\"prev\" aria-label=\"Previous wrong or stopped answer\">" + CHEVRON.formatted("M15 5l-7 7 7 7") + "</button>"
                + "<span id=\"step-at\">Wrong or stopped</span>"
                + "<button type=\"button\" id=\"next\" aria-label=\"Next wrong or stopped answer\">" + CHEVRON.formatted("M9 5l7 7-7 7") + "</button></div>"
                + "</div><p class=\"sr\" id=\"step-say\" role=\"status\"></p></div></div></div>";
    }

    private static String key(String shape, int n, String what, String more) {
        return "<li><span class=\"chip " + shape + "\" aria-hidden=\"true\"></span><span><b data-n=\"" + n + "\">" + num(n) + "</b> " + what
                + (more.isEmpty() ? "" : "<small>" + more + "</small>") + "</span></li>";
    }

    // ================================================================ the list

    /** Every wrong or stopped answer as a table. It works without JavaScript; the filters only hide rows. */
    static String list(SiteAnswers a, SiteData d) {
        List<Answer> rows = a.all.stream().filter(x -> x.path() != Path.RIGHT).toList();
        StringBuilder h = new StringBuilder("<section class=\"wrap flagged\" id=\"flagged\"><h2>Read the mistakes yourself</h2><p>All ")
                .append(num(rows.size())).append(" answers that were wrong, or that the checker stopped. ")
                .append("Open one to see the document and every check.</p><a class=\"skip-list\" href=\"#measured\">Skip the list</a><div class=\"filters\" id=\"filters\" hidden>")
                .append("<label>What happened<select id=\"f-path\"><option value=\"\">Anything (").append(rows.size()).append(")</option>")
                .append(option("missed wrongAgain turnedWrong", "Wrong and still shown", a.count(Path.MISSED, Path.WRONG_AGAIN, Path.TURNED_WRONG)))
                .append(option("fixed", "Fixed on the second try", a.count(Path.FIXED)))
                .append(option("heldWrong heldRight", "Held back", a.count(Path.HELD_WRONG, Path.HELD_RIGHT)))
                .append(option("rightAgain turnedWrong heldRight", "Right, but stopped by mistake",
                        a.count(Path.RIGHT_AGAIN, Path.TURNED_WRONG, Path.HELD_RIGHT)))
                .append("</select></label><label>AI<select id=\"f-model\"><option value=\"\">Any</option>");
        for (String m : d.models) h.append("<option value=\"").append(esc(m)).append("\">").append(esc(Html.model(m))).append("</option>");
        h.append("</select></label><label>Language<select id=\"f-lang\"><option value=\"\">Any</option>");
        for (String l : d.langs) h.append("<option value=\"").append(l).append("\">").append(Html.lang(l)).append("</option>");
        h.append("</select></label><p id=\"f-count\" role=\"status\"></p></div>")
                .append("<div class=\"flag-scroll\" tabindex=\"0\" role=\"region\" aria-label=\"Wrong and stopped answers\"><table class=\"flags\"><thead><tr>")
                .append("<th scope=\"col\">Question</th><th scope=\"col\">The AI said</th><th scope=\"col\">Right answer</th>")
                .append("<th scope=\"col\">What the checker did</th></tr></thead><tbody>");
        for (Answer x : rows) {
            String lang = x.row().language(), en = a.english(x);
            h.append("<tr data-path=\"").append(x.path().code).append("\" data-model=\"").append(esc(x.row().model()))
                    .append("\" data-lang=\"").append(lang).append("\"><th scope=\"row\"><a href=\"").append(esc(x.link())).append("\" lang=\"")
                    .append(lang).append("\">").append(esc(x.item().question())).append("</a>")
                    .append(en == null ? "" : "<span class=\"en\">" + esc(en) + "</span>")
                    .append("<span class=\"from\">").append(esc(Html.model(x.row().model()))).append(", ").append(Html.lang(lang)).append(", ")
                    .append(esc(SitePages.title(x.row().docId()))).append(", ").append(Html.pages(x.row().nominalTokens())).append("</span></th>")
                    .append("<td data-h=\"The AI said\">").append(said(x.item().firstAnswer(), lang))
                    .append(x.item().secondAnswer() == null ? "" : "<span class=\"again\">Second try: " + said(x.item().secondAnswer(), lang) + "</span>")
                    .append("</td><td data-h=\"Right answer\">").append(x.truth().isEmpty() ? "Not in the document"
                            : "<span lang=\"" + lang + "\">" + esc(x.truth()) + "</span>")
                    .append("</td><td data-h=\"What the checker did\">").append(x.words()).append("</td></tr>");
        }
        return h.append("</tbody></table></div></section>").toString();
    }

    private static String option(String paths, String name, int n) {
        return "<option value=\"" + paths + "\">" + name + " (" + n + ")</option>";
    }

    private static String said(String answer, String lang) {
        if (answer == null || answer.isBlank()) return "(no answer)";
        if (answer.strip().equalsIgnoreCase("NOT_FOUND")) return "Not in the document";
        return "<span class=\"said-it\" lang=\"" + lang + "\">" + esc(answer) + "</span>";
    }

    // ================================================================ findings

    /** One measured rate: a bar for the best estimate, a line for the 95% range, and both again in words. */
    record Row(String label, Stats.Rate rate) {
    }

    static String finding(String title, String note, String caption, List<Row> rows) {
        return finding(title, note, caption, "Wrong", rows);
    }

    /** measure is what the bars count: "Wrong" in red, "Caught" in green. */
    static String finding(String title, String note, String caption, String measure, List<Row> rows) {
        double top = 0;
        for (Row r : rows) top = Math.max(top, Stats.wilson(r.rate)[1]);
        double max = 1;
        for (double x : new double[]{0.8, 0.6, 0.5, 0.4, 0.3, 0.2, 0.1}) if (top <= x) max = x;
        StringBuilder h = new StringBuilder("<section class=\"finding\"><div><h3>").append(title).append("</h3><p>").append(note)
                .append("</p></div><table class=\"rates").append(measure.equals("Wrong") ? "" : " caught").append("\"><caption>").append(esc(caption)).append("</caption><thead class=\"sr\"><tr><th scope=\"col\">Group</th>")
                .append("<th scope=\"col\">Chart</th><th scope=\"col\">").append(measure).append("</th><th scope=\"col\">Count and likely range</th></tr></thead><tbody>");
        for (Row r : rows) {
            double[] w = Stats.wilson(r.rate);
            h.append("<tr><th scope=\"row\">").append(esc(r.label)).append("</th><td class=\"plot\"><span class=\"lane\" aria-hidden=\"true\"><i class=\"bar\" style=\"width:")
                    .append(share(r.rate.rate(), max)).append("\"></i><i class=\"range\" style=\"left:").append(share(w[0], max)).append(";width:")
                    .append(share(w[1] - w[0], max)).append("\"></i></span></td><td class=\"rate\">").append(pct1(r.rate.rate()))
                    .append("</td><td class=\"count\">").append(Html.of(r.rate)).append("<span>likely ").append(range(w)).append("</span></td></tr>");
        }
        return h.append("</tbody><tfoot aria-hidden=\"true\"><tr><td></td><td class=\"plot\"><span class=\"axis\"><i>0%</i><i>")
                .append(pct(max / 2)).append("</i><i>").append(pct(max)).append("</i></span></td><td></td><td></td></tr></tfoot></table></section>").toString();
    }

    private static String share(double x, double max) {
        return String.format(Locale.ENGLISH, "%.2f%%", 100 * (Double.isNaN(x) ? 0 : x) / max);
    }

    /** Whole percents from 10 up, one decimal below, so 1.6% and 2.1% stay apart. */
    static String pct1(double x) {
        if (Double.isNaN(x)) return "\u2013";
        return x == 0 || x >= 0.0995 ? Math.round(x * 100) + "%" : String.format(Locale.ENGLISH, "%.1f%%", x * 100);
    }

    static String range(double[] w) {
        return pct1(w[0]) + " to " + pct1(w[1]);
    }

    // ================================================================ run it again

    static final String RERUN = """
            <section class="baize rerun" id="rerun"><div class="wrap"><div class="rerun-text"><h2>Check our numbers in your browser</h2>
            <p>This runs the checker again on every saved answer, on your computer, and compares each verdict with the one we published.
            It does not ask the AIs again. Whether an answer is right or wrong is our saved mark.</p>
            <p><button type="button" class="main" id="rerun-go" disabled>Run the checker again</button>
            <a class="csv" id="rerun-csv" download="between-the-lines-rerun.csv" hidden>Download every answer (CSV)</a></p>
            <div class="progress" id="rerun-progress" hidden><progress id="rerun-bar" max="1" value="0" aria-label="Documents checked"></progress><span id="rerun-at"></span></div>
            <p id="rerun-say" role="status"></p><noscript><p>This button needs JavaScript. The commands below do not.</p></noscript></div>
            <table class="compare"><caption>Published and recomputed</caption><thead><tr><th scope="col">Count</th><th scope="col">Published</th>
            <th scope="col">Your browser</th><th scope="col">Match</th></tr></thead><tbody>%s</tbody></table></div></section>
            <section class="wrap deeper"><h2>Redo more of it yourself</h2>
            <p>You need Java 17 and a copy of the project. On a Mac or Linux, use <code>./run.sh</code>.</p>
            <dl><div><dt>Mark the AIs\u2019 raw replies again, then run the checker</dt><dd><pre tabindex="0"><code>run.bat verify</code></pre>
            <p>No AI and no internet connection once the project is built. It fails if one mark or one verdict has changed.</p></dd></div>
            <div><dt>Ask the AIs again</dt><dd><pre tabindex="0"><code>llama-server -m model.gguf -c 32768 -np 1 --port 8099 --reasoning-budget 0
            run.bat full --providers local --local-model my-model-name --langs en,hi,hi-Latn --lengths 1000,4000
            run.bat desk --providers local --local-model my-model-name</code></pre>
            <p>Free, on your own computer, with <a href="https://github.com/ggml-org/llama.cpp/releases" rel="noopener">llama.cpp</a> and an open model file.
            We used the 4-bit files <code>ai/gemma4</code> (e2b and e4b) and <code>ai/qwen3.5</code> (4b) from Docker Hub. The first line keeps running, so use a second window for the rest. Add <code>,16000</code> to the lengths for the 20-page documents.
            New replies can differ a little from ours.</p></dd></div></dl></section>
            """;

    static String rerun(DeskStats s) {
        StringBuilder rows = new StringBuilder();
        Object[][] all = {{"answers", "Answers checked", s.answers()}, {"wrong", "Wrong before the checker", s.wrongBefore()},
                {"caught", "Wrong answers it stopped", s.caught()}, {"falseAlarms", "Right answers it stopped", s.falseAlarms()},
                {"shown", "Shown to the reader", s.shown()}, {"shownWrong", "Shown and wrong", s.shownWrong()}, {"held", "Held back", s.held()}};
        for (Object[] r : all) {
            rows.append("<tr data-key=\"").append(r[0]).append("\"><th scope=\"row\">").append(r[1]).append("</th><td>").append(num((Integer) r[2]))
                    .append("</td><td class=\"now\">\u2013</td><td class=\"same\">\u2013</td></tr>");
        }
        return RERUN.formatted(rows);
    }

    // ================================================================ limits

    static String limits(SiteData d, SiteAnswers a) {
        int unfair = 0;
        for (Answer x : a.all) {
            if (x.row().docId().equals(UNFAIR_DOC) && x.item().questionId() == UNFAIR_QUESTION
                    && x.item().firstLabel() != btl.core.Label.CORRECT) unfair++;
        }
        boolean onlyLocal = d.rows.stream().allMatch(r -> r.provider().equals("local") || r.provider().equals("ollama"));
        List<String> notRun = SiteData.LANGS.stream().filter(l -> !d.langs.contains(l)).map(Html::lang).toList();
        StringBuilder h = new StringBuilder("<section class=\"wrap limits\"><h2>What we can\u2019t claim yet</h2><ul>");
        if (onlyLocal) {
            h.append("<li><b>Small open models only.</b> They are compressed to run on an ordinary computer. We have not tested a cloud model such as "
                    + "ChatGPT, Gemini or Claude, and bigger models may do better.</li>");
        }
        h.append("<li><b>No fluent reader has checked the translations.</b> Claude, an AI, wrote the Hindi and Hinglish documents and the Hindi on this site. Code checked the documents, but a person still needs to read all of it.</li>");
        if (!notRun.isEmpty()) {
            h.append("<li><b>").append(String.join(" and ", notRun)).append(notRun.size() == 1 ? " has" : " have")
                    .append(" not been run.</b> The project has a place for them, but no translations and no results yet.</li>");
        }
        h.append("<li><b>The checker matches key words.</b> Our questions use the same key words as the documents. With looser wording it will stop more good answers.</li>")
                .append("<li><b>It was tuned on English.</b> We set its limits on English documents and one AI\u2019s English answers, and added one rule after reading the Hindi replies.</li>")
                .append("<li><b>These results don\u2019t test the newest rules.</b> On 30 December 2026 we fooled our own checker, so we added rules for units, decimals, "
                        + "currency, periods, names and a dropped \u201cnot\u201d. They changed none of the ").append(num(verdicts(d)))
                .append(" saved verdicts, so our numbers stayed the same. We can\u2019t yet say that the new rules catch real AI mistakes.</li>")
                .append("<li><b>The documents are made up.</b> Our program built the leases and reports from templates, so real ones may be harder. Each AI got its 8 questions about a document in one go, once.</li>");
        if (unfair > 0) {
            h.append("<li><b>One question was not fair.</b> It asks how long a study keeps its data, and another line in that document points to a different "
                    + "answer. We still count it, and it accounts for ").append(unfair).append(" of the ").append(num(d.desk(r -> true).wrongBefore()))
                    .append(" wrong answers.</li>");
        }
        return h.append("</ul></section>").toString();
    }

    /** Every verdict that was saved: one for each first answer, and one for each second answer. */
    private static int verdicts(SiteData d) {
        int n = 0;
        for (btl.desk.DeskRow r : d.desk) {
            if (r.injected()) continue;
            for (btl.desk.DeskRow.Item i : r.items()) n += (i.firstReason() == null ? 0 : 1) + (i.secondReason() == null ? 0 : 1);
        }
        return n;
    }

    /** The answers are repeats of far fewer questions. Says how many, so nobody reads them as separate tests. */
    static String repeats(SiteAnswers a) {
        java.util.Set<String> docs = new java.util.HashSet<>(), questions = new java.util.HashSet<>(), wrong = new java.util.HashSet<>();
        for (Answer x : a.all) {
            String q = x.row().docId() + "/" + x.item().questionId();
            docs.add(x.row().docId());
            questions.add(q);
            if (x.item().firstLabel() != btl.core.Label.CORRECT) wrong.add(q);
        }
        return "These " + num(a.all.size()) + " answers come from " + num(questions.size()) + " questions in " + num(docs.size())
                + " documents, repeated across languages and AIs, and the wrong ones come from " + num(wrong.size())
                + " of those questions. So the true ranges are wider than the lines show.";
    }

    static int wrongWhenAbsent(SiteAnswers a) {
        return (int) a.all.stream().filter(x -> x.item().kind() == QuestionKind.ABSENT && x.item().firstLabel() != btl.core.Label.CORRECT).count();
    }
}
