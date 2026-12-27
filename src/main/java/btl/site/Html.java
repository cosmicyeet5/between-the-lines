package btl.site;

import btl.report.Stats;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Page shell and small building blocks of the public site. Styles are in resources/site/style.css. */
final class Html {

    private Html() {
    }

    static String page(String title, String current, String date, String main) {
        StringBuilder nav = new StringBuilder();
        String[][] links = {{"front", "/index.html", "Front page"}, {"numbers", "/numbers.html", "Numbers"},
                {"try", "/try.html", "Try it"},
                {"how", "/how.html", "How it works"}, {"documents", "/documents.html", "Documents"}};
        for (String[] l : links) {
            nav.append("<a href=\"").append(l[1]).append("\"").append(l[0].equals(current) ? " aria-current=\"page\"" : "")
                    .append(">").append(l[2]).append("</a>");
        }
        return "<!DOCTYPE html>\n<html lang=\"en\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" "
                + "content=\"width=device-width, initial-scale=1\"><title>" + esc(title) + "</title>"
                + "<meta name=\"description\" content=\"A stress test of AI on long documents in English, Hindi and Hinglish, "
                + "and a fact-check desk that stops its bad answers.\"><meta name=\"color-scheme\" content=\"light\">"
                + "<link rel=\"icon\" href=\"/assets/icon.svg\" type=\"image/svg+xml\">"
                + "<link rel=\"preload\" href=\"/assets/fonts/masthead.woff2\" as=\"font\" type=\"font/woff2\" crossorigin>"
                + "<link rel=\"stylesheet\" href=\"/assets/style.css\"></head><body class=\"p-" + (current.isEmpty() ? "none" : current)
                + "\"><a class=\"skip\" href=\"#main\">Skip to the page</a><header class=\"mast\"><div class=\"wrap mast-row\">"
                + "<p class=\"ear\">All the documents are invented. <br>All the results are real.</p>"
                + "<p class=\"name\"><a href=\"/index.html\">Between The Lines</a></p>"
                + "<p class=\"ear ear-r\">GHCI 27 Hackathon <br>Break the Machine</p></div>"
                + "<nav class=\"wrap\" aria-label=\"Sections\">" + nav + "</nav></header><main id=\"main\">" + main
                + "</main><footer class=\"foot\"><div class=\"wrap\"><p><b>Between The Lines</b> is a student project for the GHCI 27 "
                + "Hackathon, Problem Statement 3. It is not a news publication.</p><p>Every person, lease and study in the "
                + "documents is made up.</p></div></footer>" + (current.equals("try") ? "<script src=\"/assets/words.js\" defer></script>"
                + "<script src=\"/assets/desk.js\" defer></script>" : "<script src=\"/assets/site.js\" defer></script>") + "</body></html>\n";
    }

    // ================================================================ charts and tables

    /** One bar. value is a share from 0 to 1; detail is the count behind it. */
    record Bar(String label, double value, String detail, boolean good) {
    }

    /**
     * A bar chart that is also a real table, so a screen reader reads the same numbers.
     * All bars in one chart share a scale that starts at zero.
     */
    static String bars(String title, String note, List<Bar> bars, boolean tall) {
        double max = 0.10;
        for (Bar b : bars) if (!Double.isNaN(b.value)) max = Math.max(max, b.value);
        StringBuilder h = new StringBuilder("<table class=\"bars").append(tall ? " bars--tall" : "").append("\"><caption><b>")
                .append(esc(title)).append("</b> ").append(esc(note)).append("</caption><tbody>");
        for (Bar b : bars) {
            h.append("<tr").append(b.good ? " class=\"good\"" : "").append("><th scope=\"row\">").append(esc(b.label))
                    .append("</th><td><span class=\"track\"><span class=\"bar\" style=\"width:")
                    .append(String.format(Locale.ENGLISH, "%.1f", 100 * (Double.isNaN(b.value) ? 0 : b.value) / max))
                    .append("%\"></span></span><span class=\"val\">").append(pct(b.value)).append("</span> <span class=\"of\">")
                    .append(esc(b.detail)).append("</span></td></tr>");
        }
        return h.append("</tbody></table>").toString();
    }

    /** A plain table. Cells are ready-made HTML; headings and row names are escaped here. */
    static final class Table {
        private final StringBuilder h = new StringBuilder();
        private final String title;

        Table(String title, String first, List<String> cols) {
            this.title = title;
            h.append("<div class=\"scroll\" tabindex=\"0\" role=\"region\" aria-label=\"").append(esc(title))
                    .append("\"><table class=\"num\"><thead><tr><th scope=\"col\">").append(esc(first)).append("</th>");
            for (String c : cols) h.append("<th scope=\"col\">").append(esc(c)).append("</th>");
            h.append("</tr></thead><tbody>");
        }

        void row(String name, List<String> cells) {
            h.append("<tr><th scope=\"row\">").append(esc(name)).append("</th>");
            for (String c : cells) h.append("<td>").append(c).append("</td>");
            h.append("</tr>");
        }

        String html(String note) {
            return "<section class=\"tab\"><h2>" + esc(title) + "</h2>" + (note == null ? "" : "<p class=\"note\">" + note + "</p>")
                    + h + "</tbody></table></div></section>";
        }
    }

    // ================================================================ words

    static String lang(String code) {
        return switch (code) {
            case "en" -> "English";
            case "hi" -> "Hindi";
            case "hi-Latn" -> "Hinglish";
            case "mr" -> "Marathi";
            case "gu" -> "Gujarati";
            default -> code;
        };
    }

    static List<String> langs(List<String> codes) {
        List<String> out = new ArrayList<>();
        for (String c : codes) out.add(lang(c));
        return out;
    }

    /** "gemma-4-e2b-q4_K_M" becomes "Gemma 4 E2B". */
    static String model(String id) {
        return switch (id) {
            case "gemma-4-e2b-q4_K_M" -> "Gemma 4 E2B";
            case "gemma-4-e4b-q4_K_M" -> "Gemma 4 E4B";
            case "qwen3.5-4b-q4_K_M" -> "Qwen 3.5 4B";
            default -> id;
        };
    }

    /** Document length in pages, at about 500 English words a page. */
    static String pages(int tokens) {
        return switch (tokens) {
            case 1000 -> "2 pages";
            case 4000 -> "6 pages";
            case 16000 -> "20 pages";
            case 50000 -> "70 pages";
            default -> String.format(Locale.ENGLISH, "%,d tokens", tokens);
        };
    }

    static String pct(double x) {
        if (Double.isNaN(x)) return "\u2013";
        double p = x * 100;
        return p > 0 && p < 1 ? String.format(Locale.ENGLISH, "%.1f%%", Math.max(p, 0.1)) : Math.round(p) + "%";
    }

    static String of(Stats.Rate r) {
        return String.format(Locale.ENGLISH, "%,d of %,d", r.broken(), r.n());
    }

    /** Document text as HTML: blank lines become paragraph breaks. */
    static String paragraphs(String text) {
        return esc(text).replaceAll("\\n\\s*\\n", "</p><p>");
    }

    static String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }
}
