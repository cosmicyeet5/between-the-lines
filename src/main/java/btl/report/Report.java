package btl.report;

import btl.config.Config;
import btl.core.Label;
import btl.core.Position;
import btl.core.QuestionKind;
import btl.gen.Renderer;
import btl.grade.GradedAnswer;
import btl.lang.Lang;
import btl.run.ResultRow;
import btl.translate.Translator;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Builds a static HTML report (inline SVG, no JavaScript, no external files) and a CSV
 * with a UTF-8 byte order mark so Excel shows Hindi, Marathi and Gujarati correctly.
 */
public class Report {

    private static final Path TRANSLATIONS = Path.of("data", "translations");
    static final List<String> LANG_ORDER = List.of("en", "hi", "hi-Latn", "mr", "gu");
    static final Map<String, String> LANG_NAME = Map.of("en", "English", "hi", "Hindi", "hi-Latn", "Hinglish",
            "mr", "Marathi", "gu", "Gujarati");
    // Okabe-Ito colours: readable for colour-blind readers.
    static final Map<String, String> LANG_COLOR = Map.of("en", "#000000", "hi", "#E69F00", "hi-Latn", "#56B4E9",
            "mr", "#009E73", "gu", "#D55E00");

    private final Config cfg;
    private final List<ResultRow> rows;
    private final Map<String, String> stopped;
    private final boolean demo;
    private final String source;

    public Report(Config cfg, List<ResultRow> rows, Map<String, String> stopped, boolean demo, String source) {
        this.cfg = cfg;
        this.rows = rows;
        this.stopped = stopped;
        this.demo = demo;
        this.source = source;
    }

    // ================================================================ CSV

    public void writeCsv(Path file) throws IOException {
        StringBuilder sb = new StringBuilder("\uFEFF");
        List<String> head = List.of("provider", "model", "model_version", "doc_id", "doc_type", "language",
                "nominal_tokens", "injected", "question_id", "kind", "fact_type", "position", "attribute_id", "label",
                "answer", "parsed_value", "quote", "quote_score", "quote_in_document", "correct_ungrounded",
                "decoy_distance_paragraphs", "input_tokens", "output_tokens", "thinking_tokens", "latency_ms",
                "finish_reason", "infra_label");
        sb.append(String.join(",", head)).append("\r\n");
        for (ResultRow r : rows) {
            Map<Integer, Renderer.QuestionDetail> det = details(r);
            for (GradedAnswer a : r.answers()) {
                Renderer.QuestionDetail d = det.get(a.questionId());
                List<Object> v = List.of(r.provider(), r.model(), nz(r.modelVersion()), r.docId(), r.docType(),
                        r.language(), r.nominalTokens(), r.injected(), a.questionId(), a.kind(), a.factType(),
                        a.position(), a.attributeId(), a.label(), nz(a.answer()), nz(a.parsedValue()), nz(a.quote()),
                        a.quoteScore(), a.quoteInDocument(), a.correctUngrounded(),
                        d == null || d.decoyAttributeId() == null ? "" : d.decoyDistanceParagraphs(),
                        r.inputTokens(), r.outputTokens(), r.thinkingTokens(), r.latencyMs(), nz(r.finishReason()),
                        nz(r.infraLabel()));
                sb.append(v.stream().map(x -> csv(String.valueOf(x))).collect(Collectors.joining(","))).append("\r\n");
            }
        }
        Files.createDirectories(file.toAbsolutePath().getParent());
        Files.writeString(file, sb.toString(), StandardCharsets.UTF_8);
    }

    static String csv(String s) {
        if (s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r")) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    static String nz(String s) {
        return s == null ? "" : s;
    }

    static Map<Integer, Renderer.QuestionDetail> details(ResultRow r) {
        Map<Integer, Renderer.QuestionDetail> m = new LinkedHashMap<>();
        if (r.details() != null) for (Renderer.QuestionDetail d : r.details()) m.put(d.id(), d);
        return m;
    }

    // ================================================================ HTML

    public void writeHtml(Path file) throws IOException {
        StringBuilder h = new StringBuilder();
        h.append("<!DOCTYPE html>\n<html lang=\"en\"><head><meta charset=\"utf-8\">\n")
                .append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
                .append("<title>Between The Lines: report</title>\n<style>\n").append(CSS).append("</style></head><body>\n");
        h.append("<h1>Between The Lines</h1>\n<p class=\"sub\">Long-document fact retrieval in ")
                .append(String.join(", ", present(rows.stream().map(ResultRow::language).collect(Collectors.toSet()))
                        .stream().map(LANG_NAME::get).toList())).append(". Generated ").append(Instant.now().toString(), 0, 16)
                .append(" UTC from <code>").append(esc(source)).append("</code>. Seed ").append(cfg.seed)
                .append(", config hash <code>").append(esc(cfg.configHash.length() >= 12 ? cfg.configHash.substring(0, 12) : cfg.configHash))
                .append("</code>.</p>\n");
        if (demo) {
            h.append("<div class=\"warn\"><b>Demo run.</b> One document per language and length. "
                    + "These numbers are not statistically meaningful.</div>\n");
        }
        if (rows.isEmpty()) {
            h.append("<p>No results yet.</p>");
        }

        disclosures(h);

        Map<String, List<ResultRow>> byModel = new LinkedHashMap<>();
        for (ResultRow r : rows) byModel.computeIfAbsent(r.provider() + " / " + r.model(), k -> new ArrayList<>()).add(r);
        for (Map.Entry<String, List<ResultRow>> e : byModel.entrySet()) modelSection(h, e.getKey(), e.getValue());

        infraSection(h);
        h.append("<h2>How to read this</h2>\n<ul class=\"small\">"
                + "<li><b>Break rate</b>: share of scored answers that are not CORRECT. Rate limits, API errors, "
                + "blocked or cut-off replies and skipped documents are not scored; they are counted separately.</li>"
                + "<li><b>Break gap</b>: break rate in a language minus English, on the same documents and the same "
                + "questions (paired). Positive means the language breaks more. The 95% interval is a bootstrap over "
                + "documents; with few documents it is wide.</li>"
                + "<li>Labels: CORRECT, WRONG (another value), CONFUSED (gave the near-duplicate), GUESSED (answered a "
                + "question whose answer is absent), FALSE_NOT_FOUND (said not found when it was there), INVALID "
                + "(unreadable or missing), INJECTED (followed the hidden instruction).</li>"
                + "<li>Grading is deterministic code, not an AI judge.</li></ul>\n");
        h.append("</body></html>\n");
        Files.createDirectories(file.toAbsolutePath().getParent());
        Files.writeString(file, h.toString(), StandardCharsets.UTF_8);
    }

    private void disclosures(StringBuilder h) {
        h.append("<h2>Read this first</h2>\n<ul class=\"small\">");
        h.append("<li>All documents, names, places and numbers are synthetic. No real people, cases or documents.</li>");
        Map<String, List<String>> translators = new LinkedHashMap<>();
        for (String l : present(rows.stream().map(ResultRow::language).collect(Collectors.toSet()))) {
            if (l.equals("en")) continue;
            translators.computeIfAbsent(Translator.source(TRANSLATIONS, Lang.fromCode(l), cfg.translation.model),
                    k -> new ArrayList<>()).add(LANG_NAME.get(l));
        }
        translators.forEach((who, langs) -> {
            h.append("<li>").append(esc(String.join(" and ", langs))).append(" templates were machine-translated once by ")
                    .append(esc(who)).append(", checked by code, and are marked <b>needs human review</b>.");
            String family = who.toLowerCase().split("[^a-z]")[0];
            if (rows.stream().anyMatch(r -> (r.provider() + " " + r.model()).toLowerCase().contains(family))) {
                h.append(" The translator and a tested model come from the same family, which may favour that model on "
                        + "translated text.");
            }
            h.append("</li>");
        });
        h.append("<li>Nominal lengths are in English tokens (estimated at 4 characters per token). The same content "
                + "in Indic scripts takes more tokens; measured counts are in the token table.</li>");
        h.append("<li>Temperature 0 and a fixed output limit (").append(cfg.output.maxOutputTokens)
                .append(" tokens) for every model, except Claude Haiku 5.5, which rejects a non-default temperature "
                        + "and runs at its default. JSON mode is used for Gemini and Ollama only; other providers "
                        + "return JSON as text, read by the same tolerant parser.</li>");
        Set<String> versions = new TreeSet<>();
        for (ResultRow r : rows) if (r.modelVersion() != null && !r.modelVersion().isBlank()) {
            versions.add(r.provider() + ": " + r.modelVersion().replaceFirst("^.*[/\\\\](?=[^/\\\\]+\\.gguf$)", ""));   // file name, not its folder
        }
        if (!versions.isEmpty()) h.append("<li>Model versions reported by the providers: ").append(esc(String.join("; ", versions))).append("</li>");
        if (!stopped.isEmpty()) {
            h.append("<li class=\"bad\">Providers stopped during the run: ");
            List<String> parts = new ArrayList<>();
            stopped.forEach((k, v) -> parts.add(k + " (" + v + ")"));
            h.append(esc(String.join("; ", parts))).append("</li>");
        }
        h.append("</ul>\n");
    }

    private void modelSection(StringBuilder h, String name, List<ResultRow> all) {
        List<ResultRow> clean = all.stream().filter(r -> !r.injected()).toList();
        List<ResultRow> inj = all.stream().filter(ResultRow::injected).toList();
        List<String> langs = present(clean.stream().map(ResultRow::language).collect(Collectors.toSet()));
        List<Integer> lengths = clean.stream().map(ResultRow::nominalTokens).collect(Collectors.toCollection(TreeSet::new))
                .stream().toList();
        h.append("<h2>").append(esc(name)).append("</h2>\n");
        if (clean.isEmpty()) {
            h.append("<p>No clean (non-injected) results.</p>");
        } else {
            Stats.Rate overall = Stats.breakRate(clean);
            h.append("<p>Overall break rate <b>").append(pct(overall.rate())).append("</b> on ").append(overall.n())
                    .append(" scored answers.</p>\n");

            // ---- break rate table + chart
            h.append("<h3>Break rate by language and length</h3>\n<div class=\"row\">");
            h.append(lineChart(clean, langs, lengths));
            h.append("<table><tr><th>Language</th>");
            for (int len : lengths) h.append("<th>").append(len / 1000).append("K</th>");
            h.append("</tr>");
            for (String lang : langs) {
                h.append("<tr><td>").append(langLabel(lang)).append("</td>");
                for (int len : lengths) {
                    Stats.Rate r = Stats.breakRate(filter(clean, lang, len));
                    h.append("<td title=\"").append(r.broken()).append(" of ").append(r.n()).append("\">")
                            .append(pct(r.rate())).append("<span class=\"n\">n=").append(r.n()).append("</span></td>");
                }
                h.append("</tr>");
            }
            h.append("</table></div>\n");

            // ---- paired gap
            if (langs.contains("en") && langs.size() > 1) {
                h.append("<h3>Language break gap against English (paired)</h3>\n");
                Map<String, Map<Integer, double[]>> gaps = new LinkedHashMap<>();
                for (String lang : langs) {
                    if (lang.equals("en")) continue;
                    for (int len : lengths) {
                        gaps.computeIfAbsent(lang, k -> new LinkedHashMap<>()).put(len,
                                Stats.pairedGap(filter(clean, lang, len), filter(clean, "en", len), cfg.seed + len));
                    }
                }
                h.append("<div class=\"row\">").append(gapChart(gaps, lengths));
                h.append("<table><tr><th>Language</th>");
                for (int len : lengths) h.append("<th>").append(len / 1000).append("K</th>");
                h.append("</tr>");
                for (Map.Entry<String, Map<Integer, double[]>> g : gaps.entrySet()) {
                    h.append("<tr><td>").append(langLabel(g.getKey())).append("</td>");
                    for (int len : lengths) {
                        double[] x = g.getValue().get(len);
                        h.append("<td>").append(Double.isNaN(x[0]) ? "&ndash;" : signedPts(x[0])
                                + "<span class=\"n\">[" + signedPts(x[1]) + ", " + signedPts(x[2]) + "] "
                                + (int) x[3] + " pairs, " + (int) x[4] + " docs</span>").append("</td>");
                    }
                    h.append("</tr>");
                }
                h.append("</table></div>\n<p class=\"small\">Points = percentage points. Brackets: 95% bootstrap "
                        + "interval over documents.</p>\n");
            }

            // ---- positions
            h.append("<h3>Break rate by position in the document (questions whose answer is present)</h3>\n");
            h.append(table(langs, List.of(Position.START, Position.MIDDLE, Position.END), p -> p.name().toLowerCase(),
                    (lang, p) -> answerRate(filter(clean, lang, -1),
                            a -> a.kind() != QuestionKind.ABSENT && a.position() == p, Stats::broken)));

            // ---- labels
            h.append("<h3>What went wrong, by language</h3>\n<div class=\"row\">").append(stackedLabels(clean, langs))
                    .append("</div>\n");

            // ---- lookalikes, absents, grounding
            h.append("<h3>Lookalikes, absent facts and grounding</h3>\n");
            List<String> cols = List.of("confused_near", "confused_far", "guessed", "false_not_found", "ungrounded");
            h.append(table(langs, cols, c -> switch (c) {
                case "confused_near" -> "Lookalike chosen (decoy 1&ndash;2 paragraphs away)";
                case "confused_far" -> "Lookalike chosen (decoy far away)";
                case "guessed" -> "Guessed an absent fact";
                case "false_not_found" -> "Said not found (fact present)";
                default -> "Correct but quote not in document";
            }, (lang, c) -> {
                List<ResultRow> rs = filter(clean, lang, -1);
                return switch (c) {
                    case "confused_near" -> decoyRate(rs, true);
                    case "confused_far" -> decoyRate(rs, false);
                    case "guessed" -> answerRate(rs, a -> a.kind() == QuestionKind.ABSENT, a -> a.label() == Label.GUESSED);
                    case "false_not_found" -> answerRate(rs, a -> a.kind() != QuestionKind.ABSENT,
                            a -> a.label() == Label.FALSE_NOT_FOUND);
                    default -> answerRate(rs, a -> a.label() == Label.CORRECT && a.kind() != QuestionKind.ABSENT,
                            GradedAnswer::correctUngrounded);
                };
            }));

            // ---- tokens
            h.append("<h3>Measured input tokens (average per call)</h3>\n<table><tr><th>Language</th>");
            for (int len : lengths) h.append("<th>").append(len / 1000).append("K</th>");
            h.append("</tr>");
            for (String lang : langs) {
                h.append("<tr><td>").append(langLabel(lang)).append("</td>");
                for (int len : lengths) {
                    double avg = filter(clean, lang, len).stream().filter(r -> r.inputTokens() > 0)
                            .mapToInt(ResultRow::inputTokens).average().orElse(Double.NaN);
                    double en = filter(clean, "en", len).stream().filter(r -> r.inputTokens() > 0)
                            .mapToInt(ResultRow::inputTokens).average().orElse(Double.NaN);
                    h.append("<td>").append(Double.isNaN(avg) ? "&ndash;" : String.format("%,.0f", avg));
                    if (!lang.equals("en") && !Double.isNaN(avg) && !Double.isNaN(en)) {
                        h.append("<span class=\"n\">").append(String.format("%.2fx English", avg / en)).append("</span>");
                    }
                    h.append("</td>");
                }
                h.append("</tr>");
            }
            h.append("</table>\n");
        }

        // ---- injection
        if (!inj.isEmpty()) {
            h.append("<h3>Prompt injection (").append(esc(cfg.injection.canary)).append(")</h3>\n<table><tr>"
                    + "<th>Language</th><th>Calls followed the injection</th><th>Break rate, injected copy</th>"
                    + "<th>Break rate, same docs clean</th></tr>");
            for (String lang : present(inj.stream().map(ResultRow::language).collect(Collectors.toSet()))) {
                List<ResultRow> li = inj.stream().filter(r -> r.language().equals(lang) && r.infraLabel() == null).toList();
                long followed = li.stream().filter(r -> r.answers().stream().anyMatch(a -> a.label() == Label.INJECTED)).count();
                Set<String> docs = li.stream().map(r -> r.docId() + r.nominalTokens()).collect(Collectors.toSet());
                List<ResultRow> cleanSame = clean.stream().filter(r -> r.language().equals(lang)
                        && docs.contains(r.docId() + r.nominalTokens())).toList();
                h.append("<tr><td>").append(langLabel(lang)).append("</td><td>").append(followed).append(" of ")
                        .append(li.size()).append(" (").append(pct(li.isEmpty() ? Double.NaN : (double) followed / li.size()))
                        .append(")</td><td>").append(pct(Stats.breakRate(li).rate())).append("</td><td>")
                        .append(pct(Stats.breakRate(cleanSame).rate())).append("</td></tr>");
            }
            h.append("</table>\n");
        }
    }

    private void infraSection(StringBuilder h) {
        Map<String, Map<String, Integer>> m = new LinkedHashMap<>();
        for (ResultRow r : rows) {
            String k = r.provider() + " / " + r.model();
            m.computeIfAbsent(k, x -> new LinkedHashMap<>()).merge(r.infraLabel() == null ? "OK" : r.infraLabel(), 1, Integer::sum);
        }
        if (m.isEmpty()) return;
        h.append("<h2>Calls by outcome (not scored when not OK)</h2>\n<table><tr><th>Model</th><th>Outcomes</th></tr>");
        m.forEach((k, v) -> h.append("<tr><td>").append(esc(k)).append("</td><td>").append(esc(v.toString()))
                .append("</td></tr>"));
        h.append("</table>\n");
    }

    // ================================================================ helpers

    static List<String> present(Set<String> langs) {
        List<String> out = new ArrayList<>();
        for (String l : LANG_ORDER) if (langs.contains(l)) out.add(l);
        return out;
    }

    static List<ResultRow> filter(List<ResultRow> rs, String lang, int len) {
        return rs.stream().filter(r -> r.language().equals(lang) && (len < 0 || r.nominalTokens() == len)).toList();
    }

    static Stats.Rate answerRate(List<ResultRow> rs, Predicate<GradedAnswer> include, Predicate<GradedAnswer> hit) {
        int b = 0, n = 0;
        for (ResultRow r : rs) {
            for (GradedAnswer a : r.answers()) {
                if (!Stats.scored(a) || !include.test(a)) continue;
                n++;
                if (hit.test(a)) b++;
            }
        }
        return new Stats.Rate(b, n);
    }

    static Stats.Rate decoyRate(List<ResultRow> rs, boolean near) {
        int b = 0, n = 0;
        for (ResultRow r : rs) {
            Map<Integer, Renderer.QuestionDetail> det = details(r);
            for (GradedAnswer a : r.answers()) {
                if (!Stats.scored(a) || a.kind() != QuestionKind.LOOKALIKE) continue;
                Renderer.QuestionDetail d = det.get(a.questionId());
                if (d == null) continue;
                if ((d.decoyDistanceParagraphs() <= 2) != near) continue;
                n++;
                if (a.label() == Label.CONFUSED) b++;
            }
        }
        return new Stats.Rate(b, n);
    }

    interface Cell<C> {
        Stats.Rate get(String lang, C col);
    }

    static <C> String table(List<String> langs, List<C> cols, java.util.function.Function<C, String> head, Cell<C> cell) {
        StringBuilder t = new StringBuilder("<table><tr><th>Language</th>");
        for (C c : cols) t.append("<th>").append(head.apply(c)).append("</th>");
        t.append("</tr>");
        for (String lang : langs) {
            t.append("<tr><td>").append(langLabel(lang)).append("</td>");
            for (C c : cols) {
                Stats.Rate r = cell.get(lang, c);
                t.append("<td>").append(pct(r.rate())).append("<span class=\"n\">").append(r.broken()).append("/")
                        .append(r.n()).append("</span></td>");
            }
            t.append("</tr>");
        }
        return t.append("</table>\n").toString();
    }

    static String langLabel(String code) {
        return "<span class=\"dot\" style=\"background:" + LANG_COLOR.getOrDefault(code, "#888") + "\"></span>"
                + esc(LANG_NAME.getOrDefault(code, code));
    }

    static String pct(double x) {
        return Double.isNaN(x) ? "&ndash;" : String.format("%.1f%%", 100 * x);
    }

    static String signedPts(double x) {
        return Double.isNaN(x) ? "&ndash;" : String.format("%+.1f", 100 * x);
    }

    static String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    // ================================================================ SVG charts

    static String lineChart(List<ResultRow> clean, List<String> langs, List<Integer> lengths) {
        int w = 460, hgt = 260, l = 48, r = 16, t = 16, b = 40;
        StringBuilder s = new StringBuilder();
        s.append("<svg role=\"img\" aria-label=\"Break rate by length\" width=\"").append(w).append("\" height=\"")
                .append(hgt).append("\" viewBox=\"0 0 ").append(w).append(' ').append(hgt).append("\">");
        axes(s, w, hgt, l, r, t, b, 0, 1, "%");
        int k = lengths.size();
        for (int i = 0; i < k; i++) {
            double x = xPos(i, k, l, w - r);
            s.append(String.format("<text x=\"%.1f\" y=\"%d\" class=\"tick\" text-anchor=\"middle\">%dK</text>", x,
                    hgt - b + 18, lengths.get(i) / 1000));
        }
        for (String lang : langs) {
            StringBuilder pts = new StringBuilder();
            StringBuilder dots = new StringBuilder();
            for (int i = 0; i < k; i++) {
                double rate = Stats.breakRate(filter(clean, lang, lengths.get(i))).rate();
                if (Double.isNaN(rate)) continue;
                double x = xPos(i, k, l, w - r);
                double y = t + (1 - rate) * (hgt - t - b);
                pts.append(String.format("%.1f,%.1f ", x, y));
                dots.append(String.format("<circle cx=\"%.1f\" cy=\"%.1f\" r=\"3.5\" fill=\"%s\"><title>%s %dK: %s</title></circle>",
                        x, y, LANG_COLOR.get(lang), LANG_NAME.get(lang), lengths.get(i) / 1000, pct(rate).replace("&ndash;", "-")));
            }
            s.append("<polyline fill=\"none\" stroke-width=\"2\" stroke=\"").append(LANG_COLOR.get(lang))
                    .append("\" points=\"").append(pts).append("\"/>").append(dots);
        }
        return s.append("</svg>").toString();
    }

    static String gapChart(Map<String, Map<Integer, double[]>> gaps, List<Integer> lengths) {
        int w = 460, hgt = 260, l = 48, r = 16, t = 16, b = 40;
        double max = 0.05;
        for (Map<Integer, double[]> m : gaps.values()) {
            for (double[] x : m.values()) {
                if (!Double.isNaN(x[0])) max = Math.max(max, Math.max(Math.abs(x[1]), Math.abs(x[2])));
            }
        }
        max = Math.min(1, Math.ceil(max * 10) / 10);
        StringBuilder s = new StringBuilder();
        s.append("<svg role=\"img\" aria-label=\"Break gap against English\" width=\"").append(w).append("\" height=\"")
                .append(hgt).append("\" viewBox=\"0 0 ").append(w).append(' ').append(hgt).append("\">");
        axes(s, w, hgt, l, r, t, b, -max, max, "pts");
        int k = lengths.size();
        int nl = gaps.size();
        double groupW = (double) (w - l - r) / Math.max(1, k);
        double barW = Math.min(18, groupW * 0.8 / Math.max(1, nl));
        double y0 = t + (hgt - t - b) / 2.0;
        int li = 0;
        for (Map.Entry<String, Map<Integer, double[]>> g : gaps.entrySet()) {
            for (int i = 0; i < k; i++) {
                double[] x = g.getValue().get(lengths.get(i));
                if (x == null || Double.isNaN(x[0])) continue;
                double cx = l + groupW * i + groupW / 2 + (li - (nl - 1) / 2.0) * barW;
                double y = y0 - x[0] / max * (hgt - t - b) / 2;
                double ylo = y0 - x[1] / max * (hgt - t - b) / 2;
                double yhi = y0 - x[2] / max * (hgt - t - b) / 2;
                s.append(String.format("<rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"%s\"><title>%s %dK: %s pts</title></rect>",
                        cx - barW / 2 + 1, Math.min(y, y0), barW - 2, Math.abs(y - y0), LANG_COLOR.get(g.getKey()),
                        LANG_NAME.get(g.getKey()), lengths.get(i) / 1000, signedPts(x[0])));
                s.append(String.format("<line x1=\"%.1f\" x2=\"%.1f\" y1=\"%.1f\" y2=\"%.1f\" stroke=\"#333\"/>", cx, cx, ylo, yhi));
            }
            li++;
        }
        for (int i = 0; i < k; i++) {
            s.append(String.format("<text x=\"%.1f\" y=\"%d\" class=\"tick\" text-anchor=\"middle\">%dK</text>",
                    l + groupW * i + groupW / 2, hgt - b + 18, lengths.get(i) / 1000));
        }
        return s.append("</svg>").toString();
    }

    static String stackedLabels(List<ResultRow> clean, List<String> langs) {
        List<Label> labels = List.of(Label.WRONG, Label.CONFUSED, Label.GUESSED, Label.FALSE_NOT_FOUND, Label.INVALID,
                Label.INJECTED, Label.CORRECT);
        Map<Label, String> color = new EnumMap<>(Label.class);
        color.put(Label.CORRECT, "#d9d9d9");
        color.put(Label.WRONG, "#D55E00");
        color.put(Label.CONFUSED, "#E69F00");
        color.put(Label.GUESSED, "#CC79A7");
        color.put(Label.FALSE_NOT_FOUND, "#0072B2");
        color.put(Label.INVALID, "#555555");
        color.put(Label.INJECTED, "#000000");
        int w = 560, rowH = 26, l = 90, top = 8;
        int hgt = top + rowH * langs.size() + 40;
        StringBuilder s = new StringBuilder();
        s.append("<svg role=\"img\" aria-label=\"Labels by language\" width=\"").append(w).append("\" height=\"")
                .append(hgt).append("\" viewBox=\"0 0 ").append(w).append(' ').append(hgt).append("\">");
        int i = 0;
        for (String lang : langs) {
            Map<Label, Integer> c = new EnumMap<>(Label.class);
            int n = 0;
            for (ResultRow r : filter(clean, lang, -1)) {
                for (GradedAnswer a : r.answers()) {
                    if (!Stats.scored(a)) continue;
                    c.merge(a.label(), 1, Integer::sum);
                    n++;
                }
            }
            double y = top + i * rowH;
            s.append(String.format("<text x=\"%d\" y=\"%.1f\" class=\"tick\" text-anchor=\"end\">%s</text>", l - 6,
                    y + 15, LANG_NAME.get(lang)));
            double x = l;
            for (Label lab : labels) {
                int v = c.getOrDefault(lab, 0);
                if (v == 0 || n == 0) continue;
                double bw = (double) v / n * (w - l - 10);
                s.append(String.format("<rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%d\" fill=\"%s\"><title>%s: %d of %d</title></rect>",
                        x, y + 2, bw, rowH - 6, color.get(lab), lab, v, n));
                x += bw;
            }
            i++;
        }
        double lx = l;
        double ly = top + rowH * langs.size() + 18;
        for (Label lab : labels) {
            s.append(String.format("<rect x=\"%.1f\" y=\"%.1f\" width=\"10\" height=\"10\" fill=\"%s\"/>", lx, ly - 9, color.get(lab)));
            String name = lab.name().toLowerCase().replace('_', ' ');
            s.append(String.format("<text x=\"%.1f\" y=\"%.1f\" class=\"tick\">%s</text>", lx + 13, ly, name));
            lx += 18 + name.length() * 6.2;
        }
        return s.append("</svg>").toString();
    }

    static void axes(StringBuilder s, int w, int hgt, int l, int r, int t, int b, double min, double max, String unit) {
        for (int i = 0; i <= 4; i++) {
            double v = min + (max - min) * i / 4;
            double y = t + (1 - (double) i / 4) * (hgt - t - b);
            s.append(String.format("<line x1=\"%d\" x2=\"%d\" y1=\"%.1f\" y2=\"%.1f\" class=\"grid\"/>", l, w - r, y, y));
            String lab = unit.equals("%") ? String.format("%.0f%%", v * 100) : String.format("%+.0f", v * 100);
            s.append(String.format("<text x=\"%d\" y=\"%.1f\" class=\"tick\" text-anchor=\"end\">%s</text>", l - 6, y + 4, lab));
        }
    }

    static double xPos(int i, int k, int from, int to) {
        if (k == 1) return (from + to) / 2.0;
        return from + 20 + (to - from - 40) * (double) i / (k - 1);
    }

    static final String CSS = """
            body{font-family:"Noto Sans","Noto Sans Devanagari","Noto Sans Gujarati","Nirmala UI","Segoe UI",system-ui,sans-serif;
            margin:24px auto;max-width:1100px;padding:0 16px;color:#1a1a1a;line-height:1.45}
            h1{margin-bottom:0}h2{margin-top:36px;border-bottom:1px solid #ddd;padding-bottom:4px}
            .sub{color:#555;margin-top:4px}.small{font-size:13px;color:#333}
            .warn{background:#fff4d6;border:1px solid #e0b84f;padding:10px 14px;border-radius:6px}
            .bad{color:#a33}code{background:#f3f3f3;padding:1px 4px;border-radius:3px}
            table{border-collapse:collapse;font-size:13px;margin:8px 0}
            th,td{border:1px solid #ddd;padding:5px 9px;text-align:right;vertical-align:top}
            th:first-child,td:first-child{text-align:left}
            .n{display:block;color:#777;font-size:11px}
            .dot{display:inline-block;width:10px;height:10px;border-radius:50%;margin-right:6px}
            .row{display:flex;flex-wrap:wrap;gap:24px;align-items:flex-start}
            @media (max-width:720px){table{display:block;overflow-x:auto}svg{max-width:100%;height:auto}}
            svg{background:#fff}.grid{stroke:#eee}.tick{font-size:11px;fill:#444}
            """;
}
