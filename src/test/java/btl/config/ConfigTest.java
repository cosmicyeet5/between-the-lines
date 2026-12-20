package btl.config;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class ConfigTest {

    @Test
    void realConfigFileLoadsAndIsValid() throws Exception {
        Config cfg = Config.load(Path.of("config.jsonc"));
        assertFalse(cfg.confirmFreeTier, "the committed config must keep cloud calls blocked");
        assertEquals(5, cfg.languages.size());
        assertTrue(cfg.languages.contains("hi-Latn"));
        assertEquals(java.util.List.of(1000, 4000, 16000, 50000), cfg.nominalLengths);
        assertEquals(64, cfg.configHash.length());
    }

    @Test
    void commentsAreAllowed() {
        Config cfg = Config.parse("""
                // a comment
                { "seed": 7, // another comment
                  "languages": ["en", "hi"] }
                """);
        assertEquals(7, cfg.seed);
    }

    @Test
    void unknownLanguageIsRejected() {
        Config.ConfigException e = assertThrows(Config.ConfigException.class,
                () -> Config.parse("{ \"languages\": [\"en\", \"fr\"] }"));
        assertTrue(e.getMessage().contains("fr"));
    }

    @Test
    void englishIsRequired() {
        assertThrows(Config.ConfigException.class,
                () -> Config.parse("{ \"languages\": [\"hi\"] }"));
    }

    @Test
    void nonZeroTemperatureIsRejected() {
        assertThrows(Config.ConfigException.class,
                () -> Config.parse("{ \"output\": { \"temperature\": 0.7 } }"));
    }

    @Test
    void badMockBehaviourIsRejected() {
        assertThrows(Config.ConfigException.class,
                () -> Config.parse("{ \"models\": { \"mock\": { \"behaviour\": \"lazy\" } } }"));
    }

    @Test
    void cloudGuardBlocksUntilConfirmed() {
        Config blocked = Config.parse("{ \"confirmFreeTier\": false }");
        assertThrows(Config.ConfigException.class, () -> CloudGuard.check(blocked, "gemini"));

        Config allowed = Config.parse("{ \"confirmFreeTier\": true }");
        assertDoesNotThrow(() -> CloudGuard.check(allowed, "gemini"));
    }
}
