package btl.site;

import btl.Main;
import btl.config.Config;
import btl.desk.FactCheckDesk;
import btl.gen.DocStore;
import btl.gen.Renderer;
import btl.lang.Words;
import btl.report.Report;
import com.google.gson.Gson;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Writes the public site as plain HTML files, for hosting (for example on Vercel). It has no
 * server and no Run buttons, so a visitor cannot start a run or use anyone's free quota.
 */
public final class SiteBuilder {

    private static final List<String> ASSETS = List.of("style.css", "site.js", "desk.js", "icon.svg", "fonts/masthead.woff2",
            "fonts/newsreader.woff2", "fonts/newsreader-italic.woff2", "fonts/franklin.woff2",
            "fonts/tiro-devanagari.woff2", "fonts/LICENSES.txt");
    /** Written into every export. A folder without it is never emptied, whatever it is called. */
    static final String MARKER = ".btl-site";

    private SiteBuilder() {
    }

    /** @param docs {document id, "en,hi,..."} for every generated document */
    public static int build(Path out, List<String[]> docs) throws IOException {
        clear(out);
        Files.createDirectories(out.resolve("doc"));
        Files.writeString(out.resolve(MARKER), "Made by export-site. This folder is emptied on every export.\n");
        for (String a : ASSETS) copy(a, out.resolve("assets").resolve(a));

        SiteData data = SiteData.load();
        Newspaper paper = new Newspaper(data);
        boolean report = !data.empty() && writeReport(data, out.resolve("reports").resolve("full.html"));
        write(out.resolve("index.html"), paper.front());
        write(out.resolve("numbers.html"), paper.numbers(report));
        write(out.resolve("how.html"), paper.how(markerCheck()));
        write(out.resolve("try.html"), paper.tryIt());
        write(out.resolve("assets").resolve("words.js"), deskWords());
        write(out.resolve("documents.html"), paper.documents(docs));
        write(out.resolve("404.html"), paper.notFound());
        int pages = report ? 7 : 6;
        DocStore store = new DocStore(Main.DOCS);
        for (String[] d : docs) {
            for (String lang : d[1].split(",")) {
                if (lang.isEmpty()) continue;
                Renderer.RenderedDoc doc = store.load(d[0], lang);
                write(out.resolve("doc").resolve(d[0] + "-" + lang + ".html"), paper.document(doc, d[0], marked(doc)));
                pages++;
            }
        }
        return pages;
    }

    /** The desk's word lists and reasons, so the browser version can never drift from the Java one. */
    static String deskWords() {
        Map<String, String> reasons = new LinkedHashMap<>();
        for (FactCheckDesk.Reason r : FactCheckDesk.Reason.values()) reasons.put(r.name(), r.text);
        Map<String, Object> words = new LinkedHashMap<>();
        words.put("small", FactCheckDesk.SMALL_WORDS);
        words.put("who", FactCheckDesk.WHO);
        words.put("notFound", Words.NOT_FOUND);
        words.put("reasons", reasons);
        return "window.BTL_WORDS=" + new Gson().toJson(words) + ";\n";
    }

    private static boolean writeReport(SiteData data, Path file) throws IOException {
        Files.createDirectories(file.getParent());
        new Report(Config.load(Main.CONFIG), data.rows, Map.of(), false, "snapshot/results.jsonl").writeHtml(file);
        String html = Files.readString(file, StandardCharsets.UTF_8);
        write(file, html.replaceFirst("(<body[^>]*>)", "$1<p><a href=\"/numbers.html\">Back to the site</a></p>"));
        return true;
    }

    /** The document text with every hidden fact, near-twin and similar fact marked. */
    static String marked(Renderer.RenderedDoc d) {
        String text = d.text();
        List<Renderer.Placed> facts = new ArrayList<>(d.facts());
        facts.sort(Comparator.comparingInt(Renderer.Placed::charStart));
        StringBuilder body = new StringBuilder();
        int pos = 0;
        for (Renderer.Placed p : facts) {
            if (p.charStart() < pos || !text.startsWith(p.sentence(), p.charStart())) continue;
            body.append(Html.paragraphs(text.substring(pos, p.charStart()))).append("<mark class=\"").append(p.role())
                    .append("\">").append(Html.esc(p.sentence())).append("</mark>");
            pos = p.charStart() + p.sentence().length();
        }
        body.append(Html.paragraphs(text.substring(pos)));
        return "<p>" + body + "</p>";
    }

    /** Fake models with one known fault each, and what the marker made of them. */
    private static String markerCheck() throws IOException {
        Map<String, Double> rates = Main.selfTestBreakRates();
        String[][] rows = {{"perfect", "Always right", "0%"}, {"always_guesses", "Makes up missing facts", "25%"},
                {"blind_middle", "Skips the middle of the page", "25%"},
                {"always_not_found", "Always says \u201cnot in here\u201d", "75%"}};
        Html.Table t = new Html.Table("Marker check", "Fake model", List.of("Should be wrong", "Marked wrong"));
        for (String[] r : rows) {
            if (rates.containsKey(r[0])) t.row(r[1], List.of(r[2], "<b>" + Html.pct(rates.get(r[0])) + "</b>"));
        }
        return t.html(null).replaceFirst("<h2>.*?</h2>", "");
    }

    // ================================================================ files

    private static void clear(Path out) throws IOException {
        if (!Files.exists(out)) return;
        boolean ours = Files.exists(out.resolve(MARKER)) || Files.exists(out.resolve("index.html"))
                && Files.isDirectory(out.resolve("doc"));
        try (Stream<Path> inside = Files.list(out)) {
            if (!ours && inside.findAny().isPresent()) {
                throw new IllegalArgumentException(out + " already has other files in it. Choose an empty folder.");
            }
        }
        try (Stream<Path> w = Files.walk(out)) {
            for (Path x : w.sorted(Comparator.reverseOrder()).toList()) Files.delete(x);
        }
    }

    private static void copy(String asset, Path to) throws IOException {
        Files.createDirectories(to.getParent());
        try (InputStream in = SiteBuilder.class.getResourceAsStream("/site/" + asset)) {
            if (in == null) throw new IOException("missing site file " + asset);
            Files.copy(in, to);
        }
    }

    private static void write(Path f, String html) throws IOException {
        Files.writeString(f, html, StandardCharsets.UTF_8);
    }
}
