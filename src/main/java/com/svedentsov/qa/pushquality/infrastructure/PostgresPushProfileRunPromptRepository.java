package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushProfileRunPromptPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .Publication;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import io.r2dbc.postgresql.codec.Json;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/** PostgreSQL lookup for immutable run-to-published-prompt lineage. */
@Repository
public class PostgresPushProfileRunPromptRepository
        implements PushProfileRunPromptPort {

    private final DatabaseClient database;
    private final ObjectMapper objectMapper;

    public PostgresPushProfileRunPromptRepository(
            DatabaseClient database,
            ObjectMapper objectMapper
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.objectMapper = Objects.requireNonNull(
                objectMapper,
                "objectMapper"
        );
    }

    @Override
    public Mono<Publication> find(
            UUID projectId,
            UUID runId,
            SemanticTaskType taskType,
            String runConfigFingerprint
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(taskType, "taskType");
        if (runConfigFingerprint == null
                || !runConfigFingerprint.matches("[0-9a-f]{64}")) {
            return Mono.error(new IllegalArgumentException(
                    "Run config fingerprint is invalid"
            ));
        }
        return findFromEvaluatorRuntime(
                projectId,
                runId,
                taskType,
                runConfigFingerprint
        );
    }

    /**
     * Reads evaluator prompt lineage solely from the immutable run snapshot. The
     * retired profile-table query is deliberately not evaluated for such runs,
     * so an accidental legacy reader remains detectable during testing.
     */
    private Mono<Publication> findFromEvaluatorRuntime(
            UUID projectId,
            UUID runId,
            SemanticTaskType taskType,
            String runConfigFingerprint
    ) {
        return database.sql("""
                        SELECT run.input_snapshot_json -> 'profileRuntime'
                                   AS profile_runtime
                          FROM push_evaluation_runs run
                         WHERE run.project_id = :projectId
                           AND run.id = :runId
                           AND run.config_fingerprint = :configFingerprint
                           AND run.started_at IS NOT NULL
                        """)
                .bind("projectId", projectId)
                .bind("runId", runId)
                .bind("configFingerprint", runConfigFingerprint)
                .map((row, metadata) -> selectionFromEvaluatorRuntime(
                        row.get("profile_runtime", Json.class),
                        taskType
                ))
                .one();
    }

    private Publication selectionFromEvaluatorRuntime(
            Json runtimeJson,
            SemanticTaskType expectedTask
    ) {
        if (runtimeJson == null) {
            throw new IllegalStateException(
                    "Evaluator run publication is unavailable"
            );
        }
        try {
            JsonNode tree = objectMapper.readTree(runtimeJson.asString());
            JsonNode publication = tree.path("evaluatorPublication");
            if (!publication.isObject()
                    || !publication.path("runtimeConfiguration").isObject()) {
                throw new IllegalStateException(
                        "Evaluator run publication is unavailable"
                );
            }
            ProfileRuntimeSnapshot runtime = objectMapper.treeToValue(
                    tree,
                    ProfileRuntimeSnapshot.class
            );
            if (runtime.evaluatorPublication() == null
                    || !runtime.evaluatorPublication()
                    .hasRuntimeConfiguration()) {
                throw new IllegalStateException(
                        "evaluator run publication runtime lineage is invalid"
                );
            }
            boolean selected = runtime.evaluatorPublication().bindings()
                    .stream()
                    .anyMatch(binding -> binding.taskType() == expectedTask);
            if (!selected) {
                throw new IllegalStateException(
                        "evaluator run requested an evaluator task outside its plan"
                );
            }
            return runtime.evaluatorPublication();
        } catch (IllegalStateException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalStateException(
                    "evaluator run prompt lineage is invalid",
                    error
            );
        }
    }

}
