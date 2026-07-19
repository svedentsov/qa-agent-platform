package com.svedentsov.qa.orchestration.runtime.trajectory;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.runtime.AgentContextReferenceResolver;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.data.r2dbc.core.ReactiveInsertOperation;
import org.springframework.transaction.ReactiveTransaction;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentRuntimeTrajectoryServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void recordTurnStoresRedactedReplayAndEvalArtifacts() throws Exception {
        AgentRuntimeTrajectoryRepository repository = mock(AgentRuntimeTrajectoryRepository.class);
        R2dbcEntityTemplate entityTemplate = mock(R2dbcEntityTemplate.class);
        ReactiveInsertOperation.ReactiveInsert<AgentRuntimeTrajectory> insert = mock(ReactiveInsertOperation.ReactiveInsert.class);
        ArgumentCaptor<AgentRuntimeTrajectory> captor = ArgumentCaptor.forClass(AgentRuntimeTrajectory.class);
        when(entityTemplate.insert(AgentRuntimeTrajectory.class)).thenReturn(insert);
        when(insert.using(any(AgentRuntimeTrajectory.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        AgentRuntimeTrajectoryService service = new AgentRuntimeTrajectoryService(repository, entityTemplate, objectMapper);
        UUID sessionId = UUID.randomUUID();
        UUID userMessageId = UUID.randomUUID();
        UUID assistantMessageId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        List<Map<String, Object>> trace = List.of(
                Map.of(
                        "event", "agent_runtime_decision",
                        "details", Map.of(
                                "prompt", "SECRET_PROMPT_TOKEN",
                                "capabilityName", "SESSION_SEARCH"
                        )
                ),
                Map.of(
                        "event", "agent_runtime_final_answer",
                        "details", Map.of(
                                "answer", "SECRET_FINAL_ANSWER",
                                "answerLength", 42
                        )
                )
        );

        StepVerifier.create(service.recordTurn(
                        sessionId,
                        userMessageId,
                        assistantMessageId,
                        taskId,
                        InteractionMode.AGENT,
                        "user raw SECRET_USER_TOKEN",
                        "assistant raw SECRET_ASSISTANT_TOKEN",
                        trace
                ))
                .assertNext(saved -> assertThat(saved.getAssistantMessageId()).isEqualTo(assistantMessageId))
                .verifyComplete();

        org.mockito.Mockito.verify(insert).using(captor.capture());
        AgentRuntimeTrajectory trajectory = captor.getValue();
        assertThat(trajectory.getStatus()).isEqualTo("COMPLETED");
        assertThat(trajectory.getEventCount()).isEqualTo(2);
        assertThat(trajectory.getFinalEvent()).isEqualTo("agent_runtime_final_answer");
        assertThat(trajectory.getUserContentHash()).hasSize(64);
        assertThat(trajectory.getAssistantContentHash()).hasSize(64);

        String traceJson = trajectory.getTraceJson().asString();
        String replayJson = trajectory.getReplayFixtureJson().asString();
        String evalJson = trajectory.getEvalSummaryJson().asString();
        assertThat(traceJson).doesNotContain("SECRET_PROMPT_TOKEN", "SECRET_FINAL_ANSWER");
        assertThat(replayJson).doesNotContain("SECRET_USER_TOKEN", "SECRET_ASSISTANT_TOKEN", "user raw", "assistant raw");
        assertThat(evalJson).contains("\"status\":\"COMPLETED\"");

        Map<String, Object> replay = objectMapper.readValue(replayJson, new TypeReference<>() {
        });
        assertThat(replay)
                .containsEntry("contentStored", false)
                .containsEntry("status", "COMPLETED");
        assertThat(requiredStringList(replay, "eventNames"))
                .containsExactly("agent_runtime_decision", "agent_runtime_final_answer");

        when(repository.findById(trajectory.getId())).thenReturn(Mono.just(trajectory));
        StepVerifier.create(service.replayEval(trajectory.getId()))
                .assertNext(result -> {
                    assertThat(result.replayReady()).as("failures: %s", result.failures()).isTrue();
                    assertThat(result.evalPassed()).as("failures: %s", result.failures()).isTrue();
                    assertThat(result.failures()).isEmpty();
                    assertThat(result.checks()).contains(
                            "количество событий трассы совпадает с траекторией",
                            "фикстура повтора не хранит сырой контент",
                            "сохраненные артефакты не содержат очевидных секретов"
                    );
                    assertThat(result.summary())
                            .containsEntry("trajectoryStatus", "COMPLETED")
                            .containsEntry("eventCount", 2);
                })
                .verifyComplete();
    }

    @Test
    void recordTurnStoresRecoverableFailureAsReplayRegressionFixture() throws Exception {
        AgentRuntimeTrajectoryRepository repository = mock(AgentRuntimeTrajectoryRepository.class);
        R2dbcEntityTemplate entityTemplate = mock(R2dbcEntityTemplate.class);
        ReactiveInsertOperation.ReactiveInsert<AgentRuntimeTrajectory> insert = mock(ReactiveInsertOperation.ReactiveInsert.class);
        ArgumentCaptor<AgentRuntimeTrajectory> captor = ArgumentCaptor.forClass(AgentRuntimeTrajectory.class);
        when(entityTemplate.insert(AgentRuntimeTrajectory.class)).thenReturn(insert);
        when(insert.using(any(AgentRuntimeTrajectory.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        AgentRuntimeTrajectoryService service = new AgentRuntimeTrajectoryService(repository, entityTemplate, objectMapper);
        UUID sessionId = UUID.randomUUID();
        UUID userMessageId = UUID.randomUUID();
        UUID assistantMessageId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        List<Map<String, Object>> trace = List.of(
                Map.of(
                        "event", "agent_runtime_decision",
                        "details", Map.of(
                                "type", "RECOVERABLE_CHECKPOINT_TEST",
                                "marker", "RECOVERABLE_MARKER"
                        )
                ),
                Map.of(
                        "event", "runtime_recoverable_checkpoint",
                        "details", Map.of(
                                "checkpointId", "checkpoint:" + taskId,
                                "recoverable", true,
                                "marker", "RECOVERABLE_MARKER",
                                "resumeAnswer", "SECRET_RESUME_ANSWER"
                        )
                )
        );

        StepVerifier.create(service.recordTurn(
                        sessionId,
                        userMessageId,
                        assistantMessageId,
                        taskId,
                        InteractionMode.AGENT,
                        "simulate recoverable runtime failure SECRET_INPUT",
                        "Восстанавливаемый сбой агентского режима после контрольной точки.",
                        trace
                ))
                .assertNext(saved -> assertThat(saved.getStatus()).isEqualTo("RECOVERABLE_FAILURE"))
                .verifyComplete();

        org.mockito.Mockito.verify(insert).using(captor.capture());
        AgentRuntimeTrajectory trajectory = captor.getValue();
        assertThat(trajectory.getFinalEvent()).isEqualTo("runtime_recoverable_checkpoint");

        String traceJson = trajectory.getTraceJson().asString();
        String replayJson = trajectory.getReplayFixtureJson().asString();
        String evalJson = trajectory.getEvalSummaryJson().asString();
        assertThat(traceJson).doesNotContain("SECRET_RESUME_ANSWER");
        assertThat(replayJson).doesNotContain("SECRET_INPUT");

        Map<String, Object> replay = objectMapper.readValue(replayJson, new TypeReference<>() {
        });
        Map<String, Object> eval = objectMapper.readValue(evalJson, new TypeReference<>() {
        });
        assertThat(replay)
                .containsEntry("fixtureType", "recoverable-failure-turn")
                .containsEntry("expectedStatus", "RECOVERABLE_FAILURE")
                .containsEntry("expectedFinalEvent", "runtime_recoverable_checkpoint")
                .containsEntry("expectedEventCount", 2)
                .containsEntry("replayReady", true);
        assertThat(requiredMap(replay, "failureSignals"))
                .containsEntry("recoverableFailure", true);
        assertThat(requiredList(replay, "regressionAssertions"))
                .extracting(item -> mapField(item, "type"))
                .contains("status", "finalEvent", "eventCount", "contentStored", "redacted", "fixtureType");
        assertThat(eval)
                .containsEntry("fixtureType", "recoverable-failure-turn")
                .containsEntry("failureFixture", true)
                .containsEntry("recoverableFailure", true);

        when(repository.findById(trajectory.getId())).thenReturn(Mono.just(trajectory));
        StepVerifier.create(service.replayEval(trajectory.getId()))
                .assertNext(result -> {
                    assertThat(result.replayReady()).as("failures: %s", result.failures()).isTrue();
                    assertThat(result.evalPassed()).as("failures: %s", result.failures()).isTrue();
                    assertThat(result.failures()).isEmpty();
                    assertThat(result.checks()).contains(
                            "незавершенная траектория содержит сигналы сбоя",
                            "незавершенная траектория имеет неуспешный тип фикстуры",
                            "регрессионные проверки присутствуют"
                    );
                    assertThat(result.summary())
                            .containsEntry("trajectoryStatus", "RECOVERABLE_FAILURE")
                            .containsEntry("fixtureType", "recoverable-failure-turn");
                })
                .verifyComplete();
    }

    @Test
    void recordTurnStoresNonRecoverableFailureAsReplayRegressionFixture() throws Exception {
        AgentRuntimeTrajectoryRepository repository = mock(AgentRuntimeTrajectoryRepository.class);
        R2dbcEntityTemplate entityTemplate = mock(R2dbcEntityTemplate.class);
        ReactiveInsertOperation.ReactiveInsert<AgentRuntimeTrajectory> insert = mock(ReactiveInsertOperation.ReactiveInsert.class);
        ArgumentCaptor<AgentRuntimeTrajectory> captor = ArgumentCaptor.forClass(AgentRuntimeTrajectory.class);
        when(entityTemplate.insert(AgentRuntimeTrajectory.class)).thenReturn(insert);
        when(insert.using(any(AgentRuntimeTrajectory.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        AgentRuntimeTrajectoryService service = new AgentRuntimeTrajectoryService(repository, entityTemplate, objectMapper);
        UUID sessionId = UUID.randomUUID();
        UUID userMessageId = UUID.randomUUID();
        UUID assistantMessageId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        List<Map<String, Object>> trace = List.of(
                Map.of(
                        "event", "agent_runtime_started",
                        "details", Map.of(
                                "requestId", "FAILED_MARKER"
                        )
                ),
                Map.of(
                        "event", "agent_runtime_failed",
                        "details", Map.of(
                                "errorType", "IllegalStateException",
                                "message", "Planner failed without recoverable checkpoint",
                                "password", "SECRET_PASSWORD"
                        )
                )
        );

        StepVerifier.create(service.recordTurn(
                        sessionId,
                        userMessageId,
                        assistantMessageId,
                        taskId,
                        InteractionMode.AGENT,
                        "force non recoverable failure SECRET_INPUT",
                        "Runtime failed before final answer.",
                        trace
                ))
                .assertNext(saved -> assertThat(saved.getStatus()).isEqualTo("FAILED"))
                .verifyComplete();

        org.mockito.Mockito.verify(insert).using(captor.capture());
        AgentRuntimeTrajectory trajectory = captor.getValue();
        assertThat(trajectory.getFinalEvent()).isEqualTo("agent_runtime_failed");
        assertThat(trajectory.isContainsError()).isTrue();

        String traceJson = trajectory.getTraceJson().asString();
        String replayJson = trajectory.getReplayFixtureJson().asString();
        String evalJson = trajectory.getEvalSummaryJson().asString();
        assertThat(traceJson).doesNotContain("SECRET_PASSWORD");
        assertThat(replayJson).doesNotContain("SECRET_INPUT");

        Map<String, Object> replay = objectMapper.readValue(replayJson, new TypeReference<>() {
        });
        Map<String, Object> eval = objectMapper.readValue(evalJson, new TypeReference<>() {
        });
        assertThat(replay)
                .containsEntry("fixtureType", "failed-turn")
                .containsEntry("expectedStatus", "FAILED")
                .containsEntry("expectedFinalEvent", "agent_runtime_failed")
                .containsEntry("expectedEventCount", 2)
                .containsEntry("replayReady", true);
        assertThat(requiredMap(replay, "failureSignals"))
                .containsEntry("containsError", true)
                .containsEntry("recoverableFailure", false)
                .containsEntry("hasFinalAnswerEvent", false);
        assertThat(requiredList(replay, "regressionAssertions"))
                .extracting(item -> mapField(item, "type"))
                .contains("status", "finalEvent", "eventCount", "contentStored", "redacted", "fixtureType");
        assertThat(eval)
                .containsEntry("fixtureType", "failed-turn")
                .containsEntry("failureFixture", true)
                .containsEntry("recoverableFailure", false);

        when(repository.findById(trajectory.getId())).thenReturn(Mono.just(trajectory));
        StepVerifier.create(service.replayEval(trajectory.getId()))
                .assertNext(result -> {
                    assertThat(result.replayReady()).as("failures: %s", result.failures()).isTrue();
                    assertThat(result.evalPassed()).as("failures: %s", result.failures()).isTrue();
                    assertThat(result.failures()).isEmpty();
                    assertThat(result.checks()).contains(
                            "незавершенная траектория содержит сигналы сбоя",
                            "незавершенная траектория имеет неуспешный тип фикстуры",
                            "регрессионные проверки присутствуют"
                    );
                    assertThat(result.summary())
                            .containsEntry("trajectoryStatus", "FAILED")
                            .containsEntry("fixtureType", "failed-turn");
                })
                .verifyComplete();
    }

    @Test
    void bestEffortWriteRollsBackNestedSavepointBeforeSuppressingFailure() {
        AgentRuntimeTrajectoryRepository repository = mock(AgentRuntimeTrajectoryRepository.class);
        R2dbcEntityTemplate entityTemplate = mock(R2dbcEntityTemplate.class);
        ReactiveInsertOperation.ReactiveInsert<AgentRuntimeTrajectory> insert = mock(ReactiveInsertOperation.ReactiveInsert.class);
        ReactiveTransactionManager transactionManager = mock(ReactiveTransactionManager.class);
        ReactiveTransaction transaction = mock(ReactiveTransaction.class);
        ArgumentCaptor<TransactionDefinition> definition = ArgumentCaptor.forClass(TransactionDefinition.class);
        when(entityTemplate.insert(AgentRuntimeTrajectory.class)).thenReturn(insert);
        when(insert.using(any(AgentRuntimeTrajectory.class)))
                .thenReturn(Mono.error(new IllegalStateException("trajectory constraint rejected status")));
        when(transactionManager.getReactiveTransaction(any())).thenReturn(Mono.just(transaction));
        when(transactionManager.rollback(transaction)).thenReturn(Mono.empty());
        when(transactionManager.commit(transaction)).thenReturn(Mono.empty());

        AgentRuntimeTrajectoryService service = new AgentRuntimeTrajectoryService(
                repository,
                entityTemplate,
                objectMapper,
                new AgentContextReferenceResolver(),
                null,
                transactionManager
        );

        StepVerifier.create(service.recordTurnBestEffort(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        InteractionMode.AGENT,
                        "user content",
                        "assistant content",
                        List.of(Map.of(
                                "event", "agent_runtime_final_answer",
                                "details", Map.of("runtimeStatus", "TIMEOUT")
                        ))
                ))
                .verifyComplete();

        verify(transactionManager).getReactiveTransaction(definition.capture());
        assertThat(definition.getValue().getPropagationBehavior())
                .isEqualTo(TransactionDefinition.PROPAGATION_NESTED);
        verify(transactionManager).rollback(transaction);
        verify(transactionManager, never()).commit(transaction);
    }

    @Test
    void parsePersistedArtifactsReturnsFallbackForMalformedOrUnexpectedJsonShape() {
        AgentRuntimeTrajectoryRepository repository = mock(AgentRuntimeTrajectoryRepository.class);
        R2dbcEntityTemplate entityTemplate = mock(R2dbcEntityTemplate.class);
        AgentRuntimeTrajectoryService service = new AgentRuntimeTrajectoryService(repository, entityTemplate, objectMapper);
        AgentRuntimeTrajectory trajectory = new AgentRuntimeTrajectory();

        trajectory.setTraceJson(io.r2dbc.postgresql.codec.Json.of("{bad-json"));
        trajectory.setReplayFixtureJson(io.r2dbc.postgresql.codec.Json.of("[\"not-object\"]"));
        trajectory.setEvalSummaryJson(io.r2dbc.postgresql.codec.Json.of("null"));

        assertThat(service.parseTrace(trajectory)).isEmpty();
        assertThat(service.parseReplayFixture(trajectory)).isEmpty();
        assertThat(service.parseEvalSummary(trajectory)).isEmpty();

        trajectory.setTraceJson(io.r2dbc.postgresql.codec.Json.of("{\"event\":\"not-array\"}"));
        assertThat(service.parseTrace(trajectory)).isEmpty();

        trajectory.setTraceJson(io.r2dbc.postgresql.codec.Json.of("[\"not-object\"]"));
        assertThat(service.parseTrace(trajectory)).isEmpty();
    }

    @Test
    @SuppressWarnings("unchecked")
    void parsePersistedArtifactsReturnsDeepImmutableObjectSnapshots() {
        AgentRuntimeTrajectoryRepository repository = mock(AgentRuntimeTrajectoryRepository.class);
        R2dbcEntityTemplate entityTemplate = mock(R2dbcEntityTemplate.class);
        AgentRuntimeTrajectoryService service = new AgentRuntimeTrajectoryService(repository, entityTemplate, objectMapper);
        AgentRuntimeTrajectory trajectory = new AgentRuntimeTrajectory();
        trajectory.setReplayFixtureJson(io.r2dbc.postgresql.codec.Json.of("""
                {"state":{"ready":true},"steps":[{"name":"loaded"}]}
                """));
        trajectory.setEvalSummaryJson(io.r2dbc.postgresql.codec.Json.of("""
                {"result":{"passed":true},"checks":[{"name":"shape"}]}
                """));

        Map<String, Object> replayFixture = service.parseReplayFixture(trajectory);
        Map<String, Object> replayState = (Map<String, Object>) replayFixture.get("state");
        List<Object> replaySteps = (List<Object>) replayFixture.get("steps");
        Map<String, Object> replayStep = (Map<String, Object>) replaySteps.get(0);
        Map<String, Object> evalSummary = service.parseEvalSummary(trajectory);
        Map<String, Object> evalResult = (Map<String, Object>) evalSummary.get("result");

        assertThat(replayState).containsEntry("ready", true);
        assertThat(evalResult).containsEntry("passed", true);
        assertThatThrownBy(() -> replayFixture.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> replayState.put("ready", false))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> replaySteps.add(Map.of("name", "late")))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> replayStep.put("name", "late"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> evalSummary.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> evalResult.put("passed", false))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private static List<String> requiredStringList(Map<String, Object> source, String key) {
        Object value = source.get(key);
        assertThat(value).isInstanceOf(List.class);
        List<String> items = new ArrayList<>();
        for (Object item : (List<?>) value) {
            assertThat(item).isInstanceOf(String.class);
            items.add((String) item);
        }
        return items;
    }

    private static List<Object> requiredList(Map<String, Object> source, String key) {
        Object value = source.get(key);
        assertThat(value).isInstanceOf(List.class);
        return new ArrayList<>((List<?>) value);
    }

    private static Map<String, Object> requiredMap(Map<String, Object> source, String key) {
        Object value = source.get(key);
        assertThat(value).isInstanceOf(Map.class);
        Map<String, Object> result = new LinkedHashMap<>();
        ((Map<?, ?>) value).forEach((mapKey, mapValue) -> {
            assertThat(mapKey).isInstanceOf(String.class);
            result.put((String) mapKey, mapValue);
        });
        return result;
    }

    private static Object mapField(Object source, String key) {
        assertThat(source).isInstanceOf(Map.class);
        return ((Map<?, ?>) source).get(key);
    }
}
