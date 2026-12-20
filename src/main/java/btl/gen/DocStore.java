package btl.gen;

import btl.config.Config;
import btl.lang.Lang;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Generates documents and stores them under data/docs/<docId>/:
 *   <lang>.txt   the document text (UTF-8)
 *   <lang>.json  the ground-truth manifest: facts, positions, questions, answers
 *
 * Grading only ever reads these files; it never regenerates anything.
 */
public class DocStore {

    public static final int MAX_ATTEMPTS = 50;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private final Path root;

    public DocStore(Path root) {
        this.root = root;
    }

    /**
     * Plans one document and renders it in every given language. A plan is accepted only
     * if EVERY language passes the invariant checks; otherwise the next attempt is tried.
     * This keeps the languages paired: they always share the same plan.
     */
    public static Map<Lang, Renderer.RenderedDoc> build(Generator gen, Map<Lang, LanguagePack> packs, Names names,
                                                        String docType, int nominal, int index) {
        List<String> lastProblems = List.of();
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            DocPlan plan = gen.plan(docType, nominal, index, attempt);
            Map<Lang, Renderer.RenderedDoc> out = new LinkedHashMap<>();
            List<String> problems = new ArrayList<>();
            for (Map.Entry<Lang, LanguagePack> e : packs.entrySet()) {
                Renderer.RenderedDoc doc = new Renderer(e.getValue(), names, e.getKey()).render(plan);
                for (String p : Invariants.check(doc, plan, names)) problems.add(e.getKey().code + ": " + p);
                out.put(e.getKey(), doc);
            }
            if (problems.isEmpty()) return out;
            lastProblems = problems;
        }
        throw new IllegalStateException("Could not generate " + Generator.docId(nominal, index, docType)
                + " after " + MAX_ATTEMPTS + " attempts. Last problems:\n  " + String.join("\n  ", lastProblems));
    }

    /** Generates every (length, index) document of the config for the given languages and saves them. */
    public List<Renderer.RenderedDoc> generateAll(Config cfg, Generator gen, Map<Lang, LanguagePack> packs,
                                                  Names names, List<Integer> lengths, int docsPerCell)
            throws IOException {
        List<Renderer.RenderedDoc> all = new ArrayList<>();
        for (int nominal : lengths) {
            for (int index = 0; index < docsPerCell; index++) {
                String type = gen.docTypeFor(index);
                Map<Lang, Renderer.RenderedDoc> docs = build(gen, packs, names, type, nominal, index);
                for (Renderer.RenderedDoc d : docs.values()) {
                    save(d);
                    all.add(d);
                }
            }
        }
        return all;
    }

    public void save(Renderer.RenderedDoc doc) throws IOException {
        Path dir = root.resolve(doc.docId());
        Files.createDirectories(dir);
        Files.writeString(dir.resolve(doc.language() + ".txt"), doc.text(), StandardCharsets.UTF_8);
        JsonObject manifest = GSON.toJsonTree(doc).getAsJsonObject();
        manifest.remove("text");   // the text lives in the .txt file next to it
        Files.writeString(dir.resolve(doc.language() + ".json"), GSON.toJson(manifest) + "\n", StandardCharsets.UTF_8);
    }

    public Renderer.RenderedDoc load(String docId, String language) throws IOException {
        Path dir = root.resolve(docId);
        String text = Files.readString(dir.resolve(language + ".txt"), StandardCharsets.UTF_8);
        JsonObject manifest = GSON.fromJson(Files.readString(dir.resolve(language + ".json"), StandardCharsets.UTF_8),
                JsonObject.class);
        manifest.addProperty("text", text);
        return GSON.fromJson(manifest, Renderer.RenderedDoc.class);
    }
}
