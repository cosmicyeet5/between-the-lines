package btl.run;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Keeps one provider under its per-minute limits. Before each call it waits until
 *  - fewer than rpm calls were made in the last 60 seconds, and
 *  - the tokens sent in the last 60 seconds plus this call's estimate stay under tpm,
 * plus a fixed delay between calls. 0 means "no limit".
 */
public class Throttle {

    private final int rpm;
    private final int tpm;
    private final long delayMs;
    private final Deque<long[]> window = new ArrayDeque<>();   // {time ms, tokens}
    private long lastCall = 0;

    public Throttle(int rpm, int tpm, long delayMs) {
        this.rpm = rpm;
        this.tpm = tpm;
        this.delayMs = delayMs;
    }

    /** How long to wait (ms) before a call of this many tokens may start at time now. */
    long waitMs(long now, int tokens) {
        while (!window.isEmpty() && window.peekFirst()[0] <= now - 60_000) window.pollFirst();
        long wait = Math.max(0, lastCall + delayMs - now);
        if (rpm > 0 && window.size() >= rpm) {
            wait = Math.max(wait, window.peekFirst()[0] + 60_000 - now);
        }
        if (tpm > 0) {
            long used = 0;
            for (long[] w : window) used += w[1];
            if (used + tokens > tpm && !window.isEmpty()) {
                // Wait until enough old calls drop out of the window.
                long need = used + tokens - tpm;
                for (long[] w : window) {
                    need -= w[1];
                    if (need <= 0) {
                        wait = Math.max(wait, w[0] + 60_000 - now);
                        break;
                    }
                }
                if (need > 0) wait = Math.max(wait, window.peekLast()[0] + 60_000 - now);
            }
        }
        return wait;
    }

    /** Blocks until the call may go, then records it. */
    public void acquire(int tokens) throws InterruptedException {
        long wait = waitMs(System.currentTimeMillis(), tokens);
        if (wait > 0) {
            if (wait > 5_000) System.out.printf("    waiting %.0f s for the rate limit...%n", wait / 1000.0);
            Thread.sleep(wait);
        }
        long now = System.currentTimeMillis();
        window.addLast(new long[]{now, tokens});
        lastCall = now;
    }

    /** Records a call made at a given time (used by tests). */
    void record(long now, int tokens) {
        window.addLast(new long[]{now, tokens});
        lastCall = now;
    }
}
