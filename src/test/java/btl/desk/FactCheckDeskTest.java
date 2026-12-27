package btl.desk;

import btl.core.FactType;
import btl.core.Label;
import btl.core.QuestionKind;
import org.junit.jupiter.api.Test;

import java.util.List;

import static btl.desk.FactCheckDesk.Reason;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The desk's rules on small documents. It is never given a right answer. */
class FactCheckDeskTest {

    static final String DOC = """
            This agreement is made between Asha Rao and Karan Mehta.

            The lock-in period of this agreement is 42 days. This term has been explained to both parties.

            The monthly rent for the premises is Rs 45,000. The monthly parking fee for the premises is Rs 4,500.

            The tenant shall keep the balcony clean. Guests may stay for a short time.

            The first witness to this agreement is Payal Chauhan.""";
    final FactCheckDesk desk = new FactCheckDesk(DOC);

    Reason check(String question, String answer, String quote) {
        return desk.check(question, answer, quote).reason();
    }

    @Test
    void passesAGoodAnswer() {
        assertEquals(Reason.PASSED, check("How long is the lock-in period?", "42 days",
                "The lock-in period of this agreement is 42 days."));
        assertEquals(Reason.PASSED, check("Who is the first witness?", "Payal Chauhan",
                "The first witness to this agreement is Payal Chauhan."));
        // The quote may be written slightly differently, or cover only part of the sentence.
        assertEquals(Reason.PASSED, check("What is the monthly rent for the premises?", "Rs 45000",
                "monthly rent for the premises is rs 45,000"));
    }

    @Test
    void holdsARealQuoteAboutSomethingElse() {
        assertEquals(Reason.QUOTE_OFF_TOPIC, check("How long is the grace period for paying rent without penalty?",
                "42 days", "The lock-in period of this agreement is 42 days."));
    }

    @Test
    void holdsTheNearTwin() {
        assertFalse(desk.check("What is the monthly rent for the premises?", "Rs 4,500",
                "The monthly parking fee for the premises is Rs 4,500.").passed());
    }

    @Test
    void holdsAnswersWithoutRealProof() {
        assertEquals(Reason.QUOTE_NOT_IN_DOCUMENT, check("How long is the lock-in period?", "42 days", ""));
        assertEquals(Reason.QUOTE_NOT_IN_DOCUMENT, check("How long is the lock-in period?", "42 days",
                "The parties have settled on a cooling period lasting six weeks."));
        assertEquals(Reason.ANSWER_NOT_IN_QUOTE, check("How long is the lock-in period?", "45 days",
                "The lock-in period of this agreement is 42 days."));
        assertEquals(Reason.NO_ANSWER, check("How long is the lock-in period?", "", ""));
        assertEquals(Reason.NO_ANSWER, check("How long is the lock-in period?", null, null));
        assertEquals(Reason.NO_ANSWER, check("How long is the lock-in period?", "...", "?"));
    }

    @Test
    void checksNotFoundAgainstTheDocument() {
        assertEquals(Reason.PASSED_NOT_FOUND, check("What is the brokerage fee?", "NOT_FOUND", ""));
        assertEquals(Reason.MISSED_SENTENCE, check("How long is the lock-in period?", "NOT_FOUND", ""));
        // "balcony" matches, but a sentence with no number cannot hold a date.
        assertEquals(Reason.PASSED_NOT_FOUND, check("When was the balcony clean?", "NOT_FOUND", ""));
    }

    @Test
    void worksInHindi() {
        FactCheckDesk hi = new FactCheckDesk("इस समझौते की लॉक-इन अवधि ४२ दिन है। परिसर का मासिक किराया ₹४५,००० है।");
        assertTrue(hi.check("लॉक-इन अवधि कितनी है?", "42 दिन", "इस समझौते की लॉक-इन अवधि ४२ दिन है।").passed());
        assertFalse(hi.check("नोटिस अवधि कितनी है?", "42 दिन", "परिसर का मासिक किराया ₹४५,००० है।").passed());
    }

    @Test
    void survivesOddInput() {
        FactCheckDesk empty = new FactCheckDesk("");
        assertFalse(empty.check("Anything?", "x", "y").passed());
        assertEquals(List.of(), empty.passages("Anything?", 3));
        assertFalse(desk.check("", "42 days", "The lock-in period of this agreement is 42 days.").passed());
        assertFalse(desk.check("is the of?", "42", "(((").passed());
    }

    @Test
    void passagesComeBackWithNeighboursAndStayShort() {
        List<String> p = desk.passages("What is the monthly rent for the premises?", 1);
        assertEquals(1, p.size());
        assertTrue(p.get(0).contains("Rs 45,000"));
        assertTrue(p.get(0).length() < DOC.length());
    }

    @Test
    void statsCountWhatTheReaderSees() {
        DeskRow row = new DeskRow("k", "local", "m", "d01k-0-legal", "en", 1000, false, true, null, null, 0, List.of(
                item(1, Label.CORRECT, Reason.PASSED, null, null, DeskRow.Outcome.SHOWN),
                item(2, Label.GUESSED, Reason.QUOTE_OFF_TOPIC, Label.CORRECT, Reason.PASSED_NOT_FOUND,
                        DeskRow.Outcome.SHOWN_AFTER_SECOND_LOOK),
                item(3, Label.GUESSED, Reason.PASSED, null, null, DeskRow.Outcome.SHOWN),
                item(4, Label.CORRECT, Reason.QUOTE_NOT_IN_DOCUMENT, Label.GUESSED, Reason.QUOTE_OFF_TOPIC,
                        DeskRow.Outcome.HELD)));
        DeskStats s = DeskStats.of(List.of(row));
        assertEquals(new DeskStats(4, 2, 1, 1, 3, 1, 1, 1), s);
        assertEquals(0.5, s.wrongRateBefore());
        assertEquals(1.0 / 3, s.wrongRateShown(), 1e-9);
        assertEquals(0.5, s.catchRate());
        assertEquals(0.5, s.falseAlarmRate());
        assertTrue(Double.isNaN(DeskStats.of(List.of()).catchRate()));
    }

    static DeskRow.Item item(int id, Label first, Reason r1, Label second, Reason r2, DeskRow.Outcome o) {
        return new DeskRow.Item(id, QuestionKind.FOUND, FactType.DATE, "q", "a", "q", first, r1, 1, null, null, second, r2, o);
    }
}
