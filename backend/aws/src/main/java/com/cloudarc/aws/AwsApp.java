package com.cloudarc.aws;

import com.cloudarc.core.api.ApiRouter;
import com.cloudarc.core.api.RuntimeInfo;
import com.cloudarc.core.port.WorkflowLauncher;
import com.cloudarc.core.service.DocumentService;
import com.cloudarc.core.service.IngestService;
import com.cloudarc.core.service.ProcessingService;
import com.cloudarc.core.service.QueryService;
import com.cloudarc.core.service.UploadRules;
import java.time.Clock;
import java.util.List;
import software.amazon.awssdk.http.SdkHttpClient;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;
import software.amazon.awssdk.services.sfn.SfnClient;
import software.amazon.awssdk.services.textract.TextractClient;

/**
 * Wires the AWS implementations together. This class is the AWS counterpart of LocalApp. Credentials and region come
 * from the Lambda execution role and environment, and are never read or logged here. Each handler calls only the
 * factory methods it needs, because creating unused clients would slow cold starts.
 */
final class AwsApp {
    static final String VERSION = "1.0.0";
    private static final SdkHttpClient HTTP = UrlConnectionHttpClient.create();
    private static final Clock CLOCK = Clock.systemUTC();
    /** Textract's own limit for asynchronous jobs. */
    private static final UploadRules RULES = new UploadRules(UploadRules.DEFAULT.maxBytes(), 3000);

    private AwsApp() {
    }

    static String env(String name) {
        String v = System.getenv(name);
        if (v == null || v.isBlank()) {
            throw new IllegalStateException("Missing environment variable " + name);
        }
        return v;
    }

    static DynamoDocumentRepository repository() {
        return new DynamoDocumentRepository(DynamoDbClient.builder().httpClient(HTTP).build(), env("TABLE_NAME"));
    }

    static S3ObjectStore objects() {
        return new S3ObjectStore(S3Client.builder().httpClient(HTTP).build(), env("BUCKET_NAME"));
    }

    static SfnClient sfn() {
        return SfnClient.builder().httpClient(HTTP).build();
    }

    static SecretsManagerClient secrets() {
        return SecretsManagerClient.builder().httpClient(HTTP).build();
    }

    private static WorkflowLauncher launcher() {
        return new StepFunctionsLauncher(sfn(), env("STATE_MACHINE_ARN"));
    }

    static IngestService ingest() {
        return new IngestService(repository(), objects(), launcher(), RULES, CLOCK);
    }

    static WorkflowStages stages() {
        DynamoDocumentRepository repository = repository();
        S3ObjectStore objects = objects();
        return new WorkflowStages(new ProcessingService(repository, objects, CLOCK), repository, objects,
                new TextractJobs(TextractClient.builder().httpClient(HTTP).build(), env("BUCKET_NAME"),
                        env("TEXTRACT_TOPIC_ARN"), env("TEXTRACT_ROLE_ARN")), CLOCK);
    }

    static ApiRouter router() {
        DynamoDocumentRepository repository = repository();
        return new ApiRouter(new DocumentService(repository, objects(),
                new S3TransferUrls(S3Presigner.create(), env("BUCKET_NAME"), CLOCK), launcher(), RULES, CLOCK),
                new QueryService(repository, CLOCK),
                new RuntimeInfo("aws", VERSION, "Amazon Textract", true, RULES.maxBytes(), RULES.maxPages(),
                        (int) S3TransferUrls.LIFETIME.toSeconds(), List.of(
                        new RuntimeInfo.Integration("Amazon S3", true, "Stores PDFs and extracted text"),
                        new RuntimeInfo.Integration("AWS Step Functions", true, "Runs the processing workflow"),
                        new RuntimeInfo.Integration("Amazon Textract", true, "Reads documents, scans included"),
                        new RuntimeInfo.Integration("Amazon DynamoDB", true, "Stores document records"),
                        new RuntimeInfo.Integration("Amazon API Gateway", true, "Serves this API"))));
    }
}
