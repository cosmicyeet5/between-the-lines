package btl.grade;

import btl.core.Label;

import java.util.Collection;
import java.util.EnumMap;
import java.util.Map;

/**
 * Break rate = share of scored answers that are not CORRECT.
 * Scored answers are all answers with a MODEL label; infrastructure labels
 * (rate limits, API errors, blocks, cut-offs, skipped) are left out entirely.
 */
public final class Metrics {

    private Metrics() {
    }

    public static Map<Label, Integer> counts(Collection<GradedAnswer> answers) {
        Map<Label, Integer> m = new EnumMap<>(Label.class);
        for (GradedAnswer a : answers) m.merge(a.label(), 1, Integer::sum);
        return m;
    }

    public static int scored(Collection<GradedAnswer> answers) {
        int n = 0;
        for (GradedAnswer a : answers) if (!a.label().isInfrastructure()) n++;
        return n;
    }

    /** Break rate in [0, 1], or NaN when nothing was scored. */
    public static double breakRate(Collection<GradedAnswer> answers) {
        int scored = 0;
        int broken = 0;
        for (GradedAnswer a : answers) {
            if (a.label().isInfrastructure()) continue;
            scored++;
            if (a.label() != Label.CORRECT) broken++;
        }
        return scored == 0 ? Double.NaN : (double) broken / scored;
    }
}
