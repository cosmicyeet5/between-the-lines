package btl.core;

/**
 * What came back from one model call. Every field is logged to the results file.
 *
 * @param rawText          the model's full reply text, unchanged
 * @param finishReason     the provider's reason for stopping (e.g. "STOP", "MAX_TOKENS")
 * @param inputTokens      prompt tokens as reported by the provider (-1 if unknown)
 * @param outputTokens     answer tokens as reported (-1 if unknown)
 * @param thinkingTokens   "thinking" tokens as reported (0 if none, -1 if unknown)
 * @param latencyMs        wall-clock time for the call
 * @param modelVersion     the exact model version string the provider says it used
 * @param infraLabel       null if the call worked; otherwise RATE_LIMITED, API_ERROR,
 *                         BLOCKED, TRUNCATED or SKIPPED_TOO_LONG
 * @param errorMessage     short explanation when infraLabel is set (never contains keys)
 * @param stopProvider     true when the provider said "billing" or "quota used up":
 *                         the runner must stop calling this provider
 * @param retryAfterMs     for RATE_LIMITED: how long the provider asked us to wait (0 if not said)
 */
public record ModelResponse(
        String rawText,
        String finishReason,
        int inputTokens,
        int outputTokens,
        int thinkingTokens,
        long latencyMs,
        String modelVersion,
        Label infraLabel,
        String errorMessage,
        boolean stopProvider,
        long retryAfterMs) {

    /** A successful reply. */
    public static ModelResponse ok(String rawText, String finishReason, int in, int out,
                                   int thinking, long latencyMs, String modelVersion) {
        return new ModelResponse(rawText, finishReason, in, out, thinking, latencyMs,
                modelVersion, null, null, false, 0);
    }

    /** A call that failed for a reason that is not the model's fault. */
    public static ModelResponse infra(Label label, String message, long latencyMs, boolean stopProvider) {
        if (!label.isInfrastructure()) {
            throw new IllegalArgumentException(label + " is not an infrastructure label");
        }
        return new ModelResponse("", "", -1, -1, -1, latencyMs, "", label, message, stopProvider, 0);
    }

    /** A rate-limit reply, with the wait the provider asked for (0 if unknown). */
    public static ModelResponse rateLimited(String message, long latencyMs, long retryAfterMs, boolean stopProvider) {
        return new ModelResponse("", "", -1, -1, -1, latencyMs, "", Label.RATE_LIMITED, message, stopProvider,
                retryAfterMs);
    }

    /** A reply that came back but cannot be scored (cut off, blocked). The text is kept for the log. */
    public static ModelResponse infraWithText(Label label, String message, String rawText, String finishReason,
                                              int in, int out, int thinking, long latencyMs, String modelVersion) {
        if (!label.isInfrastructure()) {
            throw new IllegalArgumentException(label + " is not an infrastructure label");
        }
        return new ModelResponse(rawText, finishReason, in, out, thinking, latencyMs, modelVersion, label, message,
                false, 0);
    }
}
