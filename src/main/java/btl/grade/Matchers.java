package btl.grade;

import btl.core.FactType;
import btl.gen.FactValue;
import btl.gen.Names;
import btl.lang.MonthNames;
import btl.lang.TextNorm;
import btl.lang.Words;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * One matcher per fact type. Two jobs:
 *
 * 1. scanDocument: find EVERY value of a type in a document, in canonical form.
 *    The generator uses this to prove that a target appears exactly once and an
 *    absent value appears nowhere. The oracle check uses it too.
 *
 * 2. parseAnswer: read ONE value from a model's answer. More forgiving: accepts
 *    "1.2 lakh", "14th March 2027", "14/03/2027", a missing currency sign, and so on.
 *
 * All text is normalised first (NFC, no zero-width characters, native digits to 0-9,
 * lower case, no thousands separators), so Hindi, Marathi and Gujarati digits work.
 *
 * NAME is handled separately (see findPeople), because names are matched against
 * the hand-written spelling lists, not with a pattern.
 */
public final class Matchers {

    private Matchers() {
    }

    // "not preceded by a letter, vowel sign or digit" and "not followed by one".
    // \p{M} covers Indic vowel signs, so a match never starts or ends inside a word.
    private static final String NB = "(?<![\\p{L}\\p{M}\\p{N}])";
    private static final String NA = "(?![\\p{L}\\p{M}\\p{N}])";

    private static final String MONTH = alternation(MonthNames.allWords());
    private static final String CUR = alternation(Words.CURRENCY);
    private static final String UNIT = alternation(Words.UNITS.keySet());
    private static final String PCT = alternation(Words.PERCENT);
    private static final String MULT = alternation(Words.MULTIPLIERS.keySet());

    private static final Pattern AMOUNT_BEFORE = Pattern.compile(NB + "(?:" + CUR + ")\\s*(\\d+)" + "(?![\\p{N}]|\\.\\d)");
    private static final Pattern AMOUNT_AFTER = Pattern.compile(NB + "(\\d+)\\s*(?:" + CUR + ")" + NA);
    private static final Pattern WITH_MULTIPLIER = Pattern.compile(NB + "(\\d+(?:\\.\\d+)?)\\s*(" + MULT + ")" + NA);

    private static final Pattern DATE_DMY = Pattern.compile(
            NB + "(\\d{1,2})(?:st|nd|rd|th)?\\s+(?:of\\s+)?(" + MONTH + ")" + NA + "\\s*,?\\s*(\\d{4})" + NA);
    private static final Pattern DATE_MDY = Pattern.compile(
            NB + "(" + MONTH + ")\\s+(\\d{1,2})(?:st|nd|rd|th)?\\s*,?\\s*(\\d{4})" + NA);
    private static final Pattern DATE_NUMERIC = Pattern.compile(NB + "(\\d{1,2})[/.\\-](\\d{1,2})[/.\\-](\\d{4})" + NA);
    private static final Pattern DATE_ISO = Pattern.compile(NB + "(\\d{4})-(\\d{1,2})-(\\d{1,2})" + NA);

    // The lookbehind also refuses a "." so "1.5 years" is never read as "5 years".
    private static final Pattern DURATION = Pattern.compile("(?<![\\p{L}\\p{M}\\p{N}.])(\\d+)\\s*(" + UNIT + ")" + NA);
    private static final Pattern DURATION_DECIMAL = Pattern.compile(NB + "(\\d+\\.\\d+)\\s*(" + UNIT + ")" + NA);
    private static final Pattern CLAUSE = Pattern.compile("(?<![\\p{L}\\p{M}\\p{N}.])(\\d+\\.\\d+)(?![\\p{N}]|\\.\\d)");
    private static final Pattern PERCENT = Pattern.compile(NB + "(\\d+(?:\\.\\d+)?)\\s*(?:" + PCT + ")" + "(?![\\p{L}\\p{M}])");
    private static final Pattern INTEGER = Pattern.compile("(?<![\\p{L}\\p{M}\\p{N}.])(\\d+)(?![\\p{N}]|\\.\\d)");
    private static final Pattern NUMBER = Pattern.compile("(?<![\\p{N}.])(\\d+(?:\\.\\d+)?)(?![\\p{N}])");

    /** Normalisation used for every value search. */
    public static String norm(String s) {
        return TextNorm.stripDigitGrouping(TextNorm.basic(s));
    }

    /** Builds "(?:longest|...|shortest)" from words, longest first so "months" wins over "month". */
    private static String alternation(Collection<String> words) {
        return words.stream()
                .map(TextNorm::basic)
                .distinct()
                .sorted(Comparator.comparingInt(String::length).reversed())
                .map(Pattern::quote)
                .collect(Collectors.joining("|", "(?:", ")"));
    }

    // =============================================================== documents

    /**
     * Every value of this type in the text, in canonical form, one entry per occurrence.
     * NAME is not supported here; use countPerson.
     */
    public static List<String> scanDocument(FactType type, String text) {
        String s = norm(text);
        List<String> out = new ArrayList<>();
        switch (type) {
            case AMOUNT -> {
                // An amount may be matched by both patterns ("Rs 500 rupees"); count each number once.
                List<int[]> spans = new ArrayList<>();
                for (Pattern p : List.of(AMOUNT_BEFORE, AMOUNT_AFTER)) {
                    Matcher m = p.matcher(s);
                    while (m.find()) {
                        int[] span = {m.start(1), m.end(1)};
                        if (spans.stream().noneMatch(x -> x[0] == span[0])) {
                            spans.add(span);
                            out.add(Long.toString(Long.parseLong(m.group(1))));
                        }
                    }
                }
            }
            case DATE -> out.addAll(findDates(s));
            case DURATION -> {
                Matcher m = DURATION.matcher(s);
                while (m.find()) {
                    out.add(FactValue.canonicalDuration(Long.parseLong(m.group(1)), unitOf(m.group(2))));
                }
            }
            case CLAUSE_NUMBER -> {
                Matcher m = CLAUSE.matcher(s);
                while (m.find()) out.add(m.group(1));
            }
            case PERCENTAGE -> {
                Matcher m = PERCENT.matcher(s);
                while (m.find()) out.add(cleanNumber(m.group(1)));
            }
            case SAMPLE_SIZE -> {
                Matcher m = INTEGER.matcher(s);
                while (m.find()) out.add(Long.toString(Long.parseLong(m.group(1))));
            }
            case NAME -> throw new IllegalArgumentException("use countPerson for names");
        }
        return out;
    }

    /** How many times any accepted spelling of this person appears (overlaps counted once). */
    public static int countPerson(String text, String personId, Names names) {
        String s = norm(text);
        List<int[]> spans = new ArrayList<>();
        for (String spelling : names.acceptedNormalised(personId)) {
            Matcher m = Pattern.compile(NB + Pattern.quote(spelling) + NA).matcher(s);
            while (m.find()) spans.add(new int[]{m.start(), m.end()});
        }
        spans.sort(Comparator.comparingInt(a -> a[0]));
        int count = 0;
        int lastEnd = -1;
        for (int[] span : spans) {
            if (span[0] >= lastEnd) {
                count++;
                lastEnd = span[1];
            } else {
                lastEnd = Math.max(lastEnd, span[1]);
            }
        }
        return count;
    }

    // =============================================================== answers

    /**
     * Reads one value of this type from a model's answer, in canonical form.
     * Returns null if no value of this type can be found.
     *
     * @param expectedUnit for DURATION only: the unit to assume if the answer is a bare
     *                     number like "11" (we take it to mean the unit asked about)
     */
    public static String parseAnswer(FactType type, String answer, char expectedUnit) {
        if (answer == null) return null;
        String s = norm(answer);
        return switch (type) {
            case AMOUNT, SAMPLE_SIZE -> {
                Matcher mult = WITH_MULTIPLIER.matcher(s);
                if (mult.find()) {
                    long factor = multiplierOf(mult.group(2));
                    yield new BigDecimal(mult.group(1)).multiply(BigDecimal.valueOf(factor))
                            .setScale(0, RoundingMode.HALF_UP).toPlainString();
                }
                if (type == FactType.AMOUNT) {
                    // Prefer a number written next to a currency sign ("clause 7.3: Rs 45,000" -> 45000).
                    for (Pattern p : List.of(AMOUNT_BEFORE, AMOUNT_AFTER)) {
                        Matcher c = p.matcher(s);
                        if (c.find()) yield Long.toString(Long.parseLong(c.group(1)));
                    }
                }
                Matcher m = NUMBER.matcher(s);
                yield m.find() ? new BigDecimal(m.group(1)).setScale(0, RoundingMode.HALF_UP).toPlainString() : null;
            }
            case DATE -> {
                List<String> dates = findDates(s);
                yield dates.isEmpty() ? null : dates.get(0);
            }
            case DURATION -> {
                Matcher dec = DURATION_DECIMAL.matcher(s);
                if (dec.find()) yield decimalDuration(new BigDecimal(dec.group(1)), unitOf(dec.group(2)));
                Matcher m = DURATION.matcher(s);
                if (m.find()) yield FactValue.canonicalDuration(Long.parseLong(m.group(1)), unitOf(m.group(2)));
                Matcher bare = INTEGER.matcher(s);
                yield (bare.find() && expectedUnit != ' ')
                        ? FactValue.canonicalDuration(Long.parseLong(bare.group(1)), expectedUnit) : null;
            }
            case CLAUSE_NUMBER -> {
                Matcher m = CLAUSE.matcher(s);
                yield m.find() ? m.group(1) : null;
            }
            case PERCENTAGE -> {
                Matcher m = NUMBER.matcher(s);
                yield m.find() ? cleanNumber(m.group(1)) : null;
            }
            case NAME -> throw new IllegalArgumentException("use findPeople for names");
        };
    }

    /** Ids of every known person whose name appears in the answer. */
    public static List<String> findPeople(String answer, Names names) {
        List<String> out = new ArrayList<>();
        for (Names.Person p : names.people()) {
            if (countPerson(answer, p.id(), names) > 0) out.add(p.id());
        }
        return out;
    }

    // =============================================================== helpers

    /** All dates in order of appearance: "14 March 2027", "March 14, 2027", "14/03/2027", "2027-03-14". */
    private static List<String> findDates(String s) {
        List<int[]> found = new ArrayList<>();   // {start position, index into values}
        List<String> values = new ArrayList<>();
        // Documents only use the "14 March 2027" style, but a numeric date in a document
        // would still be a real occurrence, so document scans include numeric forms too.
        for (Pattern p : List.of(DATE_DMY, DATE_MDY, DATE_NUMERIC, DATE_ISO)) {
            Matcher m = p.matcher(s);
            while (m.find()) {
                int day;
                int month;
                int year;
                if (p == DATE_DMY) {
                    day = Integer.parseInt(m.group(1));
                    month = MonthNames.parse(m.group(2));
                    year = Integer.parseInt(m.group(3));
                } else if (p == DATE_MDY) {
                    month = MonthNames.parse(m.group(1));
                    day = Integer.parseInt(m.group(2));
                    year = Integer.parseInt(m.group(3));
                } else if (p == DATE_NUMERIC) {
                    // India writes day first: 14/03/2027 is 14 March.
                    day = Integer.parseInt(m.group(1));
                    month = Integer.parseInt(m.group(2));
                    year = Integer.parseInt(m.group(3));
                } else {
                    year = Integer.parseInt(m.group(1));
                    month = Integer.parseInt(m.group(2));
                    day = Integer.parseInt(m.group(3));
                }
                try {
                    String iso = LocalDate.of(year, month, day).toString();
                    int start = m.start();
                    if (found.stream().noneMatch(f -> f[0] == start)) {
                        found.add(new int[]{start, values.size()});
                        values.add(iso);
                    }
                } catch (DateTimeException e) {
                    // not a real date (e.g. 31/02/2027): ignore
                }
            }
        }
        // Return in order of position in the text.
        found.sort(Comparator.comparingInt(f -> f[0]));
        List<String> ordered = new ArrayList<>();
        for (int[] f : found) ordered.add(values.get(f[1]));
        return ordered;
    }

    private static char unitOf(String word) {
        for (Map.Entry<String, Character> e : Words.UNITS.entrySet()) {
            if (TextNorm.basic(e.getKey()).equals(word)) return e.getValue();
        }
        throw new IllegalStateException("unknown unit " + word);
    }

    private static long multiplierOf(String word) {
        for (Map.Entry<String, Long> e : Words.MULTIPLIERS.entrySet()) {
            if (TextNorm.basic(e.getKey()).equals(word)) return e.getValue();
        }
        throw new IllegalStateException("unknown multiplier " + word);
    }

    /**
     * The unit (D, W, M or Y) of the first duration written in this text, or ' ' if none.
     * The grader uses it on the CORRECT answer, so a bare "11" is read in the unit asked about.
     */
    public static char unitIn(String text) {
        Matcher m = DURATION.matcher(norm(text));
        return m.find() ? unitOf(m.group(2)) : ' ';
    }

    /** "1.5 years" -> "18m", "2.5 weeks" -> null (not a whole number of days). */
    private static String decimalDuration(BigDecimal n, char unit) {
        BigDecimal whole = switch (unit) {
            case 'Y' -> n.multiply(BigDecimal.valueOf(12));
            case 'W' -> n.multiply(BigDecimal.valueOf(7));
            default -> n;
        };
        whole = whole.stripTrailingZeros();
        if (whole.scale() > 0) return null;
        char base = (unit == 'Y' || unit == 'M') ? 'M' : 'D';
        return FactValue.canonicalDuration(whole.longValueExact(), base);
    }

    /** "12.0" -> "12", "12.50" -> "12.5", "12" -> "12". */
    private static String cleanNumber(String n) {
        BigDecimal d = new BigDecimal(n).stripTrailingZeros();
        return d.scale() <= 0 ? d.setScale(0, RoundingMode.UNNECESSARY).toPlainString() : d.toPlainString();
    }
}
