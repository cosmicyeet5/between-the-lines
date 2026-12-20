package btl.model;

import btl.core.ModelRequest;
import btl.core.ModelResponse;

/**
 * One AI model provider. Each provider (Gemini, Ollama, Claude, ...) is one class
 * that implements this interface, so the rest of the program never needs to know
 * which provider it is talking to.
 *
 * Java tip: an interface lists methods without bodies. A class that "implements"
 * it must write all of them.
 */
public interface ModelClient {

    /** Short provider name used in results and the report, e.g. "gemini". */
    String name();

    /** The model name from the config, e.g. a Gemini Flash-Lite model id. */
    String model();

    /** True if calling this provider sends data over the internet (needs confirmFreeTier). */
    boolean isCloud();

    /**
     * Largest prompt this model accepts, in tokens. 0 means "no known limit".
     * The runner labels longer documents SKIPPED_TOO_LONG instead of calling.
     */
    int maxInputTokens();

    /**
     * Sends one request and returns the reply. Must NOT throw for normal provider
     * errors: return ModelResponse.infra(...) instead, so the run can continue.
     */
    ModelResponse call(ModelRequest request);
}
