package btl.ui;

import btl.Main;
import btl.config.Config;
import btl.core.Label;
import btl.core.Question;
import btl.core.QuestionKind;
import btl.gen.DocStore;
import btl.gen.LanguagePack;
import btl.gen.Renderer;
import btl.grade.GradedAnswer;
import btl.lang.Lang;
import btl.run.ResultRow;
import btl.run.ResultStore;
import btl.run.Targets;
import com.google.gson.Gson;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.BindException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.stream.Stream;

/**
 * A small local web UI: run.bat ui, then use the browser.
 *
 * - Listens on 127.0.0.1 only, so nobody else on the network can reach it.
 * - Every button sends a random per-session token, so another website cannot
 *   trigger a run from your browser.
 * - Never shows or asks for API keys: it only says whether each one is set.
 * - Runs the same commands as the command line, one at a time, with a live log.
 *
 * Built on the JDK's own HTTP server: no web framework, no JavaScript library.
 */
public final class WebUi {

    public static final int DEFAULT_PORT = 8731;

    /** Where the prototype pages are written each time the UI starts. Ignored by git. */
    static final Path SITE = Path.of("cache", "ui-site");
    private static final long MAX_BODY = 4_000_000;

    final Jobs jobs = new Jobs();
    final LiveAsk live = new LiveAsk();
    final String token;
    HttpServer server;

    WebUi() {
        byte[] b = new byte[16];
        new SecureRandom().nextBytes(b);
        token = HexFormat.of().formatHex(b);
    }

    /** Entry point for "run.bat ui [--port N] [--no-browser]". */
    public static void start(String[] args) throws IOException {
        int port = DEFAULT_PORT;
        boolean browser = true;
        for (int i = 1; i < args.length; i++) {
            if (args[i].equals("--port") && i + 1 < args.length) port = Integer.parseInt(args[++i]);
            if (args[i].equals("--no-browser")) browser = false;
        }
        WebUi ui = new WebUi();
        StaticSite.build(SITE);
        ui.jobs.captureOutput();
        int bound = ui.listen(port);
        String url = "http://localhost:" + bound + "/";
        System.out.println("Between The Lines UI running at " + url);
        System.out.println("Keep this window open. Press Ctrl+C here to stop the UI.");
        if (browser) openBrowser(url);
    }

    /** Starts the server on the first free port from the given one. Returns the port. */
    int listen(int port) throws IOException {
        IOException last = null;
        for (int p = port; p < port + 20; p++) {
            try {
                server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), p), 0);
                server.createContext("/", this::handle);
                // A few threads, so the page still loads while the AI is reading. LiveAsk itself takes one question at a time.
                server.setExecutor(Executors.newFixedThreadPool(4, r -> {
                    Thread t = new Thread(r, "ui");
                    t.setDaemon(true);
                    return t;
                }));
                server.start();
                return server.getAddress().getPort();
            } catch (BindException e) {
                last = e;
            }
        }
        throw last;
    }

    void stopServer() {
        if (server != null) server.stop(0);
    }

    static void openBrowser(String url) {
        try {
            if (java.awt.Desktop.isDesktopSupported()
                    && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.BROWSE)) {
                java.awt.Desktop.getDesktop().browse(URI.create(url));
                return;
            }
        } catch (Exception | Error e) {
            // fall through to the message below
        }
        System.out.println("Open this address in your browser: " + url);
    }

    // ================================================================ routing

    void handle(HttpExchange ex) throws IOException {
        try {
            String host = ex.getRequestHeaders().getFirst("Host");
            if (host == null || !(host.startsWith("localhost:") || host.startsWith("127.0.0.1:")
                    || host.equals("localhost") || host.equals("127.0.0.1"))) {
                send(ex, 403, "text/plain", "Forbidden");
                return;
            }
            String path = ex.getRequestURI().getPath();
            Map<String, List<String>> q = params(ex.getRequestURI().getRawQuery());
            if (ex.getRequestMethod().equals("POST")) {
                byte[] raw = ex.getRequestBody().readNBytes((int) MAX_BODY + 1);
                if (raw.length > MAX_BODY) {
                    send(ex, 413, "application/json", "{\"error\":\"This document is too long. Try up to about 80 pages.\"}");
                    return;
                }
                String body = new String(raw, StandardCharsets.UTF_8);
                Map<String, List<String>> form = params(body);
                if (!token.equals(first(form, "token"))) {
                    if (path.equals("/api/ask")) {
                        send(ex, 403, "application/json; charset=utf-8", "{\"error\":\"The program was restarted. Reload this page.\"}");
                    } else {
                        send(ex, 403, "text/plain", "Bad or missing token. Reload the page.");
                    }
                    return;
                }
                switch (path) {
                    case "/run" -> {
                        String msg = startAction(first(form, "action"), form);
                        redirect(ex, "/control?msg=" + java.net.URLEncoder.encode(msg, StandardCharsets.UTF_8) + "#log-panel");
                    }
                    case "/stop" -> {
                        jobs.stop();
                        redirect(ex, "/control#log-panel");
                    }
                    case "/api/ask" -> send(ex, 200, "application/json; charset=utf-8", new Gson().toJson(
                            live.ask(first(form, "ai"), first(form, "lang"), first(form, "question"), first(form, "text"))));
                    default -> send(ex, 404, "text/plain", "Not found");
                }
                return;
            }
            switch (path) {
                case "/control" -> send(ex, 200, "text/html; charset=utf-8", Pages.index(this, first(q, "msg")));
                case "/api/ais" -> send(ex, 200, "application/json; charset=utf-8", new Gson().toJson(live.available()));
                case "/doc" -> send(ex, 200, "text/html; charset=utf-8", docPage(first(q, "id"), first(q, "lang")));
                case "/api/status" -> send(ex, 200, "application/json", new Gson().toJson(jobs.status()));
                case "/api/log" -> {
                    long from = parseLong(first(q, "from"));
                    String[] r = jobs.logFrom(from);
                    ex.getResponseHeaders().add("X-Next-Offset", r[1]);
                    send(ex, 200, "text/plain; charset=utf-8", r[0]);
                }
                default -> {
                    if (sitePage(ex, path, 200)) return;
                    Path f = Pages.FILES.get(path);
                    if (f == null) {
                        if (!sitePage(ex, "/404.html", 404)) {
                            send(ex, 404, "text/html; charset=utf-8", Pages.page("There is no page here", "<p><a href=\"/\">Back to the start page</a></p>"));
                        }
                    } else if (Files.exists(f)) {
                        String type = f.toString().endsWith(".csv") ? "text/csv; charset=utf-8" : "text/html; charset=utf-8";
                        if (type.startsWith("text/csv")) {
                            ex.getResponseHeaders().add("Content-Disposition", "attachment; filename=\"" + f.getFileName() + "\"");
                        }
                        sendBytes(ex, 200, type, Files.readAllBytes(f));
                    } else {
                        send(ex, 404, "text/html; charset=utf-8", Pages.page("Not found",
                                "<p>Nothing here yet. Run the matching step first.</p><p><a href=\"/control\">Back</a></p>"));
                    }
                }
            }
        } catch (Exception e) {
            send(ex, 500, "text/html; charset=utf-8", Pages.page("Something went wrong",
                    "<h1>Something went wrong</h1><p>" + Pages.esc(e.getMessage() == null ? e.getClass().getSimpleName()
                            : e.getMessage()) + "</p><p><a href=\"/\">Back to the start page</a></p>"));
        } finally {
            ex.close();
        }
    }

    /** Serves one file of the prototype site. False if there is no such file. */
    private boolean sitePage(HttpExchange ex, String path, int status) throws IOException {
        Path root = SITE.toAbsolutePath().normalize(), f;
        try {
            f = root.resolve(path.equals("/") ? "index.html" : path.substring(1)).normalize();
        } catch (InvalidPathException e) {   // for example a colon, which Windows does not allow in a file name
            return false;
        }
        if (!f.startsWith(root) || !Files.isRegularFile(f)) return false;
        String name = f.getFileName().toString();
        String type = TYPES.get(name.substring(name.lastIndexOf('.') + 1));
        if (type == null) return false;
        if (!name.endsWith(".html")) {
            sendBytes(ex, status, type, Files.readAllBytes(f));
            return true;
        }
        // The only two differences from the public site: the token that allows a live question, and one more link.
        String html = Files.readString(f, StandardCharsets.UTF_8).replace("data-live=\"\"", "data-live=\"" + token + "\"")
                .replace("</nav>", "<a href=\"/control\">Run the tests</a></nav>");
        send(ex, status, type, html);
        return true;
    }

    private static final Map<String, String> TYPES = Map.of("html", "text/html; charset=utf-8", "css", "text/css; charset=utf-8",
            "js", "text/javascript; charset=utf-8", "json", "application/json; charset=utf-8", "svg", "image/svg+xml",
            "woff2", "font/woff2");

    // ================================================================ actions

    /** Starts the chosen command as a background job. Returns a message for the page. */
    String startAction(String action, Map<String, List<String>> form) {
        List<String> args = new ArrayList<>();
        args.add(action);
        String maxCalls = first(form, "maxCalls");
        if (maxCalls != null && maxCalls.matches("\\d+") && !maxCalls.equals("0")) {
            args.add("--max-calls");
            args.add(maxCalls);
        }
        List<String> providers = form.getOrDefault("providers", List.of());
        if (!providers.isEmpty() && action.equals("full")) {
            args.add("--providers");
            args.add(String.join(",", providers));
        }
        String[] a = args.toArray(new String[0]);
        Jobs.Task task = switch (action == null ? "" : action) {
            case "generate" -> () -> Main.generate(a);
            case "oracle" -> Main::oracle;
            case "mock-selftest" -> Main::mockSelfTest;
            case "dry-run" -> () -> Main.dryRun(a);
            case "demo" -> () -> Main.demo(a);
            case "pilot" -> () -> Main.pilot(a);
            case "translate" -> () -> Main.translate(a);
            case "full" -> () -> Main.full(a);
            case "report" -> WebUi::rebuildReports;
            case "snapshot" -> Main::snapshot;
            case "replay" -> Main::replay;
            case "check-config" -> Main::checkConfig;
            default -> null;
        };
        if (task == null) return "Unknown action.";
        boolean started = jobs.start(String.join(" ", args), task);
        return started ? "Started: " + String.join(" ", args) : "Another job is still running. Wait for it or press Stop.";
    }

    /** Rebuilds the report for every run that has results. */
    static void rebuildReports() throws java.io.IOException {
        boolean any = false;
        for (Pages.ReportSet r : Pages.REPORTS) {
            if (r.key().equals("replay") || !Files.exists(r.results())) continue;
            Main.report(new String[]{"report", "--results", r.results().toString()});
            any = true;
        }
        if (Files.exists(Main.SNAPSHOT.resolve("results.jsonl"))) {
            Main.replay();
            any = true;
        }
        if (!any) System.out.println("No results yet, so there is no report to rebuild.");
    }

    // ================================================================ document viewer

    /** The document viewer. */
    static String docPage(String id, String lang) throws IOException {
        if (id == null || !id.matches("d\\d{2}k-\\d+-(legal|research)") || lang == null
                || !Config.KNOWN_LANGUAGES.contains(lang)) {
            return Pages.page("Document", "<p>Unknown document.</p><p><a href=\"/control\">Back</a></p>");
        }
        Path txt = Main.DOCS.resolve(id).resolve(lang + ".txt");
        if (!Files.exists(txt)) {
            return Pages.page("Document", "<p>Not generated yet. Press <b>Generate documents</b> first.</p>"
                    + "<p><a href=\"/control\">Back</a></p>");
        }
        Renderer.RenderedDoc d = new DocStore(Main.DOCS).load(id, lang);
        StringBuilder h = new StringBuilder();
        h.append("<p><a href=\"/control#docs\">&larr; All documents</a></p>");
        h.append("<h1>").append(Pages.esc(Pages.docTitle(id))).append(" <span class=\"muted\">&middot; ")
                .append(Pages.esc(Pages.langName(lang))).append("</span></h1><p class=\"muted\"><code>").append(Pages.esc(id))
                .append("</code></p>");
        h.append("<p class=\"muted\">").append(String.format("%,d", d.chars())).append(" characters, about ")
                .append(String.format("%,d", d.estimatedTokens())).append(" tokens (estimate). Highlights: ")
                .append("<mark class=\"TARGET\">answer</mark> <mark class=\"DECOY\">near-duplicate (lookalike)</mark> ")
                .append("<mark class=\"NEIGHBOUR\">same kind of fact, for a question whose answer is absent</mark></p>");

        // Questions and any model answers for this document.
        Map<String, Map<Integer, GradedAnswer>> answers = new LinkedHashMap<>();
        List<Path> resultFiles = List.of(Main.RESULTS.resolve("results.jsonl"), Main.RESULTS.resolve("pilot").resolve("results.jsonl"),
                Main.RESULTS.resolve("demo").resolve("results.jsonl"));
        for (Path f : resultFiles) {
            for (ResultRow r : ResultStore.loadList(f)) {
                if (!r.docId().equals(id) || !r.language().equals(lang) || r.injected()
                        || r.nominalTokens() != d.nominalTokens()) continue;
                Map<Integer, GradedAnswer> m = new LinkedHashMap<>();
                for (GradedAnswer a : r.answers()) m.put(a.questionId(), a);
                answers.put(r.provider() + " / " + r.model() + (r.infraLabel() != null ? " (" + r.infraLabel() + ")" : ""), m);
            }
        }
        h.append("<h2>Questions</h2><div class=\"scroll\" tabindex=\"0\" role=\"region\" aria-label=\"Questions\"><table><tr><th>#</th><th>Kind</th><th>Where</th><th>Question</th><th>Right answer</th>"
                + "<th>Near-duplicate</th>");
        for (String model : answers.keySet()) h.append("<th>").append(Pages.esc(model)).append("</th>");
        h.append("</tr>");
        for (Question q : d.questions()) {
            h.append("<tr><td>").append(q.id()).append("</td><td>").append(q.kind().name().toLowerCase())
                    .append("</td><td>").append(q.position().name().toLowerCase()).append("</td><td>")
                    .append(Pages.esc(q.text())).append("</td><td>")
                    .append(q.kind() == QuestionKind.ABSENT ? "<i>not in the document</i>" : Pages.esc(q.answer()))
                    .append("</td><td>").append(Pages.esc(q.lookalike() == null ? "" : q.lookalike())).append("</td>");
            for (Map<Integer, GradedAnswer> m : answers.values()) {
                GradedAnswer a = m.get(q.id());
                if (a == null) {
                    h.append("<td></td>");
                    continue;
                }
                h.append("<td><span class=\"lab ").append(a.label().name()).append("\">").append(Pages.labelName(a.label()))
                        .append("</span><br>").append(Pages.esc(a.answer())).append("</td>");
            }
            h.append("</tr>");
        }
        h.append("</table></div>");

        // Document text with facts highlighted.
        h.append("<h2>Document</h2><div class=\"doc\" lang=\"").append(Pages.esc(lang)).append("\">");
        String text = d.text();
        List<Renderer.Placed> facts = new ArrayList<>(d.facts());
        facts.sort(Comparator.comparingInt(Renderer.Placed::charStart));
        StringBuilder body = new StringBuilder();
        int pos = 0;
        for (Renderer.Placed p : facts) {
            if (p.charStart() < pos || !text.startsWith(p.sentence(), p.charStart())) continue;
            body.append(Pages.esc(text.substring(pos, p.charStart())));
            body.append("<mark class=\"").append(p.role()).append("\" title=\"").append(Pages.esc(p.attributeId()))
                    .append(" (").append(p.role().toLowerCase()).append(", at ").append(Math.round(p.relativePosition() * 100))
                    .append("%)\">").append(Pages.esc(p.sentence())).append("</mark>");
            pos = p.charStart() + p.sentence().length();
        }
        body.append(Pages.esc(text.substring(pos)));
        for (String para : body.toString().split("\n\n")) h.append("<p>").append(para).append("</p>");
        h.append("</div>");
        return Pages.page(id + " " + lang, h.toString());
    }

    // ================================================================ status helpers used by Pages

    static boolean keySet(String name) {
        return Targets.env(name) != null;
    }

    static List<String[]> documents() throws IOException {
        List<String[]> out = new ArrayList<>();
        if (!Files.isDirectory(Main.DOCS)) return out;
        try (Stream<Path> dirs = Files.list(Main.DOCS)) {
            for (Path d : dirs.filter(Files::isDirectory).sorted().toList()) {
                List<String> langs = new ArrayList<>();
                for (Lang l : Lang.values()) if (Files.exists(d.resolve(l.code + ".txt"))) langs.add(l.code);
                out.add(new String[]{d.getFileName().toString(), String.join(",", langs)});
            }
        }
        return out;
    }

    static int translationParts(Lang lang) throws IOException {
        Path b = Main.TRANSLATIONS.resolve(lang.code).resolve("_batches");
        if (!Files.isDirectory(b)) return 0;
        try (Stream<Path> s = Files.list(b)) {
            return (int) s.filter(p -> p.toString().endsWith(".json")).count();
        }
    }

    static boolean translated(Lang lang) {
        return lang == Lang.EN || LanguagePack.translationExists(lang, Main.TRANSLATIONS);
    }

    static Map<Label, Integer> labelCounts(List<ResultRow> rows) {
        Map<Label, Integer> m = new java.util.EnumMap<>(Label.class);
        for (ResultRow r : rows) for (GradedAnswer a : r.answers()) m.merge(a.label(), 1, Integer::sum);
        return m;
    }

    // ================================================================ HTTP helpers

    static Map<String, List<String>> params(String raw) {
        Map<String, List<String>> m = new LinkedHashMap<>();
        if (raw == null || raw.isEmpty()) return m;
        for (String pair : raw.split("&")) {
            int i = pair.indexOf('=');
            String k = URLDecoder.decode(i < 0 ? pair : pair.substring(0, i), StandardCharsets.UTF_8);
            String v = i < 0 ? "" : URLDecoder.decode(pair.substring(i + 1), StandardCharsets.UTF_8);
            m.computeIfAbsent(k, x -> new ArrayList<>()).add(v);
        }
        return m;
    }

    static String first(Map<String, List<String>> m, String k) {
        List<String> v = m.get(k);
        return v == null || v.isEmpty() ? null : v.get(0);
    }

    static long parseLong(String s) {
        try {
            return s == null ? 0 : Long.parseLong(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    static void send(HttpExchange ex, int status, String type, String body) throws IOException {
        sendBytes(ex, status, type, body.getBytes(StandardCharsets.UTF_8));
    }

    static void sendBytes(HttpExchange ex, int status, String type, byte[] b) throws IOException {
        ex.getResponseHeaders().add("Content-Type", type);
        ex.getResponseHeaders().add("Cache-Control", "no-store");
        ex.getResponseHeaders().add("X-Content-Type-Options", "nosniff");
        ex.getResponseHeaders().add("X-Frame-Options", "DENY");   // no other site can put these buttons in a frame
        ex.sendResponseHeaders(status, b.length);
        try (OutputStream o = ex.getResponseBody()) {
            o.write(b);
        }
    }

    static void redirect(HttpExchange ex, String to) throws IOException {
        ex.getResponseHeaders().add("Location", to);
        ex.sendResponseHeaders(303, -1);
    }
}
