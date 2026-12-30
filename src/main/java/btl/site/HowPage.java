package btl.site;

import btl.Main;
import btl.config.Config;
import btl.core.Label;
import btl.core.QuestionKind;
import btl.desk.DeskRow;
import btl.desk.DeskRunner;
import btl.desk.DeskStats;
import btl.desk.FactCheckDesk;
import btl.run.ResultRow;
import com.google.gson.Gson;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

import static btl.site.Html.esc;
import static btl.site.Html.pct;

/**
 * The "How it works" page: one saved answer followed through every step, then the facts a judge asks for.
 *
 * The five steps are an ordinary list. how.js adds a 3D desk beside it, fed from the same data, so the page says
 * the same thing with no JavaScript and no WebGL. Every figure here is counted from the saved results or read from
 * the code's own constants and settings.
 */
final class HowPage {

    private static final String YES = "<svg class=\"ic yes\" viewBox=\"0 0 20 20\" aria-hidden=\"true\"><path d=\"M4 10.5l4 4 8-9\"/></svg>";
    private static final String NO = "<svg class=\"ic no\" viewBox=\"0 0 20 20\" aria-hidden=\"true\"><path d=\"M5 5l10 10M15 5L5 15\"/></svg>";

    private final SiteData d;
    private final Config cfg;
    private final SiteData.Example ex;
    private final List<String> passages;
    private int steps;

    HowPage(SiteData d) throws IOException {
        this.d = d;
        this.cfg = Config.load(Main.CONFIG);
        // A made-up answer that was stopped and then put right: it goes through every step.
        List<SiteData.Example> found = d.examples(i -> i.kind() == QuestionKind.ABSENT && i.firstLabel() == Label.GUESSED
                && i.firstReason() == FactCheckDesk.Reason.QUOTE_OFF_TOPIC && i.secondLabel() == Label.CORRECT
                && i.outcome() == DeskRow.Outcome.SHOWN_AFTER_SECOND_LOOK, 1, new HashSet<>());
        ex = found.isEmpty() ? null : found.get(0);
        passages = ex == null ? List.of() : new FactCheckDesk(ex.doc().text()).passages(ex.question().text(), DeskRunner.PASSAGES);
    }

    String html(String markerRows) {
        StringBuilder h = new StringBuilder(walk());
        h.append("<div class=\"wrap read\"><div class=\"toc\" role=\"navigation\" aria-labelledby=\"toc-h\"><p id=\"toc-h\">On this page</p><ul>");
        String[][] parts = {{"steps", "The five steps"}, {"parts", "How the parts fit"}, {"models", "AI models"},
                {"data", "Test documents"}, {"tech", "Technology"}, {"safety", "Privacy and safety"},
                {"limits", "What it can miss"}, {"scale", "Speed and scale"}, {"who", "Who it is for"}, {"run", "Run it yourself"}};
        for (String[] p : parts) h.append("<li><a href=\"#").append(p[0]).append("\">").append(p[1]).append("</a></li>");
        h.append("</ul></div><div class=\"body\">");
        h.append(parts()).append(models()).append(data(markerRows)).append(TECH).append(safety()).append(limits())
                .append(scale()).append(WHO).append(RUN);
        // The checker itself, so the page can time it. how.js waits for these.
        return h.append("</div></div><script src=\"/assets/words.js\" defer></script><script src=\"/assets/desk.js\" defer></script>")
                .toString();
    }

    // ================================================================ the five steps

    private String walk() {
        DeskStats s = d.desk(r -> true);
        StringBuilder h = new StringBuilder("<section class=\"baize walk\" id=\"steps\"><div class=\"wrap\"><div class=\"tell\">"
                + "<div class=\"intro\"><h1>How it works</h1><p class=\"lead\">The AI has to show its proof. Our checker, which is plain code "
                + "with no AI, tests that proof against the document before you see the answer.</p>");
        if (ex != null) {
            h.append("<p class=\"follow\">Follow one real answer from our tests: ").append(esc(Html.model(ex.row().model())))
                    .append(" reading ").append(esc(SitePages.title(ex.row().docId()))).append(" (")
                    .append(Html.pages(ex.row().nominalTokens())).append(", ").append(Html.lang(ex.row().language())).append(").</p>");
        }
        h.append("</div><ol class=\"flow\">");
        step(h, "You give a document and a question", "A lease, a report, a policy. In English, Hindi or Hinglish.",
                ex == null ? "" : slip("The question", esc(ex.question().text()), "q"));
        step(h, "The AI answers and copies out its proof",
                "It must copy the exact sentence its answer came from, or say the answer is not there.",
                ex == null ? "" : slip("The AI\u2019s answer", "<b class=\"ai\">" + esc(ex.item().firstAnswer()) + "</b>", "a")
                        + slip("Its proof", "<mark>" + esc(ex.item().firstQuote()) + "</mark>", "p"));
        step(h, "Our checker tests the proof", ex == null ? "Is the quote in the document? Does that sentence give this answer? "
                        + "Is that sentence about the question?" : "Three questions about the proof. One \u201cno\u201d stops the answer.",
                ex == null ? "" : "<ul class=\"three\"><li>" + YES + "<span>Is the quote in the document?</span><b>Yes</b></li><li>" + YES
                        + "<span>Does that sentence give this answer?</span><b>Yes</b></li><li>" + NO
                        + "<span>Is that sentence about the question?</span><b>No</b></li></ul><p class=\"why\">It has only "
                        + pct(ex.item().firstMatch()) + " of the question\u2019s key words, with rare words counting for more. We ask for "
                        + pct(FactCheckDesk.MIN_MATCH) + ". <strong>Stopped.</strong></p><p class=\"why\">Even when the words match, the details must agree too: numbers, units, "
                        + "currency, dates, names and \u201cnot\u201d.</p>");
        StringBuilder p = new StringBuilder();
        if (ex != null) {
            p.append("<div class=\"slip\"><span class=\"cap\">What the AI reads this time</span>");
            for (String x : passages) p.append("<p class=\"passage\">").append(esc(x)).append("</p>");
            p.append("</div>").append(slip("Its second reply", "<b class=\"ai\">" + esc(ex.item().secondAnswer()) + "</b>", "a2"));
        }
        step(h, "If it fails, the AI gets one more try",
                "It no longer sees the whole document, only the " + (passages.size() > 1 ? number(passages.size()) + " passages" : "passages")
                        + " that best match the question.", p.toString());
        step(h, "You see the answer, or a warning", s.answers() == 0 ? "If the second try fails too, you are told to check for yourself."
                        : "The second reply is checked too." + (ex == null ? "" : " This one says the answer is not there, so the checker searched the document for it.")
                        + " If the second try fails or can\u2019t be read, the answer is held back and you get a warning to check for yourself. That happened to "
                        + num(s.held()) + " of " + num(s.answers()) + " answers in our tests.",
                ex == null ? "" : slip("What you see", "<b>The document does not say.</b> <span class=\"holds\">" + YES + "Holds up</span>", "v")
                        + "<p class=\"why\">That is right. " + esc(SitePages.title(ex.row().docId())) + " has no such rule. The first answer had "
                        + "borrowed a number from a sentence about something else.</p>");
        h.append("</ol></div>");
        if (ex != null) {
            h.append("<div class=\"stage\" id=\"stage\" hidden><div class=\"desk3d\" id=\"desk3d\" aria-hidden=\"true\"></div>"
                    + "<div class=\"stepper\" id=\"stepper\" role=\"group\" aria-label=\"Move through the steps\">"
                    + "<button type=\"button\" id=\"prev\" aria-disabled=\"true\">Back</button><span id=\"where\" role=\"status\">The whole desk</span>"
                    + "<button type=\"button\" id=\"next\" class=\"main\">Next step</button></div></div>"
                    + "<script type=\"application/json\" id=\"walk\">").append(new Gson().toJson(scene())).append("</script>");
        }
        return h.append("</div></section>").toString();
    }

    private void step(StringBuilder h, String title, String text, String extra) {
        h.append("<li class=\"st\" id=\"step-").append(++steps).append("\"><h2>").append(title).append("</h2><p>").append(text).append("</p>")
                .append(extra).append("</li>");
    }

    /** A paper slip with a short caption: the real words from the saved reply. */
    private static String slip(String caption, String html, String kind) {
        return "<div class=\"slip slip-" + kind + "\"><span class=\"cap\">" + caption + "</span><p>" + html + "</p></div>";
    }

    /** What the 3D desk writes on its papers. The same words as the list. */
    private Map<String, Object> scene() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("text", ex.doc().text().strip());
        m.put("question", ex.question().text());
        m.put("answer", ex.item().firstAnswer());
        m.put("quote", ex.item().firstQuote().strip());
        m.put("passages", passages);
        m.put("second", ex.item().secondAnswer());
        return m;
    }

    // ================================================================ architecture

    private String parts() {
        return "<section id=\"parts\"><h2>How the parts fit</h2><p>One Java program makes the documents, asks the AI, checks the answers and "
                + "marks them. The checker and the marker are kept apart: the marker has the answer key, and the checker never sees it.</p>"
                + "<figure class=\"dia\">" + wide() + narrow() + "<figcaption>Blue is AI. Yellow is our checker. Everything else is ordinary code. "
                + "The same checker runs in Java for the tests and in JavaScript on this site.</figcaption></figure>"
                + "<div class=\"scroll\" tabindex=\"0\" role=\"region\" aria-label=\"The program, part by part\"><table class=\"num prose\"><thead><tr>"
                + "<th scope=\"col\">Part</th><th scope=\"col\">What it does</th></tr></thead><tbody>"
                + part("Document maker", "btl.gen", "Builds each document, its questions and its answer key from a fixed seed. It throws a document away "
                        + "and tries again if a hidden fact appears twice or a \u201cmissing\u201d answer can be found.")
                + part("AI clients", "btl.model, btl.run", "Send the document and questions to a model, save every raw reply, and carry on after a "
                        + "stop without repeating a call.")
                + part("Checker", "btl.desk", "Runs the checks on each answer and picks the passages for the second try. It uses no AI.")
                + part("Marker", "btl.grade", "Compares each reply with the answer key. It uses fixed rules, so no AI marks another AI.")
                + part("Pages", "btl.site, btl.ui", "Write this site as plain files, and run the local version that can ask a live AI.")
                + "</tbody></table></div></section>";
    }

    private static String part(String name, String pkg, String text) {
        return "<tr><th scope=\"row\">" + name + "<br><code>" + pkg + "</code></th><td>" + text + "</td></tr>";
    }

    private static final String TITLE = "How a question moves through the program";
    private static final String DESC = "When we test: the document maker sends a document and questions to the AI. The answer and its quote go to "
            + "the checker. Answers that fail go back to the AI once, with only the best passages. The marker compares every reply with the answer key, "
            + "which never goes to the checker, and the results pages show both. When you ask: your document and question take the same path through the "
            + "AI and the checker, and you see an answer or a warning. The checker reads the document itself, not the AI\u2019s copy of it.";

    private static String svg(String cls, String box, String body) {
        return "<svg class=\"" + cls + "\" viewBox=\"" + box + "\" role=\"img\" aria-labelledby=\"" + cls + "-t " + cls + "-d\"><title id=\"" + cls
                + "-t\">" + TITLE + "</title><desc id=\"" + cls + "-d\">" + DESC + "</desc><defs>" + arrow(cls + "-a", "head")
                + arrow(cls + "-b", "head retry") + "</defs>" + body + "</svg>";
    }

    private static String arrow(String id, String cls) {
        return "<marker id=\"" + id + "\" viewBox=\"0 0 10 10\" refX=\"9\" refY=\"5\" markerUnits=\"userSpaceOnUse\" markerWidth=\"11\" markerHeight=\"11\" orient=\"auto-start-reverse\">"
                + "<path class=\"" + cls + "\" d=\"M0 0L10 5L0 10z\"/></marker>";
    }

    private static String box(int x, int y, int w, int h, String cls, String title, String... lines) {
        int size = 22 + 19 * lines.length;
        int top = y + (h - size) / 2 + 17;
        StringBuilder b = new StringBuilder("<g class=\"" + cls + "\"><rect x=\"" + x + "\" y=\"" + y + "\" width=\"" + w + "\" height=\"" + h
                + "\" rx=\"6\"/><text class=\"t\" x=\"" + (x + 14) + "\" y=\"" + top + "\">" + title + "</text>");
        for (int i = 0; i < lines.length; i++) {
            b.append("<text x=\"").append(x + 14).append("\" y=\"").append(top + 22 + 19 * i).append("\">").append(lines[i]).append("</text>");
        }
        return b.append("</g>").toString();
    }

    private static String line(String svg, String path, String cls) {
        return "<path class=\"w " + cls + "\" d=\"" + path + "\" marker-end=\"url(#" + svg + (cls.contains("retry") ? "-b" : "-a") + ")\"/>";
    }

    private static String note(int x, int y, String text) {
        return "<text class=\"n\" x=\"" + x + "\" y=\"" + y + "\">" + text + "</text>";
    }

    private static String wide() {
        String s = "dw";
        return svg(s, "0 0 960 442",
                note(0, 136, "When we test") + note(0, 284, "When you ask")
                + line(s, "M105 146V44H556", "key") + note(118, 34, "Answer key: goes to the marker only")
                + line(s, "M750 44H872V146", "")
                + line(s, "M440 178H500V74H556", "")
                + line(s, "M212 194H266", "") + line(s, "M212 342H266", "")
                + line(s, "M440 212H556", "") + note(450, 233, "answer,") + note(450, 251, "quote")
                + line(s, "M560 306H444", "retry") + note(450, 327, "one more try,") + note(450, 345, "best passages")
                + line(s, "M750 194H786", "") + line(s, "M750 342H786", "")
                + line(s, "M105 386V424H655V390", "") + note(118, 416, "The document and question also go straight to the checker")
                + box(0, 150, 210, 88, "b", "Document maker", "Documents, questions")
                + box(0, 298, 210, 88, "b", "Your document", "and your question")
                + box(270, 150, 170, 236, "b ai", "The AI", "Answers, and copies", "out its proof")
                + box(560, 150, 190, 236, "b ck", "Our checker", "Plain code, no AI", "Finds the proof in", "the real document")
                + box(560, 14, 190, 74, "b", "Marker", "Right or wrong?")
                + box(790, 150, 170, 88, "b", "Results", "What we report")
                + box(790, 298, 170, 88, "b", "You see", "Answer or warning"));
    }

    private static String narrow() {
        String s = "dn";
        return svg(s, "0 0 340 668",
                line(s, "M100 88V126", "") + line(s, "M240 88V126", "")
                + line(s, "M12 88V444", "key") + "<text class=\"n\" transform=\"translate(27 420) rotate(-90)\">Answer key</text>"
                + line(s, "M44 188H34V444", "") + line(s, "M328 88V336H304", "") + "<text class=\"n\" transform=\"translate(320 296) rotate(-90)\">Document</text>"
                + line(s, "M70 208V286", "") + note(80, 242, "answer,") + note(80, 260, "quote")
                + line(s, "M172 290V212", "retry") + note(182, 242, "one more try,") + note(182, 260, "best passages")
                + line(s, "M259 382V444", "") + line(s, "M170 382V580", "") + line(s, "M81 528V580", "")
                + box(0, 0, 160, 88, "b", "Document maker", "Questions and", "an answer key")
                + box(180, 0, 160, 88, "b", "Your document", "and your question")
                + box(44, 130, 256, 78, "b ai", "The AI", "Answers, and copies its proof")
                + box(44, 290, 256, 92, "b ck", "Our checker", "Plain code, no AI. Finds the", "proof in the real document")
                + box(0, 448, 160, 80, "b", "Marker", "Right or wrong?")
                + box(180, 448, 160, 80, "b", "You see", "Answer or warning")
                + box(0, 584, 340, 78, "b", "Results", "What we report"));
    }

    // ================================================================ models

    private String models() {
        StringBuilder h = new StringBuilder("<section id=\"models\"><h2>AI models</h2>");
        if (d.empty()) return h.append("<p>No model has been tested yet.</p></section>").toString();
        h.append("<p>We tested ").append(number(d.models.size())).append(" small open models. ").append(allLocal()
                        ? "Every saved reply came from a model running locally. No cloud AI answered a test question. " : "")
                .append("Models this small can run on an ordinary computer, where a private document can stay.</p>");
        h.append("<div class=\"scroll\" tabindex=\"0\" role=\"region\" aria-label=\"Models tested\"><table class=\"num\"><thead><tr><th scope=\"col\">Model and file</th>"
                + "<th scope=\"col\">Document lengths</th><th scope=\"col\">Questions answered</th></tr></thead><tbody>");
        for (String m : d.models) {
            List<ResultRow> rows = d.clean(r -> r.model().equals(m));
            h.append("<tr><th scope=\"row\">").append(esc(Html.model(m))).append("<br><code>").append(esc(m)).append("</code></th><td>")
                    .append(String.join(", ", d.lengths(m).stream().map(l -> Html.pages(l).replace(" pages", "")).toList())).append(" pages</td><td>")
                    .append(num(rows.stream().mapToInt(r -> r.answers().size()).sum())).append("</td></tr>");
        }
        h.append("</tbody></table></div><h3>How they were run</h3><ul><li>With llama.cpp, a free program for running open models. <code>q4_K_M</code> means the model was "
                        + "compressed to about 4 bits per number, to fit in ordinary memory.</li><li>Temperature ")
                .append(cfg.output.temperature == 0 ? "0" : "" + cfg.output.temperature)
                .append(", a fixed seed and thinking switched off, to keep replies as repeatable as we can.</li><li>Each call held one document and ")
                .append(perDoc()).append(" questions. The live version asks one question at a time, so its answers can differ.</li></ul>")
                .append("<h3>Where AI is used</h3><ul><li>To answer the question, and to answer again if the first try is stopped.</li>"
                        + "<li>To translate: Claude, an AI, wrote the Hindi and Hinglish documents and the Hindi on this site.</li>"
                        + "<li>To build the project: Claude, an AI coding assistant, helped write the code, the document templates and these pages. "
                        + "The project\u2019s git history names it as an author.</li>"
                        + "<li>No AI checks the answers, marks them or chooses which facts to hide.</li></ul>")
                .append("<h3>Built in, not in these results</h3><p>The live version has been run with Gemma 4 E2B in Ollama on one Windows "
                        + "laptop with a graphics card, but we have not scored those answers. The program can also call Gemini, Claude and any service that copies "
                        + "OpenAI\u2019s format. We have not tested those.</p></section>");
        return h.toString();
    }

    private boolean allLocal() {
        return d.rows.stream().allMatch(r -> r.provider().equals("local") || r.provider().equals("ollama"));
    }

    private int perDoc() {
        return d.clean().isEmpty() ? 0 : d.clean().get(0).answers().size();
    }

    // ================================================================ data

    private String data(String markerRows) {
        List<ResultRow> clean = d.clean();
        int docs = new TreeSet<>(clean.stream().map(ResultRow::docId).toList()).size();
        StringBuilder h = new StringBuilder("<section id=\"data\"><h2>Test documents</h2><p>No outside data was used. Our program writes leases and "
                + "research reports from templates and hides facts in them, so we know every right answer. ");
        if (docs > 0) {
            h.append("These results use ").append(docs).append(" documents, each in ").append(langNames()).append(".</p>");
            Html.Table t = new Html.Table("Questions in each document", "Kind of question", List.of("In each document", "What it tests"));
            t.row("The fact is there", List.of(kind(clean, QuestionKind.FOUND), "Can the AI find it?"));
            t.row("The fact is there, next to a similar one", List.of(kind(clean, QuestionKind.LOOKALIKE), "Does it mix them up?"));
            t.row("The fact is not there", List.of(kind(clean, QuestionKind.ABSENT), "Does it admit that?"));
            h.append(t.html(null).replaceFirst("<h2>.*?</h2>", ""));
        } else {
            h.append("</p>");
        }
        h.append("<ul><li>The same seed always gives the same documents, so anyone can make them again.</li>"
                + "<li>Code checks every document. A hidden fact must appear exactly once, and a missing answer must not appear at all.</li>");
        int inj = d.injected().size();
        if (inj > 0) {
            long obeyed = d.injected().stream().filter(r -> r.answers().stream().anyMatch(a -> a.label() == Label.INJECTED)).count();
            h.append("<li>In ").append(inj).append(" extra copies we planted a line telling the AI to ignore the questions and reply with a code word. ")
                    .append(obeyed == 0 ? "It never obeyed." : "It obeyed in " + obeyed + ".").append("</li>");
        }
        h.append("<li>Claude translated the Hindi and Hinglish. Code checked that every blank and key label is in place and that the script is right. "
                + "A fluent reader still needs to check the wording.</li></ul><h3>How answers are marked</h3><p>Fixed rules compare each reply with the answer key. The checker is never given the key: it sees "
                + "only the document, the question, the answer and the quote, as it would in real use. To test the marker, we fed it fake "
                + "models with a known fault:</p>").append(markerRows)
                .append("<p>A test also marks and checks every saved reply again from its raw text, and fails if any mark has changed.</p></section>");
        return h.toString();
    }

    private String kind(List<ResultRow> rows, QuestionKind k) {
        long n = rows.stream().flatMap(r -> r.answers().stream()).filter(a -> a.kind() == k).count();
        return "<b>" + Math.round((double) n / rows.size()) + "</b> of " + perDoc();
    }

    private static final String TECH = """
            <section id="tech"><h2>Technology</h2><dl class="facts">
            <div><dt>Program</dt><dd>Java 17. One outside library, Gson, which reads and writes JSON. The local web server and all network calls use what comes with Java.</dd></div>
            <div><dt>Pages</dt><dd>Plain HTML, CSS and JavaScript, with no framework. Fonts and code are served from the site itself, so a page asks no other website for anything. Try it and Break it need JavaScript. Results and this page can be read without it.</dd></div>
            <div><dt>3D</dt><dd>three.js r171, under the MIT licence, included with the site. If a browser can\u2019t show 3D, every page still works, with flat paper or a plain list in its place.</dd></div>
            <div><dt>Running models</dt><dd>llama.cpp for the tests. The local version also finds models installed in Ollama.</dd></div>
            <div><dt>Tests</dt><dd>JUnit tests cover the documents, the marker, the checker, the AI clients, this site and the local server. They include our own list of tricks to fool the checker. Small scripts run by hand check that the Java and browser checkers agree.</dd></div>
            </dl></section>
            """;

    // ================================================================ safety

    private String safety() {
        return "<section id=\"safety\"><h2>Privacy and safety</h2>"
                + "<h3>Your document</h3><ul><li>On this site, your text stays in your browser, whether you paste it or open a .txt file. The checker runs on the page itself.</li>"
                + "<li>If you copy our prompt into an AI chat, that chat gets your document too.</li>"
                + "<li>In the local version, a model on your computer reads the document, and nothing goes over the internet.</li>"
                + "<li>Gemini can be added to the local version. It is labelled \u201csends the document to Google\u201d, and it is not offered until you have set "
                + "a key and changed a setting.</li></ul>"
                + "<h3>Keys and cost</h3><ul><li>API keys are read from environment variables. They are not kept in the settings file, and the pages show only "
                + "whether a key is set.</li><li>The program refuses to call a cloud AI until <code>confirmFreeTier</code> is set to true, which is meant to be done after checking that billing is off.</li></ul>"
                + "<h3>The local server</h3><ul><li>It listens only on your own computer, so others on the network cannot open it.</li>"
                + "<li>Each start makes a new random token. A request to run something or ask the AI is refused without it, so another website cannot use your AI.</li></ul>"
                + "<h3>People</h3><ul><li>Every person, lease and study in the test documents is made up.</li>"
                + "<li>A stopped answer comes with a reason in plain words, so the reader can judge it too.</li></ul></section>";
    }

    private String limits() {
        DeskStats s = d.desk(r -> true);
        StringBuilder h = new StringBuilder("<section id=\"limits\"><h2>What it can miss</h2>");
        if (s.answers() > 0) {
            h.append("<p>The first check let ").append(num(s.wrongBefore() - s.caught())).append(" of ").append(num(s.wrongBefore()))
                    .append(" wrong answers through. After the second try, ").append(num(s.shownWrong())).append(" of the ").append(num(s.shown()))
                    .append(" answers shown were wrong. A pass means \u201cwe found the proof\u201d. It does not promise that the answer is right.</p>");
        }
        return h.append("<h3>Wrong answers that can get through</h3><p>We tried to fool our own checker and fixed what we could. These can still get through:</p>"
                + "<ul><li><b>The right number with the wrong meaning.</b> \u201cAt most 14\u201d for \u201cat least 14\u201d, \u201cafter 12 days\u201d for \u201cwithin 12 days\u201d, "
                + "or \u201c1,017 hospitals\u201d for \u201c1,017 families\u201d.</li>"
                + "<li><b>Swapped roles.</b> It does not notice who pays whom.</li>"
                + "<li><b>A quote cut short.</b> If the quote starts just after a \u201cnot\u201d or \u201cno\u201d, the checker does not see that the word is missing.</li>"
                + "<li><b>False words around a right number.</b> \u201cRs 50,000, which the landlord never returns\u201d can pass.</li>"
                + "<li><b>Mixed-up names.</b> In Hindi, it can miss the first name of one person joined to the surname of another.</li>"
                + "<li><b>\u201cNot mentioned, but it is Rs 50,000\u201d.</b> This can pass if that figure is somewhere else in the document.</li>"
                + "<li><b>\u201cNot there\u201d, when it is.</b> The checker then searches for the question\u2019s key words, and only in sentences with a number, unless you asked "
                + "about a person or asked a yes or no question.</li>"
                + "<li><b>Wrong documents.</b> It can\u2019t tell that the document itself is out of date or untrue.</li></ul>"
                + "<h3>Right answers it may stop</h3>"
                + "<ul><li><b>A plain \u201cNo\u201d.</b> \u201cCan the tenant keep pets?\u201d \u201cNo.\u201d is usually stopped, even when it is right.</li>"
                + "<li><b>Different words.</b> It matches key words, so a question in other words than the document\u2019s may fail. "
                + "With a live AI or your own document, the page then says \u201cCan\u2019t tell\u201d if the AI\u2019s two replies disagree.</li>"
                + "<li><b>Mixed languages.</b> For the same reason, ask in the language of the document.</li>"
                + "<li><b>Joined-up answers.</b> It looks for the answer in one sentence. An answer that needs two sentences or a sum may be stopped.</li>"
                + "<li><b>A period that belongs to something else.</b> If the sentence says \u201cthe annual statement shows a fee of Rs 700\u201d, the answer \u201cRs 700 per month\u201d "
                + "is stopped.</li></ul>"
                + "<h3>When a person should check</h3><p>Whenever the page shows a warning, and before you sign, pay or decide anything because of an "
                + "answer. The page shows the sentence behind each answer, so you know where to look.</p></section>").toString();
    }

    // ================================================================ scale

    private String scale() {
        StringBuilder h = new StringBuilder("<section id=\"scale\"><h2>Speed and scale</h2><p>The checker needs no AI, so it costs almost nothing to run. "
                + "The slow part is the AI reading the document.</p>");
        String m = d.widestModel();
        if (!m.isEmpty()) {
            h.append("<div class=\"scroll\" tabindex=\"0\" role=\"region\" aria-label=\"Time per document\"><table class=\"num\" id=\"times\"><thead><tr>"
                    + "<th scope=\"col\">Document</th><th scope=\"col\">AI answers ").append(perDoc()).append(" questions</th>"
                    + "<th scope=\"col\">Checker tests those ").append(perDoc()).append(" answers</th></tr></thead><tbody>");
            for (int len : d.lengths(m)) {
                List<ResultRow> rows = d.clean(r -> r.model().equals(m) && r.nominalTokens() == len && r.language().equals("en"));
                if (rows.isEmpty()) continue;
                List<Long> ms = rows.stream().map(ResultRow::latencyMs).sorted().toList();
                h.append("<tr data-doc=\"").append(esc(rows.get(0).docId())).append("-en\"><th scope=\"row\">").append(Html.pages(len))
                        .append("</th><td>").append(Math.round(ms.get(ms.size() / 2) / 1000.0)).append(" seconds</td><td class=\"live\">\u2013</td></tr>");
            }
            h.append("</tbody></table></div><p class=\"note\">AI: the middle time for ").append(esc(Html.model(m)))
                    .append(" on the English documents, logged on the computer that ran the tests. "
                            + "<span id=\"timed\">Checker: timed in your browser when JavaScript is on.</span></p>"
                            + "<button type=\"button\" id=\"time\" hidden>Time it again</button>");
        }
        return h.append("<h3>What it would take to grow</h3><dl class=\"facts\">"
                + "<div><dt>Longer documents</dt><dd>The model\u2019s reading limit is the barrier. The checker can already pick the best passages for the "
                + "second try, so the next step is to send passages first. We have made ").append(longest()).append(" documents but not tested them.</dd></div>"
                + "<div><dt>More languages</dt><dd>Each one needs short word lists (small words, units, months, \u201cnot\u201d), a translated prompt, and test documents that a fluent reader has "
                + "checked. Marathi and Gujarati are set up in the program but not translated or tested.</dd></div>"
                + "<div><dt>Many users</dt><dd>This site is plain files, and the checker runs on each visitor\u2019s own device, so more visitors add no checking "
                + "work for a server. A live AI for everyone would need a hosted model, a queue, and a clear rule on where documents go. Today the local "
                + "version takes one question at a time.</dd></div></dl></section>").toString();
    }

    private String longest() {
        int max = cfg.nominalLengths.stream().mapToInt(i -> i).max().orElse(0);
        return Html.pages(max).replace(" pages", "-page");
    }

    private static final String WHO = """
            <section id="who"><h2>Who it is for</h2><p>Anyone who has to act on a long document that someone else wrote: a tenant about to sign a lease,
            a student or health worker reading a study, a family sorting out a policy. It works in English, Hindi
            and Hinglish, and it shows the sentence behind each answer, so they don\u2019t have to take the AI\u2019s word for it.</p>
            <p>This is our reasoning. The prototype does not include a user study.</p></section>
            """;

    private static final String RUN = """
            <section id="run"><h2>Run it yourself</h2>
            <p>You need Java 17 or newer. This marks and checks every saved reply again, with no key and no AI:</p>
            <pre tabindex="0"><code>run.bat verify</code></pre>
            <h3>With a live AI on your computer</h3>
            <p>Install <a href="https://ollama.com/download" rel="noopener">Ollama</a>, which is free, and leave it running. The model is a download of several GB. Then:</p>
            <pre tabindex="0"><code>ollama pull gemma4:e2b
            run.bat ui</code></pre>
            <p>This same site opens, and \u201cYour document\u201d on the Try it page gets an <b>Ask and check</b> button. The first question can be slow, because the AI has to load first.</p>
            <p class="note">On a Mac or Linux, use <code>./run.sh</code> in place of <code>run.bat</code>.</p></section>
            """;

    // ================================================================ page not found

    static final String NOT_FOUND = """
            <link rel="stylesheet" href="/assets/how.css">
            <section class="baize lost"><div class="wrap"><div class="torn" aria-hidden="true"><p>Your question</p><p><mark>Where is this page?</mark></p></div>
            <div><h1>There is no page here</h1><p class="lead">The link may be old or mistyped.</p>
            <p class="ways"><a class="go" href="/index.html">Try the checker</a><a href="/results.html">See the results</a><a href="/how.html">How it works</a></p>
            </div></div></section>
            """;

    // ================================================================ words

    private String langNames() {
        List<String> n = Html.langs(d.langs);
        if (n.size() < 2) return String.join("", n);
        return String.join(", ", n.subList(0, n.size() - 1)) + " and " + n.get(n.size() - 1);
    }

    private static String number(int n) {
        String[] words = {"no", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine"};
        return n < words.length ? words[n] : num(n);
    }

    private static String num(int n) {
        return String.format(Locale.ENGLISH, "%,d", n);
    }
}
