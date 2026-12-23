package com.cloudarc.local;

import java.nio.file.Path;
import java.time.Clock;

/** Command line entry point: {@code serve} (default), {@code samples <dir>} or {@code benchmark <samples> <out>}. */
public final class Main {
    private Main() {
    }

    public static void main(String[] args) throws Exception {
        // PDFBox reports every substituted font and every stream it repairs. That is noise here.
        java.util.logging.Logger.getLogger("org.apache.pdfbox").setLevel(java.util.logging.Level.SEVERE);
        java.util.logging.Logger.getLogger("org.apache.fontbox").setLevel(java.util.logging.Level.SEVERE);
        String command = args.length == 0 ? "serve" : args[0];
        switch (command) {
            case "serve" -> serve();
            case "samples" -> new SampleGenerator(Path.of(args[1])).run();
            case "benchmark" -> new Benchmark(Path.of(args[1])).run(Path.of(args[2]));
            default -> {
                System.err.println("Usage: cloudarc [serve | samples <dir> | benchmark <samplesDir> <outDir>]");
                System.exit(2);
            }
        }
    }

    private static void serve() throws Exception {
        LocalConfig c = LocalConfig.from(System.getenv());
        LocalApp app = new LocalApp(c.dataDir(), c.samplesDir(), Clock.systemUTC());
        int recovered = app.workflow.recoverInterrupted();
        LocalServer server = new LocalServer(app, c.port(), c.webDir(), c.allowedOrigins());
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            server.close();
            app.close();
        }));
        System.out.println("CloudArc " + LocalApp.VERSION + " (local mode) is running at http://localhost:"
                + server.port());
        System.out.println("Data directory: " + c.dataDir().toAbsolutePath());
        if (recovered > 0) {
            System.out.println(recovered + " interrupted document(s) were marked as failed and can be retried.");
        }
    }
}
