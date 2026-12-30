package btl.ui;

import btl.Main;
import btl.config.Config;
import btl.core.Label;
import btl.lang.Lang;
import btl.run.ResultRow;
import btl.run.ResultStore;
import btl.run.Usage;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The HTML for the local web UI: plain strings, one stylesheet and one small script for the live log.
 *
 * It looks like the public site: a green baize header, ledger paper, blue for the main action, highlighter
 * yellow for what comes next, green and red only for good and bad. The colours are copied from
 * resources/site/style.css. That file is not loaded here, because it uses some of the same class names.
 */
final class Pages {

    private Pages() {
    }

    /** One kind of run and where its files live. */
    record ReportSet(String key, String title, Path results, Path html, Path csv) {
    }

    static final List<ReportSet> REPORTS = List.of(
            new ReportSet("demo", "Demo", Main.RESULTS.resolve("demo").resolve("results.jsonl"),
                    Main.RESULTS.resolve("demo").resolve("report.html"), Main.RESULTS.resolve("demo").resolve("results.csv")),
            new ReportSet("pilot", "Pilot", Main.RESULTS.resolve("pilot").resolve("results.jsonl"),
                    Main.RESULTS.resolve("pilot").resolve("report.html"), Main.RESULTS.resolve("pilot").resolve("results.csv")),
            new ReportSet("full", "Full run", Main.RESULTS.resolve("results.jsonl"),
                    Main.RESULTS.resolve("report.html"), Main.RESULTS.resolve("results.csv")),
            new ReportSet("replay", "Snapshot replay", Main.SNAPSHOT.resolve("results.jsonl"),
                    Main.RESULTS.resolve("replay").resolve("report.html"), Main.RESULTS.resolve("replay").resolve("results.csv")));

    /** URL path to file. Only these files can be fetched, so the UI never serves anything else on disk. */
    static final Map<String, Path> FILES = new LinkedHashMap<>();

    static {
        for (ReportSet r : REPORTS) {
            FILES.put("/reports/" + r.key(), r.html());
            FILES.put("/csv/" + r.key(), r.csv());
        }
    }

    // ================================================================ the main page

    /** Everything the page shows, read once per request. */
    static final class State {
        Config cfg;
        String cfgError;
        List<String[]> docs = List.of();
        boolean geminiKey;
        boolean freeTier;
    }

    static String index(WebUi ui, String msg) {
        State s = new State();
        try {
            s.cfg = Config.load(Main.CONFIG);
            s.freeTier = s.cfg.confirmFreeTier;
        } catch (Exception e) {
            s.cfgError = e.getMessage();
        }
        try {
            s.docs = WebUi.documents();
        } catch (Exception e) {
            // shown as "no documents"
        }
        s.geminiKey = WebUi.keySet("GEMINI_API_KEY");

        StringBuilder h = new StringBuilder();
        h.append(bar("/control")).append("<div class=\"lead\"><div class=\"wrap lead-row\"><div><h1>Run the tests</h1>")
                .append("<p class=\"tagline\">Press Run on a step and watch its output. The same steps work as commands in the command window.</p>")
                .append("</div><div class=\"job\" id=\"job\" role=\"status\"><span class=\"dot\" aria-hidden=\"true\"></span>")
                .append("<span id=\"job-text\">Connecting</span></div></div></div><main class=\"wrap\" id=\"top\">");
        if (msg != null && !msg.isBlank()) {
            boolean bad = msg.startsWith("Another") || msg.startsWith("Unknown");
            h.append("<p class=\"notice").append(bad ? " notice--warn" : "").append("\">").append(esc(msg)).append("</p>");
        }
        if (s.cfg == null) {
            h.append("<p class=\"notice notice--warn\">config.jsonc could not be read: ").append(esc(s.cfgError))
                    .append(". Fix it, then reload this page.</p>");
        }

        h.append("<div class=\"layout\"><div class=\"col-main\">");
        h.append(pipeline(ui, s));
        h.append(reports());
        h.append("</div><div class=\"col-side\">");
        h.append(logPanel(ui));
        h.append(setupPanel(s));
        h.append(languagesPanel(s));
        h.append("</div></div>");
        h.append(documentsPanel(s));
        h.append("<footer class=\"foot\">Runs on this computer only, at 127.0.0.1. Close the command window to stop it.")
                .append("</footer></main>");
        h.append(SCRIPT);
        return page("Run the tests", h.toString());
    }

    // ---------------------------------------------------------------- pipeline

    static String pipeline(WebUi ui, State s) {
        boolean selftest = Files.isDirectory(Main.RESULTS.resolve("selftest"));
        int translated = 0, wanted = 0;
        if (s.cfg != null) {
            for (String code : s.cfg.languages) {
                Lang l = Lang.fromCode(code);
                if (l == Lang.EN) continue;
                wanted++;
                if (WebUi.translated(l)) translated++;
            }
        }
        String cloudBlock = !s.freeTier ? "Set \"confirmFreeTier\": true in config.jsonc first."
                : !s.geminiKey ? "Set GEMINI_API_KEY first." : null;

        boolean pilotDone = Files.exists(REPORTS.get(1).html());
        boolean fullDone = Files.exists(REPORTS.get(2).html());
        List<Step> steps = List.of(
                new Step(1, "generate", "Generate documents",
                        "Builds every test document for the translated languages and checks that each one is answerable.",
                        s.docs.isEmpty() ? null : s.docs.size() + " documents", null, null, false, ""),
                new Step(2, "mock-selftest", "Check the marker",
                        "Marks the answers of six fake models. We know how each one should do, so you can see whether the marker is right.",
                        selftest ? "Done" : null, null, null, false, ""),
                new Step(3, "demo", "Demo",
                        "A short run on one document. Uses your first model with a key, or the offline mock if none is set.",
                        Files.exists(REPORTS.get(0).html()) ? "Report ready" : null, null, null, false, ""),
                new Step(4, "dry-run", "Estimate",
                        "Counts the calls and tokens a full run needs, and how many days the free limits stretch it over.",
                        null, null, null, false, ""),
                new Step(5, "pilot", "English pilot",
                        "Ten calls on the Gemini pilot model, English 1K and 4K. Check its report before going further.",
                        pilotDone ? "Report ready" : null, null, cloudBlock, true, ""),
                new Step(6, "translate", "Translate",
                        "Translates the templates with Gemini, in about 9 calls for each language that is still missing. It resumes "
                                + "where it stopped. A fluent reader should review the result.",
                        wanted > 0 && translated == wanted ? "All translated" : null,
                        wanted > 0 && translated < wanted ? translated + " of " + wanted + " languages" : null,
                        cloudBlock, true, ""),
                new Step(7, "full", "Full run",
                        "Every translated language and length, plus the copies with a planted instruction"
                                + (s.cfg == null ? "" : ": " + fullCalls(s.cfg, translated + 1) + " calls per model") + ". It resumes without repeating a call.",
                        fullDone ? "Report ready" : null, null,
                        s.freeTier ? null : "Cloud models stay off until \"confirmFreeTier\" is true. Ollama still runs.",
                        true, fullRunOptions(s.cfg)),
                new Step(8, "snapshot", "Save a snapshot",
                        "Copies the full-run results into snapshot/, ready to commit, so anyone can rebuild the report.",
                        Files.exists(Main.SNAPSHOT.resolve("results.jsonl")) ? "Saved" : null, null, null, false, ""));

        // The one filled button marks the next useful step: the first that is not done and can run.
        // Estimate counts as done once the pilot or full run exists; the snapshot waits for the full run.
        int next = -1;
        for (Step st : steps) {
            boolean done = st.done() != null || (st.n() == 4 && (pilotDone || fullDone));
            if (st.n() == 8 && !fullDone) continue;
            if (!done && !st.disabled()) {
                next = st.n();
                break;
            }
        }

        StringBuilder h = new StringBuilder("<section class=\"panel\" aria-labelledby=\"steps-h\">");
        h.append("<h2 id=\"steps-h\">Steps</h2><p class=\"lede\">Run them in order. Steps 1, 2 and 4 never send ")
                .append("anything over the internet, and step 3 only does once a key is set and the free-tier switch is on. Steps 5 to 7 use free API ")
                .append("quota and stop on their own at each daily limit.</p>");
        h.append("<ol class=\"steps\">");
        for (Step st : steps) h.append(st.html(ui, st.n() == next));
        h.append("</ol>");

        h.append("<div class=\"tools\"><span class=\"tools-label\">Other actions</span>")
                .append(textButton(ui, "report", "Rebuild reports"))
                .append(textButton(ui, "replay", "Replay snapshot"))
                .append(textButton(ui, "check-config", "Check settings"))
                .append("</div></section>");
        return h.toString();
    }

    /**
     * One step row. done: short state text once done, else null. progress: partial state, else null.
     * blocked: why it cannot run, or null. A blocked quota step has its button disabled; the full run only
     * shows the note, because Ollama runs without the free-tier switch.
     */
    record Step(int n, String action, String title, String help, String done, String progress, String blocked,
                boolean quota, String extra) {

        boolean disabled() {
            return blocked != null && quota && !action.equals("full");
        }

        String html(WebUi ui, boolean primary) {
            StringBuilder h = new StringBuilder("<li class=\"step").append(primary ? " step--next" : "")
                    .append("\"><span class=\"num\" aria-hidden=\"true\">").append(n)
                    .append("</span><form method=\"post\" action=\"/run\" class=\"step-body act\">").append(tokenField(ui))
                    .append("<input type=\"hidden\" name=\"action\" value=\"").append(action).append("\">")
                    .append("<div class=\"step-head\"><h3>").append(esc(title)).append("</h3>");
            if (quota) h.append("<span class=\"tag\">Uses free quota</span>");
            if (progress != null) h.append("<span class=\"tag\">").append(esc(progress)).append("</span>");
            if (done != null) h.append("<span class=\"tag tag--done\">").append(esc(done)).append("</span>");
            if (primary) h.append("<span class=\"tag tag--next\">Next</span>");
            h.append("</div><p>").append(esc(help)).append("</p>");
            if (blocked != null) h.append("<p class=\"blocked\">").append(esc(blocked)).append("</p>");
            h.append(extra);
            h.append("<button type=\"submit\" class=\"btn").append(primary ? " btn--primary" : "").append("\"")
                    .append(disabled() ? " disabled data-blocked" : "")
                    .append(" aria-label=\"Run step ").append(n).append(": ").append(esc(title)).append("\">Run</button>")
                    .append("</form></li>");
            return h.toString();
        }
    }

    /** Documents and planted copies in the languages that are ready, as "dry-run" counts them. */
    private static int fullCalls(Config cfg, int languages) {
        return languages * cfg.docsPerCell * (cfg.nominalLengths.size() + (cfg.injection.enabled ? cfg.injection.lengths.size() : 0));
    }

    static String fullRunOptions(Config cfg) {
        StringBuilder h = new StringBuilder("<fieldset class=\"opts\"><legend>Models</legend>");
        String[][] providers = {{"gemini", "Gemini"}, {"openaiCompat", "Groq"}, {"ollama", "Ollama"},
                {"local", "Local server"}, {"claude", "Claude"}};
        for (String[] p : providers) {
            boolean on = cfg != null && switch (p[0]) {
                case "gemini" -> cfg.models.gemini.enabled;
                case "openaiCompat" -> cfg.models.openaiCompat.enabled;
                case "ollama" -> cfg.models.ollama.enabled;
                case "local" -> cfg.models.local.enabled;
                default -> cfg.models.claude.enabled;
            };
            h.append("<label class=\"check\"><input type=\"checkbox\" name=\"providers\" value=\"").append(p[0])
                    .append("\"").append(on ? " checked" : "").append("> ").append(p[1]).append("</label>");
        }
        h.append("<label class=\"field\">Stop after <input type=\"number\" name=\"maxCalls\" min=\"0\" step=\"1\" ")
                .append("value=\"0\" inputmode=\"numeric\"> calls <span class=\"hint\">(0 means only the daily limits)")
                .append("</span></label></fieldset>");
        return h.toString();
    }

    static String textButton(WebUi ui, String action, String label) {
        return "<form method=\"post\" action=\"/run\" class=\"act inline\">" + tokenField(ui)
                + "<input type=\"hidden\" name=\"action\" value=\"" + action + "\"><button type=\"submit\" "
                + "class=\"btn btn--quiet\">" + esc(label) + "</button></form>";
    }

    // ---------------------------------------------------------------- side panels

    static String logPanel(WebUi ui) {
        return "<section class=\"panel\" id=\"log-panel\" aria-labelledby=\"log-h\"><div class=\"panel-head\">"
                + "<h2 id=\"log-h\">Output</h2><form method=\"post\" action=\"/stop\">" + tokenField(ui)
                + "<button id=\"stop\" type=\"submit\" class=\"btn btn--danger\" disabled>Stop</button></form></div>"
                + "<pre id=\"log\" tabindex=\"0\" aria-label=\"Program output\"></pre>"
                + "<p class=\"hint\" id=\"log-hint\">Press Run on a step. Its output appears here as it happens.</p>"
                + "</section>";
    }

    static String setupPanel(State s) {
        StringBuilder h = new StringBuilder("<section class=\"panel\" aria-labelledby=\"setup-h\"><h2 id=\"setup-h\">")
                .append("Setup</h2><dl class=\"kv\">");
        if (s.cfg != null) {
            h.append(kv("Free-tier switch", s.freeTier ? ok("On") : off("Off, cloud calls blocked")));
            h.append(kv("Gemini key", key("GEMINI_API_KEY", s.cfg.models.gemini.enabled)));
            h.append(kv("Groq key", key("OPENAI_API_KEY", s.cfg.models.openaiCompat.enabled)));
            h.append(kv("Claude key", key("ANTHROPIC_API_KEY", s.cfg.models.claude.enabled)));
            h.append(kv("Ollama in test runs", s.cfg.models.ollama.enabled ? ok("On")
                    : "<span class=\"muted\">Off in config. Live questions still work.</span>"));
            h.append(kv("Local server", s.cfg.models.local.enabled ? ok("On") : "<span class=\"muted\">Off in config</span>"));
        }
        h.append("</dl>");
        try {
            Map<String, Integer> today = new Usage(Main.RESULTS.resolve("usage.json")).allToday();
            if (!today.isEmpty()) {
                h.append("<h3 class=\"sub\">Calls today <span class=\"muted\">(Pacific date ").append(Usage.today())
                        .append(", when the free limits reset)</span></h3><dl class=\"kv\">");
                today.forEach((k, v) -> h.append(kv(k, "<span class=\"numv\">" + v + "</span>")));
                h.append("</dl>");
            }
        } catch (Exception e) {
            // usage.json unreadable: leave it out
        }
        h.append("<p class=\"hint\">Keys come from environment variables only. This page shows whether each one ")
                .append("is set, never its value. Set them in the command window before <code>run.bat ui</code>.</p>");
        return h.append("</section>").toString();
    }

    static String key(String env, boolean enabled) {
        String v = WebUi.keySet(env) ? ok("Set") : off("Not set");
        if (!enabled) v += " <span class=\"muted\">(off in config)</span>";
        return v;
    }

    static String languagesPanel(State s) {
        StringBuilder h = new StringBuilder("<section class=\"panel\" aria-labelledby=\"lang-h\"><h2 id=\"lang-h\">")
                .append("Languages</h2><dl class=\"kv\">");
        Config cfg = s.cfg;
        int total = cfg == null ? 9 : cfg.docTypes.size()
                * (int) Math.ceil(cfg.paragraphTemplatesPerType / (double) Math.max(1, cfg.translation.batchSize))
                + cfg.docTypes.size() + 1;
        for (String code : cfg == null ? List.of("en") : cfg.languages) {
            Lang l = Lang.fromCode(code);
            String v;
            if (l == Lang.EN) v = ok("Source");
            else if (WebUi.translated(l)) v = ok("Translated") + " <span class=\"muted\">needs review</span>";
            else {
                int parts = 0;
                try {
                    parts = WebUi.translationParts(l);
                } catch (Exception e) {
                    // stays 0
                }
                v = "<span class=\"muted\"><span class=\"numv\">" + parts + "</span> of <span class=\"numv\">" + total
                        + "</span> parts</span>";
            }
            h.append(kv(langName(code), v));
        }
        return h.append("</dl></section>").toString();
    }

    // ---------------------------------------------------------------- reports

    static String reports() {
        StringBuilder rows = new StringBuilder();
        for (ReportSet r : REPORTS) {
            if (!Files.exists(r.html()) && !Files.exists(r.results())) continue;
            String calls = "", graded = "", broke = "", problems = "";
            try {
                List<ResultRow> list = ResultStore.loadList(r.results());
                Map<Label, Integer> c = WebUi.labelCounts(list);
                int scored = 0;
                for (Map.Entry<Label, Integer> e : c.entrySet()) if (!e.getKey().isInfrastructure()) scored += e.getValue();
                int correct = c.getOrDefault(Label.CORRECT, 0);
                calls = Integer.toString(list.size());
                graded = Integer.toString(scored);
                broke = scored == 0 ? "" : Math.round(100.0 * (scored - correct) / scored) + "%";
                problems = Long.toString(list.stream().filter(x -> x.infraLabel() != null).count());
            } catch (Exception e) {
                calls = "unreadable";
            }
            rows.append("<tr><th scope=\"row\">").append(esc(r.title())).append("</th><td class=\"n\">").append(calls)
                    .append("</td><td class=\"n\">").append(graded).append("</td><td class=\"n\">").append(broke)
                    .append("</td><td class=\"n\">").append(problems).append("</td><td>");
            if (Files.exists(r.html())) {
                rows.append("<a href=\"/reports/").append(r.key()).append("\" target=\"_blank\" rel=\"noopener\">")
                        .append("Open report</a>");
                if (Files.exists(r.csv())) rows.append(" &nbsp;<a href=\"/csv/").append(r.key()).append("\">CSV</a>");
            } else {
                rows.append("<span class=\"muted\">Press Rebuild reports</span>");
            }
            rows.append("</td></tr>");
        }
        StringBuilder h = new StringBuilder("<section class=\"panel\" id=\"reports\" aria-labelledby=\"rep-h\">")
                .append("<h2 id=\"rep-h\">Results</h2>");
        if (rows.isEmpty()) {
            h.append("<p class=\"empty\">No results yet. Run step 3 to make the first report.</p>");
        } else {
            h.append("<div class=\"scroll\"><table><thead><tr><th scope=\"col\">Run</th><th scope=\"col\" class=\"n\">")
                    .append("Calls</th><th scope=\"col\" class=\"n\">Answers marked</th><th scope=\"col\" class=\"n\">")
                    .append("Break rate</th><th scope=\"col\" class=\"n\">Provider problems</th><th scope=\"col\">Files")
                    .append("</th></tr></thead><tbody>").append(rows).append("</tbody></table></div>")
                    .append("<p class=\"hint\">Break rate is the share of marked answers that were not correct. ")
                    .append("Provider problems (rate limits, errors) are not marked.</p>");
        }
        return h.append("</section>").toString();
    }

    // ---------------------------------------------------------------- documents

    static String documentsPanel(State s) {
        StringBuilder h = new StringBuilder("<section class=\"panel\" id=\"docs\" aria-labelledby=\"docs-h\">")
                .append("<h2 id=\"docs-h\">Documents</h2>");
        if (s.docs.isEmpty()) {
            return h.append("<p class=\"empty\">No documents yet. Run step 1.</p></section>").toString();
        }
        h.append("<p class=\"lede\">Open one to see its questions, the right answers, ")
                .append("what each model said, and where each fact sits in the text.</p>");
        // Rows: length. Columns: document number. Cells: the type and one link per language.
        Map<String, Map<String, String[]>> grid = new TreeMap<>();
        List<String> cols = new ArrayList<>();
        for (String[] d : s.docs) {
            String[] parts = d[0].split("-");
            if (parts.length < 3) continue;
            grid.computeIfAbsent(parts[0], k -> new TreeMap<>()).put(parts[1], d);
            if (!cols.contains(parts[1])) cols.add(parts[1]);
        }
        cols.sort(java.util.Comparator.comparingInt(Integer::parseInt));
        h.append("<div class=\"scroll\"><table class=\"docs\"><thead><tr><th scope=\"col\">Length</th>");
        for (String c : cols) h.append("<th scope=\"col\">Set ").append(Integer.parseInt(c) + 1).append("</th>");
        h.append("</tr></thead><tbody>");
        for (Map.Entry<String, Map<String, String[]>> row : grid.entrySet()) {
            String len = row.getKey().replaceFirst("^d0?", "").toUpperCase();
            h.append("<tr><th scope=\"row\" class=\"n\">").append(esc(len)).append("</th>");
            for (String c : cols) {
                String[] d = row.getValue().get(c);
                h.append("<td>");
                if (d != null) {
                    String type = d[0].substring(d[0].lastIndexOf('-') + 1);
                    h.append("<span class=\"doctype\">").append(type.equals("legal") ? "Legal" : "Research")
                            .append("</span><span class=\"langs\">");
                    for (String l : d[1].split(",")) {
                        if (l.isEmpty()) continue;
                        h.append("<a href=\"").append("/doc?id=" + esc(d[0]) + "&amp;lang=" + esc(l))
                                .append("\" title=\"").append(esc(langName(l))).append("\">").append(esc(shortLang(l)))
                                .append("</a>");
                    }
                    h.append("</span>");
                }
                h.append("</td>");
            }
            h.append("</tr>");
        }
        h.append("</tbody></table></div>");
        return h.append("</section>").toString();
    }

    // ================================================================ small helpers

    static String tokenField(WebUi ui) {
        return "<input type=\"hidden\" name=\"token\" value=\"" + ui.token + "\">";
    }

    static String kv(String k, String v) {
        return "<div class=\"kv-row\"><dt>" + esc(k) + "</dt><dd>" + v + "</dd></div>";
    }

    static String ok(String s) {
        return "<span class=\"state state--ok\">" + esc(s) + "</span>";
    }

    static String off(String s) {
        return "<span class=\"state state--off\">" + esc(s) + "</span>";
    }

    /** "d04k-1-research" becomes "Research document, 4K, set 2". */
    static String docTitle(String id) {
        String[] p = id.split("-");
        if (p.length < 3) return id;
        String type = p[2].equals("legal") ? "Legal" : "Research";
        return type + " document, " + p[0].replaceFirst("^d0?", "").toUpperCase() + ", set " + (Integer.parseInt(p[1]) + 1);
    }

    /** CONFUSED becomes "Confused", FALSE_NOT_FOUND becomes "False not found". */
    static String labelName(Label l) {
        String n = l.name().toLowerCase().replace('_', ' ');
        return Character.toUpperCase(n.charAt(0)) + n.substring(1);
    }

    static String shortLang(String code) {
        return switch (code) {
            case "en" -> "EN";
            case "hi" -> "HI";
            case "hi-Latn" -> "Hinglish";
            case "mr" -> "MR";
            case "gu" -> "GU";
            default -> code;
        };
    }

    static String langName(String code) {
        return switch (code) {
            case "en" -> "English";
            case "hi" -> "Hindi";
            case "hi-Latn" -> "Hinglish (Roman script)";
            case "mr" -> "Marathi";
            case "gu" -> "Gujarati";
            default -> code;
        };
    }

    static String esc(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '&' -> b.append("&amp;");
                case '<' -> b.append("&lt;");
                case '>' -> b.append("&gt;");
                case '"' -> b.append("&quot;");
                case '\'' -> b.append("&#39;");
                default -> b.append(c);
            }
        }
        return b.toString();
    }

    /** The site's header, with this page's own link in it. */
    private static String bar(String here) {
        StringBuilder h = new StringBuilder("<header class=\"top\"><div class=\"wrap top-row\"><a class=\"name\" href=\"/\">Between The Lines</a>")
                .append("<nav aria-label=\"Pages\">");
        String[][] links = {{"/index.html", "Try it"}, {"/break.html", "Break it"}, {"/results.html", "Results"},
                {"/how.html", "How it works"}, {"/control", "Run the tests"}};
        for (String[] l : links) {
            h.append("<a href=\"").append(l[0]).append("\"").append(l[0].equals(here) ? " aria-current=\"page\"" : "").append(">")
                    .append(l[1]).append("</a>");
        }
        return h.append("</nav></div></header>").toString();
    }

    /**
     * A full page. Sub-pages (the document viewer, errors) get the header, their opening lines on baize up to the
     * first h2, and a main heading from the title if they have none.
     */
    static String page(String title, String body) {
        String b = body;
        if (!body.startsWith("<header")) {
            if (!body.contains("<h1")) body = "<h1>" + esc(title) + "</h1>" + body;
            int cut = body.indexOf("<h2");
            if (cut < 0) cut = body.length();
            b = bar("") + "<main class=\"sub-page\" id=\"top\"><div class=\"lead\"><div class=\"wrap\">" + body.substring(0, cut)
                    + "</div></div><div class=\"wrap\">" + body.substring(cut) + "</div></main>";
        }
        return "<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1, viewport-fit=cover\"><meta name=\"theme-color\" content=\"#0f3b30\">"
                + "<meta name=\"color-scheme\" content=\"light\"><link rel=\"icon\" href=\"/assets/icon.svg\" type=\"image/svg+xml\">"
                + "<title>" + esc(title) + "</title><style>" + CSS + "</style></head><body>"
                + "<a class=\"skip\" href=\"#top\">Skip to content</a>" + b + "</body></html>";
    }

    static final String CSS = """
            @font-face{font-family:Franklin;src:url(/assets/fonts/franklin.woff2) format("woff2");font-weight:100 900;font-display:swap}
            @font-face{font-family:HindiFallback;src:url(/assets/fonts/tiro-devanagari.woff2) format("woff2");unicode-range:U+0900-097F,U+1CD0-1CFF,U+200C-200D,U+25CC,U+A8E0-A8FF;font-display:swap}
            :root{color-scheme:light;
              --baize:#0f3b30;--baize-deep:#0a2a22;--baize-line:#2f6656;--on-baize:#f2f6ec;--on-baize-soft:#b9cfc2;
              --paper:#fbfdf8;--ledger:#eef4e8;--ledger-line:#cddbc8;--bg:#f5f8f2;--tint:#eaf1e6;
              --ink:#12211c;--soft:#4b5d55;--line:#cbd6cc;--edge:#7d9086;
              --accent:#2346c4;--accent-deep:#1a3596;--accent-tint:#e4eafb;
              --mark:#f7e463;--good:#12693a;--good-tint:#dff0e2;--bad:#b8291f;--bad-tint:#fae4e0;
              --r:6px;--gap:24px;--ease:cubic-bezier(.16,1,.3,1);--fast:160ms;
              --font:Franklin,"Noto Sans Devanagari","Nirmala UI","Kohinoor Devanagari","Noto Sans Gujarati",HindiFallback,"Segoe UI",system-ui,sans-serif;
              --mono:ui-monospace,Consolas,Menlo,monospace}
            *{box-sizing:border-box}html,body{margin:0}
            html{accent-color:var(--accent);caret-color:var(--accent);scrollbar-color:var(--baize-line) var(--ledger);-webkit-text-size-adjust:100%;scroll-padding-top:16px;overflow-y:scroll;-webkit-tap-highlight-color:transparent}
            button,select,summary,nav a{touch-action:manipulation}
            body{font:400 17px/1.55 var(--font);color:var(--ink);background:var(--bg);overflow-wrap:break-word}
            ::selection{background:var(--mark);color:var(--ink)}
            .wrap{max-width:1240px;margin-inline:auto;padding-inline:max(var(--gap),env(safe-area-inset-left,0px)) max(var(--gap),env(safe-area-inset-right,0px))}
            .skip{position:absolute;left:-999px}.skip:focus{left:12px;top:12px;z-index:20;background:#fff;color:var(--ink);padding:8px 12px}
            a{color:var(--accent);text-underline-offset:3px}
            :focus-visible{outline:3px solid var(--accent);outline-offset:2px}
            .top :focus-visible,.lead :focus-visible{outline-color:var(--mark)}
            h1,h2,h3{margin:0;text-wrap:balance}
            h1{font-size:clamp(34px,4.4vw,56px);line-height:1.03;letter-spacing:-.035em;font-weight:800}
            h2{font-size:clamp(22px,2.4vw,30px);line-height:1.15;letter-spacing:-.02em;font-weight:750}
            h3{font-size:18px;line-height:1.3;font-weight:700;letter-spacing:-.005em}
            code{font-family:var(--mono);font-size:.9em}
            .muted{color:var(--soft)}
            .hint{color:var(--soft);font-size:15px;margin:12px 0 0;max-width:62ch}
            .lede{color:var(--soft);margin:8px 0 18px;max-width:62ch}

            /* header and lead, on baize */
            .top{background:var(--baize);color:var(--on-baize);padding-top:env(safe-area-inset-top,0px)}
            .top-row{display:flex;flex-wrap:wrap;align-items:center;justify-content:space-between;gap:0 28px;min-height:64px}
            .name{font-weight:800;font-size:20px;letter-spacing:-.02em;color:inherit;text-decoration:none;padding:12px 0}
            nav{display:flex;flex-wrap:wrap;gap:0 26px}
            nav a{position:relative;padding:18px 0;color:var(--on-baize-soft);text-decoration:none;font-weight:550;font-size:16px;transition:color var(--fast)}
            nav a[aria-current]{color:var(--on-baize)}
            nav a[aria-current]::after{content:"";position:absolute;left:0;right:0;bottom:0;height:3px;background:var(--mark)}
            .lead{background:var(--baize);color:var(--on-baize);padding:36px 0 44px}
            .lead-row{display:flex;flex-wrap:wrap;align-items:end;justify-content:space-between;gap:20px 40px}
            .tagline{margin:12px 0 0;font-size:19px;color:var(--on-baize-soft);max-width:36em}
            .job{display:inline-flex;align-items:center;gap:10px;font-weight:600;font-size:16px;font-variant-numeric:tabular-nums;
              min-height:44px;padding:8px 16px;border:1px solid var(--baize-line);border-radius:var(--r);background:var(--baize-deep)}
            .job .dot{flex:none;width:10px;height:10px;border-radius:50%;background:var(--on-baize-soft)}
            .job.is-running .dot{background:var(--mark);animation:pulse 1.4s ease-in-out infinite}
            .job.is-down .dot{background:#ff9d8f}
            @keyframes pulse{50%{opacity:.35}}

            main{padding-block:32px 48px}
            .notice{margin:0 0 28px;padding:12px 16px;border-radius:var(--r);background:var(--accent-tint);border:1px solid #b7c5f0;max-width:62rem}
            .notice--warn{background:var(--bad-tint);border-color:#e5b3ac}

            .layout{display:grid;grid-template-columns:minmax(0,7fr) minmax(0,5fr);gap:32px 56px;align-items:start}
            .col-main,.col-side{display:grid;grid-template-columns:minmax(0,1fr);gap:44px;min-width:0}
            #docs{margin-top:52px}
            .panel-head{display:flex;align-items:center;justify-content:space-between;gap:16px;margin-bottom:12px}

            /* steps */
            .steps{list-style:none;margin:0;padding:0;border-top:1px solid var(--line)}
            .step{display:grid;grid-template-columns:36px minmax(0,1fr);gap:16px;padding:18px 0;border-bottom:1px solid var(--line)}
            .num{font-variant-numeric:tabular-nums;font-weight:750;width:36px;height:36px;display:grid;place-items:center;border:2px solid var(--line);border-radius:50%;font-size:16px;margin-top:-5px}
            .step--next .num{background:var(--mark);border-color:var(--mark)}
            .step-body{display:grid;grid-template-columns:minmax(0,1fr) auto;column-gap:20px;align-items:start;margin:0}
            .step-body>*{grid-column:1}.step-body>.btn{grid-column:2;grid-row:1 / span 6;align-self:start}
            .step-head{display:flex;align-items:center;flex-wrap:wrap;gap:6px 10px}
            .step p{margin:5px 0 0;color:var(--soft);max-width:58ch;font-size:16px}
            .step p.blocked{color:var(--ink);font-weight:600;font-size:15px}
            .tag{font-size:14px;font-weight:600;line-height:1;padding:5px 8px;border-radius:4px;background:var(--tint);color:var(--soft);white-space:nowrap}
            .tag--done{background:var(--good-tint);color:var(--good)}
            .tag--next{background:var(--mark);color:var(--ink)}

            .opts{border:0;padding:0;margin:12px 0 0;display:flex;flex-wrap:wrap;align-items:center;gap:2px 18px}
            .opts legend{font-size:15px;font-weight:600;padding:0;float:left;width:100%}
            .check{display:inline-flex;align-items:center;gap:8px;min-height:44px;cursor:pointer}
            .check input{width:18px;height:18px;margin:0}
            .field{display:inline-flex;align-items:center;gap:8px;min-height:44px;flex-wrap:wrap}
            .field input{font:inherit;width:92px;min-height:44px;padding:6px 10px;border:1px solid var(--edge);border-radius:var(--r);background:#fff;color:var(--ink);font-variant-numeric:tabular-nums}
            .field .hint{margin:0}

            /* buttons: blue for the next useful action, paper for the rest, red outline to stop */
            .btn{font:inherit;font-weight:600;font-size:16px;min-height:46px;min-width:88px;padding:0 18px;border-radius:var(--r);border:1px solid var(--edge);background:#fff;color:var(--ink);cursor:pointer;
              transition:background var(--fast),transform var(--fast) var(--ease)}
            .btn:active:not(:disabled){transform:scale(.98)}
            .btn:disabled{background:transparent;border-color:var(--line);color:var(--soft);cursor:not-allowed}
            .btn--primary:not(:disabled){background:var(--accent);border-color:var(--accent);color:#fff}
            .btn--quiet{background:transparent;color:var(--accent);border-color:transparent;min-width:0;padding:0 12px}
            .btn--quiet:disabled{border-color:transparent}
            .btn--danger{min-width:0}.btn--danger:not(:disabled){color:var(--bad);border-color:currentColor}
            @media (hover:hover) and (pointer:fine){a:hover{text-decoration-thickness:2px}nav a:hover{color:var(--on-baize)}.btn:hover:not(:disabled){background:var(--tint)}
              .btn--primary:hover:not(:disabled){background:var(--accent-deep)}.btn--quiet:hover:not(:disabled){background:var(--accent-tint)}.btn--danger:hover:not(:disabled){background:var(--bad-tint)}}
            .tools{display:flex;align-items:center;flex-wrap:wrap;gap:4px;margin-top:16px}
            .tools-label{color:var(--soft);font-size:15px;margin-inline-end:8px}
            form.inline{display:inline}

            /* output */
            #log{margin:0;background:var(--baize-deep);color:var(--on-baize);font:14px/1.6 var(--mono);padding:16px 18px;border-radius:var(--r);height:360px;overflow:auto;
              white-space:pre-wrap;overflow-wrap:anywhere;scrollbar-color:var(--baize-line) var(--baize-deep)}
            #log:empty::before{content:"No output yet.";color:var(--on-baize-soft)}

            /* lists of settings */
            .kv{margin:10px 0 0;display:grid;border-top:1px solid var(--line)}
            .kv-row{display:grid;grid-template-columns:minmax(8rem,40%) minmax(0,1fr);gap:16px;padding:10px 0;border-bottom:1px solid var(--line)}
            dt{color:var(--soft)}dd{margin:0}
            h3.sub{font-size:16px;margin:20px 0 0}
            .state{font-weight:650}.state--ok{color:var(--good)}
            .numv{font-variant-numeric:tabular-nums}

            /* tables */
            .scroll{overflow-x:auto}
            table{border-collapse:collapse;width:100%;font-size:16px;line-height:1.4;font-variant-numeric:tabular-nums}
            th,td{text-align:start;padding:11px 20px 11px 0;border-bottom:1px solid var(--line);vertical-align:top}
            thead th{font-size:14.5px;font-weight:600;color:var(--soft);white-space:nowrap}
            tbody th{font-weight:650}
            .n{text-align:end}tbody th.n,.docs thead th:first-child{text-align:start}
            .empty{color:var(--soft);margin:8px 0 0}
            .docs td{min-width:144px}
            .doctype{display:block;font-size:14.5px;color:var(--soft)}
            .langs{display:flex;flex-wrap:wrap;gap:0 14px}
            .langs a{font-weight:600;padding-block:11px;min-width:24px}
            .foot{border-top:1px solid var(--line);color:var(--soft);font-size:14.5px;margin-top:48px;padding-top:20px}

            /* document viewer and error pages */
            .sub-page{padding-top:0}
            .sub-page .lead a{color:var(--on-baize)}.sub-page .lead .muted{color:var(--on-baize-soft)}
            .sub-page .lead h1+p{margin-top:16px}.sub-page .lead p{margin:10px 0 0;max-width:70ch}
            .sub-page h1 .muted{font-weight:500;letter-spacing:-.02em}
            .sub-page h2{margin:36px 0 12px}
            .sub-page td{min-width:88px}.sub-page td:first-child{min-width:0}.sub-page td:nth-child(4){min-width:260px}
            .doc{background:var(--paper);border:1px solid var(--ledger-line);border-radius:3px;padding:28px clamp(18px,4vw,48px) 36px;max-width:860px;font-size:17px;line-height:1.75;box-shadow:0 1px 2px rgb(10 42 34/.10),0 10px 28px -12px rgb(10 42 34/.28)}
            .doc p{margin:0 0 1em;max-width:70ch}
            mark{color:var(--ink);padding:2px 4px;border-radius:2px;box-decoration-break:clone;-webkit-box-decoration-break:clone}
            mark.TARGET{background:var(--mark)}mark.DECOY{background:#f9d0cc}mark.NEIGHBOUR{background:#d3dcf8}
            .lab{display:inline-block;padding:3px 7px;border-radius:4px;font-size:14px;font-weight:650;margin-bottom:3px;color:var(--bad);background:var(--bad-tint)}
            .lab.CORRECT{color:var(--good);background:var(--good-tint)}

            @media (max-width:960px){.layout{grid-template-columns:minmax(0,1fr)}}
            @media (max-width:640px){
              :root{--gap:16px}body{font-size:16.5px}.top-row{padding-top:4px}.name{padding:8px 0 0}
              nav{gap:0 18px}nav a{padding:12px 0 11px;font-size:15.5px}.lead{padding:24px 0 30px}.tagline{font-size:17.5px}
              .step-body{grid-template-columns:minmax(0,1fr)}.step-body>.btn{grid-column:1;grid-row:auto;margin-top:14px;justify-self:start}
              .step{gap:12px}#log{height:280px}
            }
            @media (prefers-reduced-motion:no-preference){
              @view-transition{navigation:auto}
              .top{view-transition-name:top}nav a[aria-current]::after{view-transition-name:here}
              ::view-transition-old(root),::view-transition-new(root){animation-duration:140ms;animation-timing-function:ease}
              ::view-transition-old(top),::view-transition-new(top){animation-duration:140ms}
              ::view-transition-group(here){animation-duration:240ms;animation-timing-function:var(--ease)}
            }
            @media (prefers-reduced-motion:reduce){*,::before,::after{animation:none!important;transition-duration:.01ms!important}}
            """;

    /** Polls the job status and the log once a second. No libraries. */
    static final String SCRIPT = """
            <script>
            (function(){
              var log=document.getElementById('log'),job=document.getElementById('job'),
                  jobText=document.getElementById('job-text'),hint=document.getElementById('log-hint'),
                  stop=document.getElementById('stop'),off=0,was=null,t0=null;
              function buttons(running){
                document.querySelectorAll('form.act button').forEach(function(b){
                  b.disabled=running||b.hasAttribute('data-blocked');});
                stop.disabled=!running;
              }
              function since(iso){var s=Math.max(0,Math.round((Date.now()-Date.parse(iso))/1000));
                return s<60?s+' s':Math.floor(s/60)+' min '+(s%60)+' s';}
              function tick(){
                fetch('/api/status').then(function(r){return r.json();}).then(function(s){
                  buttons(s.running);
                  job.classList.toggle('is-running',s.running);job.classList.remove('is-down');
                  jobText.textContent=s.running?('Running '+s.job+' for '+since(s.started))
                    :(s.job?('Last: '+s.job+', '+s.result):'Idle');
                  if(was===true&&!s.running){setTimeout(function(){location.replace('/control#log-panel');location.reload();},700);}
                  was=s.running;
                  return fetch('/api/log?from='+off);
                }).then(function(r){
                  off=parseInt(r.headers.get('X-Next-Offset')||off,10);return r.text();
                }).then(function(t){
                  if(!t)return;hint.hidden=true;
                  var atEnd=log.scrollTop+log.clientHeight>=log.scrollHeight-24;
                  log.textContent+=t;if(atEnd)log.scrollTop=log.scrollHeight;
                }).catch(function(){
                  job.classList.remove('is-running');job.classList.add('is-down');
                  jobText.textContent='Not connected. Start run.bat ui again.';
                  document.querySelectorAll('form.act button').forEach(function(b){b.disabled=true;});
                  stop.disabled=true;
                }).finally(function(){setTimeout(tick,1000);});
              }
              // One press, one run: lock every Run button as soon as a form is sent.
              document.querySelectorAll('form.act').forEach(function(f){
                f.addEventListener('submit',function(){setTimeout(function(){buttons(true);stop.disabled=true;},0);});
              });
              tick();
            })();
            </script>
            """;
}
