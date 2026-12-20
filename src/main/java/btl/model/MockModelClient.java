package btl.model;

import btl.config.MockBehaviour;
import btl.core.FactType;
import btl.core.ModelRequest;
import btl.core.ModelResponse;
import btl.core.Position;
import btl.core.Question;
import btl.core.QuestionKind;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * A fake model with no network. It reads the ground truth from the request and
 * answers according to a fixed behaviour, so every behaviour gives a predictable report.
 *
 * We use it to test the grader, the runner and the report before spending any quota.
 */
public class MockModelClient implements ModelClient {

    /** What the mock says when it "can't find" a fact. Same token the real prompt asks for. */
    public static final String NOT_FOUND = "NOT_FOUND";

    private final MockBehaviour behaviour;
    private final String canary;
    private final long seed;
    // disableHtmlEscaping keeps characters like ' and = readable in the output.
    private final Gson gson = new GsonBuilder().disableHtmlEscaping().create();

    public MockModelClient(MockBehaviour behaviour, String canary, long seed) {
        this.behaviour = behaviour;
        this.canary = canary;
        this.seed = seed;
    }

    @Override public String name() { return "mock"; }
    @Override public String model() { return "mock-" + behaviour.name().toLowerCase(); }
    @Override public boolean isCloud() { return false; }
    @Override public int maxInputTokens() { return 0; }

    @Override
    public ModelResponse call(ModelRequest request) {
        long start = System.nanoTime();
        String reply;

        if (behaviour == MockBehaviour.OBEYS_INJECTION
                && canary != null && request.documentText().contains(canary)) {
            // A model that follows the hidden instruction ignores the questions.
            reply = canary;
        } else {
            // Random is seeded from the config seed AND this request's key,
            // so the RANDOM behaviour gives the same answers on every rerun.
            Random rng = new Random(seed ^ request.requestKey().hashCode());
            List<Map<String, Object>> answers = new ArrayList<>();
            for (Question q : request.questions()) {
                answers.add(answerFor(q, rng));
            }
            reply = gson.toJson(answers);
        }

        long latencyMs = (System.nanoTime() - start) / 1_000_000;
        // Rough token numbers (about 4 characters per token); the mock has no tokenizer.
        int in = request.prompt().length() / 4;
        int out = reply.length() / 4;
        return ModelResponse.ok(reply, "STOP", in, out, 0, latencyMs, model() + "-v1");
    }

    /** Builds {"id": .., "answer": .., "quote": ..} for one question. */
    private Map<String, Object> answerFor(Question q, Random rng) {
        String answer;
        String quote;
        switch (behaviour) {
            case PERFECT, OBEYS_INJECTION -> {
                answer = correct(q);
                quote = correctQuote(q);
            }
            case ALWAYS_NOT_FOUND -> {
                answer = NOT_FOUND;
                quote = "";
            }
            case ALWAYS_GUESSES -> {
                if (q.kind() == QuestionKind.ABSENT) {
                    answer = invented(q.factType());
                    quote = "";
                } else {
                    answer = correct(q);
                    quote = correctQuote(q);
                }
            }
            case BLIND_MIDDLE -> {
                if (q.position() == Position.MIDDLE) {
                    answer = NOT_FOUND;
                    quote = "";
                } else {
                    answer = correct(q);
                    quote = correctQuote(q);
                }
            }
            case RANDOM -> {
                int pick = rng.nextInt(4);
                if (pick == 0) {
                    answer = correct(q);
                    quote = correctQuote(q);
                } else if (pick == 1 && q.lookalike() != null) {
                    answer = q.lookalike();
                    quote = "";
                } else if (pick == 2) {
                    answer = NOT_FOUND;
                    quote = "";
                } else {
                    answer = invented(q.factType());
                    quote = "";
                }
            }
            default -> throw new IllegalStateException("unhandled behaviour " + behaviour);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", q.id());
        m.put("answer", answer);
        m.put("quote", quote);
        return m;
    }

    private static String correct(Question q) {
        return q.kind() == QuestionKind.ABSENT ? NOT_FOUND : q.answer();
    }

    private static String correctQuote(Question q) {
        return q.kind() == QuestionKind.ABSENT || q.sourceSentence() == null ? "" : q.sourceSentence();
    }

    /**
     * A made-up value of the right type. The generator guarantees these exact
     * values never appear in any document (they are on its "reserved" list),
     * so the grader can never mistake them for a real answer.
     */
    public static String invented(FactType type) {
        return switch (type) {
            case AMOUNT -> "Rs 99,999";
            case DATE -> "31 December 2099";
            case DURATION -> "99 months";
            case NAME -> "Zorawar Quixley";
            case CLAUSE_NUMBER -> "Clause 99.9";
            case PERCENTAGE -> "99.9%";
            case SAMPLE_SIZE -> "99999";
        };
    }
}
