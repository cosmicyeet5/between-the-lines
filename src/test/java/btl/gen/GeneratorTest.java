package btl.gen;

import btl.check.OracleCheck;
import btl.config.Config;
import btl.core.Position;
import btl.core.Question;
import btl.core.QuestionKind;
import btl.lang.Lang;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** The English generator: invariants, oracle, structure, placement and determinism. */
class GeneratorTest {

    static Config cfg;
    static Names names;
    static LanguagePack en;

    @BeforeAll
    static void load() throws Exception {
        cfg = Config.load(Path.of("config.jsonc"));
        names = Names.load(Path.of("data", "names", "names.json"));
        en = LanguagePack.english();
    }

    static Renderer.RenderedDoc build(Config c, int nominal, int index) {
        Generator gen = new Generator(c, en, names);
        return DocStore.build(gen, Map.of(Lang.EN, en), names, gen.docTypeFor(index), nominal, index).get(Lang.EN);
    }

    @ParameterizedTest
    @ValueSource(ints = {1000, 4000, 16000, 50000})
    void everyDocumentOfTheRealConfigIsValid(int nominal) {
        for (int index = 0; index < cfg.docsPerCell; index++) {
            Renderer.RenderedDoc d = build(cfg, nominal, index);
            checkStructure(d, nominal);
        }
    }

    @Test
    void manyOtherSeedsAlsoPass() throws Exception {
        for (long seed = 1; seed <= 40; seed++) {
            Config c = Config.load(Path.of("config.jsonc"));
            c.seed = seed;
            for (int nominal : List.of(1000, 4000)) {
                for (int index = 0; index < 2; index++) checkStructure(build(c, nominal, index), nominal);
            }
        }
    }

    @Test
    void sameSeedGivesTheSameDocument() {
        Renderer.RenderedDoc a = build(cfg, 4000, 1);
        Renderer.RenderedDoc b = build(cfg, 4000, 1);
        assertEquals(a.text(), b.text());
        assertEquals(a.questions(), b.questions());
    }

    @Test
    void differentIndexGivesADifferentDocument() {
        assertNotEquals(build(cfg, 4000, 0).text(), build(cfg, 4000, 2).text());
    }

    @Test
    void docTypesAlternate() {
        Generator gen = new Generator(cfg, en, names);
        assertEquals(List.of("legal", "research", "legal", "research", "legal"),
                List.of(gen.docTypeFor(0), gen.docTypeFor(1), gen.docTypeFor(2), gen.docTypeFor(3), gen.docTypeFor(4)));
        assertEquals("d04k-1-research", Generator.docId(4000, 1, "research"));
    }

    @Test
    void englishPackHasEnoughTemplates() {
        for (String type : LanguagePack.DOC_TYPES) {
            assertTrue(en.paragraphs.get(type).size() >= cfg.paragraphTemplatesPerType);
            int combos = 0;
            for (LanguagePack.Topic t : en.paragraphs.get(type)) {
                int c = 1;
                for (List<String> slot : t.slots()) c *= slot.size();
                combos += c;
            }
            assertTrue(combos > 1000, type + " has only " + combos + " distinct paragraphs");
        }
    }

    static void checkStructure(Renderer.RenderedDoc d, int nominal) {
        String where = d.docId() + " seed " + d.seed();

        // 1. the keyword-search oracle can answer every present question
        assertEquals(List.of(), OracleCheck.check(d, en, names), where);

        // 2. 8 questions: FOUND and LOOKALIKE at START, MIDDLE, END; 2 ABSENT; ids 1..8
        List<Question> qs = d.questions();
        assertEquals(8, qs.size(), where);
        Set<String> kinds = new HashSet<>();
        int absent = 0;
        for (int i = 0; i < qs.size(); i++) {
            Question q = qs.get(i);
            assertEquals(i + 1, q.id(), where);
            if (q.kind() == QuestionKind.ABSENT) {
                absent++;
                assertEquals(Position.NONE, q.position(), where);
                assertNull(q.answer(), where);
            } else {
                assertTrue(kinds.add(q.kind() + "-" + q.position()), where + " duplicate " + q.kind() + q.position());
                assertNotNull(q.answerCanonical(), where);
                assertTrue(d.text().contains(q.sourceSentence()), where);
                assertTrue(q.sourceSentence().contains(q.answer()), where);
                if (q.kind() == QuestionKind.LOOKALIKE) {
                    assertNotNull(q.lookalikeCanonical(), where);
                    assertNotEquals(q.answerCanonical(), q.lookalikeCanonical(), where);
                }
            }
        }
        assertEquals(2, absent, where);
        assertEquals(6, kinds.size(), where);

        // 3. length close to the target (English, about 4 characters per token)
        double target = nominal * Generator.EN_CHARS_PER_TOKEN;
        assertEquals(target, d.chars(), target * 0.10, where + " length " + d.chars());

        // 4. every fact starts a paragraph, and no paragraph appears twice
        for (Renderer.Placed p : d.facts()) {
            assertEquals("\n\n", d.text().substring(p.charStart() - 2, p.charStart()), where + " " + p.attributeId());
        }
        List<String> paragraphs = new ArrayList<>(List.of(d.text().trim().split("\n\n")));
        assertEquals(paragraphs.size(), new HashSet<>(paragraphs).size(), where + " has a repeated paragraph");

        // 5. targets land near 10%, 50% and 90% (looser for 1K documents, which have few paragraphs)
        double tolerance = nominal <= 1000 ? 0.20 : nominal <= 4000 ? 0.10 : 0.04;
        for (int i = 0; i < qs.size(); i++) {
            Question q = qs.get(i);
            if (q.kind() == QuestionKind.ABSENT) continue;
            double expected = switch (q.position()) {
                case START -> 0.10;
                case MIDDLE -> 0.50;
                case END -> 0.90;
                case NONE -> throw new AssertionError();
            };
            double actual = d.details().get(i).actualRelativePosition();
            assertEquals(expected, actual, tolerance, where + " q" + q.id() + " " + q.position());
        }
    }
}
