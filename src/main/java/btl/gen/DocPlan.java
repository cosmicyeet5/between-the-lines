package btl.gen;

import btl.core.FactType;
import btl.core.Position;
import btl.core.QuestionKind;

import java.util.List;

/**
 * The language-neutral recipe for one document. Rendering the same plan in English,
 * Hindi, Hinglish, Marathi and Gujarati gives the same content and the same facts in
 * the same places: that is what makes the language comparison "paired".
 *
 * @param docId          e.g. "d04k-1-research"
 * @param docType        "legal" or "research"
 * @param nominalTokens  1000, 4000, 16000 or 50000 (English tokens)
 * @param index          0 to docsPerCell-1
 * @param seed           the random seed this plan was built from
 * @param attempt        how many earlier plans were rejected by the checks (usually 0)
 * @param landlordId     legal documents only: person id of the landlord, else null
 * @param tenantId       legal documents only: person id of the tenant, else null
 * @param cityId         city used in the document
 * @param body           paragraphs in order (after the title and opening paragraph)
 * @param questions      the 8 questions in the order they are asked (already shuffled)
 */
public record DocPlan(
        String docId,
        String docType,
        int nominalTokens,
        int index,
        long seed,
        int attempt,
        String landlordId,
        String tenantId,
        String cityId,
        List<Item> body,
        List<QuestionPlan> questions) {

    /** What a planted fact is for. */
    public enum Role {
        /** The fact a question asks about. */
        TARGET,
        /** The near-duplicate wrong value for a LOOKALIKE question. */
        DECOY,
        /** Another fact of the same type, so an ABSENT question is not obviously off-topic. */
        NEIGHBOUR
    }

    /** A body paragraph: either filler or a planted fact. Exactly one of the two is non-null. */
    public record Item(Filler filler, Fact fact) {
        public static Item of(Filler f) {
            return new Item(f, null);
        }

        public static Item of(Fact f) {
            return new Item(null, f);
        }
    }

    /**
     * A filler paragraph: topic number plus which sentence variant to use in each slot.
     * nums holds the value for each {num} slot, in order; numNative says whether that
     * number is written with native digits (Hindi, Marathi, Gujarati only).
     */
    public record Filler(int topicIndex, List<Integer> variants, List<Integer> nums, List<Boolean> numNative) {
    }

    /** A planted fact: its sentence, its value and the companion sentence that follows it. */
    public record Fact(String attributeId, int sentenceIndex, FactValue value, boolean nativeDigits,
                       int companionIndex, Role role) {
    }

    /**
     * One question.
     *
     * @param kind              FOUND, LOOKALIKE or ABSENT
     * @param position          START/MIDDLE/END as planned (NONE for ABSENT)
     * @param attributeId       the attribute asked about
     * @param type              its fact type
     * @param target            the right value (null for ABSENT)
     * @param lookalike         the near-duplicate (LOOKALIKE only)
     * @param decoyAttributeId  the attribute carrying the near-duplicate (LOOKALIKE only)
     * @param absentValue       ABSENT only: a plausible value that must appear NOWHERE in the document
     * @param decoySide         LOOKALIKE only: "before" or "after" the target
     * @param decoyDistance     LOOKALIKE only: distance in paragraph boundaries
     */
    public record QuestionPlan(
            QuestionKind kind,
            Position position,
            String attributeId,
            FactType type,
            FactValue target,
            FactValue lookalike,
            String decoyAttributeId,
            FactValue absentValue,
            String decoySide,
            int decoyDistance) {
    }
}
