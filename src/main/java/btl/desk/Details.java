package btl.desk;

import btl.lang.TextNorm;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Compares the details that change what a sentence says: numbers with their units, periods and signs,
 * dates, names, and "not". Used by {@link FactCheckDesk}; assets/desk.js holds the same steps in the
 * same order.
 *
 * Everything here looks for a definite conflict. If one side leaves a detail out (a bare "3", no
 * currency, no period), that is not a conflict.
 */
final class Details {

    private Details() {
    }

    // ================================================================ reading

    /** A piece of text: 'n' number, 'w' word, 's' sign, 'x' part of a code such as "3b" or "q3". */
    private static final class Token {
        char type;
        final String text;
        final int start;
        final int end;

        Token(char type, String text, int start, int end) {
            this.type = type;
            this.text = text;
            this.start = start;
            this.end = end;
        }
    }

    /** One number and what is written around it. */
    static final class Num {
        String text;            // digits as written, or null for a number word
        double raw;             // before "lakh"
        double value;           // after "lakh"; NaN for "1.2.3"
        boolean scaled;         // had a "lakh"
        String measure;         // "TIME:M", "MONEY:INR" ... or null
        String rate;            // "M" for "per month", or null
        int month;              // 1 to 12 for a day or year next to a month name, or 0
        boolean minus;
        boolean denied;         // "is not Rs 900"
        int from;               // first and last token, unit included
        int to;

        boolean isTime() {
            return measure != null && measure.startsWith("TIME:");
        }
    }

    /** A text with its numbers read. */
    static final class Read {
        final List<Token> tokens = new ArrayList<>();
        final List<Num> nums = new ArrayList<>();
        final Map<Integer, String> rates = new TreeMap<>();   // token to period, for the whole text
        boolean less;           // "fell", "कमी"
        boolean not;

        /** Numbers that have to be right. A bare "three" or "two people" may be plain text, and "ek" is also "a". */
        List<Num> required() {
            List<Num> out = new ArrayList<>();
            for (Num n : nums) {
                boolean unit = n.measure != null && !n.measure.startsWith("COUNT:");
                if (n.text != null || unit || n.scaled) out.add(n);
            }
            List<Num> sure = new ArrayList<>();
            for (Num n : out) if (n.text != null || n.value != 1) sure.add(n);
            return sure.isEmpty() ? out : sure;
        }

        /**
         * The period written with a number, or else those named before it: "the monthly rent is Rs 500".
         * A loose period after it is about something else: "Rs 500, revised every year".
         */
        private Set<String> ratesOf(Num n) {
            if (n.rate != null) return Set.of(n.rate);
            Set<String> out = new HashSet<>();
            rates.forEach((token, rate) -> {
                if (token < n.from) out.add(rate);
            });
            return out;
        }

        private Token at(int i) {
            return i >= 0 && i < tokens.size() ? tokens.get(i) : null;
        }

        private String text(int i) {
            Token t = at(i);
            return t == null ? "" : t.text;
        }

        private boolean glued(int i) {
            return i > 0 && i < tokens.size() && tokens.get(i - 1).end == tokens.get(i).start;
        }

        private boolean isDigits(int i) {
            Token t = at(i);
            return t != null && t.type == 'n';
        }

        private boolean in(Set<String> words, int i) {
            Token t = at(i);
            return t != null && t.type != 'x' && words.contains(t.text);
        }
    }

    private static final Pattern GROUPED = Pattern.compile("^[0-9]{1,3}(?:[,\u066C][0-9]{2,3})*[,\u066C][0-9]{3}(?![0-9])");
    private static final Set<String> ORDINAL = Set.of("st", "nd", "rd", "th");
    private static final Set<String> DASH = Set.of("-", "\u2212", "\u2013");

    static Read read(String text) {
        Read r = new Read();
        scan(TextNorm.basic(text), r);
        markCodes(r);
        findNumbers(r);
        measures(r);
        ranges(r);
        months(r);
        for (int i = 0; i < r.tokens.size(); i++) {
            String rate = rateAt(r, i, false);
            if (rate != null) r.rates.put(i, rate);
            if (r.in(DeskWords.LESS, i)) r.less = true;
            if (r.in(DeskWords.NOT, i) || r.text(i).equals("t") && r.text(i - 2).endsWith("n")) r.not = true;
        }
        for (Num n : r.nums) n.denied = denied(r, n);
        return r;
    }

    private static boolean digit(int c) {
        return c >= '0' && c <= '9';
    }

    /** Letters, vowel signs, and digits of other scripts. */
    private static boolean wordChar(int c) {
        if (digit(c)) return false;
        int t = Character.getType(c);
        return Character.isLetter(c) || t == Character.NON_SPACING_MARK || t == Character.COMBINING_SPACING_MARK
                || t == Character.ENCLOSING_MARK || t == Character.DECIMAL_DIGIT_NUMBER || t == Character.LETTER_NUMBER
                || t == Character.OTHER_NUMBER;
    }

    private static void scan(String s, Read r) {
        int i = 0;
        while (i < s.length()) {
            int c = s.codePointAt(i);
            int start = i;
            if (c == ' ') {
                i++;
            } else if (digit(c)) {
                Matcher m = GROUPED.matcher(s.substring(i));
                if (m.find()) i += m.end();
                else while (i < s.length() && digit(s.charAt(i))) i++;
                while (i + 1 < s.length() && s.charAt(i) == '.' && digit(s.charAt(i + 1))) {
                    i++;
                    while (i < s.length() && digit(s.charAt(i))) i++;
                }
                r.tokens.add(new Token('n', s.substring(start, i).replaceAll("[,\u066C]", ""), start, i));
            } else if (wordChar(c)) {
                while (i < s.length() && wordChar(s.codePointAt(i))) i += Character.charCount(s.codePointAt(i));
                r.tokens.add(new Token('w', s.substring(start, i), start, i));
            } else {
                i += Character.charCount(c);
                r.tokens.add(new Token('s', s.substring(start, i), start, i));
            }
        }
    }

    /** "5th" is 5 and "rs500" is 500 rupees, but the 3 in "3b" and "q3" is not a number. */
    private static void markCodes(Read r) {
        for (int i = 0; i < r.tokens.size(); i++) {
            if (!r.isDigits(i)) continue;
            if (r.glued(i + 1) && r.at(i + 1).type == 'w') {
                String w = r.text(i + 1);
                if (ORDINAL.contains(w)) {
                    r.tokens.remove(i + 1);
                    // Keep the positions touching, so "5th" and "5" look the same from here on.
                } else if (!DeskWords.MEASURES.containsKey(w) && !DeskWords.MULTIPLIERS.containsKey(w)
                        && !DeskWords.MONTHS.containsKey(w)) {
                    r.at(i).type = 'x';
                }
            }
            if (r.glued(i) && r.at(i - 1).type == 'w' && !DeskWords.MEASURES.containsKey(r.text(i - 1))
                    && !DeskWords.MONTHS.containsKey(r.text(i - 1))) {
                r.at(i).type = 'x';
            }
        }
    }

    // ---------------------------------------------------------------- values

    private static void findNumbers(Read r) {
        int i = 0;
        while (i < r.tokens.size()) {
            int next = numericDate(r, i);
            if (next == i) next = number(r, i);
            i = next == i ? i + 1 : next;
        }
    }

    /** 14/03/2027, 14-03-2027, 14.03.2027 and 2027-03-14. India writes the day first. */
    private static int numericDate(Read r, int i) {
        if (!r.isDigits(i)) return i;
        String[] p = r.text(i).split("\\.");
        int next = i + 1;
        if (p.length != 3) {
            if (p.length != 1 || !r.isDigits(i + 2) || !r.isDigits(i + 4) || !r.text(i + 1).equals(r.text(i + 3))
                    || !r.text(i + 1).equals("/") && !r.text(i + 1).equals("-")) return i;
            for (int k = 1; k <= 4; k++) if (!r.glued(i + k)) return i;
            p = new String[]{p[0], r.text(i + 2), r.text(i + 4)};
            next = i + 5;
        }
        boolean yearFirst = p[0].length() == 4 && p[1].length() <= 2 && p[2].length() <= 2;
        if (!yearFirst && !(p[0].length() <= 2 && p[1].length() <= 2 && p[2].length() == 4)) return i;
        String day = yearFirst ? p[2] : p[0];
        String year = yearFirst ? p[0] : p[2];
        String month = p[1];
        if (Integer.parseInt(month) > 12 && Integer.parseInt(day) <= 12) {
            String t = day;
            day = month;
            month = t;
        }
        int m = Integer.parseInt(month);
        int d = Integer.parseInt(day);
        if (m < 1 || m > 12 || d < 1 || d > 31) return i;
        for (String s : new String[]{day, year}) {
            Num n = new Num();
            n.text = s;
            n.raw = n.value = Double.parseDouble(s);
            n.month = m;
            n.from = i;
            n.to = next - 1;
            r.nums.add(n);
        }
        return next;
    }

    private static Double wordValue(Read r, int i) {
        Token t = r.at(i);
        return t != null && t.type == 'w' ? DeskWords.NUMBER_WORDS.get(t.text) : null;
    }

    /** Reads "3", "three", "twenty-five", "2 lakh", "1 lakh 20 thousand", "three (3)" from token i. */
    private static int number(Read r, int i) {
        double[] first = simple(r, i);
        if (first == null) return i;
        Num n = new Num();
        n.text = r.isDigits(i) ? r.text(i) : null;
        n.raw = n.value = first[0];
        int j = (int) first[1];
        double last = 0;
        while (multiplier(r, j) > 0) {
            last = multiplier(r, j);
            n.value *= last;
            n.scaled = true;
            j++;
        }
        while (n.scaled) {
            int k = r.text(j).equals("and") ? j + 1 : j;
            double[] more = simple(r, k);
            if (more == null) break;
            double by = multiplier(r, (int) more[1]);
            if (by > 0 && by < last) {
                n.value += more[0] * by;
                last = by;
                j = (int) more[1] + 1;
            } else {
                if (last == 100 && n.text == null && !r.isDigits(k) && more[0] < 100) {
                    n.value += more[0];
                    j = (int) more[1];
                }
                break;
            }
        }
        if (r.text(j).equals("(") && r.text(j + 2).equals(")")) {
            double[] again = simple(r, j + 1);
            if (again != null && again[1] == j + 2 && again[0] == n.value) {
                if (n.text == null && r.isDigits(j + 1)) n.text = r.text(j + 1);
                j += 3;
            }
        }
        n.from = i;
        n.to = j - 1;
        r.nums.add(n);
        return j;
    }

    /** {value, next token} of one number without "lakh", or null. */
    private static double[] simple(Read r, int i) {
        if (r.isDigits(i)) {
            boolean plain = r.text(i).indexOf('.') == r.text(i).lastIndexOf('.');
            return new double[]{plain ? Double.parseDouble(r.text(i)) : Double.NaN, i + 1};
        }
        Double v = wordValue(r, i);
        if (v == null) return null;
        int j = i + 1;
        if (v >= 20 && v <= 90 && v % 10 == 0) {
            int k = r.text(j).equals("-") ? j + 1 : j;
            Double ones = wordValue(r, k);
            if (ones != null && ones >= 1 && ones <= 9 && ones % 1 == 0) return new double[]{v + ones, k + 1};
        }
        return new double[]{v, j};
    }

    private static double multiplier(Read r, int i) {
        Token t = r.at(i);
        if (t == null || t.type != 'w' || t.text.equals("k") && !r.glued(i)) return 0;
        return DeskWords.MULTIPLIERS.getOrDefault(t.text, 0.0);
    }

    // ---------------------------------------------------------------- units

    private static void measures(Read r) {
        int claimed = -1;       // the unit of the number before belongs to that number
        for (Num n : r.nums) {
            if (n.month > 0) continue;
            int p = n.from - 1;
            if (DASH.contains(r.text(p)) && r.glued(n.from) && !r.isDigits(p - 1)
                    && (!r.glued(p) || money(r, p - 1) != null)) {
                n.minus = true;
                p--;
            } else if (r.in(DeskWords.MINUS, p)) {
                n.minus = true;
                p--;
            }
            if (r.text(p).equals(".") && money(r, p - 1) != null) p--;
            if (p > claimed && money(r, p) != null) {
                n.measure = money(r, p);
                n.from = p;
                if (DASH.contains(r.text(p - 1)) && r.glued(p) && !r.glued(p - 1) && !r.isDigits(p - 2)) n.minus = true;
            }
            int k = n.to + 1;
            if (DASH.contains(r.text(k)) && measureAt(r, k + 1) != null) k++;
            int skip = k;
            while (skip < k + 2 && r.in(DeskWords.BETWEEN, skip)) skip++;
            if (skip > k && measureAt(r, skip) != null) k = skip;
            String[] m = measureAt(r, k);
            if (m != null && (n.measure == null || m[0].startsWith("MONEY:"))) {
                if (n.measure == null) n.measure = m[0];
                n.to = Integer.parseInt(m[1]) - 1;
                claimed = n.to;
            }
            k = n.to + 1;
            if (r.text(k).equals("/") && r.text(k + 1).equals("-")) k += 2;
            String rate = rateAt(r, k, true);
            if (rate == null && (r.text(k).equals("(") || r.text(k).equals(","))) rate = rateAt(r, ++k, false);
            else if (rate == null && n.measure != null && !n.isTime()) {
                boolean money = n.measure.startsWith("MONEY:");
                String t = r.text(k);
                String dotted = t + r.text(k + 1) + r.text(k + 2);
                if (timeUnit(r, k) != null) rate = timeUnit(r, k);
                else if (t.equals("pa") || dotted.equals("p.a")) rate = "Y";
                else if (money && (t.equals("pm") || dotted.equals("p.m"))) rate = "M";
            }
            if (rate != null) n.rate = rate;
        }
    }

    private static String money(Read r, int i) {
        Token t = r.at(i);
        String m = t == null || t.type == 'x' ? null : DeskWords.MEASURES.get(t.text);
        return m != null && m.startsWith("MONEY:") ? m : null;
    }

    private static String timeUnit(Read r, int i) {
        Token t = r.at(i);
        String m = t == null || t.type != 'w' ? null : DeskWords.MEASURES.get(t.text);
        return m != null && m.startsWith("TIME:") ? m.substring(5) : null;
    }

    /** {measure, next token} of the unit written at token i, or null. */
    private static String[] measureAt(Read r, int i) {
        Token t = r.at(i);
        if (t == null || t.type == 'x' || t.type == 'n') return null;
        if (t.text.equals("basis") && r.in(DeskWords.POINT, i + 1)) return new String[]{"PERCENT:BP", "" + (i + 2)};
        if (DeskWords.PERCENTAGE.contains(t.text)) {
            return r.in(DeskWords.POINT, i + 1) ? new String[]{"PERCENT:PP", "" + (i + 2)} : null;
        }
        if (DeskWords.SQUARE.contains(t.text)) {
            int k = r.text(i + 1).equals(".") ? i + 2 : i + 1;
            String of = DeskWords.MEASURES.get(r.text(k));
            return of != null && of.startsWith("LENGTH:") ? new String[]{"AREA:" + of.substring(7), "" + (k + 1)} : null;
        }
        boolean perCent = t.text.equals("per") && r.text(i + 1).equals("cent");
        String m = perCent ? "PERCENT:PCT" : DeskWords.MEASURES.get(t.text);
        if (m == null) return null;
        int next = perCent ? i + 2 : i + 1;
        if (m.equals("PERCENT:PCT") && r.in(DeskWords.POINT, next)) return new String[]{"PERCENT:PP", "" + (next + 1)};
        return new String[]{m, "" + next};
    }

    /** "per month", "/month", "हर महीने", "monthly" at token i. "a month" counts only straight after a number. */
    private static String rateAt(Read r, int i, boolean afterNumber) {
        Token t = r.at(i);
        if (t == null || t.type == 'x' || t.type == 'n') return null;
        if (t.text.equals("/") || DeskWords.EACH.contains(t.text)
                || afterNumber && DeskWords.EACH_AFTER.contains(t.text)) {
            return timeUnit(r, i + 1);
        }
        String rate = DeskWords.RATES.get(t.text);
        int before = r.text(i - 1).equals("-") ? i - 2 : i - 1;
        return rate == null || r.in(DeskWords.HALF, before) ? null : rate;
    }

    /** In "10 to 15 days" the 10 is days too, and in "Rs 10 to 15" the 15 is rupees. */
    private static void ranges(Read r) {
        for (int i = 0; i + 1 < r.nums.size(); i++) {
            Num a = r.nums.get(i);
            Num b = r.nums.get(i + 1);
            if (b.from != a.to + 2 || a.month > 0 || b.month > 0) continue;
            boolean dash = DASH.contains(r.text(a.to + 1));
            if (!dash && !r.in(DeskWords.RANGE, a.to + 1)) continue;
            if (a.measure == null && b.measure != null) a.measure = b.measure;
            else if (b.measure == null && a.measure != null) b.measure = a.measure;
        }
    }

    // ---------------------------------------------------------------- dates and denials

    private static void months(Read r) {
        for (int i = 0; i < r.tokens.size(); i++) {
            Token t = r.at(i);
            Integer month = t.type == 'w' ? DeskWords.MONTHS.get(t.text) : null;
            if (month == null) continue;
            int left = r.text(i - 1).equals("of") || r.text(i - 1).equals("-") ? i - 2 : i - 1;
            Num day = numAt(r, left);
            if (day != null && isDay(day)) day.month = month;
            int right = r.text(i + 1).equals("-") || r.text(i + 1).equals(",") ? i + 2 : i + 1;
            Num after = numAt(r, right);
            if (after != null && isDay(after) && day == null) {
                after.month = month;
                after = numAt(r, r.text(right + 1).equals(",") ? right + 2 : right + 1);
            }
            if (after != null && isYear(after)) after.month = month;
        }
    }

    private static Num numAt(Read r, int token) {
        for (Num n : r.nums) if (n.from == token && n.to == token) return n;
        return null;
    }

    private static boolean isDay(Num n) {
        return n.text != null && n.text.indexOf('.') < 0 && n.value >= 1 && n.value <= 31;
    }

    private static boolean isYear(Num n) {
        return n.text != null && n.text.length() == 4 && n.text.indexOf('.') < 0;
    }

    /** "is not Rs 900", "₹900 नहीं है". Not "₹900 नहीं देने पर", which is about not paying it. */
    private static boolean denied(Read r, Num n) {
        if (r.text(n.from - 1).equals("not") || r.text(n.from - 1).equals("t") && r.text(n.from - 3).endsWith("n")) return true;
        if (!r.in(DeskWords.NOT, n.to + 1)) return false;
        Token next = r.at(n.to + 2);
        return next == null || next.type == 's' || r.in(DeskWords.IS, n.to + 2);
    }

    // ================================================================ comparing numbers

    /** True if every number in a is in b, and nothing written around it disagrees. */
    static boolean numbersAgree(Read a, Read b) {
        for (Num n : a.required()) if (!isIn(n, a, b)) return false;
        return true;
    }

    /** True if a claims an amount, a length of time, a date ... that is in none of the other texts. */
    static boolean inventsFigure(Read a, List<Read> others) {
        for (Num n : a.required()) {
            if (n.measure == null && n.month == 0) continue;
            boolean found = false;
            for (Read o : others) if (isIn(n, a, o)) found = true;
            if (!found) return true;
        }
        return false;
    }

    private static boolean isIn(Num n, Read a, Read b) {
        for (Num m : b.nums) if (sameNumber(n, m) && !conflict(n, a, m, b)) return true;
        return false;
    }

    static boolean near(double a, double b) {
        return Math.abs(a - b) <= 1e-9 * Math.max(1, Math.max(Math.abs(a), Math.abs(b)));
    }

    private static boolean sameNumber(Num a, Num b) {
        if (Double.isNaN(a.value) || Double.isNaN(b.value)) return a.text != null && a.text.equals(b.text);
        if (sameTime(a, b)) return true;
        // 7.1 and 7.10 are the same amount but not the same clause.
        if (a.measure == null && b.measure == null && a.text != null && b.text != null && !a.scaled && !b.scaled) {
            return a.text.replaceFirst("^0+(?=[0-9])", "").equals(b.text.replaceFirst("^0+(?=[0-9])", ""));
        }
        return near(a.value, b.value) || a.measure == null && !a.scaled && near(a.raw, b.raw);
    }

    /** 1 year is 12 months and 2 weeks are 14 days, but a month is not a fixed number of days. */
    private static boolean sameTime(Num a, Num b) {
        if (!a.isTime() || !b.isTime()) return false;
        boolean aLong = a.measure.equals("TIME:M") || a.measure.equals("TIME:Y");
        boolean bLong = b.measure.equals("TIME:M") || b.measure.equals("TIME:Y");
        return aLong == bLong && near(a.value * unitLength(a.measure), b.value * unitLength(b.measure));
    }

    private static double unitLength(String measure) {
        return switch (measure) {
            case "TIME:Y" -> 12;
            case "TIME:W" -> 7 * 24 * 60;
            case "TIME:D" -> 24 * 60;
            case "TIME:H" -> 60;
            default -> 1;
        };
    }

    private static boolean conflict(Num a, Read inA, Num b, Read inB) {
        if (a.measure != null && b.measure != null && !a.measure.equals(b.measure) && !sameTime(a, b)) return true;
        if (a.month > 0 && b.month > 0 && a.month != b.month) return true;
        if (a.minus != b.minus && !(a.minus ? inB : inA).less) return true;
        if (b.denied && !inA.not || a.denied && !inB.not) return true;
        if (a.isTime() || a.month > 0) return false;
        Set<String> rates = inA.ratesOf(a);
        Set<String> others = inB.ratesOf(b);
        if (rates.isEmpty() || others.isEmpty()) return false;
        for (String x : rates) if (others.contains(x)) return false;
        return true;
    }

    // ================================================================ rewordings

    /**
     * True if the answer is in the sentence once numbers are read as values ("three months" is "3 months")
     * and titles and small spelling differences are left out. Without a number, every word must be there.
     */
    static boolean containsReworded(Read answer, String answerText, Read sentence, String sentenceText) {
        Set<String> there = new HashSet<>(words(sentenceText));
        for (Token t : answer.tokens) if (t.type == 'x') return false;
        if (!answer.required().isEmpty()) return numbersAgree(answer, sentence);
        boolean any = false;
        for (String w : words(answerText)) {
            if (FactCheckDesk.SMALL_WORDS.contains(w) || DeskWords.TITLES.contains(w)) continue;
            any = true;
            Double v = DeskWords.NUMBER_WORDS.get(w);
            boolean number = false;
            if (v != null) for (Num n : sentence.nums) if (near(n.value, v)) number = true;
            if (!number && !hasSimilar(there, w)) return false;
        }
        return any;
    }

    private static List<String> words(String text) {
        String t = TextNorm.forQuote(text);
        return t.isEmpty() ? List.of() : Arrays.asList(t.split(" "));
    }

    // ================================================================ names

    /**
     * True if the answer puts another name where the sentence has one: "Arjun Kumar Rao" for "Arjun Kumar Shah".
     * A shorter name ("Arjun Shah") or an added role ("Landlord Arjun Kumar Shah") is no conflict.
     */
    static boolean nameDiffers(String answer, String sentence, String question) {
        boolean capitals = answer.codePoints().anyMatch(c -> Character.getType(c) == Character.UPPERCASE_LETTER);
        return capitals ? capitalNameDiffers(answer, sentence, question) : askedNameDiffers(answer, sentence, question);
    }

    private static boolean capitalNameDiffers(String answer, String sentence, String question) {
        List<List<String>> there = names(sentence);
        Set<String> asked = new HashSet<>();
        for (String w : rawWords(question)) if (!capital(w)) asked.add(TextNorm.basic(w));
        for (List<String> run : names(answer)) {
            List<String> name = new ArrayList<>();
            for (String w : run) if (!asked.contains(w)) name.add(w);
            if (name.size() < 2) continue;
            boolean shared = false;
            boolean fits = false;
            for (List<String> other : there) {
                int inOther = 0;
                int inName = 0;
                for (String w : name) if (hasSimilar(other, w)) inOther++;
                for (String w : other) if (hasSimilar(name, w)) inName++;
                if (inOther > 0) shared = true;
                if (inOther == name.size() || inOther > 0 && inName == other.size()) fits = true;
            }
            if (shared && !fits) return true;
        }
        return false;
    }

    /** Hindi has no capitals, so there this only runs when the question asks for a person, on short answers. */
    private static boolean askedNameDiffers(String answer, String sentence, String question) {
        Set<String> asked = new HashSet<>(words(question));
        boolean person = false;
        for (String w : asked) if (FactCheckDesk.WHO.contains(w) || DeskWords.ASKS_NAME.contains(w)) person = true;
        if (!person) return false;
        List<String> a = withoutTitles(answer);
        List<String> s = withoutTitles(sentence);
        int names = 0;
        for (String w : a) if (couldBeName(w, asked)) names++;
        if (names > 4) return false;
        for (int i = 0; i < a.size(); i++) {
            if (!couldBeName(a.get(i), asked) || hasSimilar(s, a.get(i))) continue;
            for (int side = -1; side <= 1; side += 2) {
                if (i + side < 0 || i + side >= a.size() || !couldBeName(a.get(i + side), asked)) continue;
                // The neighbour is in the sentence. What does the sentence have in this word's place?
                for (int p = 0; p < s.size(); p++) {
                    int neighbour = p + side;
                    if (neighbour < 0 || neighbour >= s.size()) continue;
                    if (similar(s.get(neighbour), a.get(i + side)) && couldBeName(s.get(p), asked)
                            && !hasSimilar(a, s.get(p))) return true;
                }
            }
        }
        return false;
    }

    private static boolean couldBeName(String w, Set<String> asked) {
        return !FactCheckDesk.SMALL_WORDS.contains(w) && !DeskWords.NOT.contains(w) && !asked.contains(w) && !digit(w.charAt(0));
    }

    private static List<String> withoutTitles(String text) {
        List<String> out = new ArrayList<>();
        for (String w : words(text)) if (!DeskWords.TITLES.contains(w)) out.add(w);
        return out;
    }

    private static boolean capital(String w) {
        return Character.getType(w.codePointAt(0)) == Character.UPPERCASE_LETTER;
    }

    private static List<String> rawWords(String text) {
        List<String> out = new ArrayList<>();
        String s = Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFC);
        int i = 0;
        while (i < s.length()) {
            int start = i;
            while (i < s.length() && wordChar(s.codePointAt(i))) i += Character.charCount(s.codePointAt(i));
            if (i > start) out.add(s.substring(start, i));
            else i += Character.charCount(s.codePointAt(i));
        }
        return out;
    }

    /** Runs of capitalised words, lower-cased, without titles, months and units. */
    private static List<List<String>> names(String text) {
        List<List<String>> out = new ArrayList<>();
        List<String> run = new ArrayList<>();
        String s = Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFC);
        String last = "";
        int i = 0;
        while (i < s.length()) {
            int c = s.codePointAt(i);
            int start = i;
            if (wordChar(c)) {
                while (i < s.length() && wordChar(s.codePointAt(i))) i += Character.charCount(s.codePointAt(i));
                String raw = s.substring(start, i);
                last = TextNorm.basic(raw);
                if (DeskWords.TITLES.contains(last)) continue;
                boolean name = capital(raw) && !FactCheckDesk.SMALL_WORDS.contains(last) && !DeskWords.MONTHS.containsKey(last)
                        && !DeskWords.MEASURES.containsKey(last) && !DeskWords.RATES.containsKey(last);
                if (name) run.add(last);
                else run = close(run, out);
            } else {
                i += Character.charCount(c);
                boolean initial = c == '.' && (last.length() == 1 || DeskWords.TITLES.contains(last));
                if (" \t\r\n\u00A0\u202F-'\u2019".indexOf(c) < 0 && !initial) run = close(run, out);
            }
        }
        close(run, out);
        return out;
    }

    private static List<String> close(List<String> run, List<List<String>> out) {
        if (!run.isEmpty()) out.add(run);
        return new ArrayList<>();
    }

    private static boolean hasSimilar(Iterable<String> words, String w) {
        for (String x : words) if (similar(x, w)) return true;
        return false;
    }

    /** Same word up to spelling ("Karthik", "Kartik"), an initial, or a plural ending. */
    static boolean similar(String a, String b) {
        if (a.equals(b) || spelling(a).equals(spelling(b))) return true;
        if (a.length() == 1 || b.length() == 1) return !digit(a.charAt(0)) && a.charAt(0) == b.charAt(0);
        String longer = a.length() > b.length() ? a : b;
        String shorter = longer.equals(a) ? b : a;
        if (shorter.length() < 3 || digit(a.charAt(0)) || !longer.startsWith(shorter)) return false;
        return DeskWords.ENDINGS.contains(longer.substring(shorter.length()));
    }

    /** One spelling for sounds that are written in several ways in Latin letters, and for long and short vowels in Hindi. */
    private static String spelling(String w) {
        String t = w.replace("ee", "i").replace("oo", "u").replace("w", "v")
                .replace("\u093C", "").replace('\u0901', '\u0902').replace('\u0940', '\u093F').replace('\u0942', '\u0941');
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            char before = out.length() == 0 ? ' ' : out.charAt(out.length() - 1);
            boolean letter = c >= 'a' && c <= 'z';
            if (letter && c == before) continue;
            if (c == 'h' && before >= 'b' && before <= 'z' && "aeiouh".indexOf(before) < 0) continue;
            out.append(c);
        }
        return out.toString();
    }

    // ================================================================ "not"

    /** Where a text sits in a longer one. Words that turn a sentence around are compared separately. */
    record Place(int from, int to, boolean sameInside, boolean sameEnds, double changed, int words) {
    }

    private static boolean isNot(List<String> w, int i) {
        if (w.get(i).equals("no")) return i + 1 >= w.size() || !digit(w.get(i + 1).charAt(0));   // "Flat No. 5"
        return DeskWords.NOT.contains(w.get(i)) || w.get(i).equals("t") && i > 0 && w.get(i - 1).endsWith("n");
    }

    /**
     * Finds the closest run of words (fewest words changed, left out or added), then checks that both have the
     * same number of "not" words in between. from and to are positions in the longer text, to not included.
     */
    static Place place(List<String> part, List<String> whole) {
        List<Integer> p = new ArrayList<>();
        List<Integer> w = new ArrayList<>();
        for (int i = 0; i < part.size(); i++) if (!isNot(part, i)) p.add(i);
        for (int i = 0; i < whole.size(); i++) if (!isNot(whole, i)) w.add(i);
        if (p.isEmpty() || w.isEmpty()) return null;
        int[] cost = new int[w.size() + 1];
        int[] start = new int[w.size() + 1];
        for (int j = 0; j <= w.size(); j++) start[j] = j;
        for (int i = 1; i <= p.size(); i++) {
            int[] c = new int[w.size() + 1];
            int[] s = new int[w.size() + 1];
            c[0] = i;
            for (int j = 1; j <= w.size(); j++) {
                c[j] = cost[j - 1] + (part.get(p.get(i - 1)).equals(whole.get(w.get(j - 1))) ? 0 : 1);
                s[j] = start[j - 1];
                if (cost[j] + 1 < c[j] || cost[j] + 1 == c[j] && start[j] > s[j]) {
                    c[j] = cost[j] + 1;
                    s[j] = start[j];
                }
                if (c[j - 1] + 1 < c[j] || c[j - 1] + 1 == c[j] && s[j - 1] > s[j]) {
                    c[j] = c[j - 1] + 1;
                    s[j] = s[j - 1];
                }
            }
            cost = c;
            start = s;
        }
        int end = 0;
        for (int j = 1; j <= w.size(); j++) if (cost[j] < cost[end]) end = j;
        if (start[end] >= end) return null;
        int from = w.get(start[end]);
        int to = w.get(end - 1) + 1;
        int first = p.get(0);
        int last = p.get(p.size() - 1);
        // A quote may stop before a "not" that follows it, but it may not add one or lose one in the middle.
        boolean ends = first <= edge(whole, from - 1, -1) && part.size() - 1 - last <= edge(whole, to, 1);
        return new Place(from, to, nots(part, first, last) == nots(whole, from, to - 1), ends, (double) cost[end] / p.size(), p.size());
    }

    private static int nots(List<String> w, int from, int to) {
        int n = 0;
        for (int i = from; i <= to; i++) if (isNot(w, i)) n++;
        return n;
    }

    private static int edge(List<String> w, int i, int step) {
        int n = 0;
        while (i >= 0 && i < w.size() && isNot(w, i)) {
            n++;
            i += step;
        }
        return n;
    }

    /**
     * True if the answer repeats the sentence nearly word for word, but with a "not" more or less in the middle.
     * The ends do not count: "No, the tenant shall not keep pets" is a fair answer.
     */
    static boolean notDiffers(String answer, String sentence) {
        Place p = place(words(answer), words(sentence));
        return p != null && p.words >= 3 && p.changed <= 0.25 && !p.sameInside;
    }
}
