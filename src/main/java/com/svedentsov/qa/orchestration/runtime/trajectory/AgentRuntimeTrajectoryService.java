package com.svedentsov.qa.orchestration.runtime.trajectory;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.runtime.AgentContextReferenceResolver;
import com.svedentsov.qa.orchestration.runtime.AgentContextReferences;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeJsonObjectPayload;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeJsonTracePayload;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeLogSanitizer;
import io.r2dbc.postgresql.codec.Json;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.springframework.transaction.support.DefaultTransactionDefinition;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Persisted журнал выполнения агентского runtime: trace, artifacts, replay/eval данные и ссылки на использованный контекст.
 *
 * <p>Сервис хранит траекторию как проверяемый след выполнения, поэтому перед записью применяет
 * redaction и нормализует JSON-структуры. Он не управляет самим циклом агента и не принимает
 * решений планировщика.</p>
 */
@Service
@Slf4j
public class AgentRuntimeTrajectoryService {

    private final AgentRuntimeTrajectoryRepository repository;
    private final ObjectMapper objectMapper;
    private final AgentContextReferenceResolver contextReferenceResolver;
    @Nullable
    private final ApplicationEventPublisher eventPublisher;
    private final AgentRuntimeTrajectoryWriter trajectoryWriter;
    @Nullable
    private final TransactionalOperator bestEffortTransaction;
    private final AgentRuntimeTrajectoryRedactor redactor = new AgentRuntimeTrajectoryRedactor();
    private final AgentRuntimeTrajectoryArtifactFactory artifactFactory = new AgentRuntimeTrajectoryArtifactFactory();
    private final AgentRuntimeTrajectoryReplayEvaluator replayEvaluator = new AgentRuntimeTrajectoryReplayEvaluator();

    @Autowired
    public AgentRuntimeTrajectoryService(
            AgentRuntimeTrajectoryRepository repository,
            R2dbcEntityTemplate entityTemplate,
            ObjectMapper objectMapper,
            @Nullable AgentContextReferenceResolver contextReferenceResolver,
            @Nullable ApplicationEventPublisher eventPublisher,
            ReactiveTransactionManager transactionManager
    ) {
        this(
                repository,
                entityTemplate,
                objectMapper,
                contextReferenceResolver,
                eventPublisher,
                nestedBestEffortTransaction(transactionManager)
        );
    }

    public AgentRuntimeTrajectoryService(
            AgentRuntimeTrajectoryRepository repository,
            R2dbcEntityTemplate entityTemplate,
            ObjectMapper objectMapper,
            @Nullable AgentContextReferenceResolver contextReferenceResolver,
            @Nullable ApplicationEventPublisher eventPublisher
    ) {
        this(
                repository,
                entityTemplate,
                objectMapper,
                contextReferenceResolver,
                eventPublisher,
                (TransactionalOperator) null
        );
    }

    private AgentRuntimeTrajectoryService(
            AgentRuntimeTrajectoryRepository repository,
            R2dbcEntityTemplate entityTemplate,
            ObjectMapper objectMapper,
            @Nullable AgentContextReferenceResolver contextReferenceResolver,
            @Nullable ApplicationEventPublisher eventPublisher,
            @Nullable TransactionalOperator bestEffortTransaction
    ) {
        this.repository = repository;
        this.objectMapper = objectMapper;
        this.contextReferenceResolver = contextReferenceResolver == null
                ? new AgentContextReferenceResolver()
                : contextReferenceResolver;
        this.eventPublisher = eventPublisher;
        this.trajectoryWriter = new AgentRuntimeTrajectoryWriter(entityTemplate, objectMapper);
        this.bestEffortTransaction = bestEffortTransaction;
    }

    public AgentRuntimeTrajectoryService(
            AgentRuntimeTrajectoryRepository repository,
            R2dbcEntityTemplate entityTemplate,
            ObjectMapper objectMapper,
            @Nullable AgentContextReferenceResolver contextReferenceResolver
    ) {
        this(repository, entityTemplate, objectMapper, contextReferenceResolver, null);
    }

    public AgentRuntimeTrajectoryService(
            AgentRuntimeTrajectoryRepository repository,
            R2dbcEntityTemplate entityTemplate,
            ObjectMapper objectMapper
    ) {
        this(repository, entityTemplate, objectMapper, new AgentContextReferenceResolver(), null);
    }

    public Mono<AgentRuntimeTrajectory> recordTurn(
            UUID sessionId,
            UUID userMessageId,
            UUID assistantMessageId,
            UUID taskId,
            InteractionMode interactionMode,
            String userContent,
            String assistantContent,
            List<Map<String, Object>> workflowTrace
    ) {
        return recordTurn(
                sessionId,
                userMessageId,
                assistantMessageId,
                taskId,
                interactionMode,
                userContent,
                assistantContent,
                workflowTrace,
                AgentRuntimeTrajectoryProvenance.REAL
        );
    }

    public Mono<AgentRuntimeTrajectory> recordTurn(
            UUID sessionId,
            UUID userMessageId,
            UUID assistantMessageId,
            UUID taskId,
            InteractionMode interactionMode,
            String userContent,
            String assistantContent,
            List<Map<String, Object>> workflowTrace,
            AgentRuntimeTrajectoryProvenance provenance
    ) {
        if (sessionId == null || assistantMessageId == null || workflowTrace == null || workflowTrace.isEmpty()) {
            return Mono.empty();
        }
        List<Map<String, Object>> redactedTrace = redactor.redactTrace(workflowTrace);
        AgentContextReferences contextReferences = contextReferenceResolver.resolveTraceReferences(sessionId, taskId, redactedTrace);
        AgentRuntimeTrajectoryArtifactFactory.AgentRuntimeTrajectoryArtifacts artifacts = artifactFactory.build(
                sessionId,
                userMessageId,
                assistantMessageId,
                taskId,
                interactionMode,
                userContent,
                assistantContent,
                redactedTrace,
                contextReferences
        );
        return trajectoryWriter.write(new AgentRuntimeTrajectoryWriter.WriteRequest(
                sessionId,
                userMessageId,
                assistantMessageId,
                taskId,
                interactionMode,
                redactedTrace,
                artifacts,
                provenance == null ? AgentRuntimeTrajectoryProvenance.INCOMPLETE : provenance
        )).doOnNext(this::publishSavedEvent);
    }

    public Mono<Void> recordTurnBestEffort(
            UUID sessionId,
            UUID userMessageId,
            UUID assistantMessageId,
            UUID taskId,
            InteractionMode interactionMode,
            String userContent,
            String assistantContent,
            List<Map<String, Object>> workflowTrace
    ) {
        return recordTurnBestEffort(
                sessionId,
                userMessageId,
                assistantMessageId,
                taskId,
                interactionMode,
                userContent,
                assistantContent,
                workflowTrace,
                AgentRuntimeTrajectoryProvenance.INCOMPLETE
        );
    }

    public Mono<Void> recordTurnBestEffort(
            UUID sessionId,
            UUID userMessageId,
            UUID assistantMessageId,
            UUID taskId,
            InteractionMode interactionMode,
            String userContent,
            String assistantContent,
            List<Map<String, Object>> workflowTrace,
            AgentRuntimeTrajectoryProvenance provenance
    ) {
        Mono<Void> write = Mono.defer(() -> recordTurn(
                sessionId,
                userMessageId,
                assistantMessageId,
                taskId,
                interactionMode,
                userContent,
                assistantContent,
                workflowTrace,
                provenance == null ? AgentRuntimeTrajectoryProvenance.INCOMPLETE : provenance
        ).then());
        Mono<Void> isolatedWrite = bestEffortTransaction == null
                ? write
                : bestEffortTransaction.transactional(write);
        return isolatedWrite
                .onErrorResume(error -> {
                    log.warn(
                            "Не удалось сохранить траекторию агентского режима. ID сообщения ассистента={}, ошибка={}",
                            assistantMessageId,
                            AgentRuntimeLogSanitizer.errorSummary(error)
                    );
                    return Mono.empty();
                });
    }

    private static TransactionalOperator nestedBestEffortTransaction(
            ReactiveTransactionManager transactionManager
    ) {
        DefaultTransactionDefinition definition = new DefaultTransactionDefinition();
        definition.setName("agent-runtime-trajectory-best-effort");
        // The assistant row is still uncommitted when this best-effort write runs. A nested
        // savepoint can see it and can roll back a rejected trajectory without poisoning the
        // surrounding turn transaction; REQUIRES_NEW would fail the assistant-message FK.
        definition.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
        return TransactionalOperator.create(transactionManager, definition);
    }

    public Flux<AgentRuntimeTrajectory> list(UUID sessionId, int limit) {
        if (sessionId == null) {
            return Flux.error(new IllegalArgumentException("Нужно указать ID сессии"));
        }
        int effectiveLimit = Math.max(1, Math.min(limit, 200));
        return repository.findBySessionIdOrderByCreatedAtDesc(sessionId).take(effectiveLimit);
    }

    public Mono<AgentRuntimeTrajectory> getByAssistantMessageId(UUID assistantMessageId) {
        if (assistantMessageId == null) {
            return Mono.error(new IllegalArgumentException("Нужно указать ID сообщения ассистента"));
        }
        return repository.findByAssistantMessageId(assistantMessageId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Траектория не найдена для ID сообщения ассистента: " + assistantMessageId)));
    }

    public Mono<AgentRuntimeTrajectory> get(UUID trajectoryId) {
        if (trajectoryId == null) {
            return Mono.error(new IllegalArgumentException("Trajectory ID is required"));
        }
        return repository.findById(trajectoryId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Trajectory not found: " + trajectoryId)));
    }

    public Mono<ReplayEvalResult> replayEval(UUID trajectoryId) {
        if (trajectoryId == null) {
            return Mono.error(new IllegalArgumentException("Нужно указать ID траектории"));
        }
        return repository.findById(trajectoryId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Траектория не найдена: " + trajectoryId)))
                .map(this::evaluateReplayArtifacts);
    }

    public List<Map<String, Object>> parseTrace(AgentRuntimeTrajectory trajectory) {
        return parseTraceJson(trajectory == null ? null : trajectory.getTraceJson());
    }

    public Map<String, Object> parseReplayFixture(AgentRuntimeTrajectory trajectory) {
        return parseObjectJson(trajectory == null ? null : trajectory.getReplayFixtureJson());
    }

    public Map<String, Object> parseEvalSummary(AgentRuntimeTrajectory trajectory) {
        return parseObjectJson(trajectory == null ? null : trajectory.getEvalSummaryJson());
    }

    private List<Map<String, Object>> parseTraceJson(Json json) {
        if (json == null || json.asString() == null || json.asString().isBlank()) {
            return List.of();
        }
        return AgentRuntimeJsonTracePayload.parseOrEmpty(json.asString(), objectMapper);
    }

    private Map<String, Object> parseObjectJson(Json json) {
        if (json == null || json.asString() == null || json.asString().isBlank()) {
            return Map.of();
        }
        try {
            return AgentRuntimeJsonObjectPayload.parseOrEmpty(json.asString(), objectMapper);
        } catch (JsonProcessingException error) {
            return Map.of();
        }
    }

    private ReplayEvalResult evaluateReplayArtifacts(AgentRuntimeTrajectory trajectory) {
        return replayEvaluator.evaluate(
                trajectory,
                parseTrace(trajectory),
                parseReplayFixture(trajectory),
                parseEvalSummary(trajectory)
        );
    }

    private void publishSavedEvent(AgentRuntimeTrajectory trajectory) {
        if (eventPublisher == null || trajectory == null || trajectory.getId() == null) {
            return;
        }
        try {
            eventPublisher.publishEvent(new AgentRuntimeTrajectorySavedEvent(trajectory));
        } catch (RuntimeException error) {
            log.warn(
                    "Post-run trajectory event publishing failed. trajectoryId={}, error={}",
                    trajectory.getId(),
                    AgentRuntimeLogSanitizer.errorSummary(error)
            );
        }
    }

    /**
     * Хранит компактный набор данных Replay Eval Result, передаваемый внутри контура сохранения траекторий agent runtime.
     */
    public record ReplayEvalResult(
            UUID trajectoryId,
            UUID sessionId,
            UUID assistantMessageId,
            String trajectoryStatus,
            boolean replayReady,
            boolean evalPassed,
            List<String> checks,
            List<String> failures,
            Map<String, Object> summary,
            Instant checkedAt
    ) {
        public ReplayEvalResult {
            checks = List.copyOf(checks == null ? List.of() : checks);
            failures = List.copyOf(failures == null ? List.of() : failures);
            summary = AgentRuntimeImmutableMaps.copyNestedNullableValues(summary);
        }
    }
}
