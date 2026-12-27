package btl.run;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Results file: one JSON object per line (JSONL), UTF-8, append only. If a call is
 * repeated (after a rate limit, say), the LAST line for its key is the one that counts.
 */
public class ResultStore {

    static final Gson GSON = new GsonBuilder().disableHtmlEscaping().serializeNulls().create();

    private final Path file;

    public ResultStore(Path file) {
        this.file = file;
    }

    public Path file() {
        return file;
    }

    /** Latest row per key, in file order of first appearance. */
    public Map<String, ResultRow> load() throws IOException {
        return load(file);
    }

    public static Map<String, ResultRow> load(Path file) throws IOException {
        Map<String, ResultRow> rows = new LinkedHashMap<>();
        if (!Files.exists(file)) return rows;
        int lineNo = 0;
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            lineNo++;
            if (line.isBlank()) continue;
            try {
                ResultRow r = GSON.fromJson(line, ResultRow.class);
                rows.put(r.key(), r);
            } catch (RuntimeException e) {
                // A line cut off by a crash or Ctrl+C: skip it, the call will be redone.
                System.out.println("  note: skipping unreadable line " + lineNo + " of " + file);
            }
        }
        return rows;
    }

    public static List<ResultRow> loadList(Path file) throws IOException {
        return new ArrayList<>(load(file).values());
    }

    /** Replaces the whole file in one step, so a crash can never leave it half written. */
    public void replaceAll(Collection<ResultRow> rows) throws IOException {
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        try (BufferedWriter w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
            for (ResultRow r : rows) {
                w.write(GSON.toJson(r));
                w.write('\n');
            }
        }
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
    }

    public void append(ResultRow row) throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        try (BufferedWriter w = Files.newBufferedWriter(file, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
            w.write(GSON.toJson(row));
            w.write('\n');
        }
    }
}
