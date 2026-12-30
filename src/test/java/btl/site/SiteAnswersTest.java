package btl.site;

import btl.desk.DeskStats;
import btl.report.Stats;
import btl.site.SiteAnswers.Path;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The blocks on the results page must add up to the published numbers exactly. */
class SiteAnswersTest {

    @Test
    void everyPathAddsUpToThePublishedNumbers() throws Exception {
        SiteData d = SiteData.load();
        SiteAnswers a = new SiteAnswers(d);
        DeskStats s = d.desk(r -> true);
        assertEquals(s.answers(), a.all.size());
        assertEquals(s.answers(), a.count(Path.values()));
        assertEquals(s.wrongBefore(), a.count(Path.MISSED, Path.FIXED, Path.WRONG_AGAIN, Path.HELD_WRONG));
        assertEquals(s.caught(), a.count(Path.FIXED, Path.WRONG_AGAIN, Path.HELD_WRONG));
        assertEquals(s.falseAlarms(), a.count(Path.RIGHT_AGAIN, Path.TURNED_WRONG, Path.HELD_RIGHT));
        assertEquals(s.held(), a.count(Path.HELD_WRONG, Path.HELD_RIGHT));
        assertEquals(s.shownWrong(), a.count(Path.MISSED, Path.WRONG_AGAIN, Path.TURNED_WRONG));
        assertEquals(s.shown(), a.count(Path.RIGHT, Path.FIXED, Path.RIGHT_AGAIN) + s.shownWrong());
        assertEquals(s.fixed(), a.count(Path.FIXED));

        JsonObject json = JsonParser.parseString(a.json()).getAsJsonObject();
        Map<String, Integer> paths = new HashMap<>();
        json.getAsJsonArray("answers").forEach(x -> paths.merge(x.getAsJsonObject().get("path").getAsString(), 1, Integer::sum));
        for (Path p : Path.values()) assertEquals(a.count(p), paths.getOrDefault(p.code, 0), p.code);
        assertEquals(s.held(), json.getAsJsonObject("published").get("held").getAsInt());
    }

    @Test
    void rangesMatchTheTextbook() {
        double[] w = Stats.wilson(new Stats.Rate(10, 100));   // worked example: 5.5% to 17.4%
        assertEquals(0.0552, w[0], 0.0005);
        assertEquals(0.1744, w[1], 0.0005);
        double[] none = Stats.wilson(new Stats.Rate(0, 60));
        assertEquals(0, none[0]);
        assertTrue(none[1] > 0.05 && none[1] < 0.07);
        double[] g = Stats.difference(new Stats.Rate(48, 80), new Stats.Rate(56, 70));   // Newcombe 1998, 56/70 - 48/80
        assertEquals(0.2, g[0], 1e-9);
        assertEquals(0.0524, g[1], 0.0005);
        assertEquals(0.3339, g[2], 0.0005);
    }
}
