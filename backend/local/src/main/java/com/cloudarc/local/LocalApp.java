package com.cloudarc.local;

import com.cloudarc.core.api.ApiRouter;
import com.cloudarc.core.api.RuntimeInfo;
import com.cloudarc.core.model.DocumentRecord;
import com.cloudarc.core.model.DocumentType;
import com.cloudarc.core.service.DocumentService;
import com.cloudarc.core.service.IngestService;
import com.cloudarc.core.service.ProcessingService;
import com.cloudarc.core.service.QueryService;
import com.cloudarc.core.service.UploadRules;
import com.cloudarc.core.util.Json;
import com.cloudarc.core.util.RetryPolicy;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;

/** Wires the local implementations together. This class is the local counterpart of AwsApp. */
final class LocalApp implements AutoCloseable {
    static final String VERSION = "1.0.0";

    final UploadRules rules = UploadRules.DEFAULT;
    final FileObjectStore objects;
    final FileDocumentRepository repository;
    final SignedLocalUrls urls;
    final LocalWorkflow workflow;
    final DocumentService documents;
    final IngestService ingest;
    final ApiRouter router;
    private final Path samplesDir;

    LocalApp(Path dataDir, Path samplesDir, Clock clock) {
        this.samplesDir = samplesDir;
        objects = new FileObjectStore(dataDir.resolve("objects"));
        repository = new FileDocumentRepository(dataDir.resolve("records"));
        urls = new SignedLocalUrls(clock);
        workflow = new LocalWorkflow(new ProcessingService(repository, objects, clock), repository, objects,
                new PdfBoxExtractor(rules.maxPages())::extract, RetryPolicy.standard());
        documents = new DocumentService(repository, objects, urls, workflow, rules, clock);
        ingest = new IngestService(repository, objects, workflow, rules, clock);
        router = new ApiRouter(documents, new QueryService(repository, clock), runtimeInfo());
    }

    private RuntimeInfo runtimeInfo() {
        return new RuntimeInfo("local", VERSION, PdfBoxExtractor.ENGINE, false, rules.maxBytes(), rules.maxPages(),
                (int) SignedLocalUrls.LIFETIME.toSeconds(), List.of(
                new RuntimeInfo.Integration("Amazon S3", false, "Replaced by files on this machine"),
                new RuntimeInfo.Integration("AWS Step Functions", false, "Replaced by an in-process worker"),
                new RuntimeInfo.Integration("Amazon Textract", false,
                        "Not running. Apache PDFBox reads embedded text; scans are not supported"),
                new RuntimeInfo.Integration("Amazon DynamoDB", false, "Replaced by JSON files on this machine"),
                new RuntimeInfo.Integration("Amazon API Gateway", false, "Replaced by the built-in HTTP server")));
    }

    /** Sends the bundled synthetic PDFs through the real pipeline and marks the records as demo data. */
    int loadSamples() {
        Path manifest = samplesDir.resolve("expected.json");
        try {
            int n = 0;
            for (JsonNode sample : Json.MAPPER.readTree(Files.readAllBytes(manifest))) {
                String file = sample.get("file").asText();
                byte[] pdf = Files.readAllBytes(samplesDir.resolve(file));
                DocumentRecord r = documents.createUpload(file, "application/pdf", pdf.length,
                        DocumentType.valueOf(sample.get("type").asText()), true).document();
                objects.put(r.objectKey(), pdf, "application/pdf");
                ingest.onObjectCreated(r.id());
                n++;
            }
            return n;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void close() {
        workflow.close();
    }
}
