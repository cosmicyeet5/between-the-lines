package btl.gen;

import btl.core.Question;
import btl.gen.DocPlan.Fact;
import btl.gen.DocPlan.Filler;
import btl.gen.DocPlan.Item;
import btl.gen.DocPlan.QuestionPlan;
import btl.lang.Digits;
import btl.lang.Lang;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Turns a DocPlan into the text of a document in one language, and records exactly
 * where each fact ended up (character offsets) plus the questions in that language.
 */
public class Renderer {

    private final LanguagePack pack;
    private final Names names;
    private final Lang lang;

    public Renderer(LanguagePack pack, Names names, Lang lang) {
        this.pack = pack;
        this.names = names;
        this.lang = lang;
    }

    /** Where one fact landed in the rendered text. */
    public record Placed(String attributeId, String type, String role, String value, String canonical,
                         boolean nativeDigits, int charStart, double relativePosition, int paragraphIndex,
                         String sentence) {
    }

    /** A rendered document plus everything the grader needs. */
    public record RenderedDoc(String docId, String docType, String language, int nominalTokens, long seed,
                              int attempt, String text, int chars, int estimatedTokens,
                              List<Placed> facts, List<Question> questions, List<QuestionDetail> details) {
    }

    /** Extra facts about each question kept for the report (not needed for grading). */
    public record QuestionDetail(int id, String decoyAttributeId, String decoySide, int decoyDistanceParagraphs,
                                 int decoyDistanceChars, String absentValueCanonical, double actualRelativePosition) {
    }

    public RenderedDoc render(DocPlan plan) {
        String type = plan.docType();
        LanguagePack.Frame frame = pack.frames.get(type);
        StringBuilder sb = new StringBuilder();
        sb.append(fill(frame.title(), plan, null)).append("\n\n");
        sb.append(fill(frame.intro(), plan, null));

        List<Placed> placed = new ArrayList<>();
        int paragraph = 1;
        for (Item item : plan.body()) {
            sb.append("\n\n");
            paragraph++;
            if (item.filler() != null) {
                sb.append(fillerParagraph(type, item.filler(), plan.landlordId(), plan.tenantId(), plan.cityId()));
            } else {
                Fact f = item.fact();
                String sentence = factSentence(type, f, plan.landlordId(), plan.tenantId(), plan.cityId());
                int start = sb.length();
                sb.append(sentence).append(' ').append(fill(frame.companions().get(f.companionIndex()), plan, null));
                placed.add(new Placed(f.attributeId(), f.value().type().name(), f.role().name(),
                        f.value().render(lang, f.nativeDigits(), names), f.value().canonical(),
                        f.nativeDigits() && lang.nativeDigits, start, 0, paragraph, sentence));
            }
        }
        sb.append('\n');
        String text = sb.toString();
        int chars = text.length();

        // Fill in relative positions now that the total length is known.
        List<Placed> facts = new ArrayList<>();
        for (Placed p : placed) {
            facts.add(new Placed(p.attributeId(), p.type(), p.role(), p.value(), p.canonical(), p.nativeDigits(),
                    p.charStart(), round4((double) p.charStart() / chars), p.paragraphIndex(), p.sentence()));
        }

        List<Question> questions = new ArrayList<>();
        List<QuestionDetail> details = new ArrayList<>();
        int id = 1;
        for (QuestionPlan q : plan.questions()) {
            String questionText = pack.facts.get(type).get(q.attributeId()).question();
            Placed target = find(facts, q.attributeId());
            Placed decoy = q.decoyAttributeId() == null ? null : find(facts, q.decoyAttributeId());
            questions.add(new Question(id, q.kind(), q.type(), q.position(), q.attributeId(), questionText,
                    target == null ? null : target.value(),
                    target == null ? null : target.canonical(),
                    decoy == null ? null : decoy.value(),
                    decoy == null ? null : decoy.canonical(),
                    target == null ? null : target.sentence()));
            details.add(new QuestionDetail(id, q.decoyAttributeId(), q.decoySide(), q.decoyDistance(),
                    (target == null || decoy == null) ? 0 : Math.abs(decoy.charStart() - target.charStart()),
                    q.absentValue() == null ? null : q.absentValue().canonical(),
                    target == null ? -1 : target.relativePosition()));
            id++;
        }
        int estTokens = (int) Math.round(chars / lang.estimatedCharsPerToken());
        return new RenderedDoc(plan.docId(), type, lang.code, plan.nominalTokens(), plan.seed(), plan.attempt(),
                text, chars, estTokens, facts, questions, details);
    }

    // ------------------------------------------------------------------ pieces

    /** Length of title + opening paragraph, used by the generator to size documents. */
    int frameLength(String docType, String landlord, String tenant, String city) {
        LanguagePack.Frame f = pack.frames.get(docType);
        return fill(f.title(), landlord, tenant, city, null).length() + 2
                + fill(f.intro(), landlord, tenant, city, null).length();
    }

    String fillerParagraph(String docType, Filler f, String landlord, String tenant, String city) {
        LanguagePack.Topic topic = pack.paragraphs.get(docType).get(f.topicIndex());
        List<String> numbers = new ArrayList<>();
        for (int i = 0; i < f.nums().size(); i++) {
            String n = Integer.toString(f.nums().get(i));
            numbers.add(f.numNative().get(i) && lang.nativeDigits ? Digits.toNative(n, lang) : n);
        }
        Iterator<String> nums = numbers.iterator();
        List<String> sentences = new ArrayList<>();
        for (int k = 0; k < topic.slots().size(); k++) {
            sentences.add(fill(topic.slots().get(k).get(f.variants().get(k)), landlord, tenant, city, nums));
        }
        return String.join(" ", sentences);
    }

    String factSentence(String docType, Fact f, String landlord, String tenant, String city) {
        LanguagePack.Attribute a = pack.facts.get(docType).get(f.attributeId());
        String s = a.sentences().get(f.sentenceIndex()).replace("{value}", f.value().render(lang, f.nativeDigits(), names));
        return fill(s, landlord, tenant, city, null);
    }

    String factParagraph(String docType, Fact f, String landlord, String tenant, String city) {
        LanguagePack.Frame frame = pack.frames.get(docType);
        return factSentence(docType, f, landlord, tenant, city) + " "
                + fill(frame.companions().get(f.companionIndex()), landlord, tenant, city, null);
    }

    private String fill(String template, DocPlan plan, Iterator<String> nums) {
        return fill(template, plan.landlordId(), plan.tenantId(), plan.cityId(), nums);
    }

    private String fill(String template, String landlord, String tenant, String city, Iterator<String> nums) {
        String s = template;
        if (s.contains("{landlord}")) s = s.replace("{landlord}", names.render(landlord, lang));
        if (s.contains("{tenant}")) s = s.replace("{tenant}", names.render(tenant, lang));
        if (s.contains("{city}")) s = s.replace("{city}", names.renderCity(city, lang));
        while (s.contains("{num}")) {
            if (nums == null || !nums.hasNext()) throw new IllegalStateException("missing number for {num}");
            s = s.replaceFirst("\\{num}", nums.next());
        }
        return s;
    }

    private static Placed find(List<Placed> facts, String attributeId) {
        for (Placed p : facts) if (p.attributeId().equals(attributeId)) return p;
        return null;
    }

    private static double round4(double x) {
        return Math.round(x * 10000) / 10000.0;
    }
}
