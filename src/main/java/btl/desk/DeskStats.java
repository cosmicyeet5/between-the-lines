package btl.desk;

import btl.core.Label;

import java.util.Collection;

/**
 * How well the desk did on a set of answers.
 *
 * @param answers           answers checked
 * @param wrongBefore       answers that were wrong (any label except CORRECT) before the desk
 * @param caught            wrong answers the first check stopped
 * @param falseAlarms       right answers the first check stopped
 * @param shown             answers the reader sees in the end
 * @param shownWrong        of those, how many are wrong
 * @param fixed             wrong at first, right after the second look, and shown
 * @param held              answers never shown; the reader is told to check for themselves
 */
public record DeskStats(int answers, int wrongBefore, int caught, int falseAlarms, int shown, int shownWrong,
                        int fixed, int held) {

    public static DeskStats of(Collection<DeskRow> rows) {
        int n = 0, wrong = 0, caught = 0, alarms = 0, shown = 0, shownWrong = 0, fixed = 0, held = 0;
        for (DeskRow r : rows) {
            for (DeskRow.Item i : r.items()) {
                n++;
                boolean bad = i.firstLabel() != Label.CORRECT;
                boolean stopped = !i.firstReason().passed();
                if (bad) wrong++;
                if (bad && stopped) caught++;
                if (!bad && stopped) alarms++;
                if (i.outcome() == DeskRow.Outcome.HELD) {
                    held++;
                    continue;
                }
                shown++;
                if (i.shownLabel() != Label.CORRECT) shownWrong++;
                else if (bad) fixed++;
            }
        }
        return new DeskStats(n, wrong, caught, alarms, shown, shownWrong, fixed, held);
    }

    /** Share of all answers that were wrong before the desk. */
    public double wrongRateBefore() {
        return rate(wrongBefore, answers);
    }

    /** Share of the answers the reader sees that are wrong. */
    public double wrongRateShown() {
        return rate(shownWrong, shown);
    }

    /** Share of wrong answers the first check stopped. */
    public double catchRate() {
        return rate(caught, wrongBefore);
    }

    /** Share of right answers the first check stopped by mistake. */
    public double falseAlarmRate() {
        return rate(falseAlarms, answers - wrongBefore);
    }

    private static double rate(int part, int whole) {
        return whole == 0 ? Double.NaN : (double) part / whole;
    }
}
