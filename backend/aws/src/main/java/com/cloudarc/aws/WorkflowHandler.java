package com.cloudarc.aws;

import com.cloudarc.core.error.ConflictException;
import com.cloudarc.core.error.ProcessingException;
import com.cloudarc.core.error.RetryableProcessingException;
import com.cloudarc.core.error.StaleWorkException;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The Lambda behind every state. One function rather than five, because the stages share code, permissions and warm
 * instances. Exceptions leave this class on purpose: their class names drive Retry and Catch in the state machine.
 */
public final class WorkflowHandler extends JsonHandler {
    private static final Logger LOG = Logger.getLogger(WorkflowHandler.class.getName());
    private final WorkflowStages stages;

    public WorkflowHandler() {
        this(AwsApp.stages());
    }

    WorkflowHandler(WorkflowStages stages) {
        this.stages = stages;
    }

    @Override
    Object handle(JsonNode e) {
        String id = e.path("documentId").asText();
        int attempt = e.path("attempt").asInt();
        String stage = e.path("stage").asText();
        LOG.info("stage=" + stage + " documentId=" + id + " attempt=" + attempt);
        try {
            switch (stage) {
                case "BEGIN" -> stages.begin(id, attempt);
                case "START" -> stages.start(id, attempt, e.path("taskToken").asText());
                case "COLLECT" -> stages.collect(id, attempt, e.path("jobId").asText());
                case "FINISH" -> stages.finish(id, attempt);
                case "FAIL" -> stages.fail(id, attempt, e.path("error").asText());
                default -> throw new IllegalArgumentException("Unknown stage " + stage);
            }
        } catch (StaleWorkException | RetryableProcessingException | ConflictException ex) {
            throw ex;
        } catch (ProcessingException ex) {
            LOG.info("Rejected documentId=" + id + " code=" + ex.code());
            stages.recordFailure(id, attempt, ex); // Recorded here, while the precise reason is still known.
            throw ex;
        } catch (RuntimeException ex) {
            LOG.log(Level.SEVERE, "Stage failed documentId=" + id, ex);
            throw ex;
        }
        return Map.of("documentId", id, "attempt", attempt);
    }
}
