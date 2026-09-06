package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushProfileRunPromptPort;
import com.svedentsov.qa.pushquality.application.PushRunPromptSource;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.Publication;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import io.r2dbc.postgresql.codec.Json;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/**
 * PostgreSQL lookup for immutable run-to-published-prompt lineage.
 */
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

    /**
     * Reads evaluator prompt lineage solely from the immutable run snapshot. The
     * retired profile-table query is deliberately not evaluated for such runs,
     * so an accidental legacy reader remains detectable during testing.
     */
    @Override
    public Mono<PushRunPromptSource> findSource(
        UUID projectId,
        UUID runId,
        SemanticTaskType taskType,
        String runConfigFingerprint
    ) {
        Objects.requireNonNull(projectId); Objects.requireNonNull(runId); Objects.requireNonNull(taskType);
        if (runConfigFingerprint == null || !runConfigFingerprint.matches("[0-9a-f]{64}")) {
            return Mono.error(new IllegalArgumentException("Run config fingerprint is invalid"));
        }
        return database.sql("""
                SELECT run.input_snapshot_json -> 'profileRuntime'
                           AS profile_runtime,
                       run.input_snapshot_json -> 'evaluatorTestRuntime' AS diagnostic_runtime,
                       run.evaluator_test_run_id,
                       diagnostic.execution_material AS diagnostic_material,
                       diagnostic.dependency_snapshot AS diagnostic_dependencies,
                       diagnostic.request_fingerprint AS diagnostic_request
                  FROM push_evaluation_runs run
                  LEFT JOIN push_evaluator_test_runs diagnostic
                    ON diagnostic.id=run.evaluator_test_run_id AND diagnostic.project_id=run.project_id
                 WHERE run.project_id = :projectId
                   AND run.id = :runId
                   AND run.config_fingerprint = :configFingerprint
                   AND run.started_at IS NOT NULL
                """)
            .bind("projectId", projectId)
            .bind("runId", runId)
            .bind("configFingerprint", runConfigFingerprint)
            .map((row, metadata) -> {
                UUID diagnosticId = row.get("evaluator_test_run_id", UUID.class);
                Json profile = row.get("profile_runtime", Json.class);
                Json runtime = row.get("diagnostic_runtime", Json.class);
                if (diagnosticId == null) {
                    if (runtime != null) throw new IllegalStateException("Ambiguous run prompt source");
                    return new PushRunPromptSource(projectId, runId, runConfigFingerprint,
                        selectionFromEvaluatorRuntime(profile, taskType), null);
                }
                if (!diagnosticId.equals(runId) || profile != null || runtime == null
                    || taskType != SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE) {
                    throw new IllegalStateException("Diagnostic run prompt source is invalid");
                }
                try {
                    var snapshot = objectMapper.readValue(runtime.asString(), PushEvaluatorTestRuntimeSnapshot.class);
                    snapshot.dependencies().requireMaterial(objectMapper.readValue(row.get("diagnostic_material", Json.class).asString(),
                        com.svedentsov.qa.pushquality.application.PushEvaluatorExecutionMaterial.class));
                    if (!snapshot.requestFingerprint().equals(row.get("diagnostic_request", String.class))
                        || !snapshot.dependencies().equals(objectMapper.readValue(row.get("diagnostic_dependencies", Json.class).asString(),
                            com.svedentsov.qa.pushquality.application.PushEvaluatorTestDependencies.class))) {
                        throw new IllegalStateException("Diagnostic run prompt lineage changed");
                    }
                    return new PushRunPromptSource(projectId, runId, runConfigFingerprint, null, snapshot);
                } catch (Exception invalid) {
                    throw new IllegalStateException("Diagnostic run prompt lineage is invalid");
                }
            })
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
                "evaluator run prompt lineage is invalid"
            );
        }
    }

}
