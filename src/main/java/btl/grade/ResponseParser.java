package btl.grade;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;

import java.io.StringReader;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the model's reply into {id -> (answer, quote)}. Tolerant on purpose:
 *  - code fences (```json ... ```) and text before or after the array are ignored
 *  - every [ ... ] that parses as an array of answer objects is used, in order. Small models
 *    sometimes print one array per question instead of one array for all of them
 *  - ids may be 3, "3", "q3" or "Q3"; answers may be strings or numbers
 *  - if an id appears twice, the FIRST entry wins
 *  - slightly broken JSON (single quotes, trailing commas) is read leniently
 *
 * It never guesses beyond that: a reply with no readable array is "not parsed",
 * and the grader marks every question INVALID.
 */
public final class ResponseParser {

    private ResponseParser() {
    }

    /** One answer as the model wrote it. */
    public record Entry(String answer, String quote) {
    }

    /**
     * @param parsed  true if a usable JSON array was found
     * @param entries question id -> entry (empty when not parsed)
     * @param error   why parsing failed (null when parsed)
     */
    public record Parsed(boolean parsed, Map<Integer, Entry> entries, String error) {
    }

    private static final Pattern ID = Pattern.compile("^\\s*[qQ]?\\s*(\\d+)\\s*$");

    public static Parsed parse(String raw) {
        if (raw == null || raw.isBlank()) return new Parsed(false, Map.of(), "empty response");
        String text = raw.replace("```json", "").replace("```JSON", "").replace("```", "");
        Map<Integer, Entry> all = new LinkedHashMap<>();
        String error = "no JSON array found";
        int from = 0;
        while (true) {
            int open = text.indexOf('[', from);
            if (open < 0) break;
            int close = matchingBracket(text, open);
            if (close < 0) {
                error = "JSON array is not closed (cut off?)";
                break;
            }
            Map<Integer, Entry> entries = tryRead(text.substring(open, close + 1));
            if (entries != null) entries.forEach(all::putIfAbsent);
            from = entries != null ? close + 1 : open + 1;
        }
        return all.isEmpty() ? new Parsed(false, Map.of(), error)
                : new Parsed(true, Collections.unmodifiableMap(all), null);
    }

    /** Index of the ']' that closes the '[' at {@code open}, skipping brackets inside strings. */
    static int matchingBracket(String s, int open) {
        int depth = 0;
        boolean inString = false;
        char quote = 0;
        for (int i = open; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inString) {
                if (c == '\\') {
                    i++;
                } else if (c == quote) {
                    inString = false;
                }
            } else if (c == '"' || c == '\'') {
                // A single quote only starts a string right after JSON punctuation, so an
                // apostrophe inside unquoted text ("tenant's") does not confuse the scan.
                if (c == '"' || prevNonSpaceIsPunct(s, i)) {
                    inString = true;
                    quote = c;
                }
            } else if (c == '[') {
                depth++;
            } else if (c == ']') {
                depth--;
                if (depth == 0) return i;
            }
        }
        return -1;
    }

    private static boolean prevNonSpaceIsPunct(String s, int i) {
        for (int j = i - 1; j >= 0; j--) {
            char c = s.charAt(j);
            if (Character.isWhitespace(c)) continue;
            return c == '[' || c == '{' || c == ',' || c == ':';
        }
        return true;
    }

    /** Returns the entries if this text is an array containing at least one {id, answer} object, else null. */
    private static Map<Integer, Entry> tryRead(String json) {
        JsonElement root;
        try {
            JsonReader reader = new JsonReader(new StringReader(dropTrailingCommas(json)));
            reader.setStrictness(Strictness.LENIENT);
            root = JsonParser.parseReader(reader);
        } catch (RuntimeException e) {
            return null;
        }
        if (!root.isJsonArray()) return null;
        JsonArray arr = root.getAsJsonArray();
        Map<Integer, Entry> out = new LinkedHashMap<>();
        for (JsonElement e : arr) {
            if (e == null || !e.isJsonObject()) continue;
            JsonObject o = e.getAsJsonObject();
            Integer id = readId(o.get("id"));
            if (id == null || out.containsKey(id)) continue;   // first entry for an id wins
            out.put(id, new Entry(readText(o.get("answer")), readText(o.get("quote"))));
        }
        return out.isEmpty() ? null : out;
    }

    /** Removes a comma that comes right before } or ] (outside strings): {"a": 1,} becomes {"a": 1}. */
    static String dropTrailingCommas(String s) {
        StringBuilder out = new StringBuilder(s.length());
        boolean inString = false;
        char quote = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inString) {
                out.append(c);
                if (c == '\\' && i + 1 < s.length()) {
                    out.append(s.charAt(++i));
                } else if (c == quote) {
                    inString = false;
                }
                continue;
            }
            if (c == '"' || (c == '\'' && prevNonSpaceIsPunct(s, i))) {
                inString = true;
                quote = c;
            } else if (c == ',') {
                int j = i + 1;
                while (j < s.length() && Character.isWhitespace(s.charAt(j))) j++;
                if (j < s.length() && (s.charAt(j) == '}' || s.charAt(j) == ']')) continue;
            }
            out.append(c);
        }
        return out.toString();
    }

    private static Integer readId(JsonElement e) {
        if (e == null || e.isJsonNull() || !e.isJsonPrimitive()) return null;
        Matcher m = ID.matcher(e.getAsString());
        if (!m.matches()) return null;
        try {
            return Integer.parseInt(m.group(1));
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /** Strings as they are; numbers and booleans as text; null and missing as "". */
    private static String readText(JsonElement e) {
        if (e == null || e.isJsonNull()) return "";
        if (e.isJsonPrimitive()) return e.getAsString();
        return e.toString();
    }
}
