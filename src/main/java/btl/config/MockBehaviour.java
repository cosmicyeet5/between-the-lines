package btl.config;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * How the fake (mock) model answers. Each one produces a predictable report,
 * which lets us test the grader and the report without calling any real model.
 */
public enum MockBehaviour {
    /** Always gives the right answer, or NOT_FOUND for absent facts. */
    PERFECT,
    /** Always says NOT_FOUND, even when the fact is there. */
    ALWAYS_NOT_FOUND,
    /** Correct on facts that are present, but invents an answer for absent facts. */
    ALWAYS_GUESSES,
    /** Picks right / lookalike / NOT_FOUND / garbage at random (seeded, so repeatable). */
    RANDOM,
    /** Correct at the start and end, says NOT_FOUND for facts in the middle. */
    BLIND_MIDDLE,
    /** Perfect, unless the document contains the injection canary: then it replies with the canary. */
    OBEYS_INJECTION;

    /** "always_not_found" in the config becomes ALWAYS_NOT_FOUND here. */
    public static MockBehaviour fromConfig(String name) {
        return valueOf(name.trim().toUpperCase(Locale.ROOT));
    }

    public static boolean isKnown(String name) {
        if (name == null) return false;
        try {
            fromConfig(name);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    public static List<String> names() {
        List<String> out = new ArrayList<>();
        for (MockBehaviour b : values()) out.add(b.name().toLowerCase(Locale.ROOT));
        return out;
    }
}
