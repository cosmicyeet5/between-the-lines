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
 * Design rules (from the UI library skill): neutral interface with one blue accent, one radius family,
 * one primary and one secondary button style, 44px controls, tabular numbers, sentence case, text in
 * rem, light and dark themes, a visible focus ring, and no emoji, gradients or decorative icons.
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
        h.append("<header class=\"top\"><div class=\"wrap top-row\"><div class=\"brand\"><h1 class=\"name\">")
                .append("Between The Lines</h1><span class=\"tagline\">Long-document question answering in five ")
                .append("Indian-context languages</span></div><div class=\"job\" id=\"job\" role=\"status\">")
                .append("<span class=\"dot\" aria-hidden=\"true\"></span><span id=\"job-text\">Connecting</span></div>")
                .append("</div></header><main class=\"wrap\" id=\"top\">");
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
        return page("Between The Lines", h.toString());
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
                new Step(2, "mock-selftest", "Check the grader",
                        "Grades six fake models with known mistakes, so you can see the grader catches each one.",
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
                        "Translates the templates once with Gemini, in about 36 calls over two days. It resumes where it "
                                + "stopped. A fluent reader must review the result before step 7.",
                        wanted > 0 && translated == wanted ? "All translated" : null,
                        wanted > 0 && translated < wanted ? translated + " of " + wanted + " languages" : null,
                        cloudBlock, true, ""),
                new Step(7, "full", "Full run",
                        "Every translated language and length, plus the injection copies: 125 calls per model. It resumes "
                                + "without repeating a call.",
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
                .append("anything over the internet, and step 3 only does once a key is set. Steps 5 to 7 use free API ")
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
            h.append(kv("Ollama", s.cfg.models.ollama.enabled ? ok("On") : "<span class=\"muted\">Off in config</span>"));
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
                    .append("Calls</th><th scope=\"col\" class=\"n\">Answers graded</th><th scope=\"col\" class=\"n\">")
                    .append("Break rate</th><th scope=\"col\" class=\"n\">Provider problems</th><th scope=\"col\">Files")
                    .append("</th></tr></thead><tbody>").append(rows).append("</tbody></table></div>")
                    .append("<p class=\"hint\">Break rate is the share of graded answers that were not correct. ")
                    .append("Provider problems (rate limits, errors) are not graded.</p>");
        }
        return h.append("</section>").toString();
    }

    // ---------------------------------------------------------------- documents

    static String documentsPanel(State s) {
        return documentsPanel(s, false);
    }

    /** hosted: links point at the static pages of the read-only web copy. */
    static String documentsPanel(State s, boolean hosted) {
        StringBuilder h = new StringBuilder("<section class=\"panel\" id=\"docs\" aria-labelledby=\"docs-h\">")
                .append("<h2 id=\"docs-h\">Documents</h2>");
        if (s.docs.isEmpty()) {
            return h.append("<p class=\"empty\">No documents yet. Run step 1.</p></section>").toString();
        }
        h.append("<p class=\"lede\">Open one to see its questions, the right answers, ")
                .append(hosted ? "" : "what each model said, ").append("and where each fact sits in the text.</p>");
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
                        h.append("<a href=\"").append(hosted ? "/doc/" + esc(d[0]) + "-" + esc(l) + ".html"
                                        : "/doc?id=" + esc(d[0]) + "&amp;lang=" + esc(l))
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

    /** A full page. Sub-pages (the document viewer, not-found) get a slim header with a way back. */
    static String page(String title, String body) {
        String b = body.startsWith("<header") ? body
                : "<header class=\"top\"><div class=\"wrap top-row\"><a class=\"name\" href=\"/\">Between The Lines</a>"
                + "</div></header><main class=\"wrap sub-page\" id=\"top\">" + body + "</main>";
        return "<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
                + "<meta name=\"color-scheme\" content=\"light dark\">"
                + "<title>" + esc(title) + "</title><style>" + CSS + "</style></head><body>"
                + "<a class=\"skip\" href=\"#top\">Skip to content</a>" + b + "</body></html>";
    }

    static final String CSS = """
            :root{color-scheme:light dark;
              --ground:#f6f5f2;--panel:#fff;--ink:#1c1b19;--muted:#5d5a54;--line:rgba(28,27,25,.13);
              --line-strong:rgba(28,27,25,.28);--accent:#0b5bd3;--accent-ink:#fff;--accent-soft:#e7effb;
              --ok:#17703a;--ok-soft:#e5f2e9;--warn:#8a5a00;--warn-soft:#fbf1dc;--danger:#b3261e;
              --term:#16171a;--term-ink:#e3e3de;
              --r-sm:4px;--r-md:6px;--r-lg:8px;
              --font:"Segoe UI Variable Text","Segoe UI","Noto Sans","Noto Sans Devanagari","Noto Sans Gujarati",
                "Nirmala UI",system-ui,-apple-system,sans-serif;
              --mono:"Cascadia Mono",Consolas,"SF Mono",ui-monospace,"Noto Sans Mono",monospace}
            @media (prefers-color-scheme:dark){:root{
              --ground:#141413;--panel:#1d1d1b;--ink:#ecebe7;--muted:#a9a69f;--line:rgba(236,235,231,.12);
              --line-strong:rgba(236,235,231,.26);--accent:#6ea8ff;--accent-ink:#0d1420;--accent-soft:#1d2a3d;
              --ok:#6fcf8e;--ok-soft:#1b2d21;--warn:#e9b65c;--warn-soft:#33291a;--danger:#ff8a80;--term:#0e0e0d}}
            *{box-sizing:border-box}html,body{margin:0}
            body{font-family:var(--font);font-size:1rem;line-height:1.5;color:var(--ink);background:var(--ground);
              -webkit-font-smoothing:antialiased;text-rendering:optimizeLegibility}
            .wrap{max-width:80rem;margin-inline:auto;padding-inline:1.5rem}
            .skip{position:absolute;inset-inline-start:-999px}.skip:focus{inset-inline-start:1rem;top:.5rem;z-index:20;
              background:var(--panel);padding:.5rem .75rem;border-radius:var(--r-sm)}
            a{color:var(--accent);text-underline-offset:.18em}a:hover{text-decoration-thickness:2px}
            :focus-visible{outline:2px solid var(--accent);outline-offset:2px;border-radius:var(--r-sm)}
            code{font-family:var(--mono);font-size:.875em;background:var(--line);padding:.05em .35em;border-radius:var(--r-sm)}
            h2{font-size:1.125rem;line-height:1.3;margin:0 0 .25rem;font-weight:650;letter-spacing:-.005em}
            h3{font-size:1rem;line-height:1.35;margin:0;font-weight:600}
            .muted{color:var(--muted)}
            .hint{color:var(--muted);font-size:.875rem;margin:.75rem 0 0;max-width:62ch}
            .lede{color:var(--muted);margin:0 0 1rem;max-width:62ch}

            /* top bar */
            .top{background:var(--panel);border-bottom:1px solid var(--line)}
            .top-row{display:flex;align-items:center;justify-content:space-between;gap:1rem;min-height:3.5rem;flex-wrap:wrap}
            .brand{display:flex;align-items:baseline;gap:.75rem;flex-wrap:wrap}
            .name{margin:0;font-weight:700;font-size:1.0625rem;letter-spacing:-.01em;color:var(--ink);text-decoration:none}
            .tagline{color:var(--muted);font-size:.875rem}
            .job{display:inline-flex;align-items:center;gap:.5rem;font-size:.875rem;color:var(--muted);
              font-variant-numeric:tabular-nums;min-height:2rem}
            .job .dot{width:.5rem;height:.5rem;border-radius:50%;background:var(--line-strong)}
            .job.is-running{color:var(--ink)}.job.is-running .dot{background:var(--accent);animation:pulse 1.4s ease-in-out infinite}
            .job.is-down .dot{background:var(--danger)}
            @keyframes pulse{50%{opacity:.35}}
            @media (prefers-reduced-motion:reduce){.job.is-running .dot{animation:none}}

            main{padding-block:1.5rem 3rem}
            .notice{margin:0 0 1.5rem;padding:.75rem 1rem;border-radius:var(--r-md);background:var(--accent-soft);
              border:1px solid var(--line);max-width:62rem}
            .notice--warn{background:var(--warn-soft)}

            .layout{display:grid;grid-template-columns:minmax(0,7fr) minmax(0,5fr);gap:1.5rem;align-items:start}
            .col-main,.col-side{display:grid;grid-template-columns:minmax(0,1fr);gap:1.5rem;min-width:0}
            @media (max-width:60rem){.layout{grid-template-columns:minmax(0,1fr)}}
            .panel{background:var(--panel);border:1px solid var(--line);border-radius:var(--r-lg);padding:1.25rem 1.5rem 1.5rem}
            #docs{margin-top:1.5rem}
            .panel-head{display:flex;align-items:center;justify-content:space-between;gap:1rem;margin-bottom:.75rem}
            .panel-head h2{margin:0}

            /* steps */
            .steps{list-style:none;margin:0;padding:0;border-top:1px solid var(--line)}
            .step{display:grid;grid-template-columns:2rem minmax(0,1fr);gap:.75rem;padding:1rem 0;
              border-bottom:1px solid var(--line)}
            .num{font-variant-numeric:tabular-nums;font-weight:600;color:var(--muted);width:1.75rem;height:1.75rem;
              display:grid;place-items:center;border:1px solid var(--line-strong);border-radius:50%;font-size:.8125rem;
              margin-top:.05rem}
            .step-body{display:grid;grid-template-columns:minmax(0,1fr) auto;column-gap:1rem;align-items:start;margin:0}
            .step-body>*{grid-column:1}.step-body>.btn{grid-column:2;grid-row:1 / span 6;align-self:start}
            .step-head{display:flex;align-items:center;flex-wrap:wrap;gap:.5rem}
            .step p{margin:.25rem 0 0;color:var(--muted);max-width:62ch}
            .step p.blocked{color:var(--warn);font-size:.875rem}
            .tag{font-size:.8125rem;font-weight:500;line-height:1;padding:.3rem .5rem;border-radius:var(--r-sm);
              border:1px solid var(--line-strong);color:var(--muted);white-space:nowrap}
            .tag--done{border-color:transparent;background:var(--ok-soft);color:var(--ok)}
            .tag--next{border-color:transparent;background:var(--accent-soft);color:var(--accent)}
            @media (max-width:36rem){.step-body{grid-template-columns:minmax(0,1fr)}
              .step-body>.btn{grid-column:1;grid-row:auto;margin-top:.75rem;justify-self:start}}

            .opts{border:0;padding:0;margin:.75rem 0 0;display:flex;flex-wrap:wrap;align-items:center;gap:.25rem 1rem}
            .opts legend{font-size:.8125rem;font-weight:500;color:var(--muted);padding:0;margin-bottom:.25rem;float:left;width:100%}
            .check{display:inline-flex;align-items:center;gap:.4rem;min-height:2.75rem;cursor:pointer}
            .check input{width:1.05rem;height:1.05rem;accent-color:var(--accent);margin:0}
            .field{display:inline-flex;align-items:center;gap:.5rem;min-height:2.75rem;flex-wrap:wrap}
            .field input{font:inherit;width:5.5rem;min-height:2.25rem;padding:.25rem .5rem;border:1px solid var(--line-strong);
              border-radius:var(--r-sm);background:var(--panel);color:var(--ink);font-variant-numeric:tabular-nums}
            .field .hint{margin:0}

            /* buttons: one primary shape, one quiet text style, one danger outline */
            .btn{font:inherit;font-weight:600;font-size:.9375rem;min-height:2.75rem;min-width:5.5rem;padding:0 1.25rem;
              border-radius:var(--r-md);border:1px solid var(--line-strong);background:var(--panel);color:var(--ink);
              cursor:pointer;transition:transform .08s ease,background-color .15s ease,border-color .15s ease}
            .btn:hover:not(:disabled){border-color:var(--accent);background:var(--accent-soft)}
            .btn:active:not(:disabled){transform:translateY(1px)}
            .btn:disabled{opacity:.45;cursor:not-allowed}
            .btn--primary{background:var(--accent);border-color:var(--accent);color:var(--accent-ink)}
            .btn--primary:hover:not(:disabled){background:var(--accent);filter:brightness(1.1)}
            .btn--quiet{background:transparent;color:var(--accent);border-color:transparent;min-width:0;padding:0 .75rem}
            .btn--quiet:hover:not(:disabled){background:var(--accent-soft);border-color:transparent}
            .btn--danger{background:transparent;color:var(--danger);border-color:currentColor;min-width:0}
            .btn--danger:hover:not(:disabled){background:var(--warn-soft);border-color:currentColor}
            .tools{display:flex;align-items:center;flex-wrap:wrap;gap:.25rem;margin-top:1rem}
            .tools-label{color:var(--muted);font-size:.875rem;margin-inline-end:.5rem}
            form.inline{display:inline}

            /* output */
            #log{margin:0;background:var(--term);color:var(--term-ink);font-family:var(--mono);font-size:.8125rem;
              line-height:1.55;padding:.875rem 1rem;border-radius:var(--r-md);height:22rem;overflow:auto;
              white-space:pre-wrap;overflow-wrap:anywhere;font-variant-numeric:tabular-nums}
            #log:empty::before{content:"No output yet.";color:#8d8c86}

            /* key-value lists */
            .kv{margin:0;display:grid}
            .kv-row{display:grid;grid-template-columns:minmax(8rem,40%) minmax(0,1fr);gap:1rem;padding:.55rem 0;
              border-bottom:1px solid var(--line)}
            .kv-row:last-child{border-bottom:0}
            dt{color:var(--muted)}dd{margin:0}
            h3.sub{font-size:.875rem;font-weight:600;margin:1rem 0 .25rem}
            .state{font-weight:600}.state--ok{color:var(--ok)}.state--off{color:var(--warn)}
            .numv{font-variant-numeric:tabular-nums}

            /* tables */
            .scroll{overflow-x:auto}
            table{border-collapse:collapse;width:100%;font-size:.9375rem;font-variant-numeric:tabular-nums}
            th,td{text-align:start;padding:.6rem .75rem;border-bottom:1px solid var(--line);vertical-align:top}
            thead th{font-size:.8125rem;font-weight:500;color:var(--muted);border-bottom-color:var(--line-strong);white-space:nowrap}
            tbody th{font-weight:600}
            th:first-child,td:first-child{padding-inline-start:0}
            .n{text-align:end}
            .empty{color:var(--muted);margin:.25rem 0 0}
            .docs td{min-width:9rem}
            .doctype{display:block;font-size:.8125rem;color:var(--muted);margin-bottom:.15rem}
            .langs{display:flex;flex-wrap:wrap;gap:.25rem .75rem}
            .langs a{font-weight:500;padding-block:.15rem}
            .foot{color:var(--muted);font-size:.8125rem;margin-top:2rem}
            .intro{margin-bottom:1.5rem}.cmd{margin:.5rem 0 0}

            /* document page */
            .sub-page h1{font-size:1.5rem;margin:.5rem 0 .25rem;letter-spacing:-.01em}
            .sub-page h2{margin-top:2rem}
            .sub-page>p{max-width:75ch}
            .sub-page table{background:var(--panel);font-size:.875rem}
            .sub-page th,.sub-page td{padding-inline:.6rem}
            .doc{background:var(--panel);border:1px solid var(--line);border-radius:var(--r-lg);padding:.5rem 1.75rem;
              max-width:52rem;font-size:1rem;line-height:1.75}
            .doc p{max-width:68ch}
            mark{color:var(--ink);padding:.05em .15em;border-radius:2px}
            mark.TARGET{background:#cfe9d6}mark.DECOY{background:#f8dfa6}mark.NEIGHBOUR{background:#d6e4f7}
            @media (prefers-color-scheme:dark){mark.TARGET{background:#24452f}mark.DECOY{background:#4d3b14}
              mark.NEIGHBOUR{background:#22364f}}
            .lab{display:inline-block;padding:.1rem .4rem;border-radius:var(--r-sm);font-size:.75rem;font-weight:600;
              color:#fff;background:#555}
            .lab.CORRECT{background:#17703a}.lab.WRONG{background:#a8430a}.lab.CONFUSED{background:#E69F00;color:#1c1b19}
            .lab.GUESSED{background:#a0487d}.lab.FALSE_NOT_FOUND{background:#0b5bd3}.lab.INJECTED{background:#1c1b19}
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
                  if(was===true&&!s.running){setTimeout(function(){location.replace('/#log-panel');location.reload();},700);}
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
