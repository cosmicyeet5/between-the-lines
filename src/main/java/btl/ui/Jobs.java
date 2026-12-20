package btl.ui;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

/**
 * Runs one command at a time in a background thread and keeps everything it prints,
 * so the browser can show a live log. Only one job can run at once, matching the
 * single-threaded runner.
 */
public final class Jobs {

    /** What the status endpoint reports. */
    public record Status(boolean running, String job, String started, String result, long logSize) {
    }

    public interface Task {
        void run() throws Exception;
    }

    private static final int MAX_LOG = 2_000_000;

    private final Object lock = new Object();
    private final ByteArrayOutputStream log = new ByteArrayOutputStream();
    private long logBase = 0;   // bytes dropped from the front when the log got too long
    private Thread thread;
    private String job = "";
    private String started = "";
    private String result = "";

    /** Sends System.out and System.err to the console AND to the log. Call once. */
    public void captureOutput() {
        PrintStream consoleOut = System.out;
        PrintStream consoleErr = System.err;
        System.setOut(new PrintStream(new Tee(consoleOut), true, StandardCharsets.UTF_8));
        System.setErr(new PrintStream(new Tee(consoleErr), true, StandardCharsets.UTF_8));
    }

    private final class Tee extends OutputStream {
        private final OutputStream console;

        Tee(OutputStream console) {
            this.console = console;
        }

        @Override
        public void write(int b) throws IOException {
            write(new byte[]{(byte) b}, 0, 1);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            console.write(b, off, len);
            synchronized (lock) {
                log.write(b, off, len);
                if (log.size() > MAX_LOG) {
                    byte[] all = log.toByteArray();
                    int keep = MAX_LOG / 2;
                    logBase += all.length - keep;
                    log.reset();
                    log.write(all, all.length - keep, keep);
                }
            }
        }

        @Override
        public void flush() throws IOException {
            console.flush();
        }
    }

    /** Starts a job. Returns false if another job is still running. */
    public boolean start(String name, Task task) {
        synchronized (lock) {
            if (thread != null && thread.isAlive()) return false;
            job = name;
            started = Instant.now().toString();
            result = "";
            thread = new Thread(() -> {
                System.out.println("\n=== " + name + " started ===");
                String outcome;
                try {
                    task.run();
                    outcome = "finished";
                } catch (InterruptedException e) {
                    outcome = "stopped";
                } catch (Exception e) {
                    String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                    System.out.println("ERROR: " + msg);
                    outcome = "failed: " + msg.lines().findFirst().orElse("");
                }
                System.out.println("=== " + name + " " + outcome + " ===");
                synchronized (lock) {
                    result = outcome;
                }
            }, "btl-job");
            thread.setDaemon(true);
            thread.start();
            return true;
        }
    }

    /** Asks the running job to stop. Calls stop between requests (or while waiting). */
    public void stop() {
        synchronized (lock) {
            if (thread != null && thread.isAlive()) {
                System.out.println("Stop requested: the job stops at its next wait or call.");
                thread.interrupt();
            }
        }
    }

    public Status status() {
        synchronized (lock) {
            boolean running = thread != null && thread.isAlive();
            return new Status(running, job, started, result, logBase + log.size());
        }
    }

    /** Log text from a byte offset onwards, and the offset to ask for next time. */
    public String[] logFrom(long from) {
        synchronized (lock) {
            byte[] all = log.toByteArray();
            long start = Math.max(from, logBase) - logBase;
            if (start > all.length) start = all.length;
            // Never start in the middle of a multi-byte character (Hindi, Gujarati).
            while (start > 0 && start < all.length && (all[(int) start] & 0xC0) == 0x80) start--;
            String text = new String(all, (int) start, all.length - (int) start, StandardCharsets.UTF_8);
            return new String[]{text, Long.toString(logBase + all.length)};
        }
    }

    /** For tests: waits for the current job to end. */
    public void await(long millis) throws InterruptedException {
        Thread t;
        synchronized (lock) {
            t = thread;
        }
        if (t != null) t.join(millis);
    }
}
