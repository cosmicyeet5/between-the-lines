package btl.core;

/** The kinds of value we plant. Each one has its own matcher in the grader. */
public enum FactType {
    AMOUNT,        // money, e.g. Rs 45,000
    DATE,          // e.g. 14 March 2027
    DURATION,      // e.g. 11 months
    NAME,          // a person or party name
    CLAUSE_NUMBER, // e.g. Clause 7.3
    PERCENTAGE,    // e.g. 18%
    SAMPLE_SIZE    // e.g. 1,240 participants
}
