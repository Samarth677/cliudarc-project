package com.cloudarc.aws;

import com.cloudarc.core.util.Json;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.function.Function;
import java.util.Optional;
import java.util.logging.Logger;
import software.amazon.awssdk.services.sfn.SfnClient;
import software.amazon.awssdk.services.sfn.model.InvalidTokenException;
import software.amazon.awssdk.services.sfn.model.SendTaskFailureRequest;
import software.amazon.awssdk.services.sfn.model.SendTaskSuccessRequest;
import software.amazon.awssdk.services.sfn.model.TaskDoesNotExistException;
import software.amazon.awssdk.services.sfn.model.TaskTimedOutException;

/** Receives Textract's "job finished" message through SNS and resumes the workflow step that was waiting for it. */
public final class TextractCallbackHandler extends JsonHandler {
    private static final Logger LOG = Logger.getLogger(TextractCallbackHandler.class.getName());
    private final Function<String, Optional<String>> tokens;
    private final SfnClient sfn;

    public TextractCallbackHandler() {
        this(AwsApp.repository()::findTaskToken, AwsApp.sfn());
    }

    TextractCallbackHandler(Function<String, Optional<String>> tokens, SfnClient sfn) {
        this.tokens = tokens;
        this.sfn = sfn;
    }

    @Override
    Object handle(JsonNode e) {
        for (JsonNode r : e.path("Records")) {
            resume(Json.read(r.at("/Sns/Message").asText(), JsonNode.class));
        }
        return Map.of("ok", true);
    }

    private void resume(JsonNode message) {
        String tag = message.path("JobTag").asText();
        String jobId = message.path("JobId").asText();
        String status = message.path("Status").asText();
        LOG.info("jobTag=" + tag + " status=" + status);
        Optional<String> token = tokens.apply(tag);
        if (token.isEmpty()) {
            LOG.warning("No workflow is waiting for jobTag=" + tag);
            return;
        }
        try {
            AwsErrors.call(() -> "SUCCEEDED".equals(status)
                    ? sfn.sendTaskSuccess(SendTaskSuccessRequest.builder().taskToken(token.get())
                    .output(Json.write(Map.of("jobId", jobId))).build())
                    : sfn.sendTaskFailure(SendTaskFailureRequest.builder().taskToken(token.get())
                    .error("TextractJobFailed").cause("Textract status " + status).build()));
        } catch (TaskTimedOutException | TaskDoesNotExistException | InvalidTokenException ex) {
            LOG.info("The step already moved on: jobTag=" + tag); // SNS can deliver the same message twice.
        }
    }
}
