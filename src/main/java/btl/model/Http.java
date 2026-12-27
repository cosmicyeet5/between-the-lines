package btl.model;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tiny wrapper around java.net.http for JSON POSTs. Bodies are always UTF-8.
 * Keys are passed in headers only and are never logged or returned.
 */
final class Http {

    private Http() {
    }

    static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(30))
            .build();

    /** Long documents in Indic scripts can take minutes on a free tier. */
    static final Duration TIMEOUT = Duration.ofMinutes(6);

    record Result(int status, String body, long latencyMs, Optional<String> retryAfter, String error) {
        boolean ok() {
            return error == null && status >= 200 && status < 300;
        }
    }

    static Result postJson(String url, Map<String, String> headers, String json) {
        return postJson(url, headers, json, TIMEOUT);
    }

    static Result postJson(String url, Map<String, String> headers, String json, Duration timeout) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url))
                .timeout(timeout)
                .header("Content-Type", "application/json; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8));
        headers.forEach(b::header);
        long start = System.nanoTime();
        try {
            HttpResponse<String> r = CLIENT.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            long ms = (System.nanoTime() - start) / 1_000_000;
            return new Result(r.statusCode(), r.body(), ms, r.headers().firstValue("retry-after"), null);
        } catch (IOException e) {
            long ms = (System.nanoTime() - start) / 1_000_000;
            return new Result(-1, "", ms, Optional.empty(), e.getClass().getSimpleName() + ": " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Result(-1, "", 0, Optional.empty(), "interrupted");
        }
    }

    /** "Retry-After: 12" (seconds) to milliseconds; 0 if missing or not a number. */
    static long retryAfterMs(Optional<String> header) {
        if (header.isEmpty()) return 0;
        try {
            return (long) (Double.parseDouble(header.get().trim()) * 1000);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static final Pattern RETRY_DELAY = Pattern.compile("\"retryDelay\"\\s*:\\s*\"(\\d+(?:\\.\\d+)?)s\"");

    /** Gemini puts the wait in the error body: "retryDelay": "37s". */
    static long retryDelayInBody(String body) {
        Matcher m = RETRY_DELAY.matcher(body == null ? "" : body);
        return m.find() ? (long) (Double.parseDouble(m.group(1)) * 1000) : 0;
    }

    /** A short, single-line excerpt of an error body for the log (never contains our key). */
    static String excerpt(String body) {
        if (body == null) return "";
        String s = body.replaceAll("\\s+", " ").trim();
        return s.length() > 400 ? s.substring(0, 400) + "..." : s;
    }

    static String lower(String s) {
        return s == null ? "" : s.toLowerCase(java.util.Locale.ROOT);
    }
}
