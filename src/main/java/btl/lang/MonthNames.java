package btl.lang;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Month names in all five languages, for writing dates in documents and for
 * reading dates in model answers.
 *
 * For reading, ALL languages' names are accepted together, because a model may
 * answer a Hindi question with an English month name, or the other way round.
 */
public final class MonthNames {

    private MonthNames() {
    }

    /** The name used when WRITING a date, index 0 = January. */
    private static final Map<Lang, List<String>> WRITE = Map.of(
            Lang.EN, List.of("January", "February", "March", "April", "May", "June", "July",
                    "August", "September", "October", "November", "December"),
            Lang.HI_LATN, List.of("January", "February", "March", "April", "May", "June", "July",
                    "August", "September", "October", "November", "December"),
            Lang.HI, List.of("जनवरी", "फ़रवरी", "मार्च", "अप्रैल", "मई", "जून", "जुलाई",
                    "अगस्त", "सितंबर", "अक्टूबर", "नवंबर", "दिसंबर"),
            Lang.MR, List.of("जानेवारी", "फेब्रुवारी", "मार्च", "एप्रिल", "मे", "जून", "जुलै",
                    "ऑगस्ट", "सप्टेंबर", "ऑक्टोबर", "नोव्हेंबर", "डिसेंबर"),
            Lang.GU, List.of("જાન્યુઆરી", "ફેબ્રુઆરી", "માર્ચ", "એપ્રિલ", "મે", "જૂન", "જુલાઈ",
                    "ઑગસ્ટ", "સપ્ટેમ્બર", "ઑક્ટોબર", "નવેમ્બર", "ડિસેમ્બર"));

    /** Extra spellings accepted when READING (common variants and abbreviations). */
    private static final String[][] EXTRA = {
            // English abbreviations
            {"jan"}, {"feb"}, {"mar"}, {"apr"}, {}, {"jun"}, {"jul"}, {"aug"}, {"sep", "sept"},
            {"oct"}, {"nov"}, {"dec"}};
    private static final String[][] EXTRA_ROMAN_HINDI = {
            {"janvari", "janwari"}, {"farvari", "farwari", "pharvari"}, {"maarch"},
            {"aprail", "aprel"}, {"mai", "mei"}, {"joon"}, {"julai"}, {"agast", "agust"},
            {"sitambar", "sitamber", "sitmbar"}, {"aktubar", "aktoobar", "october"},
            {"navambar", "navember"}, {"disambar", "disember"}};
    private static final String[][] EXTRA_INDIC = {
            {"जनवरि"}, {"फरवरी"}, {}, {"अप्रेल"}, {}, {}, {"जुलै", "जुलाइ"},
            {"ओगस्ट"}, {"सितम्बर", "सप्टेम्बर"}, {"अक्तूबर", "ओक्टोबर"},
            {"नवम्बर", "नोवेंबर"}, {"दिसम्बर"}};
    private static final String[][] EXTRA_GUJARATI = {
            {"જાન્યુઆરિ"}, {"ફેબ્રુઆરિ"}, {}, {"અપ્રિલ"}, {}, {"જુન"}, {"જુલાઇ"},
            {"ઓગસ્ટ"}, {"સપ્ટેમ્બર", "સેપ્ટેમ્બર"}, {"ઓક્ટોબર"}, {}, {}};

    private static final Map<String, Integer> READ = buildReadMap();

    private static Map<String, Integer> buildReadMap() {
        Map<String, Integer> m = new HashMap<>();
        for (List<String> names : WRITE.values()) {
            for (int i = 0; i < 12; i++) m.put(TextNorm.basic(names.get(i)), i + 1);
        }
        for (String[][] table : List.of(EXTRA, EXTRA_ROMAN_HINDI, EXTRA_INDIC, EXTRA_GUJARATI)) {
            for (int i = 0; i < 12; i++) {
                for (String n : table[i]) m.put(TextNorm.basic(n), i + 1);
            }
        }
        return m;
    }

    /** Month name for writing a date in this language. month is 1 to 12. */
    public static String name(Lang lang, int month) {
        return WRITE.get(lang).get(month - 1);
    }

    /** Month number 1-12 for a (normalised) word, or 0 if it is not a month name. */
    public static int parse(String normalisedWord) {
        return READ.getOrDefault(normalisedWord, 0);
    }

    /** All accepted month words (normalised), for building the date regex. */
    public static java.util.Set<String> allWords() {
        return READ.keySet();
    }
}
