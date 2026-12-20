package btl.gen;

import btl.lang.Lang;
import btl.lang.TextNorm;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * People and cities, read from data/names/names.json.
 *
 * Names are written by hand in each script (never machine translated). For each
 * language the FIRST spelling is used in documents; all spellings, in all languages,
 * are accepted when grading.
 */
public class Names {

    /** One person. family links people who share a surname (used for NAME lookalikes). */
    public record Person(String id, String family, Map<String, List<String>> spellings) {
    }

    public record City(String id, Map<String, List<String>> spellings) {
    }

    private final List<Person> people = new ArrayList<>();
    private final List<City> cities = new ArrayList<>();
    private final Map<String, Person> byId = new LinkedHashMap<>();

    public static Names load(Path file) throws IOException {
        String text = Files.readString(file, StandardCharsets.UTF_8);
        JsonObject root = new Gson().fromJson(text, JsonObject.class);
        Names n = new Names();
        for (JsonElement e : root.getAsJsonArray("people")) {
            JsonObject o = e.getAsJsonObject();
            Person p = new Person(o.get("id").getAsString(), o.get("family").getAsString(), spellings(o));
            n.people.add(p);
            n.byId.put(p.id(), p);
        }
        for (JsonElement e : root.getAsJsonArray("cities")) {
            JsonObject o = e.getAsJsonObject();
            n.cities.add(new City(o.get("id").getAsString(), spellings(o)));
        }
        n.check();
        return n;
    }

    private static Map<String, List<String>> spellings(JsonObject o) {
        Map<String, List<String>> m = new LinkedHashMap<>();
        for (Lang lang : Lang.values()) {
            JsonArray arr = o.getAsJsonArray(lang.code);
            List<String> list = new ArrayList<>();
            if (arr != null) for (JsonElement s : arr) list.add(s.getAsString());
            m.put(lang.code, list);
        }
        return m;
    }

    /** Every person and city must have at least one spelling in every language. */
    private void check() {
        for (Person p : people) {
            for (Lang lang : Lang.values()) {
                if (p.spellings().get(lang.code).isEmpty()) {
                    throw new IllegalStateException("names.json: person " + p.id() + " has no " + lang.code + " spelling");
                }
            }
        }
        for (City c : cities) {
            for (Lang lang : Lang.values()) {
                if (c.spellings().get(lang.code).isEmpty()) {
                    throw new IllegalStateException("names.json: city " + c.id() + " has no " + lang.code + " spelling");
                }
            }
        }
    }

    public List<Person> people() {
        return people;
    }

    public List<City> cities() {
        return cities;
    }

    public Person person(String id) {
        Person p = byId.get(id);
        if (p == null) throw new IllegalArgumentException("unknown person id " + id);
        return p;
    }

    /** The spelling used in documents for this language. */
    public String render(String personId, Lang lang) {
        return person(personId).spellings().get(lang.code).get(0);
    }

    public String renderCity(String cityId, Lang lang) {
        for (City c : cities) {
            if (c.id().equals(cityId)) return c.spellings().get(lang.code).get(0);
        }
        throw new IllegalArgumentException("unknown city id " + cityId);
    }

    /** All accepted spellings of a person, in every language, normalised for matching. */
    public Set<String> acceptedNormalised(String personId) {
        Set<String> out = new LinkedHashSet<>();
        for (List<String> list : person(personId).spellings().values()) {
            for (String s : list) out.add(TextNorm.basic(s));
        }
        return out;
    }

    /** All people who share a surname with this person, excluding the person. */
    public List<Person> sameFamily(String personId) {
        Person p = person(personId);
        List<Person> out = new ArrayList<>();
        for (Person q : people) {
            if (q.family().equals(p.family()) && !q.id().equals(personId)) out.add(q);
        }
        return out;
    }
}
