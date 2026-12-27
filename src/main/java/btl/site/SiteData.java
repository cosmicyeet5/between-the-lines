package btl.site;

import btl.Main;
import btl.core.Label;
import btl.core.Question;
import btl.core.QuestionKind;
import btl.desk.DeskRow;
import btl.desk.DeskRunner;
import btl.desk.DeskStats;
import btl.gen.DocStore;
import btl.gen.Renderer;
import btl.grade.GradedAnswer;
import btl.report.Stats;
import btl.run.ResultRow;
import btl.run.ResultStore;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Every number on the public site comes from here, straight from the saved replies.
 * Nothing is typed in by hand.
 *
 * Languages are only compared on COMPLETE sets: a document counts for a model only if that
 * model answered it in every language tested. So an unfinished run can never make one
 * language look better or worse.
 */
final class SiteData {

    static final List<String> LANGS = List.of("en", "hi", "hi-Latn", "mr", "gu");

    /** Finished replies from real models, complete sets only. */
    final List<ResultRow> rows = new ArrayList<>();
    /** The desk's record of the same replies. */
    final List<DeskRow> desk = new ArrayList<>();
    final List<String> langs = new ArrayList<>();
    final List<String> models = new ArrayList<>();
    final String lastRun;
    private final Map<String, Renderer.RenderedDoc> docs = new HashMap<>();

    private SiteData(List<ResultRow> all, Map<String, DeskRow> deskRows) {
        all.removeIf(r -> r.infraLabel() != null || r.provider().equals("mock"));
        Set<String> found = new HashSet<>();
        for (ResultRow r : all) found.add(r.language());
        for (String l : LANGS) if (found.contains(l)) langs.add(l);
        Map<String, Set<String>> have = new HashMap<>();
        for (ResultRow r : all) have.computeIfAbsent(cell(r), k -> new HashSet<>()).add(r.language());
        Set<String> modelSet = new LinkedHashSet<>();
        String last = "";
        for (ResultRow r : all) {
            if (have.get(cell(r)).size() < langs.size()) continue;
            rows.add(r);
            modelSet.add(r.model());
            if (r.time().compareTo(last) > 0) last = r.time();
            DeskRow d = deskRows.get(r.key());
            if (d != null && d.secondLook() && d.secondLookError() == null) desk.add(d);
        }
        models.addAll(modelSet);
        lastRun = last;
    }

    private static String cell(ResultRow r) {
        return r.model() + "|" + r.docId() + "|" + r.injected();
    }

    /** Reads results/ if a real model has been tested here, otherwise the committed snapshot/. */
    static SiteData load() throws IOException {
        for (Path dir : List.of(Main.RESULTS, Main.SNAPSHOT)) {
            Path f = dir.resolve("results.jsonl");
            if (!Files.exists(f)) continue;
            SiteData d = new SiteData(ResultStore.loadList(f), DeskRunner.load(dir.resolve("desk.jsonl")));
            if (!d.rows.isEmpty()) return d;
        }
        return new SiteData(new ArrayList<>(), Map.of());
    }

    boolean empty() {
        return rows.isEmpty();
    }

    // ================================================================ filters

    List<ResultRow> clean(Predicate<ResultRow> keep) {
        return rows.stream().filter(r -> !r.injected()).filter(keep).toList();
    }

    List<ResultRow> clean() {
        return clean(r -> true);
    }

    List<ResultRow> injected() {
        return rows.stream().filter(ResultRow::injected).toList();
    }

    DeskStats desk(Predicate<DeskRow> keep) {
        return DeskStats.of(desk.stream().filter(d -> !d.injected()).filter(keep).toList());
    }

    List<Integer> lengths(String model) {
        return clean(r -> r.model().equals(model)).stream().map(ResultRow::nominalTokens).distinct().sorted().toList();
    }

    /** The model tested on the most different lengths. */
    String widestModel() {
        return models.stream().max(Comparator.comparingInt((String m) -> lengths(m).size())
                .thenComparingInt(m -> -models.indexOf(m))).orElse("");
    }

    /** Lengths every model has been tested on, so that models are compared on the same documents. */
    List<Integer> sharedLengths() {
        List<Integer> shared = new ArrayList<>(models.isEmpty() ? List.of() : lengths(models.get(0)));
        for (String m : models) shared.retainAll(lengths(m));
        return shared;
    }

    /** How often one model got a question wrong when the answer was missing, on the shared documents. */
    Stats.Rate wrongWhenMissing(String model) {
        List<Integer> shared = sharedLengths();
        return wrong(clean(r -> r.model().equals(model) && shared.contains(r.nominalTokens())),
                a -> a.kind() == QuestionKind.ABSENT);
    }

    // ================================================================ counting

    static Stats.Rate wrong(Collection<ResultRow> rows, Predicate<GradedAnswer> keep) {
        int n = 0;
        int bad = 0;
        for (ResultRow r : rows) {
            for (GradedAnswer a : r.answers()) {
                if (a.label().isInfrastructure() || !keep.test(a)) continue;
                n++;
                if (a.label() != Label.CORRECT) bad++;
            }
        }
        return new Stats.Rate(bad, n);
    }

    static Stats.Rate wrong(Collection<ResultRow> rows) {
        return wrong(rows, a -> true);
    }

    static int count(Collection<ResultRow> rows, Predicate<GradedAnswer> keep) {
        int n = 0;
        for (ResultRow r : rows) for (GradedAnswer a : r.answers()) if (keep.test(a)) n++;
        return n;
    }

    // ================================================================ examples

    /** The document a reply was about, or null if documents have not been generated here. */
    Renderer.RenderedDoc doc(String id, String lang) {
        return docs.computeIfAbsent(id + "|" + lang, k -> {
            try {
                Path txt = Main.DOCS.resolve(id).resolve(lang + ".txt");
                return Files.exists(txt) ? new DocStore(Main.DOCS).load(id, lang) : null;
            } catch (IOException e) {
                return null;
            }
        });
    }

    /** One real answer with its question, picked to show on the site. */
    record Example(DeskRow row, DeskRow.Item item, Question question, Renderer.RenderedDoc doc) {
    }

    /**
     * Real answers short enough to read at a glance, always picked the same way: first the ones
     * matching the filter in file order, never the same question twice.
     */
    List<Example> examples(Predicate<DeskRow.Item> keep, int limit, Set<String> usedQuestions) {
        return examples("en", keep, limit, usedQuestions);
    }

    List<Example> examples(String lang, Predicate<DeskRow.Item> keep, int limit, Set<String> usedQuestions) {
        List<Example> out = new ArrayList<>();
        for (DeskRow d : desk) {
            if (out.size() >= limit) break;
            if (d.injected() || !d.language().equals(lang)) continue;
            for (DeskRow.Item i : d.items()) {
                if (out.size() >= limit) break;
                if (!keep.test(i) || i.firstAnswer().length() > 40 || i.firstQuote().length() < 20
                        || i.firstQuote().length() > 170 || usedQuestions.contains(i.question())) continue;
                Renderer.RenderedDoc doc = doc(d.docId(), d.language());
                if (doc == null || !doc.text().contains(i.firstQuote().strip())) continue;
                Question q = doc.questions().stream().filter(x -> x.id() == i.questionId()).findFirst().orElse(null);
                if (q == null) continue;
                usedQuestions.add(i.question());
                out.add(new Example(d, i, q, doc));
            }
        }
        return out;
    }
}
