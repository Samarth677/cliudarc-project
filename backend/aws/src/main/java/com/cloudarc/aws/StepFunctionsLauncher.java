package com.cloudarc.aws;

import com.cloudarc.core.port.WorkflowLauncher;
import com.cloudarc.core.util.Json;
import java.util.Map;
import software.amazon.awssdk.services.sfn.SfnClient;
import software.amazon.awssdk.services.sfn.model.ExecutionAlreadyExistsException;
import software.amazon.awssdk.services.sfn.model.StartExecutionRequest;

/** Names each execution after the document and attempt, so AWS itself refuses to run the same work twice. */
final class StepFunctionsLauncher implements WorkflowLauncher {
    private final SfnClient sfn;
    private final String stateMachineArn;

    StepFunctionsLauncher(SfnClient sfn, String stateMachineArn) {
        this.sfn = sfn;
        this.stateMachineArn = stateMachineArn;
    }

    @Override
    public void launch(String documentId, int attempt) {
        try {
            AwsErrors.call(() -> sfn.startExecution(StartExecutionRequest.builder().stateMachineArn(stateMachineArn)
                    .name(documentId + "-" + attempt)
                    .input(Json.write(Map.of("documentId", documentId, "attempt", attempt))).build()));
        } catch (ExecutionAlreadyExistsException e) {
            // The execution finished earlier under this name. Nothing left to do.
        }
    }
}
