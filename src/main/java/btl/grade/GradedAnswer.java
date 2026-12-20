package btl.grade;

import btl.core.FactType;
import btl.core.Label;
import btl.core.Position;
import btl.core.QuestionKind;

/**
 * The grade for one question in one call.
 *
 * @param questionId        1 to 8
 * @param kind              FOUND, LOOKALIKE or ABSENT
 * @param factType          type of value asked for
 * @param position          START / MIDDLE / END, or NONE
 * @param attributeId       which fact was asked about
 * @param label             the grade
 * @param answer            the model's answer exactly as written ("" if missing)
 * @param quote             the model's quote exactly as written ("" if missing)
 * @param parsedValue       the value read from the answer in canonical form, or null
 * @param quoteScore        0..1, how closely the quote matches the document (0 if no quote)
 * @param quoteInDocument   quoteScore >= threshold
 * @param correctUngrounded label is CORRECT for a FOUND/LOOKALIKE question, but the quote
 *                          is missing or not in the document
 */
public record GradedAnswer(
        int questionId,
        QuestionKind kind,
        FactType factType,
        Position position,
        String attributeId,
        Label label,
        String answer,
        String quote,
        String parsedValue,
        double quoteScore,
        boolean quoteInDocument,
        boolean correctUngrounded) {
}
