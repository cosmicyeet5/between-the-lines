package btl.desk;

import btl.core.FactType;
import btl.core.Label;
import btl.core.QuestionKind;

import java.util.List;

/**
 * One line of results/desk.jsonl: what the fact-check desk did with one model reply.
 *
 * @param key            same key as the reply in results.jsonl
 * @param secondLook     true if held answers were sent back to the model once
 * @param secondLookRaw  the model's second reply, or null
 * @param secondLookMs   how long the second reply took
 */
public record DeskRow(
        String key,
        String provider,
        String model,
        String docId,
        String language,
        int nominalTokens,
        boolean injected,
        boolean secondLook,
        String secondLookRaw,
        String secondLookError,
        long secondLookMs,
        List<Item> items) {

    /** What happened to the answer to one question. */
    public enum Outcome {
        /** Passed the checks the first time and was shown to the reader. */
        SHOWN,
        /** Held, asked again, and the second answer passed the checks. */
        SHOWN_AFTER_SECOND_LOOK,
        /** Never passed. The reader sees "please check this yourself", not the answer. */
        HELD
    }

    /**
     * One question. The labels come from the grader (which knows the right answers) and are used
     * only to measure the desk. The desk itself never sees them.
     */
    public record Item(
            int questionId,
            QuestionKind kind,
            FactType factType,
            String question,
            String firstAnswer,
            String firstQuote,
            Label firstLabel,
            FactCheckDesk.Reason firstReason,
            double firstMatch,
            String secondAnswer,
            String secondQuote,
            Label secondLabel,
            FactCheckDesk.Reason secondReason,
            Outcome outcome) {

        /** The grade of what the reader was shown, or null if the answer was held. */
        public Label shownLabel() {
            return switch (outcome) {
                case SHOWN -> firstLabel;
                case SHOWN_AFTER_SECOND_LOOK -> secondLabel;
                case HELD -> null;
            };
        }
    }
}
