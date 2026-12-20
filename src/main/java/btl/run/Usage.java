package btl.run;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Counts calls per provider+model per day in results/usage.json, so the daily budget
 * holds across separate runs. Gemini's daily quota resets at midnight Pacific time,
 * so every provider's "day" is counted in Pacific time too (simple and safe).
 */
public class Usage {

    static final ZoneId PACIFIC = ZoneId.of("America/Los_Angeles");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path file;
    private final Map<String, Map<String, Integer>> counts;

    public Usage(Path file) throws IOException {
        this.file = file;
        if (Files.exists(file)) {
            Map<String, Map<String, Integer>> m = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8),
                    new TypeToken<Map<String, Map<String, Integer>>>() { }.getType());
            counts = m == null ? new LinkedHashMap<>() : m;
        } else {
            counts = new LinkedHashMap<>();
        }
    }

    public static String today() {
        return LocalDate.now(PACIFIC).toString();
    }

    public int callsToday(String providerModel) {
        return counts.getOrDefault(providerModel, Map.of()).getOrDefault(today(), 0);
    }

    /** Calls made today, per provider/model, for the UI. */
    public Map<String, Integer> allToday() {
        Map<String, Integer> out = new LinkedHashMap<>();
        String d = today();
        counts.forEach((k, v) -> {
            Integer n = v.get(d);
            if (n != null && n > 0) out.put(k, n);
        });
        return out;
    }

    public void add(String providerModel) throws IOException {
        counts.computeIfAbsent(providerModel, k -> new LinkedHashMap<>()).merge(today(), 1, Integer::sum);
        Files.createDirectories(file.getParent());
        Files.writeString(file, GSON.toJson(counts), StandardCharsets.UTF_8);
    }
}
