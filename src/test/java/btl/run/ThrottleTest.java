package btl.run;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ThrottleTest {

    @Test
    void requestsPerMinute() {
        Throttle t = new Throttle(2, 0, 0);
        t.record(0, 10);
        assertEquals(0, t.waitMs(1_000, 10));
        t.record(1_000, 10);
        assertEquals(59_000, t.waitMs(1_000, 10), "third call must wait for the first to leave the window");
        assertEquals(0, t.waitMs(60_001, 10));
    }

    @Test
    void tokensPerMinute() {
        Throttle t = new Throttle(0, 1000, 0);
        t.record(0, 600);
        assertEquals(0, t.waitMs(10, 400));
        assertEquals(60_000 - 10, t.waitMs(10, 500));
    }

    @Test
    void fixedDelay() {
        Throttle t = new Throttle(0, 0, 2000);
        t.record(0, 1);
        assertEquals(1500, t.waitMs(500, 1));
    }

    @Test
    void perDayIsTheSmallerLimit() {
        assertEquals(450, new Targets.Target(null, 0, 0, 500, 450).perDay());
        assertEquals(500, new Targets.Target(null, 0, 0, 500, 0).perDay());
        assertEquals(0, new Targets.Target(null, 0, 0, 0, 0).perDay());
    }
}
