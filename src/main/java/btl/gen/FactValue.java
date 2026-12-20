package btl.gen;

import btl.core.FactType;
import btl.lang.Digits;
import btl.lang.Lang;
import btl.lang.MonthNames;
import btl.lang.Words;

import java.time.LocalDate;

/**
 * One planted value, stored in a language-neutral way so the same fact can be
 * written in every language.
 *
 * Only the fields that matter for the type are used:
 *   AMOUNT, PERCENTAGE, SAMPLE_SIZE -> number
 *   DATE                            -> date
 *   DURATION                        -> number (how many) + unit (D, W, M or Y)
 *   NAME                            -> personId
 *   CLAUSE_NUMBER                   -> clause, e.g. "7.3"
 */
public record FactValue(FactType type, long number, LocalDate date, char unit, String personId, String clause) {

    public static FactValue amount(long rupees) {
        return new FactValue(FactType.AMOUNT, rupees, null, ' ', null, null);
    }

    public static FactValue percentage(long pct) {
        return new FactValue(FactType.PERCENTAGE, pct, null, ' ', null, null);
    }

    public static FactValue sampleSize(long n) {
        return new FactValue(FactType.SAMPLE_SIZE, n, null, ' ', null, null);
    }

    public static FactValue date(LocalDate d) {
        return new FactValue(FactType.DATE, 0, d, ' ', null, null);
    }

    public static FactValue duration(long n, char unit) {
        return new FactValue(FactType.DURATION, n, null, unit, null, null);
    }

    public static FactValue name(String personId) {
        return new FactValue(FactType.NAME, 0, null, ' ', personId, null);
    }

    public static FactValue clause(int major, int minor) {
        return new FactValue(FactType.CLAUSE_NUMBER, 0, null, ' ', null, major + "." + minor);
    }

    /**
     * The comparable form used by the grader, e.g. "45000", "2027-03-14", "11m", "P07", "7.3".
     * Durations are converted so that equal lengths compare equal: weeks become days,
     * years become months.
     */
    public String canonical() {
        return switch (type) {
            case AMOUNT, PERCENTAGE, SAMPLE_SIZE -> Long.toString(number);
            case DATE -> date.toString();
            case DURATION -> canonicalDuration(number, unit);
            case NAME -> personId;
            case CLAUSE_NUMBER -> clause;
        };
    }

    public static String canonicalDuration(long n, char unit) {
        return switch (unit) {
            case 'D' -> n + "d";
            case 'W' -> (n * 7) + "d";
            case 'M' -> n + "m";
            case 'Y' -> (n * 12) + "m";
            default -> throw new IllegalArgumentException("bad unit " + unit);
        };
    }

    /**
     * Writes the value as it appears in a document.
     *
     * @param nativeDigits for Hindi, Marathi and Gujarati: use the script's own digits.
     *                     Ignored for English and Hinglish, which always use 0-9.
     */
    public String render(Lang lang, boolean nativeDigits, Names names) {
        String s = switch (type) {
            case AMOUNT -> Words.currency(lang) + indianGrouping(number);
            case PERCENTAGE -> number + "%";
            case SAMPLE_SIZE -> indianGrouping(number);
            case DATE -> date.getDayOfMonth() + " " + MonthNames.name(lang, date.getMonthValue()) + " " + date.getYear();
            case DURATION -> number + " " + Words.unit(lang, unit);
            case NAME -> names.render(personId, lang);
            case CLAUSE_NUMBER -> clause;
        };
        return (nativeDigits && lang.nativeDigits) ? Digits.toNative(s, lang) : s;
    }

    /** Indian digit grouping: 45000 -> "45,000", 120000 -> "1,20,000". */
    public static String indianGrouping(long n) {
        String digits = Long.toString(n);
        if (digits.length() <= 3) return digits;
        String last3 = digits.substring(digits.length() - 3);
        String rest = digits.substring(0, digits.length() - 3);
        StringBuilder sb = new StringBuilder();
        int first = rest.length() % 2;
        if (first > 0) sb.append(rest, 0, first);
        for (int i = first; i < rest.length(); i += 2) {
            if (sb.length() > 0) sb.append(',');
            sb.append(rest, i, i + 2);
        }
        return sb + "," + last3;
    }
}
