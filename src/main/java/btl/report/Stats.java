package btl.report;

import btl.core.Label;
import btl.grade.GradedAnswer;
import btl.run.ResultRow;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Numbers for the report. Everything here is plain counting plus one seeded bootstrap. */
public final class Stats {

    private Stats() {
    }

    /** A rate with its counts. rate is NaN when n is 0. */
    public record Rate(int broken, int n) {
        public double rate() {
            return n == 0 ? Double.NaN : (double) broken / n;
        }
    }

    /**
     * The 95% Wilson score range of a rate: {low, high}. It stays between 0 and 1 and is still
     * sensible when nothing went wrong. It treats every answer as separate. Ours are not: the same
     * questions are repeated across languages and models, so the true range is wider.
     */
    public static double[] wilson(Rate r) {
        if (r.n == 0) return new double[]{Double.NaN, Double.NaN};
        double z = 1.959964, n = r.n, p = r.rate();
        double mid = (p + z * z / (2 * n)) / (1 + z * z / n);
        double half = z * Math.sqrt(p * (1 - p) / n + z * z / (4 * n * n)) / (1 + z * z / n);
        return new double[]{r.broken == 0 ? 0 : Math.max(0, mid - half), r.broken == r.n ? 1 : Math.min(1, mid + half)};
    }

    /**
     * The 95% range of rate(b) - rate(a) for two separate groups, from their Wilson ranges
     * (Newcombe's method): {difference, low, high}.
     */
    public static double[] difference(Rate a, Rate b) {
        double[] x = wilson(a), y = wilson(b);
        double pa = a.rate(), pb = b.rate(), diff = pb - pa;
        return new double[]{diff, diff - Math.hypot(pb - y[0], x[1] - pa), diff + Math.hypot(y[1] - pb, pa - x[0])};
    }

    public static boolean scored(GradedAnswer a) {
        return !a.label().isInfrastructure();
    }

    public static boolean broken(GradedAnswer a) {
        return a.label() != Label.CORRECT;
    }

    public static Rate breakRate(List<ResultRow> rows) {
        int b = 0, n = 0;
        for (ResultRow r : rows) {
            for (GradedAnswer a : r.answers()) {
                if (!scored(a)) continue;
                n++;
                if (broken(a)) b++;
            }
        }
        return new Rate(b, n);
    }

    /**
     * Paired break gap of a language against English, on the same documents and questions.
     * Only question pairs scored in BOTH languages count. The confidence interval is a
     * bootstrap over documents (the questions of one document are not independent).
     *
     * @return {gap, ciLow, ciHigh, pairs, docs}; gap NaN if there are no pairs
     */
    public static double[] pairedGap(List<ResultRow> lang, List<ResultRow> english, long seed) {
        Map<String, ResultRow> enByDoc = new LinkedHashMap<>();
        for (ResultRow r : english) enByDoc.put(r.docId(), r);
        List<double[]> perDoc = new ArrayList<>();   // {sum of diffs, pairs}
        int pairs = 0;
        for (ResultRow r : lang) {
            ResultRow e = enByDoc.get(r.docId());
            if (e == null) continue;
            Map<Integer, GradedAnswer> enAns = new LinkedHashMap<>();
            for (GradedAnswer a : e.answers()) enAns.put(a.questionId(), a);
            double sum = 0;
            int n = 0;
            for (GradedAnswer a : r.answers()) {
                GradedAnswer b = enAns.get(a.questionId());
                if (b == null || !scored(a) || !scored(b)) continue;
                sum += (broken(a) ? 1 : 0) - (broken(b) ? 1 : 0);
                n++;
            }
            if (n > 0) {
                perDoc.add(new double[]{sum, n});
                pairs += n;
            }
        }
        if (pairs == 0) return new double[]{Double.NaN, Double.NaN, Double.NaN, 0, 0};
        double gap = gapOf(perDoc);
        Random rnd = new Random(seed);
        int b = 2000;
        double[] boots = new double[b];
        for (int i = 0; i < b; i++) {
            List<double[]> sample = new ArrayList<>();
            for (int k = 0; k < perDoc.size(); k++) sample.add(perDoc.get(rnd.nextInt(perDoc.size())));
            boots[i] = gapOf(sample);
        }
        java.util.Arrays.sort(boots);
        return new double[]{gap, boots[(int) (0.025 * b)], boots[(int) (0.975 * b) - 1], pairs, perDoc.size()};
    }

    private static double gapOf(List<double[]> perDoc) {
        double sum = 0, n = 0;
        for (double[] d : perDoc) {
            sum += d[0];
            n += d[1];
        }
        return sum / n;
    }
}
