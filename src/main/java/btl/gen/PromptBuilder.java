package btl.gen;

import btl.core.Question;

import java.util.List;

/** Builds the text sent to a model: instructions + document + numbered questions, all in one language. */
public final class PromptBuilder {

    private PromptBuilder() {
    }

    public static String build(LanguagePack pack, String documentText, List<Question> questions) {
        StringBuilder qs = new StringBuilder();
        for (Question q : questions) {
            qs.append(q.id()).append(". ").append(q.text()).append('\n');
        }
        // Questions first, document last: the document is never searched for placeholders.
        return pack.prompt.replace("{questions}", qs.toString().trim()).replace("{document}", documentText.trim());
    }
}
