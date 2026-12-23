package com.cloudarc.aws;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.cloudarc.core.api.ApiRouter;
import com.cloudarc.core.api.RuntimeInfo;
import com.cloudarc.core.error.ProcessingException;
import com.cloudarc.core.error.RetryableProcessingException;
import com.cloudarc.core.error.StaleWorkException;
import com.cloudarc.core.port.DocumentRepository;
import com.cloudarc.core.service.QueryService;
import com.cloudarc.core.util.Json;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.services.sfn.SfnClient;
import software.amazon.awssdk.services.sfn.model.ExecutionAlreadyExistsException;
import software.amazon.awssdk.services.sfn.model.SendTaskFailureRequest;
import software.amazon.awssdk.services.sfn.model.SendTaskSuccessRequest;
import software.amazon.awssdk.services.sfn.model.StartExecutionRequest;
import software.amazon.awssdk.services.sfn.model.TaskTimedOutException;

class HandlersTest {
    private final SfnClient sfn = mock(SfnClient.class);

    private static JsonNode json(Object o) {
        return Json.MAPPER.valueToTree(o);
    }

    private static JsonNode textractMessage(String status) {
        return json(Map.of("Records", List.of(Map.of("Sns", Map.of("Message", Json.write(
                Map.of("JobId", "j1", "JobTag", "doc.1", "Status", status, "API", "StartExpenseAnalysis")))))));
    }

    @Test
    void apiHandlerAdaptsGatewayEvents() {
        ApiRouter router = new ApiRouter(null, new QueryService(mock(DocumentRepository.class), Clock.systemUTC()),
                new RuntimeInfo("aws", "1", "Textract", true, 1, 1, 1, List.of()));
        JsonNode r = json(new ApiHandler(router).handle(json(Map.of("rawPath", "/api/documents",
                "queryStringParameters", Map.of("sort", "bogus"),
                "requestContext", Map.of("requestId", "r1", "http", Map.of("method", "GET"))))));
        assertEquals(400, r.get("statusCode").asInt());
        assertTrue(r.get("body").asText().contains("\"requestId\":\"r1\""));
    }

    @Test
    void authorizerAcceptsOnlyTheExactToken() {
        AuthorizerHandler h = new AuthorizerHandler(() -> "s3cret");
        assertEquals(Map.of("isAuthorized", true), h.handle(json(Map.of("headers", Map.of("authorization", "s3cret")))));
        assertEquals(Map.of("isAuthorized", true),
                h.handle(json(Map.of("headers", Map.of("authorization", "Bearer s3cret")))));
        assertEquals(Map.of("isAuthorized", false), h.handle(json(Map.of("headers", Map.of("authorization", "no")))));
        assertEquals(Map.of("isAuthorized", false), h.handle(json(Map.of("headers", Map.of()))));
    }

    @Test
    void executionNameMakesLaunchingIdempotent() {
        when(sfn.startExecution(any(StartExecutionRequest.class)))
                .thenThrow(ExecutionAlreadyExistsException.builder().build());
        assertDoesNotThrow(() -> new StepFunctionsLauncher(sfn, "arn").launch("doc", 2));
        ArgumentCaptor<StartExecutionRequest> c = ArgumentCaptor.forClass(StartExecutionRequest.class);
        verify(sfn).startExecution(c.capture());
        assertEquals("doc-2", c.getValue().name());
    }

    @Test
    void callbackResumesTheWaitingStep() {
        new TextractCallbackHandler(tag -> Optional.of("token-" + tag), sfn).handle(textractMessage("SUCCEEDED"));
        ArgumentCaptor<SendTaskSuccessRequest> c = ArgumentCaptor.forClass(SendTaskSuccessRequest.class);
        verify(sfn).sendTaskSuccess(c.capture());
        assertEquals("token-doc.1", c.getValue().taskToken());
        assertEquals("{\"jobId\":\"j1\"}", c.getValue().output());
        new TextractCallbackHandler(tag -> Optional.of("t"), sfn).handle(textractMessage("FAILED"));
        verify(sfn).sendTaskFailure(any(SendTaskFailureRequest.class));
    }

    @Test
    void callbackIgnoresUnknownJobsAndRepeatedMessages() {
        new TextractCallbackHandler(tag -> Optional.empty(), sfn).handle(textractMessage("SUCCEEDED"));
        verify(sfn, never()).sendTaskSuccess(any(SendTaskSuccessRequest.class));
        when(sfn.sendTaskSuccess(any(SendTaskSuccessRequest.class))).thenThrow(TaskTimedOutException.builder().build());
        assertDoesNotThrow(() -> new TextractCallbackHandler(tag -> Optional.of("t"), sfn)
                .handle(textractMessage("SUCCEEDED")));
    }

    /** The state machine refers to Java classes and stage names as text, which no compiler checks. */
    @Test
    void stateMachineMatchesTheCode() throws Exception {
        JsonNode states = Json.MAPPER.readTree(Files.readString(Path.of("../../infrastructure/statemachine.asl.json")))
                .get("States");
        Set<String> classes = Set.of(RetryableProcessingException.class.getName(), StaleWorkException.class.getName(),
                ProcessingException.class.getName());
        Set<String> stages = new HashSet<>();
        states.fields().forEachRemaining(s -> {
            JsonNode state = s.getValue();
            if (state.has("Next")) {
                assertTrue(states.has(state.get("Next").asText()), s.getKey());
            }
            for (String block : List.of("Retry", "Catch")) {
                state.path(block).forEach(rule -> {
                    if (rule.has("Next")) {
                        assertTrue(states.has(rule.get("Next").asText()), s.getKey());
                    }
                    StreamSupport.stream(rule.get("ErrorEquals").spliterator(), false).map(JsonNode::asText)
                            .filter(e -> e.startsWith("com.")).forEach(e -> assertTrue(classes.contains(e), e));
                });
            }
            if (state.at("/Parameters/Payload/stage").isTextual()) {
                stages.add(state.at("/Parameters/Payload/stage").asText());
            }
        });
        assertEquals(Set.of("BEGIN", "START", "COLLECT", "FINISH", "FAIL"), stages);
    }
}
