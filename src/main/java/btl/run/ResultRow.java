package btl.run;

import btl.gen.Renderer;
import btl.grade.GradedAnswer;

import java.util.List;

/**
 * One line of results/results.jsonl: everything about one model call.
 * The raw reply is kept so any answer can be checked by hand later.
 */
public record ResultRow(
        String key,
        String time,
        String provider,
        String model,
        String modelVersion,
        String docId,
        String docType,
        String language,
        int nominalTokens,
        boolean injected,
        int chars,
        int estimatedTokens,
        int inputTokens,
        int outputTokens,
        int thinkingTokens,
        long latencyMs,
        String finishReason,
        String infraLabel,
        String errorMessage,
        int attempts,
        String rawText,
        List<GradedAnswer> answers,
        List<Renderer.QuestionDetail> details) {

    /** The same call with new grades. */
    public ResultRow withAnswers(List<GradedAnswer> newAnswers) {
        return new ResultRow(key, time, provider, model, modelVersion, docId, docType, language, nominalTokens, injected,
                chars, estimatedTokens, inputTokens, outputTokens, thinkingTokens, latencyMs, finishReason, infraLabel,
                errorMessage, attempts, rawText, newAnswers, details);
    }

    /** True if this call does not need to be made again on resume. */
    public boolean isDone() {
        return infraLabel == null || infraLabel.equals("BLOCKED") || infraLabel.equals("TRUNCATED")
                || infraLabel.equals("SKIPPED_TOO_LONG");
    }
}
