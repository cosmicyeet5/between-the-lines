package btl.desk;

import btl.lang.MonthNames;
import btl.lang.TextNorm;
import btl.lang.Words;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * The words the desk needs to compare details: units, currencies, periods, numbers written as words,
 * negations. They build on {@link Words}, which the marker also uses, and only add to it here so the
 * marker never changes. SiteBuilder.deskWords() exports all of them to the browser.
 *
 * A measure is written FAMILY:UNIT. Two numbers disagree only if both have a measure and it differs.
 */
public final class DeskWords {

    private DeskWords() {
    }

    /** Word or sign to measure: "months" is TIME:M, "₹" is MONEY:INR. */
    public static final Map<String, String> MEASURES = new TreeMap<>();
    /** "lakh" is 100000. */
    public static final Map<String, Double> MULTIPLIERS = new TreeMap<>();
    /** "three", "तीन" and "teen" are 3. Only read as a number next to a unit; "do" and "एक" have other meanings. */
    public static final Map<String, Double> NUMBER_WORDS = new TreeMap<>();
    /** Month names in every language, 1 to 12. Only read as a month next to a number ("may"). */
    public static final Map<String, Integer> MONTHS = new TreeMap<>();
    /** One word that says how often: "monthly", "सालाना". */
    public static final Map<String, String> RATES = new TreeMap<>();

    static {
        for (Map.Entry<String, Character> e : Words.UNITS.entrySet()) measure("TIME:" + e.getValue(), e.getKey());
        measure("TIME:D", "दिवसों dino dinon दिनो");
        measure("TIME:W", "हफ़्तों हफ्तों सप्ताहों hafton haftay saptahon");
        measure("TIME:M", "महीनो माहों mahinon maheenon maheena mahinay maheenay mah");
        measure("TIME:Y", "सालों वर्षों salon saalon varshon baras annum");
        measure("TIME:H", "hour hours hr hrs ghanta ghante ghanton घंटा घंटे घंटों घण्टा घण्टे");
        measure("TIME:MIN", "minute minutes min mins मिनट मिनटों");
        for (String c : Words.CURRENCY) measure("MONEY:INR", c);
        measure("MONEY:INR", "रुपयों रूपये रूपए रुपैया rupya rupaya rupiya rupaiya rupaiye rupayon rupiye");
        measure("MONEY:USD", "$ usd dollar dollars डॉलर डालर");
        measure("MONEY:EUR", "€ eur euro euros यूरो");
        measure("MONEY:GBP", "£ gbp pound pounds पाउंड पौंड");
        measure("MONEY:PAISE", "paise paisa पैसे पैसा");
        for (String p : Words.PERCENT) if (!p.contains(" ")) measure("PERCENT:PCT", p);
        measure("PERCENT:PCT", "फीसदी फ़ीसदी फीसद फ़ीसद feesadi fisadi fisdi");
        measure("LENGTH:M", "metre metres meter meters मीटर");
        measure("LENGTH:KM", "km kms kilometre kilometres kilometer kilometers किलोमीटर किमी");
        measure("LENGTH:CM", "cm centimetre centimetres centimeter centimeters सेंटीमीटर");
        measure("LENGTH:MM", "mm millimetre millimetres millimeter millimeters मिलीमीटर");
        measure("LENGTH:FT", "ft foot feet फुट फीट फ़ीट");
        measure("LENGTH:IN", "inch inches इंच");
        measure("LENGTH:MI", "miles मील");
        measure("MASS:KG", "kg kgs kilo kilos kilogram kilograms किलो किलोग्राम");
        measure("MASS:G", "gram grams gm gms ग्राम");
        measure("MASS:MG", "mg milligram milligrams मिलीग्राम");
        measure("MASS:T", "tonne tonnes ton tons टन");
        measure("VOLUME:L", "litre litres liter liters लीटर");
        measure("VOLUME:ML", "ml millilitre millilitres milliliter milliliters मिलीलीटर");
        measure("COUNT:PEOPLE", "people person persons लोग लोगों व्यक्ति व्यक्तियों log logon vyakti vyaktiyon");
        measure("CLOCK:AM", "am");
        measure("CLOCK:PM", "pm");

        for (Map.Entry<String, Long> e : Words.MULTIPLIERS.entrySet()) {
            MULTIPLIERS.put(TextNorm.basic(e.getKey()), (double) e.getValue());
        }
        for (String w : words("hazaron thousands")) MULTIPLIERS.put(w, 1e3);
        for (String w : words("million millions mn मिलियन")) MULTIPLIERS.put(w, 1e6);
        for (String w : words("billion billions bn बिलियन")) MULTIPLIERS.put(w, 1e9);
        for (String w : words("hundred sau सौ")) MULTIPLIERS.put(w, 100.0);
        for (String w : words("करोड़ों crores karor")) MULTIPLIERS.put(w, 1e7);

        numbers(1, "one ek एक", "two do दो", "three teen तीन", "four char chaar चार", "five paanch panch पाँच पांच",
                "six chhah chhe chah che छह छः छे छ", "seven saat sat सात", "eight aath aath aat आठ", "nine nau नौ",
                "ten das दस", "eleven gyarah gyaarah ग्यारह", "twelve barah baarah बारह", "thirteen terah तेरह",
                "fourteen chaudah चौदह", "fifteen pandrah पंद्रह पन्द्रह", "sixteen solah सोलह", "seventeen satrah सत्रह",
                "eighteen atharah अठारह", "nineteen unnis उन्नीस", "twenty bees bis बीस");
        for (String[] t : new String[][]{{"25", "pachees pachis पच्चीस"}, {"30", "thirty tees tis तीस"}, {"40", "forty chalis chaalis चालीस"},
                {"45", "paintalis पैंतालीस"}, {"50", "fifty pachas pachaas पचास"}, {"60", "sixty saath साठ"},
                {"70", "seventy sattar सत्तर"}, {"75", "pachhattar पचहत्तर"}, {"80", "eighty assi अस्सी"},
                {"90", "ninety nabbe नब्बे"}, {"1.5", "dedh डेढ़"}, {"2.5", "dhai dhaai adhai ढाई अढ़ाई"}}) {
            for (String w : words(t[1])) NUMBER_WORDS.put(w, Double.parseDouble(t[0]));
        }
        for (String w : MonthNames.allWords()) MONTHS.put(w, MonthNames.parse(w));

        rate("D", "daily rozana dainik दैनिक रोज़ाना रोजाना प्रतिदिन pratidin");
        rate("W", "weekly saptahik साप्ताहिक");
        rate("M", "monthly masik maasik मासिक माहवार प्रतिमाह pratimah");
        rate("Q", "quarterly timahi तिमाही त्रैमासिक");
        rate("Y", "yearly annual annually annum salana saalana varshik vaarshik वार्षिक सालाना प्रतिवर्ष prativarsh");
        rate("H", "hourly");
    }

    /** "Rs 500 per month", "हर महीने". */
    public static final Set<String> EACH = words("per each every prati har प्रति हर प्रत्येक");
    /** Like EACH, but only straight after the number: "Rs 500 a month". */
    public static final Set<String> EACH_AFTER = words("a an");
    /** "half-yearly" is not "yearly". */
    public static final Set<String> HALF = words("half bi semi अर्ध ardh");
    /** Words allowed between a number and its unit: "3 calendar months", "50,000 US dollars". */
    public static final Set<String> BETWEEN = words("calendar full whole complete working business consecutive continuous "
            + "pure poore पूरे पूरा पूरी us american indian");
    /** "10 to 15 days": the 10 is days too. */
    public static final Set<String> RANGE = words("to or se ya या से");
    /** "square feet" is an area, not a length. */
    public static final Set<String> SQUARE = words("sq square varg वर्ग");
    /** "percentage points", "प्रतिशत अंक". */
    public static final Set<String> POINT = words("point points pt pts ank अंक अंकों");
    /** The word behind "percentage" and "basis" in "percentage points" and "basis points". */
    public static final Set<String> PERCENTAGE = words("percentage");

    public static final Set<String> MINUS = words("minus माइनस");
    /** "fell by 5%" says the same as "-5%". */
    public static final Set<String> LESS = words("minus negative माइनस decrease decreased decline declined fall falls fell "
            + "fallen drop dropped reduction reduced less lower below loss under कम कमी घटा घटी घटे घटकर गिरा गिरी गिरावट "
            + "नकारात्मक kam kami ghata ghati ghate giri gira giravat");

    /** Words that turn a sentence around. All count the same, so "cannot" and "shall not" agree. */
    public static final Set<String> NOT = words("not no never cannot cant dont doesnt isnt arent wont shouldnt neither nor none "
            + "without unless except non nahi nahin nahee nahii nhi na mat bina नहीं नही नहि न ना मत बिना सिवाय "
            + "नाही નથી નહીં");
    /** What may follow in "₹900 नहीं है": the sentence denies the number itself. */
    public static final Set<String> IS = words("hai hain tha thi hoga hogi balki bulki है हैं था थी थे होगा होगी बल्कि");

    /** Titles and filler: never a reason to stop an answer. */
    public static final Set<String> TITLES = words("mr mrs ms miss dr prof sir madam adv advocate shri sri shree smt "
            + "shrimati ji jee sahab saheb श्री श्रीमती सुश्री डॉ डॉक्टर जी साहब प्रो s");
    /** Endings that change a word's grammar, not who or what it is: "tenants", "किरायेदारों". */
    public static final List<String> ENDINGS = List.of("s", "es", "on", "ओं", "ों", "यों", "े");
    /** Besides FactCheckDesk.WHO, words that show a question asks for a name. */
    public static final Set<String> ASKS_NAME = words("name names naam नाम किसका किसके किसकी kiska kiske kiski");
    /** A question that starts like this wants a yes or no, so a sentence without any number can answer it. */
    public static final Set<String> YES_NO = words("is are was were do does did can could may must shall should will would "
            + "has have had क्या kya");

    /** Everything the browser copy needs, under the names desk.js uses. */
    public static Map<String, Object> all() {
        Map<String, Object> m = new TreeMap<>();
        m.put("measures", MEASURES);
        m.put("multipliers", MULTIPLIERS);
        m.put("numbers", NUMBER_WORDS);
        m.put("months", MONTHS);
        m.put("rates", RATES);
        m.put("each", EACH);
        m.put("eachAfter", EACH_AFTER);
        m.put("half", HALF);
        m.put("between", BETWEEN);
        m.put("range", RANGE);
        m.put("square", SQUARE);
        m.put("point", POINT);
        m.put("percentage", PERCENTAGE);
        m.put("minus", MINUS);
        m.put("less", LESS);
        m.put("not", NOT);
        m.put("is", IS);
        m.put("titles", TITLES);
        m.put("endings", ENDINGS);
        m.put("asksName", ASKS_NAME);
        m.put("yesNo", YES_NO);
        return m;
    }

    private static void measure(String measure, String spellings) {
        for (String w : words(spellings)) MEASURES.put(w, measure);
    }

    private static void rate(String unit, String spellings) {
        for (String w : words(spellings)) RATES.put(w, unit);
    }

    private static void numbers(int first, String... spellings) {
        for (int i = 0; i < spellings.length; i++) {
            for (String w : words(spellings[i])) NUMBER_WORDS.put(w, (double) (first + i));
        }
    }

    /** Spelled the way the scanner reads them; "rs." and "रु." lose the point. Sorted, so exports never change order. */
    private static Set<String> words(String list) {
        Set<String> out = new TreeSet<>();
        for (String w : TextNorm.basic(list).split(" ")) {
            String t = w.endsWith(".") ? w.substring(0, w.length() - 1) : w;
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }
}
