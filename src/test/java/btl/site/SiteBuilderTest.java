package btl.site;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The exported site: every page is complete, links work, nothing secret or runnable is in it. */
class SiteBuilderTest {

    @TempDir
    static Path dir;
    static Path site;

    @BeforeAll
    static void build() throws Exception {
        site = dir.resolve("site");
        SiteBuilder.build(site);
    }

    static List<Path> pages() throws Exception {
        try (Stream<Path> w = Files.walk(site)) {
            return w.filter(p -> p.toString().endsWith(".html") && !p.toString().contains("reports")).toList();
        }
    }

    @Test
    void everyInternalLinkAndAssetExists() throws Exception {
        Set<String> missing = new HashSet<>();
        Pattern link = Pattern.compile("(?:href|src)=\"(/[^\"#?]*)");
        for (Path p : pages()) {
            Matcher m = link.matcher(Files.readString(p));
            while (m.find()) if (!Files.exists(site.resolve(m.group(1).substring(1)))) missing.add(p.getFileName() + " -> " + m.group(1));
        }
        assertEquals(Set.of(), missing);
        String css = Files.readString(site.resolve("assets/style.css"));
        Matcher m = Pattern.compile("url\\(([^)]+)\\)").matcher(css);
        List<String> fonts = new ArrayList<>();
        while (m.find()) fonts.add(m.group(1));
        assertFalse(fonts.isEmpty());
        for (String f : fonts) assertTrue(Files.exists(site.resolve("assets").resolve(f)), f);
    }

    @Test
    void pagesAreCompleteAndSayNothingAboutKeys() throws Exception {
        assertTrue(pages().size() >= 4);
        for (Path p : pages()) {
            String h = Files.readString(p);
            assertTrue(h.contains("<meta charset=\"utf-8\">"), p.toString());
            assertTrue(h.endsWith("</html>\n"), p.toString());
            assertEquals(1, h.split("<h1", -1).length - 1, "one main heading in " + p);
            assertFalse(h.contains("_API_KEY") || h.contains("GITHUB_TOKEN"), p.toString());
            assertFalse(h.contains("action=") || h.contains("method="), "nothing posts anywhere: " + p);
            assertFalse(h.contains("NaN") || h.contains(">null<"), p.toString());
            assertFalse(Pattern.compile("src=\"https?:|<link[^>]*href=\"https?:").matcher(h).find(), "no outside files: " + p);
        }
    }

    @Test
    void neverEmptiesAFolderItDidNotMake() throws Exception {
        Path mine = Files.createDirectories(dir.resolve("homework"));
        Files.writeString(mine.resolve("essay.txt"), "important");
        assertThrows(IllegalArgumentException.class, () -> SiteBuilder.build(mine));
        assertEquals("important", Files.readString(mine.resolve("essay.txt")));
    }

    @Test
    void escapesText() {
        assertEquals("&lt;b&gt; &amp; &quot;x&quot; &#39;y&#39;", Html.esc("<b> & \"x\" 'y'"));
        assertEquals("0.4%", Html.pct(0.004));
        assertEquals("0.1%", Html.pct(0.0001));
        assertEquals("38%", Html.pct(0.375));
        assertEquals("0%", Html.pct(0));
        assertEquals("\u2013", Html.pct(Double.NaN));
    }

    /** Throws if any saved mark or check cannot be reproduced from the raw replies. */
    @Test
    void savedMarksMatchTheRawReplies() throws Exception {
        btl.Main.verify();
    }
}
