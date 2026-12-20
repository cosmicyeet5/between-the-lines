package btl.lang;

/**
 * The five test languages.
 *
 * code         the short code used in config.jsonc and file names
 * script       which writing system the documents use
 * nativeDigits true if documents may use this script's own digits (Hindi, Marathi, Gujarati)
 */
public enum Lang {
    EN("en", Script.LATIN, false),
    HI("hi", Script.DEVANAGARI, true),
    HI_LATN("hi-Latn", Script.LATIN, false),   // Hinglish: Hindi written in Roman letters
    MR("mr", Script.DEVANAGARI, true),
    GU("gu", Script.GUJARATI, true);

    public enum Script { LATIN, DEVANAGARI, GUJARATI }

    public final String code;
    public final Script script;
    public final boolean nativeDigits;

    Lang(String code, Script script, boolean nativeDigits) {
        this.code = code;
        this.script = script;
        this.nativeDigits = nativeDigits;
    }

    public static Lang fromCode(String code) {
        for (Lang l : values()) {
            if (l.code.equals(code)) return l;
        }
        throw new IllegalArgumentException("unknown language code: " + code);
    }

    /**
     * Rough characters-per-token for this script, used ONLY when the provider has no
     * free token-count endpoint. Anything computed from this is labelled an ESTIMATE.
     * Indic scripts take far more tokens for the same content than English.
     */
    public double estimatedCharsPerToken() {
        return switch (this) {
            case EN -> 4.0;
            case HI_LATN -> 3.5;
            case HI, MR -> 2.5;
            case GU -> 2.2;
        };
    }
}
