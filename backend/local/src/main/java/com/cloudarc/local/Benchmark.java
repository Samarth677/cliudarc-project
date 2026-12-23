package com.cloudarc.local;

import com.cloudarc.core.model.DocumentRecord;
import com.cloudarc.core.model.DocumentStatus;
import com.cloudarc.core.model.DocumentType;
import com.cloudarc.core.model.FieldName;
import com.cloudarc.core.model.LineItem;
import com.cloudarc.core.util.Json;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Runs every sample through the complete local pipeline several times and writes the measurements to
 * {@code benchmark.json} and {@code benchmark.md}. Timings come from System.nanoTime around the whole pipeline.
 */
final class Benchmark {
    private static final int WARMUP = 3;
    private static final int RUNS = 20;
    private final Path samples;

    Benchmark(Path samples) {
        this.samples = samples;
    }

    private record Row(String file, String type, long bytes, Integer pages, double firstMs, double medianMs,
                       double p95Ms, String result, boolean asExpected, int correct, int checked, int wrongOrInvented,
                       String lineItems) {
    }

    void run(Path out) throws IOException, InterruptedException {
        Path data = Files.createTempDirectory("cloudarc-bench-");
        List<Row> rows = new ArrayList<>();
        try (LocalApp app = new LocalApp(data, samples, Clock.systemUTC())) {
            JsonNode manifest = Json.MAPPER.readTree(Files.readAllBytes(samples.resolve("expected.json")));
            Map<String, Double> first = new LinkedHashMap<>();
            for (int i = 0; i < WARMUP; i++) { // The JVM compiles hot code as it runs, so early passes are slower.
                for (JsonNode s : manifest) {
                    double ms = process(app, s).ms();
                    first.putIfAbsent(s.get("file").asText(), ms);
                }
            }
            for (JsonNode s : manifest) {
                double[] times = new double[RUNS];
                Timed last = null;
                for (int i = 0; i < RUNS; i++) {
                    last = process(app, s);
                    times[i] = last.ms();
                }
                Arrays.sort(times);
                rows.add(score(s, last.record(), first.get(s.get("file").asText()),
                        (times[RUNS / 2 - 1] + times[RUNS / 2]) / 2, times[(int) Math.ceil(RUNS * 0.95) - 1]));
            }
        } finally {
            try (Stream<Path> files = Files.walk(data)) {
                files.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
        Files.createDirectories(out);
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("mode", "local");
        report.put("engine", PdfBoxExtractor.ENGINE);
        report.put("java", System.getProperty("java.version"));
        report.put("os", System.getProperty("os.name") + " " + System.getProperty("os.arch"));
        report.put("cpus", Runtime.getRuntime().availableProcessors());
        report.put("measuredAt", Clock.systemUTC().instant());
        report.put("runsPerDocument", RUNS);
        report.put("results", rows);
        Files.writeString(out.resolve("benchmark.json"),
                Json.MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(report) + "\n");
        String md = markdown(report, rows);
        Files.writeString(out.resolve("benchmark.md"), md, StandardCharsets.UTF_8);
        System.out.println(md);
    }

    private record Timed(DocumentRecord record, double ms) {
    }

    private Timed process(LocalApp app, JsonNode sample) throws IOException, InterruptedException {
        byte[] pdf = Files.readAllBytes(samples.resolve(sample.get("file").asText()));
        long start = System.nanoTime();
        DocumentRecord r = app.documents.createUpload(sample.get("file").asText(), "application/pdf", pdf.length,
                DocumentType.valueOf(sample.get("type").asText()), true).document();
        app.objects.put(r.objectKey(), pdf, "application/pdf");
        app.ingest.onObjectCreated(r.id());
        DocumentRecord now;
        do {
            Thread.sleep(0, 200_000);
            now = app.documents.get(r.id());
        } while (!now.status().isTerminal());
        double ms = (System.nanoTime() - start) / 1e6;
        app.documents.delete(r.id());
        return new Timed(now, ms);
    }

    private static Row score(JsonNode s, DocumentRecord r, double first, double median, double p95) {
        int correct = 0;
        int checked = 0;
        int wrong = 0;
        JsonNode expected = s.get("fields");
        if (expected != null) {
            for (FieldName f : FieldName.values()) {
                String want = expected.get(f.json()).isNull() ? null : expected.get(f.json()).asText();
                String got = r.fields().containsKey(f) ? r.fields().get(f).value() : null;
                checked++;
                if (same(f, want, got)) {
                    correct++;
                } else if (got != null) {
                    wrong++;
                }
            }
        }
        String items = "n/a";
        if (s.has("lineItems")) {
            int hit = 0;
            JsonNode want = s.get("lineItems");
            for (int i = 0; i < Math.min(want.size(), r.lineItems().size()); i++) {
                LineItem got = r.lineItems().get(i);
                hit += want.get(i).get(0).asText().equals(got.description())
                        && new BigDecimal(want.get(i).get(1).asText()).compareTo(new BigDecimal(got.amount())) == 0
                        ? 1 : 0;
            }
            items = hit + "/" + want.size() + (r.lineItems().size() > want.size() ? " (+extra)" : "");
        }
        String error = r.error() == null ? null : r.error().code();
        String wantError = s.has("expectedError") ? s.get("expectedError").asText() : null;
        return new Row(s.get("file").asText(), s.get("type").asText(), r.sizeBytes(), r.pageCount(), round(first),
                round(median), round(p95), r.status() == DocumentStatus.COMPLETED ? "COMPLETED" : "FAILED: " + error,
                java.util.Objects.equals(error, wantError), correct, checked, wrong, items);
    }

    private static boolean same(FieldName f, String want, String got) {
        if (want == null || got == null) {
            return want == null && got == null;
        }
        return f.kind() == FieldName.Kind.AMOUNT ? new BigDecimal(want).compareTo(new BigDecimal(got)) == 0
                : want.equals(got);
    }

    private static double round(double v) {
        return Math.round(v * 10) / 10.0;
    }

    private static String markdown(Map<String, Object> report, List<Row> rows) {
        StringBuilder b = new StringBuilder("# Benchmark: local mode\n\n");
        b.append("Measured ").append(report.get("measuredAt")).append(" on Java ").append(report.get("java"))
                .append(", ").append(report.get("os")).append(", ").append(report.get("cpus")).append(" CPUs. ")
                .append(RUNS).append(" runs per document after ").append(WARMUP).append(" warm-up passes.\n\n");
        b.append("| Document | Size | Pages | First run | Median | p95 | Result | Fields correct | Line items |\n");
        b.append("|---|---|---|---|---|---|---|---|---|\n");
        int correct = 0;
        int checked = 0;
        for (Row r : rows) {
            boolean scored = r.checked() > 0 && r.result().equals("COMPLETED");
            correct += scored ? r.correct() : 0;
            checked += scored ? r.checked() : 0;
            b.append(String.format(Locale.ROOT, "| %s | %.1f KB | %s | %.1f ms | %.1f ms | %.1f ms | %s | %s | %s |%n",
                    r.file(), r.bytes() / 1024.0, r.pages() == null ? "n/a" : r.pages(), r.firstMs(), r.medianMs(),
                    r.p95Ms(), r.result() + (r.asExpected() ? r.result().startsWith("F") ? " (expected)" : ""
                            : " (UNEXPECTED)"), scored ? r.correct() + "/" + r.checked() : "n/a", r.lineItems()));
        }
        b.append("\nFields correct overall: ").append(correct).append(" of ").append(checked)
                .append(". A field that is absent from the document counts as correct only if it was left empty.\n");
        b.append("""

                ## How to read this

                - The samples and the parser were written for the same project, so this accuracy shows that known
                  layouts work and guards against regressions. It does not predict accuracy on other suppliers' invoices.
                - These are local timings with Apache PDFBox. They say nothing about AWS mode, where Textract's
                  asynchronous job time dominates. AWS mode has not been benchmarked.
                """);
        return b.toString();
    }
}
