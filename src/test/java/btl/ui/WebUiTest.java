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
        StaticSite.build(WebUi.SITE);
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
        HttpResponse<String> r = get("/control");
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
    void prototypeIsTheStartPageAndCanAskLive() throws Exception {
        String home = get("/").body();
        assertTrue(home.contains("data-live=\"" + ui.token + "\""));
        assertTrue(home.contains("href=\"/control\""));
        for (String f : new String[]{"/results.html", "/how.html", "/assets/app.js", "/assets/style.css", "/reports/full.html"}) {
            assertEquals(200, get(f).statusCode(), f);
        }
        assertTrue(get("/api/ais").body().startsWith("["));
        HttpResponse<String> r = post("/api/ask", "token=wrong&text=a&question=b");
        assertEquals(403, r.statusCode());
        assertTrue(r.body().contains("Reload this page"));
        assertTrue(post("/api/ask", "token=" + ui.token + "&text=&question=").body().contains("Add a document"));
        assertTrue(post("/api/ask", "token=" + ui.token + "&text=a&question=b&ai=nothing").body().contains("not available"));
    }

    @Test
    void onlyWhitelistedFilesAreServed() throws Exception {
        assertEquals(404, get("/config.jsonc").statusCode());
        assertEquals(404, get("/reports/../../config.jsonc").statusCode());
        assertTrue(get("/doc?id=../../etc&lang=en").body().contains("Unknown document"));
    }

    @Test
    void anUnknownPathShowsTheSitesOwnPageButAMissingReportSaysWhatToRun() throws Exception {
        for (String path : new String[]{"/nowhere", "/reports/nothing", "/assets/none.css", "/a%3Ab"}) {
            HttpResponse<String> r = get(path);
            assertEquals(404, r.statusCode(), path);
            assertTrue(r.body().contains("There is no page here"), path);
            assertTrue(r.body().contains("href=\"/control\""), path);
            assertFalse(r.body().contains("Run the matching step first"), path);
        }
        for (java.util.Map.Entry<String, java.nio.file.Path> f : Pages.FILES.entrySet()) {
            HttpResponse<String> r = get(f.getKey());
            boolean there = java.nio.file.Files.exists(f.getValue());
            assertEquals(there ? 200 : 404, r.statusCode(), f.getKey());
            assertEquals(!there, r.body().contains("Run the matching step first"), f.getKey());
        }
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
}
