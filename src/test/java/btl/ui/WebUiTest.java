package btl.ui;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.PrintStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Starts the UI on a free port and checks the page, the token guard, the file whitelist and a job. */
class WebUiTest {

    static WebUi ui;
    static String base;
    static PrintStream out;
    static PrintStream err;
    static final HttpClient HTTP = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();

    @BeforeAll
    static void start() throws Exception {
        out = System.out;
        err = System.err;
        ui = new WebUi();
        ui.jobs.captureOutput();
        base = "http://localhost:" + ui.listen(0);
    }

    @AfterAll
    static void stop() {
        ui.stopServer();
        System.setOut(out);
        System.setErr(err);
    }

    static HttpResponse<String> get(String path) throws Exception {
        return HTTP.send(HttpRequest.newBuilder(URI.create(base + path)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    static HttpResponse<String> post(String path, String form) throws Exception {
        return HTTP.send(HttpRequest.newBuilder(URI.create(base + path))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form)).build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void startPageShowsStepsAndCarriesTheToken() throws Exception {
        HttpResponse<String> r = get("/");
        assertEquals(200, r.statusCode());
        assertTrue(r.body().contains("<meta charset=\"utf-8\">"));
        assertTrue(r.body().contains("Generate documents"));
        assertTrue(r.body().contains("value=\"" + ui.token + "\""));
    }

    @Test
    void postWithoutTheRightTokenIsRefused() throws Exception {
        assertEquals(403, post("/run", "action=check-config").statusCode());
        assertEquals(403, post("/run", "action=check-config&token=wrong").statusCode());
        assertEquals(403, post("/stop", "token=").statusCode());
    }

    @Test
    void onlyWhitelistedFilesAreServed() throws Exception {
        assertEquals(404, get("/config.jsonc").statusCode());
        assertEquals(404, get("/reports/../../config.jsonc").statusCode());
        assertTrue(get("/doc?id=../../etc&lang=en").body().contains("Unknown document"));
    }

    @Test
    void runsAJobAndStreamsItsOutput() throws Exception {
        HttpResponse<String> r = post("/run", "action=check-config&token=" + ui.token);
        assertEquals(303, r.statusCode());
        ui.jobs.await(30_000);
        Jobs.Status s = ui.jobs.status();
        assertFalse(s.running());
        assertEquals("finished", s.result());
        HttpResponse<String> log = get("/api/log?from=0");
        assertTrue(log.body().contains("confirmFreeTier"), log.body());
        assertTrue(Long.parseLong(log.headers().firstValue("X-Next-Offset").orElse("0")) > 0);
        assertTrue(get("/api/status").body().contains("\"running\":false"));
    }

    @Test
    void readOnlyCopyHasNoFormsAndMarksSampleData(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir)
            throws Exception {
        java.nio.file.Path out = dir.resolve("site");
        StaticSite.export(new String[]{"export-site", out.toString()});
        String index = java.nio.file.Files.readString(out.resolve("index.html"));
        assertFalse(index.contains("<form"), "no buttons that could start a run");
        assertFalse(index.contains("GEMINI_API_KEY"), "says nothing about keys");
        assertTrue(index.contains("No real AI model has been tested yet"));
        java.nio.file.Path report = out.resolve("reports").resolve("sample.html");
        if (java.nio.file.Files.exists(report)) {
            assertTrue(java.nio.file.Files.readString(report).contains("Sample data."));
        }
    }
}
