package btl.core;

/**
 * One question about one document, together with its ground truth.
 *
 * IMPORTANT: real model clients only ever receive the question TEXT inside the prompt.
 * The answer fields below are used by the grader and by MockModelClient only.
 *
 * Java tip: a "record" is a small class whose fields are set once in the constructor
 * and never change. Java writes the getters for us: question.id(), question.text(), ...
 *
 * @param id                 1 to 8, the id the model must use in its JSON answer
 * @param kind               FOUND, LOOKALIKE or ABSENT
 * @param factType           what kind of value is asked for
 * @param position           START / MIDDLE / END, or NONE for ABSENT questions
 * @param attributeId        which fact is asked about, e.g. "L_RENT" (monthly rent)
 * @param text               the question as shown to the model, in the document's language
 * @param answer             the correct value exactly as written in the document; null for ABSENT
 * @param answerCanonical    the correct value in comparable form (e.g. "45000"); null for ABSENT
 * @param lookalike          the near-duplicate wrong value as written; null unless LOOKALIKE
 * @param lookalikeCanonical the near-duplicate in comparable form; null unless LOOKALIKE
 * @param sourceSentence     the sentence in the document that contains the answer; null for ABSENT
 */
public record Question(
        int id,
        QuestionKind kind,
        FactType factType,
        Position position,
        String attributeId,
        String text,
        String answer,
        String answerCanonical,
        String lookalike,
        String lookalikeCanonical,
        String sourceSentence) {
}
