package btl.site;

import btl.report.Stats;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Page shell and small building blocks of the public site. Styles are in resources/site/style.css. */
final class Html {

    private Html() {
    }

    /** Replaced by "run.bat ui" when it serves the page. On the public site it stays as it is. */
    static final String LIVE = "data-live=\"\"";

    private static final String ABOUT = "Ask an AI about a document, and check its proof before you trust the answer.";

    static String page(String title, String current, String main) {
        StringBuilder nav = new StringBuilder();
        String[][] links = {{"app", "/index.html", "Try it"}, {"break", "/break.html", "Break it"}, {"results", "/results.html", "Results"}, {"how", "/how.html", "How it works"}};
        for (String[] l : links) {
            nav.append("<a href=\"").append(l[1]).append("\"").append(l[0].equals(current) ? " aria-current=\"page\"" : "")
                    .append(">").append(l[2]).append("</a>");
        }
        return "<!DOCTYPE html>\n<html lang=\"en\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" "
                + "content=\"width=device-width, initial-scale=1, viewport-fit=cover\"><title>" + esc(title) + "</title>"
                + "<meta name=\"description\" content=\"" + ABOUT + "\">"
                + "<meta property=\"og:type\" content=\"website\"><meta property=\"og:site_name\" content=\"Between The Lines\">"
                + "<meta property=\"og:title\" content=\"" + esc(title) + "\"><meta property=\"og:description\" content=\"" + ABOUT + "\">"
                + "<meta name=\"twitter:card\" content=\"summary\">"
                + "<meta name=\"theme-color\" content=\"#0f3b30\"><meta name=\"color-scheme\" content=\"light\">"
                + "<link rel=\"icon\" href=\"/assets/icon.svg\" type=\"image/svg+xml\">"
                + "<style>@media (prefers-reduced-motion:no-preference){@view-transition{navigation:auto}}</style>"
                + "<link rel=\"stylesheet\" href=\"/assets/style.css\">" + own(current) + "</head><body " + LIVE + ">"
                + "<a class=\"skip\" href=\"#main\">Skip to the page</a><header class=\"top\"><div class=\"wrap\">"
                + "<a class=\"name\" href=\"/index.html\">Between The Lines</a><nav aria-label=\"Pages\">" + nav + "</nav></div></header>"
                + "<main id=\"main\">" + main + "</main><footer><div class=\"wrap\"><p>A student project for the GHCI 27 Hackathon, "
                + "Problem Statement 3. Every person, lease and study in the test documents is made up.</p></div></footer>"
                + scripts(current) + "</body></html>\n";
    }

    /** The page's own stylesheet, loaded after the shared one. */
    private static String own(String current) {
        return current.isEmpty() ? "" : "<link rel=\"stylesheet\" href=\"/assets/" + current + ".css\">";
    }

    /** Pages that run the checker need its word lists and code first. */
    private static String scripts(String current) {
        if (current.isEmpty()) return "";
        StringBuilder h = new StringBuilder();
        List<String> files = current.equals("how") ? List.of(current) : List.of("words", "desk", current);
        for (String f : files) h.append("<script src=\"/assets/").append(f).append(".js\" defer></script>");
        return h.toString();
    }

    // ================================================================ tables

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
