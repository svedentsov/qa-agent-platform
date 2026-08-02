package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushProfileRunPromptPort;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .PromptBinding;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptProtection;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptSource;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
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
    public Mono<RunPromptSelection> find(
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
        return database.sql("""
                        SELECT profile_binding.profile_schema_version,
                               task.task_type, task.source_type,
                               task.task_profile_version_id,
                               task.prompt_version_number,
                               task.built_in_prompt_version,
                               task.prompt_digest, task.protection_json,
                               CASE
                                   WHEN profile_binding.profile_schema_version
                                        <> 'push-evaluation-profile-v2'
                                       THEN TRUE
                                   ELSE EXISTS (
                                       SELECT 1
                                         FROM jsonb_array_elements(
                                             run.input_snapshot_json
                                                 -> 'profileRuntime'
                                                 -> 'prompts'
                                         ) lineage
                                        WHERE lineage -> 'prompt'
                                                ->> 'taskType' = :taskType
                                          AND lineage -> 'prompt'
                                                ->> 'promptDigest'
                                                = task.prompt_digest
                                   )
                               END AS snapshot_matches
                          FROM push_evaluation_runs run
                          JOIN push_evaluation_profile_version_bindings
                               profile_binding
                            ON profile_binding.project_id = run.project_id
                           AND profile_binding.profile_id = run.profile_id
                          LEFT JOIN push_evaluation_profile_version_task_bindings
                               task
                            ON task.project_id = run.project_id
                           AND task.profile_id = run.profile_id
                           AND task.task_type = :taskType
                         WHERE run.project_id = :projectId
                           AND run.id = :runId
                           AND run.config_fingerprint = :configFingerprint
                           AND run.started_at IS NOT NULL
                        """)
                .bind("projectId", projectId)
                .bind("runId", runId)
                .bind("taskType", taskType.name())
                .bind("configFingerprint", runConfigFingerprint)
                .map((row, metadata) -> selection(row, taskType))
                .one();
    }

    private RunPromptSelection selection(
            Row row,
            SemanticTaskType expectedTask
    ) {
        String schema = requiredText(row, "profile_schema_version");
        if (!"push-evaluation-profile-v2".equals(schema)) {
            return RunPromptSelection.legacy();
        }
        if (!Boolean.TRUE.equals(row.get(
                "snapshot_matches",
                Boolean.class
        ))) {
            throw new IllegalStateException(
                    "Run prompt lineage does not match its immutable snapshot"
            );
        }
        SemanticTaskType storedTask = SemanticTaskType.valueOf(
                requiredText(row, "task_type")
        );
        if (storedTask != expectedTask) {
            throw new IllegalStateException(
                    "Run prompt task binding changed"
            );
        }
        return RunPromptSelection.managed(new PromptBinding(
                storedTask,
                PromptSource.valueOf(requiredText(row, "source_type")),
                row.get("task_profile_version_id", UUID.class),
                row.get("prompt_version_number", Integer.class),
                row.get("built_in_prompt_version", String.class),
                requiredText(row, "prompt_digest"),
                readProtection(row.get("protection_json"))
        ));
    }

    private PromptProtection readProtection(Object value) {
        try {
            String json = value instanceof Json postgres
                    ? postgres.asString()
                    : String.valueOf(value);
            return objectMapper.readValue(json, PromptProtection.class);
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Stored run prompt protection is invalid",
                    error
            );
        }
    }

    private static String requiredText(Row row, String name) {
        return Objects.requireNonNull(row.get(name, String.class), name);
    }
}
