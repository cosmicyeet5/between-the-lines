package btl.core;

import java.util.List;

/**
 * Everything a model client needs for one call.
 *
 * @param prompt       the full text sent to the model (instructions + document + questions)
 * @param documentText the document on its own (used for token checks and by the mock)
 * @param questions    the questions WITH ground truth. Real clients must never send these;
 *                     only MockModelClient reads them, to fake its answers.
 * @param language     language code, e.g. "hi"
 * @param requestKey   the unique key of this call, also used to seed the RANDOM mock
 */
public record ModelRequest(
        String prompt,
        String documentText,
        List<Question> questions,
        String language,
        String requestKey) {
}
