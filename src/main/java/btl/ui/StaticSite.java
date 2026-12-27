package btl.ui;

import btl.Main;
import btl.site.SiteBuilder;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/** The export-site command: writes the public newspaper site as plain files. See btl.site.SiteBuilder. */
public final class StaticSite {

    private StaticSite() {
    }

    /** Usage: run.bat export-site [folder]   (default: site/) */
    public static void export(String[] args) throws IOException {
        Path out = Path.of(args.length > 1 ? args[1] : "site");
        List<String[]> docs = WebUi.documents();
        if (docs.isEmpty()) {
            Main.generate(new String[]{"generate"});
            docs = WebUi.documents();
        }
        int pages = SiteBuilder.build(out, docs);
        System.out.println("Wrote " + pages + " pages to " + out.toAbsolutePath());
    }
}
