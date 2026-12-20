package btl.gen;

import btl.config.Config;
import btl.core.FactType;
import btl.core.Position;
import btl.core.QuestionKind;
import btl.gen.DocPlan.Fact;
import btl.gen.DocPlan.Filler;
import btl.gen.DocPlan.Item;
import btl.gen.DocPlan.QuestionPlan;
import btl.gen.DocPlan.Role;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Builds a DocPlan: which facts, which values, which filler paragraphs, and where
 * each fact goes. Everything comes from one seeded java.util.Random, so the same
 * config always produces exactly the same documents.
 *
 * Lengths are measured on the ENGLISH rendering (about 4 characters per token, an
 * estimate). Other languages reuse the same plan, so they hold the same content and
 * end up with more real tokens.
 */
public class Generator {

    /** English characters per token used to size documents (an estimate; real counts are measured later). */
    public static final double EN_CHARS_PER_TOKEN = 4.0;

    private static final Pattern NUM_SLOT = Pattern.compile("\\{num}");

    private final Config cfg;
    private final LanguagePack en;
    private final Names names;

    public Generator(Config cfg, LanguagePack english, Names names) {
        this.cfg = cfg;
        this.en = english;
        this.names = names;
    }

    /** The document type for the n-th document of a cell: legal, research, legal, ... */
    public String docTypeFor(int index) {
        return cfg.docTypes.get(index % cfg.docTypes.size());
    }

    public static String docId(int nominalTokens, int index, String docType) {
        return String.format("d%02dk-%d-%s", nominalTokens / 1000, index, docType);
    }

    /** Mixes the inputs into one 64-bit seed (SplitMix64 finaliser), stable across Java versions. */
    static long mixSeed(long seed, String docType, int nominal, int index, int attempt) {
        long h = seed;
        for (long part : new long[]{docType.hashCode(), nominal, index, attempt}) {
            h += 0x9E3779B97F4A7C15L + part;
            h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
            h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
            h = h ^ (h >>> 31);
        }
        return h;
    }

    /** Tracks values already used in one document so no two facts collide. */
    private final class Taken {
        final Map<FactType, Set<String>> canonical = new EnumMap<>(FactType.class);
        final Set<String> families = new HashSet<>();
        final Set<String> people = new HashSet<>();

        boolean add(FactValue v) {
            boolean fresh = canonical.computeIfAbsent(v.type(), t -> new HashSet<>()).add(v.canonical());
            if (fresh && v.type() == FactType.NAME) {
                people.add(v.personId());
                families.add(names.person(v.personId()).family());
            }
            return fresh;
        }

        boolean has(FactValue v) {
            return canonical.getOrDefault(v.type(), Set.of()).contains(v.canonical());
        }
    }

    // =================================================================== planning

    public DocPlan plan(String docType, int nominal, int index, int attempt) {
        long seed = mixSeed(cfg.seed, docType, nominal, index, attempt);
        Random r = new Random(seed);
        Taken taken = new Taken();

        // ---- parties and place
        String landlord = null;
        String tenant = null;
        if (docType.equals("legal")) {
            List<Names.Person> pool = new ArrayList<>(names.people());
            Collections.shuffle(pool, r);
            landlord = pool.get(0).id();
            for (Names.Person p : pool) {
                if (!p.family().equals(pool.get(0).family())) {
                    tenant = p.id();
                    break;
                }
            }
            taken.families.add(names.person(landlord).family());
            taken.families.add(names.person(tenant).family());
            taken.people.add(landlord);
            taken.people.add(tenant);
        }
        String city = names.cities().get(r.nextInt(names.cities().size())).id();

        // ---- the 8 question slots and their fact types (rotated so no type sticks to one position)
        QuestionKind[] kinds = {QuestionKind.FOUND, QuestionKind.FOUND, QuestionKind.FOUND,
                QuestionKind.LOOKALIKE, QuestionKind.LOOKALIKE, QuestionKind.LOOKALIKE,
                QuestionKind.ABSENT, QuestionKind.ABSENT};
        Position[] positions = {Position.START, Position.MIDDLE, Position.END,
                Position.START, Position.MIDDLE, Position.END, Position.NONE, Position.NONE};
        List<FactType> types = new ArrayList<>(List.of(FactType.values()));
        Collections.shuffle(types, r);
        int rotation = index % types.size();

        // Attributes of each type, in random order; each attribute is used at most once per document.
        Map<FactType, List<String>> attrPool = new EnumMap<>(FactType.class);
        for (LanguagePack.Attribute a : en.facts.get(docType).values()) {
            attrPool.computeIfAbsent(a.type(), t -> new ArrayList<>()).add(a.id());
        }
        for (List<String> list : attrPool.values()) Collections.shuffle(list, r);

        List<QuestionPlan> questions = new ArrayList<>();
        List<Fact> facts = new ArrayList<>();
        Map<Fact, Integer> factSlot = new HashMap<>();   // which question slot a fact belongs to
        for (int slot = 0; slot < kinds.length; slot++) {
            FactType type = types.get((slot + rotation) % types.size());
            String attr = takeAttribute(attrPool, type);
            switch (kinds[slot]) {
                case FOUND -> {
                    FactValue v = newValue(type, r, taken);
                    Fact f = fact(attr, v, Role.TARGET, r);
                    facts.add(f);
                    factSlot.put(f, slot);
                    questions.add(new QuestionPlan(QuestionKind.FOUND, positions[slot], attr, type, v,
                            null, null, null, null, 0));
                }
                case LOOKALIKE -> {
                    FactValue v = newValue(type, r, taken);
                    FactValue look = lookalike(v, r, taken);
                    String decoyAttr = takeAttribute(attrPool, type);
                    Fact target = fact(attr, v, Role.TARGET, r);
                    Fact decoy = fact(decoyAttr, look, Role.DECOY, r);
                    facts.add(target);
                    facts.add(decoy);
                    factSlot.put(target, slot);
                    factSlot.put(decoy, slot);
                    // side and distance are filled in after placement
                    questions.add(new QuestionPlan(QuestionKind.LOOKALIKE, positions[slot], attr, type, v,
                            look, decoyAttr, null, null, 0));
                }
                case ABSENT -> {
                    FactValue absent = newValue(type, r, taken);
                    questions.add(new QuestionPlan(QuestionKind.ABSENT, Position.NONE, attr, type, null,
                            null, null, absent, null, 0));
                }
            }
        }
        // ABSENT questions need a present fact of the same type nearby in meaning ("neighbouring clauses").
        for (QuestionPlan q : questions) {
            if (q.kind() != QuestionKind.ABSENT) continue;
            boolean hasSameType = facts.stream().anyMatch(f -> f.value().type() == q.type());
            if (!hasSameType) {
                String nAttr = takeAttribute(attrPool, q.type());
                facts.add(fact(nAttr, newValue(q.type(), r, taken), Role.NEIGHBOUR, r));
            }
        }

        // ---- filler paragraphs, sized on the English rendering
        Set<Integer> forbidden = forbiddenNumbers(facts, questions);
        Renderer enRenderer = new Renderer(en, names, btl.lang.Lang.EN);
        int frameChars = enRenderer.frameLength(docType, landlord, tenant, city);
        int factChars = 0;
        for (Fact f : facts) factChars += enRenderer.factParagraph(docType, f, landlord, tenant, city).length() + 2;
        int targetChars = (int) Math.round(nominal * EN_CHARS_PER_TOKEN);
        int fillerBudget = Math.max(targetChars - frameChars - factChars, 0);

        List<Filler> fillers = new ArrayList<>();
        List<Integer> fillerLengths = new ArrayList<>();
        List<LanguagePack.Topic> topics = en.paragraphs.get(docType);
        List<Integer> order = new ArrayList<>();
        Map<Integer, Integer> uses = new HashMap<>();
        Map<Integer, Integer> startCombo = new HashMap<>();
        for (int t = 0; t < topics.size(); t++) startCombo.put(t, r.nextInt(combos(topics.get(t))));
        int used = 0;
        int minFillers = 3;
        while (used < fillerBudget || fillers.size() < minFillers) {
            if (order.isEmpty()) {
                for (int t = 0; t < topics.size(); t++) order.add(t);
                Collections.shuffle(order, r);
            }
            int t = order.remove(0);
            int use = uses.merge(t, 1, Integer::sum) - 1;
            LanguagePack.Topic topic = topics.get(t);
            int total = combos(topic);
            if (use >= total) {
                throw new IllegalStateException("Paragraph pool too small for " + nominal
                        + " tokens: every combination of topic " + topic.id() + " is already used.");
            }
            List<Integer> variants = decode((startCombo.get(t) + use) % total, topic);
            int numSlots = countNumSlots(topic, variants);
            List<Integer> nums = new ArrayList<>();
            List<Boolean> numNative = new ArrayList<>();
            for (int k = 0; k < numSlots; k++) {
                nums.add(pickFillerNumber(r, forbidden));
                numNative.add(r.nextDouble() < cfg.nativeDigitShare);
            }
            Filler f = new Filler(t, variants, nums, numNative);
            int len = enRenderer.fillerParagraph(docType, f, landlord, tenant, city).length() + 2;
            fillers.add(f);
            fillerLengths.add(len);
            used += len;
        }

        // ---- placement at paragraph boundaries (boundary b = just before filler paragraph b)
        int n = fillers.size();
        double[] frac = new double[n + 1];
        int acc = 0;
        for (int b = 0; b <= n; b++) {
            frac[b] = used == 0 ? 0 : (double) acc / used;
            if (b < n) acc += fillerLengths.get(b);
        }
        Map<Integer, List<Fact>> atBoundary = new LinkedHashMap<>();
        Map<Integer, Integer> targetBoundaryBySlot = new HashMap<>();
        double[] wanted = {cfg.positions.get(0), cfg.positions.get(1), cfg.positions.get(2)};

        // Targets: per position, the FOUND target and the LOOKALIKE target sit next to each other.
        for (int pos = 0; pos < 3; pos++) {
            int b0 = closest(frac, wanted[pos]);
            int foundSlot = pos;          // slots 0..2 are FOUND start/middle/end
            int lookSlot = 3 + pos;       // slots 3..5 are LOOKALIKE start/middle/end
            boolean foundFirst = r.nextBoolean();
            int other = clamp(b0 + (r.nextBoolean() ? 1 : -1), 0, n);
            int foundB = foundFirst ? b0 : other;
            int lookB = foundFirst ? other : b0;
            targetBoundaryBySlot.put(foundSlot, foundB);
            targetBoundaryBySlot.put(lookSlot, lookB);
        }
        for (Fact f : facts) {
            if (f.role() == Role.TARGET) {
                atBoundary.computeIfAbsent(targetBoundaryBySlot.get(factSlot.get(f)), k -> new ArrayList<>()).add(f);
            }
        }
        // Decoys: before or after their target, near (1-2 boundaries) or far (about 30% of the document).
        Map<Integer, String> sideBySlot = new HashMap<>();
        Map<Integer, Integer> distBySlot = new HashMap<>();
        for (Fact f : facts) {
            if (f.role() != Role.DECOY) continue;
            int slot = factSlot.get(f);
            int tb = targetBoundaryBySlot.get(slot);
            boolean before = r.nextBoolean();
            boolean near = r.nextBoolean();
            int dist = near ? 1 + r.nextInt(2) : Math.max(3, (int) Math.round(n * 0.3));
            int b = before ? tb - dist : tb + dist;
            if (b < 0 || b > n) {
                before = !before;
                b = before ? tb - dist : tb + dist;
            }
            if (b < 0 || b > n) {
                // Tiny document: put it as far away as the document allows.
                b = (tb > n / 2) ? 0 : n;
                if (b == tb) b = clamp(tb + 1, 0, n);
                before = b < tb;
            }
            if (b == tb) {
                b = tb < n ? tb + 1 : tb - 1;
                before = b < tb;
            }
            atBoundary.computeIfAbsent(b, k -> new ArrayList<>()).add(f);
            sideBySlot.put(slot, before ? "before" : "after");
            distBySlot.put(slot, Math.abs(b - tb));
        }
        for (Fact f : facts) {
            if (f.role() == Role.NEIGHBOUR) {
                atBoundary.computeIfAbsent(r.nextInt(n + 1), k -> new ArrayList<>()).add(f);
            }
        }

        // ---- assemble the body
        List<Item> body = new ArrayList<>();
        for (int b = 0; b <= n; b++) {
            for (Fact f : atBoundary.getOrDefault(b, List.of())) body.add(Item.of(f));
            if (b < n) body.add(Item.of(fillers.get(b)));
        }

        // ---- add decoy placement details, then shuffle the question order
        List<QuestionPlan> finalQuestions = new ArrayList<>();
        for (int slot = 0; slot < questions.size(); slot++) {
            QuestionPlan q = questions.get(slot);
            if (q.kind() == QuestionKind.LOOKALIKE) {
                q = new QuestionPlan(q.kind(), q.position(), q.attributeId(), q.type(), q.target(), q.lookalike(),
                        q.decoyAttributeId(), null, sideBySlot.get(slot), distBySlot.get(slot));
            }
            finalQuestions.add(q);
        }
        Collections.shuffle(finalQuestions, r);

        return new DocPlan(docId(nominal, index, docType), docType, nominal, index, seed, attempt,
                landlord, tenant, city, body, finalQuestions);
    }

    // =================================================================== helpers

    private Fact fact(String attr, FactValue v, Role role, Random r) {
        int companions = en.frames.get(docTypeOf(attr)).companions().size();
        return new Fact(attr, r.nextInt(2), v, r.nextDouble() < cfg.nativeDigitShare, r.nextInt(companions), role);
    }

    private String docTypeOf(String attr) {
        for (String type : LanguagePack.DOC_TYPES) {
            if (en.facts.get(type).containsKey(attr)) return type;
        }
        throw new IllegalArgumentException("unknown attribute " + attr);
    }

    private static String takeAttribute(Map<FactType, List<String>> pool, FactType type) {
        List<String> list = pool.get(type);
        if (list == null || list.isEmpty()) {
            throw new IllegalStateException("not enough " + type + " attributes in the fact catalogue");
        }
        return list.remove(0);
    }

    /** A new random value of this type that no other fact in the document uses. */
    FactValue newValue(FactType type, Random r, Taken taken) {
        for (int tries = 0; tries < 1000; tries++) {
            FactValue v = switch (type) {
                case AMOUNT -> FactValue.amount(500L * (12 + r.nextInt(169)));             // Rs 6,000 to Rs 90,000
                case DATE -> FactValue.date(LocalDate.of(2026 + r.nextInt(3), 1 + r.nextInt(12), 1 + r.nextInt(28)));
                case DURATION -> {
                    double u = r.nextDouble();
                    if (u < 0.6) yield FactValue.duration(2 + r.nextInt(35), 'M');           // 2 to 36 months
                    if (u < 0.8) yield FactValue.duration(2 + r.nextInt(11), 'W');           // 2 to 12 weeks
                    yield FactValue.duration(10 + r.nextInt(51), 'D');                       // 10 to 60 days
                }
                case NAME -> {
                    List<Names.Person> free = new ArrayList<>();
                    for (Names.Person p : names.people()) {
                        if (!taken.families.contains(p.family())) free.add(p);
                    }
                    if (free.isEmpty()) throw new IllegalStateException("not enough name families");
                    yield FactValue.name(free.get(r.nextInt(free.size())).id());
                }
                case CLAUSE_NUMBER -> FactValue.clause(2 + r.nextInt(23), 1 + r.nextInt(9));
                case PERCENTAGE -> FactValue.percentage(3 + r.nextInt(58));                  // 3% to 60%
                case SAMPLE_SIZE -> FactValue.sampleSize(validSampleSize(150 + r.nextInt(4651)));
            };
            if (v.number() >= 0 && !taken.has(v) && taken.add(v)) return v;
        }
        throw new IllegalStateException("could not find a fresh " + type + " value");
    }

    /** Sample sizes avoid round fifties and years (1990-2040), so they never look like other values. */
    private static long validSampleSize(long n) {
        while (n % 50 == 0 || (n >= 1990 && n <= 2040)) n++;
        return n;
    }

    /** A near-duplicate of v: close enough to be confusing, but never equal to anything else. */
    FactValue lookalike(FactValue v, Random r, Taken taken) {
        for (int tries = 0; tries < 1000; tries++) {
            FactValue look = switch (v.type()) {
                case AMOUNT -> {
                    long delta = 500L * (1 + r.nextInt(6)) * (r.nextBoolean() ? 1 : -1);
                    long x = v.number() + delta;
                    if (x < 6000 || x > 90000) x = v.number() - delta;
                    yield FactValue.amount(x);
                }
                case DATE -> {
                    int d = v.date().getDayOfMonth() + (1 + r.nextInt(5)) * (r.nextBoolean() ? 1 : -1);
                    if (d < 1 || d > 28) d = v.date().getDayOfMonth() - (d - v.date().getDayOfMonth());
                    yield FactValue.date(v.date().withDayOfMonth(d));
                }
                case DURATION -> {
                    long x = v.number() + (1 + r.nextInt(3)) * (r.nextBoolean() ? 1 : -1);
                    if (x < 2) x = v.number() + (v.number() - x);
                    yield FactValue.duration(x, v.unit());
                }
                case NAME -> {
                    List<Names.Person> family = names.sameFamily(v.personId());
                    family.removeIf(p -> taken.people.contains(p.id()));
                    if (family.isEmpty()) throw new IllegalStateException("no free family member for lookalike");
                    yield FactValue.name(family.get(r.nextInt(family.size())).id());
                }
                case CLAUSE_NUMBER -> {
                    String[] parts = v.clause().split("\\.");
                    int minor = 1 + r.nextInt(9);
                    yield FactValue.clause(Integer.parseInt(parts[0]), minor);
                }
                case PERCENTAGE -> {
                    long x = v.number() + (1 + r.nextInt(4)) * (r.nextBoolean() ? 1 : -1);
                    if (x < 2) x = v.number() + (v.number() - x);
                    yield FactValue.percentage(x);
                }
                case SAMPLE_SIZE -> {
                    String s = Long.toString(v.number());
                    long x;
                    int i = r.nextInt(s.length() - 1);
                    char[] c = s.toCharArray();
                    char tmp = c[i];
                    c[i] = c[i + 1];
                    c[i + 1] = tmp;
                    x = Long.parseLong(new String(c));
                    if (x == v.number() || c[0] == '0' || x < 150) {
                        long pct = 5 + r.nextInt(11);
                        x = v.number() + v.number() * pct / 100 * (r.nextBoolean() ? 1 : -1);
                    }
                    yield FactValue.sampleSize(validSampleSize(Math.max(150, x)));
                }
            };
            // A lookalike for a NAME shares the family on purpose, so bypass the family check.
            if (!taken.has(look)) {
                taken.canonical.computeIfAbsent(look.type(), t -> new HashSet<>()).add(look.canonical());
                if (look.type() == FactType.NAME) taken.people.add(look.personId());
                return look;
            }
        }
        throw new IllegalStateException("could not find a lookalike for " + v.canonical());
    }

    /** Every whole number that appears inside any fact value or absent value of this document. */
    private static Set<Integer> forbiddenNumbers(List<Fact> facts, List<QuestionPlan> questions) {
        List<FactValue> values = new ArrayList<>();
        for (Fact f : facts) values.add(f.value());
        for (QuestionPlan q : questions) if (q.absentValue() != null) values.add(q.absentValue());
        Set<Integer> out = new TreeSet<>();
        for (FactValue v : values) {
            switch (v.type()) {
                case AMOUNT, PERCENTAGE, SAMPLE_SIZE, DURATION -> {
                    if (v.number() < Integer.MAX_VALUE) out.add((int) v.number());
                }
                case DATE -> {
                    out.add(v.date().getDayOfMonth());
                    out.add(v.date().getYear());
                }
                case CLAUSE_NUMBER -> {
                    for (String part : v.clause().split("\\.")) out.add(Integer.parseInt(part));
                }
                case NAME -> {
                    // names contain no numbers
                }
            }
        }
        // The mock's invented answers use 97 and 99; keep them out of filler too.
        out.add(97);
        out.add(99);
        return out;
    }

    /** A small number for a {num} slot in filler, never equal to a number used by a fact. */
    private static int pickFillerNumber(Random r, Set<Integer> forbidden) {
        List<Integer> allowed = new ArrayList<>();
        for (int i = 2; i <= 12; i++) if (!forbidden.contains(i)) allowed.add(i);
        if (allowed.isEmpty()) {
            for (int i = 13; i <= 60; i++) if (!forbidden.contains(i)) allowed.add(i);
        }
        return allowed.get(r.nextInt(allowed.size()));
    }

    static int combos(LanguagePack.Topic t) {
        int c = 1;
        for (List<String> slot : t.slots()) c *= slot.size();
        return c;
    }

    static List<Integer> decode(int combo, LanguagePack.Topic t) {
        List<Integer> v = new ArrayList<>();
        for (List<String> slot : t.slots()) {
            v.add(combo % slot.size());
            combo /= slot.size();
        }
        return v;
    }

    private static int countNumSlots(LanguagePack.Topic t, List<Integer> variants) {
        int count = 0;
        for (int k = 0; k < t.slots().size(); k++) {
            Matcher m = NUM_SLOT.matcher(t.slots().get(k).get(variants.get(k)));
            while (m.find()) count++;
        }
        return count;
    }

    private static int closest(double[] frac, double wanted) {
        int best = 0;
        for (int b = 1; b < frac.length; b++) {
            if (Math.abs(frac[b] - wanted) < Math.abs(frac[best] - wanted)) best = b;
        }
        return best;
    }

    private static int clamp(int x, int lo, int hi) {
        return Math.max(lo, Math.min(hi, x));
    }
}
