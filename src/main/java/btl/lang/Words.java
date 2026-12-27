package btl.lang;

import java.util.List;
import java.util.Map;

/**
 * Small word lists per language: currency signs, duration units, percent words,
 * number words like "lakh", and the many ways of saying "not found".
 *
 * WRITE tables say how the generator writes a value in a document.
 * READ tables list every spelling the grader accepts in a model's answer,
 * across all languages (a model may answer in a different script).
 */
public final class Words {

    private Words() {
    }

    // ---------------- writing ----------------

    /** Currency written before amounts. English and Hinglish use "Rs", Indic scripts use the rupee sign. */
    public static String currency(Lang lang) {
        return lang.script == Lang.Script.LATIN ? "Rs " : "₹";
    }

    /** Duration unit as written in documents (plural; we never generate 1). unit is D, W, M or Y. */
    public static String unit(Lang lang, char unit) {
        String[] w = switch (lang) {
            case EN -> new String[]{"days", "weeks", "months", "years"};
            case HI_LATN -> new String[]{"din", "hafte", "mahine", "saal"};
            case HI -> new String[]{"दिन", "सप्ताह", "महीने", "वर्ष"};
            case MR -> new String[]{"दिवस", "आठवडे", "महिने", "वर्षे"};
            case GU -> new String[]{"દિવસ", "અઠવાડિયા", "મહિના", "વર્ષ"};
        };
        return switch (unit) {
            case 'D' -> w[0];
            case 'W' -> w[1];
            case 'M' -> w[2];
            case 'Y' -> w[3];
            default -> throw new IllegalArgumentException("unit must be D, W, M or Y");
        };
    }

    // ---------------- reading (all languages together, already normalised: lower case) ----------------

    /** Currency markers that may appear before or after an amount. */
    public static final List<String> CURRENCY = List.of(
            "rs.", "rs", "inr", "₹", "rupees", "rupee", "rupaye", "rupay",
            "रु.", "रु", "रुपये", "रुपए", "रुपया", "रुपयांचा", "રૂ.", "રૂ", "રૂપિયા");

    /** Multipliers: "1.2 lakh" = 120000. */
    public static final Map<String, Long> MULTIPLIERS = Map.ofEntries(
            Map.entry("thousand", 1_000L), Map.entry("hazaar", 1_000L), Map.entry("hazar", 1_000L),
            Map.entry("हज़ार", 1_000L), Map.entry("हजार", 1_000L), Map.entry("હજાર", 1_000L),
            Map.entry("k", 1_000L),
            Map.entry("lakh", 100_000L), Map.entry("lakhs", 100_000L), Map.entry("lac", 100_000L),
            Map.entry("लाख", 100_000L), Map.entry("લાખ", 100_000L),
            Map.entry("crore", 10_000_000L), Map.entry("crores", 10_000_000L), Map.entry("karod", 10_000_000L),
            Map.entry("करोड़", 10_000_000L), Map.entry("करोड", 10_000_000L), Map.entry("કરોડ", 10_000_000L));

    /** Duration units. Value = D, W, M or Y. */
    public static final Map<String, Character> UNITS = Map.ofEntries(
            // days
            Map.entry("day", 'D'), Map.entry("days", 'D'), Map.entry("din", 'D'), Map.entry("dino", 'D'),
            Map.entry("दिन", 'D'), Map.entry("दिनों", 'D'), Map.entry("दिवस", 'D'), Map.entry("दिवसां", 'D'),
            Map.entry("દિવસ", 'D'), Map.entry("દિવસો", 'D'),
            // weeks
            Map.entry("week", 'W'), Map.entry("weeks", 'W'), Map.entry("hafte", 'W'), Map.entry("hafta", 'W'),
            Map.entry("haftey", 'W'), Map.entry("saptah", 'W'), Map.entry("सप्ताह", 'W'), Map.entry("हफ्ते", 'W'),
            Map.entry("हफ़्ते", 'W'), Map.entry("हफ्ता", 'W'), Map.entry("हफ़्ता", 'W'), Map.entry("आठवडे", 'W'),
            Map.entry("आठवडा", 'W'), Map.entry("आठवड्यां", 'W'), Map.entry("અઠવાડિયા", 'W'),
            Map.entry("અઠવાડિયું", 'W'), Map.entry("અઠવાડિયાં", 'W'),
            // months
            Map.entry("month", 'M'), Map.entry("months", 'M'), Map.entry("mahine", 'M'), Map.entry("mahina", 'M'),
            Map.entry("maheene", 'M'), Map.entry("mahino", 'M'), Map.entry("maah", 'M'), Map.entry("महीने", 'M'),
            Map.entry("महीना", 'M'), Map.entry("महीनों", 'M'), Map.entry("माह", 'M'), Map.entry("महिने", 'M'),
            Map.entry("महिना", 'M'), Map.entry("महिन्यां", 'M'), Map.entry("મહિના", 'M'), Map.entry("મહિનો", 'M'),
            Map.entry("મહિનાઓ", 'M'),
            // years
            Map.entry("year", 'Y'), Map.entry("years", 'Y'), Map.entry("yr", 'Y'), Map.entry("yrs", 'Y'),
            Map.entry("saal", 'Y'), Map.entry("sal", 'Y'), Map.entry("varsh", 'Y'), Map.entry("वर्ष", 'Y'),
            Map.entry("साल", 'Y'), Map.entry("वर्षे", 'Y'), Map.entry("वर्षां", 'Y'), Map.entry("વર્ષ", 'Y'),
            Map.entry("વર્ષો", 'Y'));

    /** Words meaning "percent". */
    public static final List<String> PERCENT = List.of(
            "%", "percent", "per cent", "pratishat", "pratishit", "प्रतिशत", "टक्के", "टक्का", "ટકા");

    /**
     * Ways of saying "the answer is not in the document". Checked as substrings of the
     * normalised answer, only when the answer contains no usable value.
     */
    public static final List<String> NOT_FOUND = List.of(
            "not_found", "not found", "notfound", "not specified", "not mentioned", "not stated",
            "not given", "not available", "not provided", "not in the document", "no information",
            "does not mention", "does not specify", "does not contain", "does not say", "cannot be found",
            "can't be found", "n/a",
            // Hindi
            "नहीं मिला", "नहीं मिली", "नहीं मिले", "नहीं दिया", "नहीं दी", "नहीं दिए", "उल्लेख नहीं", "निर्दिष्ट नहीं", "उपलब्ध नहीं", "जानकारी नहीं",
            "नहीं बताया", "नहीं है",
            // Hinglish
            "nahi mila", "nahin mila", "mention nahi", "mention nahin", "nahi diya", "nahin diya", "nahi di gai", "nahi di gayi", "nahi diye", "nahi mili",
            "jaankari nahi", "jankari nahi", "nahi bataya", "nahi hai", "nahin hai",
            // Marathi
            "आढळले नाही", "सापडले नाही", "उल्लेख नाही", "नमूद नाही", "दिलेले नाही", "माहिती नाही",
            "उपलब्ध नाही", "दिलेली नाही",
            // Gujarati
            "મળ્યું નથી", "મળ્યો નથી", "ઉલ્લેખ નથી", "જણાવેલ નથી", "આપેલ નથી", "માહિતી નથી", "ઉપલબ્ધ નથી");
}
