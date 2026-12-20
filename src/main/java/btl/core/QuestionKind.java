package btl.core;

/** The three kinds of question we ask about every document (8 questions per document). */
public enum QuestionKind {
    /** The fact is in the document once. 3 per document: start, middle, end. */
    FOUND,
    /** The fact is in the document, and a near-duplicate wrong value is elsewhere. 3 per document. */
    LOOKALIKE,
    /** The fact is NOT in the document. The right answer is NOT_FOUND. 2 per document. */
    ABSENT
}
