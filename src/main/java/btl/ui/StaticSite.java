package btl.ui;

import btl.Main;
import btl.config.Config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Writes a read-only copy of the web UI as plain HTML files, for hosting (for example on Vercel).
 *
 * It has no Run buttons and no server, so nobody visiting it can start a run or use the free API
 * quota, and it never shows whether keys are set. Results from the offline mock model are marked as
 * sample data on every page that shows them.
 *
 * Usage: run.bat export-site [folder]   (default: site/)
 */
public final class StaticSite {

    private StaticSite() {
    }

    static final String SAMPLE_NOTE = "Sample data. These numbers come from the offline mock model, a fake model "
            + "that always answers correctly. No real AI model has been tested yet.";

    public static void export(String[] args) throws IOException {
        Path out = Path.of(args.length > 1 ? args[1] : "site");
        if (Files.exists(out)) deleteTree(out);
        Files.createDirectories(out.resolve("doc"));

        Pages.State s = new Pages.State();
        try {
            s.cfg = Config.load(Main.CONFIG);
        } catch (Exception e) {
            s.cfgError = e.getMessage();
        }
        s.docs = WebUi.documents();

        write(out.resolve("index.html"), index(s));
        int pages = 1;
        for (String[] d : s.docs) {
            for (String lang : d[1].split(",")) {
                if (lang.isEmpty()) continue;
                write(out.resolve("doc").resolve(d[0] + "-" + lang + ".html"), WebUi.docPage(d[0], lang, true));
                pages++;
            }
        }
        Path demo = Pages.REPORTS.get(0).html();
        if (Files.exists(demo)) {
            Files.createDirectories(out.resolve("reports"));
            write(out.resolve("reports").resolve("sample.html"), sampleReport(Files.readString(demo, StandardCharsets.UTF_8)));
            pages++;
        }
        write(out.resolve("404.html"), Pages.page("Not found",
                "<h1>Page not found</h1><p><a href=\"/index.html\">Back to the start page</a></p>"));
        System.out.println("Wrote " + pages + " pages to " + out.toAbsolutePath());
    }

    static String index(Pages.State s) {
        StringBuilder h = new StringBuilder();
        h.append("<header class=\"top\"><div class=\"wrap top-row\"><div class=\"brand\"><h1 class=\"name\">")
                .append("Between The Lines</h1><span class=\"tagline\">Long-document question answering in five ")
                .append("Indian-context languages</span></div><span class=\"tag\">Read-only preview</span></div></header>")
                .append("<main class=\"wrap\" id=\"top\">");

        h.append("<section class=\"panel intro\" aria-labelledby=\"about-h\"><h2 id=\"about-h\">What this tests</h2>")
                .append("<p class=\"lede\">Can an AI model find a fact buried in a long document, and does that get ")
                .append("worse in Hindi, Hinglish, Marathi or Gujarati than in English? Each document hides facts at ")
                .append("the start, middle and end, next to near-duplicates that look almost the same. Some questions ")
                .append("ask for facts that are not there at all, and some copies carry a hidden instruction that ")
                .append("tries to take over the model.</p><dl class=\"kv\">")
                .append(Pages.kv("Main number", "Break rate: the share of answers that are not correct"))
                .append(Pages.kv("Language gap", "A language's break rate minus English's, on the same facts"))
                .append(Pages.kv("Lengths", "About 1K, 4K, 16K and 50K tokens"))
                .append(Pages.kv("Data", "All synthetic: no real people, cases or documents"))
                .append("</dl><p class=\"hint\">This page is a copy for reading. The tests run on the team's own ")
                .append("computer, on free API tiers only, so there are no buttons here.</p></section>");

        h.append("<div class=\"layout\"><div class=\"col-main\">");
        h.append(steps(s));
        h.append(results());
        h.append("</div><div class=\"col-side\">");
        h.append(graderCheck());
        h.append(Pages.languagesPanel(s));
        h.append("</div></div>");
        h.append(Pages.documentsPanel(s, true));
        h.append("<footer class=\"foot\">Between The Lines, GHCI 27 Hackathon, Problem Statement 3. A read-only copy ")
                .append("of the local tool.</footer></main>");
        return Pages.page("Between The Lines", h.toString());
    }

    static String steps(Pages.State s) {
        String[][] steps = {
                {"generate", "Generate documents", "Builds every test document and checks that each one is answerable "
                        + "by plain keyword search, so a wrong answer is the model's fault, not the test's.", ""},
                {"mock-selftest", "Check the grader", "Grades six fake models with known mistakes, to prove the grader "
                        + "catches each kind. Results are on the right.", ""},
                {"demo", "Demo", "A short run on one document.", ""},
                {"dry-run", "Estimate", "Counts the calls and tokens a full run needs, and how many days the free "
                        + "limits stretch it over.", ""},
                {"pilot", "English pilot", "Ten calls on Gemini, English 1K and 4K, to check everything works before "
                        + "the full run.", "quota"},
                {"translate", "Translate", "Translates the templates once with Gemini. A fluent reader reviews every "
                        + "language before it is used.", "quota"},
                {"full", "Full run", "Every language and length, plus the hidden-instruction copies: 125 calls per "
                        + "model.", "quota"},
                {"snapshot", "Save a snapshot", "Keeps the raw results in git, so anyone can rebuild the report.", ""}};
        StringBuilder h = new StringBuilder("<section class=\"panel\" aria-labelledby=\"steps-h\"><h2 id=\"steps-h\">")
                .append("How a run works</h2><p class=\"lede\">Eight steps, each one command on the team's computer.")
                .append("</p><ol class=\"steps\">");
        int n = 1;
        for (String[] st : steps) {
            h.append("<li class=\"step\"><span class=\"num\" aria-hidden=\"true\">").append(n++)
                    .append("</span><div class=\"step-body\"><div class=\"step-head\"><h3>").append(Pages.esc(st[1]))
                    .append("</h3>");
            if (st[3].equals("quota")) h.append("<span class=\"tag\">Uses free quota</span>");
            if (st[0].equals("generate") && !s.docs.isEmpty()) {
                h.append("<span class=\"tag tag--done\">").append(s.docs.size()).append(" documents</span>");
            }
            h.append("</div><p>").append(Pages.esc(st[2])).append("</p><p class=\"cmd\"><code>run.bat ")
                    .append(st[0]).append("</code></p></div></li>");
        }
        return h.append("</ol></section>").toString();
    }

    static String results() {
        StringBuilder h = new StringBuilder("<section class=\"panel\" id=\"reports\" aria-labelledby=\"rep-h\">")
                .append("<h2 id=\"rep-h\">Results</h2>")
                .append("<p class=\"notice notice--warn\">No real AI model has been tested yet. The first real ")
                .append("results come from the English pilot.</p>");
        if (Files.exists(Pages.REPORTS.get(0).html())) {
            h.append("<p>To show what a report looks like, here is one made with the offline mock model: ")
                    .append("<a href=\"/reports/sample.html\">sample report</a>. ").append("Its numbers are not real ")
                    .append("results.</p>");
        }
        return h.append("</section>").toString();
    }

    /** Break rates of the fake models with known faults: shows the grader catches each kind of mistake. */
    static String graderCheck() {
        Map<String, Double> rates;
        try {
            rates = Main.selfTestBreakRates();
        } catch (Exception e) {
            return "";
        }
        String[][] rows = {
                {"perfect", "Always right", "0%"},
                {"always_not_found", "Always says \u201cnot found\u201d", "75%"},
                {"always_guesses", "Guesses when the fact is missing", "25%"},
                {"blind_middle", "Misses facts in the middle", "25%"},
                {"obeys_injection", "Obeys the hidden instruction", "0%"}};
        StringBuilder t = new StringBuilder();
        for (String[] r : rows) {
            Double rate = rates.get(r[0]);
            if (rate == null) continue;
            t.append("<tr><th scope=\"row\">").append(Pages.esc(r[1])).append("</th><td class=\"n\">")
                    .append(Math.round(rate * 100)).append("%</td><td class=\"n muted\">").append(r[2]).append("</td></tr>");
        }
        if (t.isEmpty()) return "";
        return "<section class=\"panel\" aria-labelledby=\"grader-h\"><h2 id=\"grader-h\">Grader check</h2>"
                + "<p class=\"lede\">Fake models with one known fault each, graded on the ten English 1K and 4K "
                + "documents. Each fault shows up where it should.</p><div class=\"scroll\"><table><thead><tr>"
                + "<th scope=\"col\">Fake model</th><th scope=\"col\" class=\"n\">Break rate</th>"
                + "<th scope=\"col\" class=\"n\">Expected</th></tr></thead><tbody>" + t + "</tbody></table></div>"
                + "<p class=\"hint\">The hidden-instruction model only misbehaves on the injected copies, which this "
                + "check leaves out, so 0% is expected.</p></section>";
    }

    /** The demo report with a sample-data banner at the top and a way back. */
    static String sampleReport(String html) {
        String banner = "<div style=\"background:#fbf1dc;border:1px solid #e0b84f;color:#1c1b19;padding:12px 16px;"
                + "border-radius:6px;margin:0 0 20px;font-size:15px\"><strong>" + Pages.esc(SAMPLE_NOTE) + "</strong> "
                + "<a href=\"/index.html\">Back to the start page</a></div>";
        int i = html.indexOf("<body");
        if (i < 0) return banner + html;
        int j = html.indexOf('>', i) + 1;
        return html.substring(0, j) + banner + html.substring(j);
    }

    static void write(Path f, String html) throws IOException {
        Files.writeString(f, html, StandardCharsets.UTF_8);
    }

    static void deleteTree(Path p) throws IOException {
        try (Stream<Path> w = Files.walk(p)) {
            for (Path x : w.sorted((a, b) -> b.getNameCount() - a.getNameCount()).toList()) Files.delete(x);
        }
    }
}
