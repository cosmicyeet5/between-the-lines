package btl.ui;

import btl.Main;
import btl.site.SiteBuilder;

import java.io.IOException;
import java.nio.file.Path;

/** The export-site command: writes the public site as plain files. See btl.site.SiteBuilder. */
public final class StaticSite {

    private StaticSite() {
    }

    /** Usage: run.bat export-site [folder]   (default: site/) */
    public static void export(String[] args) throws IOException {
        Path out = Path.of(args.length > 1 ? args[1] : "site");
        System.out.println("Wrote the site with " + build(out) + " test documents to " + out.toAbsolutePath());
    }

    /** Builds the site, making the test documents first if this copy of the project has none. */
    static int build(Path out) throws IOException {
        if (WebUi.documents().isEmpty()) Main.generate(new String[]{"generate"});
        return SiteBuilder.build(out);
    }
}
