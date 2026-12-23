package com.cloudarc.aws;

import com.cloudarc.core.error.ProcessingException;
import com.cloudarc.core.model.DocumentType;
import com.cloudarc.core.model.Extraction;
import java.util.ArrayList;
import java.util.List;
import software.amazon.awssdk.services.textract.TextractClient;
import software.amazon.awssdk.services.textract.model.Block;
import software.amazon.awssdk.services.textract.model.DocumentLocation;
import software.amazon.awssdk.services.textract.model.DocumentMetadata;
import software.amazon.awssdk.services.textract.model.ExpenseDocument;
import software.amazon.awssdk.services.textract.model.FeatureType;
import software.amazon.awssdk.services.textract.model.GetDocumentAnalysisRequest;
import software.amazon.awssdk.services.textract.model.GetDocumentAnalysisResponse;
import software.amazon.awssdk.services.textract.model.GetDocumentTextDetectionRequest;
import software.amazon.awssdk.services.textract.model.GetDocumentTextDetectionResponse;
import software.amazon.awssdk.services.textract.model.GetExpenseAnalysisRequest;
import software.amazon.awssdk.services.textract.model.GetExpenseAnalysisResponse;
import software.amazon.awssdk.services.textract.model.JobStatus;
import software.amazon.awssdk.services.textract.model.NotificationChannel;
import software.amazon.awssdk.services.textract.model.S3Object;
import software.amazon.awssdk.services.textract.model.StartDocumentAnalysisRequest;
import software.amazon.awssdk.services.textract.model.StartDocumentTextDetectionRequest;
import software.amazon.awssdk.services.textract.model.StartExpenseAnalysisRequest;

/** Starts the asynchronous Textract job that suits a document type, and later reads all of its result pages. */
final class TextractJobs {
    private final TextractClient textract;
    private final String bucket;
    private final String topicArn;
    private final String topicRoleArn;

    TextractJobs(TextractClient textract, String bucket, String topicArn, String topicRoleArn) {
        this.textract = textract;
        this.bucket = bucket;
        this.topicArn = topicArn;
        this.topicRoleArn = topicRoleArn;
    }

    /**
     * @param jobTag       comes back in the completion message and identifies the waiting workflow step
     * @param requestToken repeating a call with the same token returns the existing job instead of billing a new one
     */
    String start(DocumentType type, String objectKey, String jobTag, String requestToken) {
        DocumentLocation location = DocumentLocation.builder()
                .s3Object(S3Object.builder().bucket(bucket).name(objectKey).build()).build();
        NotificationChannel channel = NotificationChannel.builder().snsTopicArn(topicArn).roleArn(topicRoleArn).build();
        return AwsErrors.call(() -> switch (type) {
            case INVOICE, RECEIPT -> textract.startExpenseAnalysis(StartExpenseAnalysisRequest.builder()
                    .documentLocation(location).notificationChannel(channel).jobTag(jobTag)
                    .clientRequestToken(requestToken).build()).jobId();
            case FINANCIAL -> textract.startDocumentAnalysis(StartDocumentAnalysisRequest.builder()
                    .documentLocation(location).featureTypes(FeatureType.FORMS).notificationChannel(channel)
                    .jobTag(jobTag).clientRequestToken(requestToken).build()).jobId();
            case GENERAL -> textract.startDocumentTextDetection(StartDocumentTextDetectionRequest.builder()
                    .documentLocation(location).notificationChannel(channel).jobTag(jobTag)
                    .clientRequestToken(requestToken).build()).jobId();
        });
    }

    /** Results arrive in pages of up to 1,000 blocks, so each reader follows NextToken to the end. */
    Extraction collect(DocumentType type, String jobId) {
        return switch (type) {
            case INVOICE, RECEIPT -> collectExpense(jobId);
            case FINANCIAL -> collectAnalysis(jobId);
            case GENERAL -> collectText(jobId);
        };
    }

    private Extraction collectExpense(String jobId) {
        List<ExpenseDocument> documents = new ArrayList<>();
        DocumentMetadata metadata = null;
        String next = null;
        do {
            String token = next;
            GetExpenseAnalysisResponse r = AwsErrors.call(() -> textract.getExpenseAnalysis(
                    GetExpenseAnalysisRequest.builder().jobId(jobId).nextToken(token).build()));
            requireSuccess(r.jobStatus());
            documents.addAll(r.expenseDocuments());
            metadata = metadata == null ? r.documentMetadata() : metadata;
            next = r.nextToken();
        } while (next != null);
        return TextractMapper.expense(documents, pages(metadata));
    }

    private Extraction collectAnalysis(String jobId) {
        List<Block> blocks = new ArrayList<>();
        DocumentMetadata metadata = null;
        String next = null;
        do {
            String token = next;
            GetDocumentAnalysisResponse r = AwsErrors.call(() -> textract.getDocumentAnalysis(
                    GetDocumentAnalysisRequest.builder().jobId(jobId).nextToken(token).build()));
            requireSuccess(r.jobStatus());
            blocks.addAll(r.blocks());
            metadata = metadata == null ? r.documentMetadata() : metadata;
            next = r.nextToken();
        } while (next != null);
        return TextractMapper.analysis(blocks, pages(metadata));
    }

    private Extraction collectText(String jobId) {
        List<Block> blocks = new ArrayList<>();
        DocumentMetadata metadata = null;
        String next = null;
        do {
            String token = next;
            GetDocumentTextDetectionResponse r = AwsErrors.call(() -> textract.getDocumentTextDetection(
                    GetDocumentTextDetectionRequest.builder().jobId(jobId).nextToken(token).build()));
            requireSuccess(r.jobStatus());
            blocks.addAll(r.blocks());
            metadata = metadata == null ? r.documentMetadata() : metadata;
            next = r.nextToken();
        } while (next != null);
        return TextractMapper.text(blocks, pages(metadata));
    }

    /** PARTIAL_SUCCESS means some pages were unreadable. Half an invoice is not a result worth trusting. */
    private static void requireSuccess(JobStatus status) {
        if (status != JobStatus.SUCCEEDED) {
            throw new ProcessingException("TEXTRACT_FAILED", "Textract could not read every page of this document.");
        }
    }

    private static int pages(DocumentMetadata m) {
        return m == null || m.pages() == null ? 1 : m.pages();
    }
}
