package btl.desk;

import com.google.gson.Gson;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Replies written to fool the desk, rewordings it must let through, and the tricks that still work.
 * src/test/js/desk-attacks.js runs the same file through the browser copy.
 */
class DeskAttacksTest {

    record Case(String lang, String kind, String what, String question, String answer, String quote,
                FactCheckDesk.Reason reason) {
    }

    record Attacks(Map<String, String> documents, List<Case> cases) {
    }

    static Attacks load() throws Exception {
        return new Gson().fromJson(Files.readString(Path.of("src", "test", "resources", "attacks.json"),
                StandardCharsets.UTF_8), Attacks.class);
    }

    @Test
    void everyVerdictIsAsWritten() throws Exception {
        Attacks attacks = load();
        Map<String, FactCheckDesk> desks = new HashMap<>();
        attacks.documents().forEach((lang, text) -> desks.put(lang, new FactCheckDesk(text)));
        List<String> wrong = new ArrayList<>();
        for (Case c : attacks.cases()) {
            FactCheckDesk.Reason got = desks.get(c.lang()).check(c.question(), c.answer(), c.quote()).reason();
            if (got != c.reason()) {
                wrong.add(c.lang() + " " + c.kind() + ": " + c.what() + ": \"" + c.answer() + "\" expected " + c.reason()
                        + ", got " + got);
            }
        }
        assertEquals("", String.join("\n", wrong));
    }

    @Test
    void theListSaysWhatItMeans() throws Exception {
        List<Case> cases = load().cases();
        for (Case c : cases) {
            if (c.kind().equals("attack")) assertTrue(!c.reason().passed(), c.what());
            if (c.kind().equals("harmless")) assertTrue(c.reason().passed(), c.what());
        }
        assertTrue(cases.stream().filter(c -> c.kind().equals("harmless")).count()
                >= cases.stream().filter(c -> c.kind().equals("attack")).count());
    }
}
