package btl.lang;

import java.text.Normalizer;
import java.util.Locale;

/**
 * Text normalisation shared by the generator checks, the grader and the oracle.
 * Every comparison in this project goes through these methods, so a value written
 * with native digits, odd spacing or invisible characters still matches.
 */
public final class TextNorm {

    private TextNorm() {
    }

    /**
     * Basic clean-up, keeping words and punctuation:
     * 1. Unicode NFC (so the same Indic letter always has the same code points)
     * 2. remove zero-width characters (they often appear in Indic text)
     * 3. native digits to 0-9
     * 4. lower case
     * 5. turn non-breaking and other odd spaces into normal spaces, collapse runs of spaces
     */
    public static String basic(String s) {
        if (s == null) return "";
        String t = Normalizer.normalize(s, Normalizer.Form.NFC);
        t = t.replaceAll("[\\u200B\\u200C\\u200D\\u2060\\uFEFF\\u00AD]", "");
        t = Digits.toAscii(t);
        t = t.toLowerCase(Locale.ROOT);
        t = t.replaceAll("[\\u00A0\\u2007\\u202F\\t\\r\\n]", " ");
        t = t.replaceAll(" {2,}", " ");
        return t.trim();
    }

    /** Removes the thousands separators inside numbers: "1,20,000" becomes "120000". */
    public static String stripDigitGrouping(String s) {
        return s.replaceAll("(?<=\\d)[,\\u066C](?=\\d)", "");
    }

    /**
     * For quote checking: basic() plus removing all punctuation, so that only letters,
     * combining marks (Indic vowel signs) and digits remain, separated by single spaces.
     */
    public static String forQuote(String s) {
        String t = stripDigitGrouping(basic(s));
        // \p{L} letters, \p{M} marks (matras and viramas), \p{N} digits. Everything else becomes a space.
        t = t.replaceAll("[^\\p{L}\\p{M}\\p{N}]+", " ");
        return t.trim();
    }
}
