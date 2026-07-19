package com.svedentsov.qa.orchestration.runtime.workspace.scm;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/** Сохраняет проверенный снимок Git только добавлением и возвращает его устойчивый идентификатор. */
@Component
public final class WorkspaceScmSnapshotStore {
    private static final String INSERT_SQL = """
        INSERT INTO agent_task_workspace_scm_snapshots(
            snapshot_id, workspace_id, snapshot_hash, repo_root, worktree_path,
            base_commit, head_commit, upstream_ref,
            upstream_status, upstream_reason,
            uncommitted_status, uncommitted_reason,
            unpushed_status, unpushed_reason,
            diff_hash, git_version, snapshot_json, observed_at
        ) VALUES (
            :snapshotId, :workspaceId, :snapshotHash, :repoRoot, :worktreePath,
            :baseCommit, :headCommit, :upstreamRef,
            :upstreamStatus, :upstreamReason,
            :uncommittedStatus, :uncommittedReason,
            :unpushedStatus, :unpushedReason,
            :diffHash, :gitVersion, CAST(:snapshotJson AS JSONB), :observedAt
        )
        ON CONFLICT (snapshot_hash) DO NOTHING
        """;

    private static final String FIND_SQL = """
        SELECT snapshot_id, workspace_id, snapshot_hash, snapshot_json::TEXT AS snapshot_text
        FROM agent_task_workspace_scm_snapshots
        WHERE snapshot_hash = :snapshotHash
        """;

    private final DatabaseClient databaseClient;
    private final ObjectMapper objectMapper;
    private final OrchestrationIdSource idSource;

    public WorkspaceScmSnapshotStore(
        DatabaseClient databaseClient,
        ObjectMapper objectMapper,
        OrchestrationIdSource idSource
    ) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.idSource = Objects.requireNonNull(idSource, "idSource");
    }

    public Mono<UUID> append(WorkspaceScmSnapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        if (snapshot.workspaceId() == null) {
            return Mono.error(new IllegalArgumentException("Снимок Git не привязан к рабочей области"));
        }
        if (!snapshot.hashMatches()) {
            return Mono.error(new IllegalArgumentException("Отпечаток снимка Git не совпадает с его содержимым"));
        }

        String snapshotJson;
        try {
            snapshotJson = objectMapper.writeValueAsString(snapshot.toMap());
        } catch (JsonProcessingException error) {
            return Mono.error(new IllegalStateException("Не удалось подготовить снимок Git к сохранению", error));
        }

        UUID proposedId = Objects.requireNonNull(
            idSource.next("workspace-scm-snapshot"),
            "Источник идентификаторов вернул пустой идентификатор снимка Git"
        );
        DatabaseClient.GenericExecuteSpec insert = databaseClient.sql(INSERT_SQL)
            .bind("snapshotId", proposedId)
            .bind("workspaceId", snapshot.workspaceId())
            .bind("snapshotHash", snapshot.snapshotHash())
            .bind("repoRoot", snapshot.repoRoot())
            .bind("worktreePath", snapshot.worktreePath())
            .bind("upstreamStatus", snapshot.upstreamConfigured().status().name())
            .bind("upstreamReason", snapshot.upstreamConfigured().reasonCode())
            .bind("uncommittedStatus", snapshot.uncommittedChanges().status().name())
            .bind("uncommittedReason", snapshot.uncommittedChanges().reasonCode())
            .bind("unpushedStatus", snapshot.unpushedCommits().status().name())
            .bind("unpushedReason", snapshot.unpushedCommits().reasonCode())
            .bind("snapshotJson", snapshotJson)
            .bind("observedAt", snapshot.observedAt());
        insert = nullable(insert, "baseCommit", blankToNull(snapshot.baseCommit()), String.class);
        insert = nullable(insert, "headCommit", blankToNull(snapshot.headCommit()), String.class);
        insert = nullable(insert, "upstreamRef", blankToNull(snapshot.upstreamRef()), String.class);
        insert = nullable(insert, "diffHash", blankToNull(snapshot.diffHash()), String.class);
        insert = nullable(insert, "gitVersion", blankToNull(snapshot.gitVersion()), String.class);

        return insert.fetch().rowsUpdated()
            .then(find(snapshot.snapshotHash()))
            .switchIfEmpty(Mono.error(new IllegalStateException("Сохранённый снимок Git не найден")))
            .flatMap(stored -> exact(stored, snapshot, snapshotJson)
                ? Mono.just(stored.snapshotId())
                : Mono.error(new IllegalStateException("Существующий снимок Git не совпадает с сохраняемым")));
    }

    private Mono<StoredSnapshot> find(String snapshotHash) {
        return databaseClient.sql(FIND_SQL)
            .bind("snapshotHash", snapshotHash)
            .map((row, metadata) -> new StoredSnapshot(
                row.get("snapshot_id", UUID.class),
                row.get("workspace_id", UUID.class),
                trimmed(row.get("snapshot_hash", String.class)),
                row.get("snapshot_text", String.class)
            ))
            .one();
    }

    private boolean exact(StoredSnapshot stored, WorkspaceScmSnapshot expected, String expectedJson) {
        if (stored.snapshotId() == null
            || !expected.workspaceId().equals(stored.workspaceId())
            || !expected.snapshotHash().equals(stored.snapshotHash())
            || stored.snapshotJson() == null) {
            return false;
        }
        try {
            return objectMapper.readTree(expectedJson).equals(objectMapper.readTree(stored.snapshotJson()));
        } catch (JsonProcessingException error) {
            return false;
        }
    }

    private static <T> DatabaseClient.GenericExecuteSpec nullable(
        DatabaseClient.GenericExecuteSpec query,
        String name,
        T value,
        Class<T> type
    ) {
        return value == null ? query.bindNull(name, type) : query.bind(name, value);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static String trimmed(String value) {
        return value == null ? null : value.trim();
    }

    private record StoredSnapshot(
        UUID snapshotId,
        UUID workspaceId,
        String snapshotHash,
        String snapshotJson
    ) {
    }
}
