package btl.lang;

/**
 * Converts between Western digits (0-9) and Devanagari / Gujarati digits.
 *   Devanagari: ० १ २ ३ ४ ५ ६ ७ ८ ९  (U+0966 to U+096F)
 *   Gujarati:   ૦ ૧ ૨ ૩ ૪ ૫ ૬ ૭ ૮ ૯  (U+0AE6 to U+0AEF)
 */
public final class Digits {

    private static final char DEVANAGARI_ZERO = '\u0966';
    private static final char GUJARATI_ZERO = '\u0AE6';

    private Digits() {
    }

    /** Replaces every Devanagari or Gujarati digit with the matching 0-9 digit. */
    public static String toAscii(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= DEVANAGARI_ZERO && c <= DEVANAGARI_ZERO + 9) {
                sb.append((char) ('0' + (c - DEVANAGARI_ZERO)));
            } else if (c >= GUJARATI_ZERO && c <= GUJARATI_ZERO + 9) {
                sb.append((char) ('0' + (c - GUJARATI_ZERO)));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /** Replaces 0-9 with the script's own digits. Latin-script languages are returned unchanged. */
    public static String toNative(String s, Lang lang) {
        char zero;
        if (lang.script == Lang.Script.DEVANAGARI) {
            zero = DEVANAGARI_ZERO;
        } else if (lang.script == Lang.Script.GUJARATI) {
            zero = GUJARATI_ZERO;
        } else {
            return s;
        }
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            sb.append(c >= '0' && c <= '9' ? (char) (zero + (c - '0')) : c);
        }
        return sb.toString();
    }

    /** True if the text contains any Devanagari or Gujarati digit. */
    public static boolean hasNativeDigit(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= DEVANAGARI_ZERO && c <= DEVANAGARI_ZERO + 9)
                    || (c >= GUJARATI_ZERO && c <= GUJARATI_ZERO + 9)) {
                return true;
            }
        }
        return false;
    }
}
