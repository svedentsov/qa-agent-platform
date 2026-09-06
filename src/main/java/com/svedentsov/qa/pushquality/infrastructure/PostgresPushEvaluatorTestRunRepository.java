package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.DecimalNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.application.PushEvaluatorExecutionMaterial;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestDependencies;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestRunPort;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Durable selection/lifecycle only; dispatch and billing use the existing runtime. */
@Repository
public class PostgresPushEvaluatorTestRunRepository implements PushEvaluatorTestRunPort {
    private final DatabaseClient database;
    private final ObjectMapper mapper;
    private final TransactionalOperator transactions;

    public PostgresPushEvaluatorTestRunRepository(DatabaseClient database, ObjectMapper mapper,
                                                  ReactiveTransactionManager transactionManager) {
        this.database = Objects.requireNonNull(database, "database");
        this.mapper = Objects.requireNonNull(mapper, "mapper").copy()
            .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
        this.transactions = TransactionalOperator.create(Objects.requireNonNull(transactionManager, "transactionManager"));
    }

    @Override public Mono<Snapshot> create(Create command) {
        return Mono.defer(() -> persist(Objects.requireNonNull(command, "command"), null, 1))
            .as(transactions::transactional);
    }

    @Override public Mono<Snapshot> find(UUID projectId, UUID runId) {
        return database.sql("SELECT * FROM push_evaluator_test_runs WHERE project_id=:project AND id=:run FOR SHARE")
            .bind("project", Objects.requireNonNull(projectId)).bind("run", Objects.requireNonNull(runId))
            .map((row, metadata) -> job(row)).one().flatMap(this::snapshot).as(transactions::transactional);
    }

    @Override public Flux<Job> findRecoverable(int limit) {
        return Flux.defer(() -> {
            if (limit < 1 || limit > 100) return Flux.error(new IllegalArgumentException("Worker scan limit must be one to 100"));
            return database.sql("""
                    SELECT * FROM push_evaluator_test_runs WHERE status IN ('PREPARING','RUNNING','CANCEL_REQUESTED')
                    ORDER BY updated_at,id LIMIT :limit
                    """).bind("limit", limit).map((row, metadata) -> job(row)).all();
        });
    }

    @Override public Mono<Snapshot> retryFailed(UUID projectId, UUID parentRunId, String key, String actor, Instant now) {
        return Mono.defer(() -> locked(projectId, parentRunId).flatMap(parent -> {
            if (!terminal(parent.status())) return Mono.error(failure("TEST_PARENT_NOT_TERMINAL"));
            return items(projectId, parentRunId).filter(item -> item.status() == ItemStatus.FAILED)
                .map(SelectedItem::itemId).collectList().flatMap(failed -> {
                    if (failed.isEmpty()) return Mono.error(failure("TEST_NO_FAILED_ITEMS"));
                    Create command = new Create(UUID.randomUUID(), projectId, parent.datasetId(), parent.datasetRevisionId(),
                        parent.material(), parent.dependencies(), failed, key, actor, now);
                    return persist(command, parentRunId, Math.addExact(parent.attempt(), 1));
                });
        })).as(transactions::transactional);
    }

    @Override public Mono<SelectedItem> claimNext(UUID projectId, UUID runId, Instant now) {
        return Mono.defer(() -> locked(projectId, runId).flatMap(job -> {
            if (job.status() != Status.PREPARING && job.status() != Status.RUNNING) return Mono.empty();
            return database.sql("""
                    UPDATE push_evaluator_test_run_items SET status='RUNNING', state_revision=state_revision+1,
                        started_at=:now
                     WHERE project_id=:project AND run_id=:run AND item_id=(
                         SELECT item_id FROM push_evaluator_test_run_items
                          WHERE project_id=:project AND run_id=:run AND status='QUEUED'
                          ORDER BY execution_ordinal LIMIT 1)
                       AND status='QUEUED'
                    RETURNING *
                    """)
                .bind("project", projectId).bind("run", runId).bind("now", timestamp(now))
                .map((row, metadata) -> item(row)).one()
                .flatMap(item -> updateStatus(job, Status.RUNNING, now).thenReturn(item));
        })).as(transactions::transactional);
    }

    @Override public Mono<Snapshot> finish(UUID projectId, UUID runId, UUID itemId, long expectedStateRevision,
                                           ItemStatus outcome, String failureCode, Instant now) {
        return Mono.defer(() -> {
            if (outcome != ItemStatus.COMPLETED && outcome != ItemStatus.FAILED && outcome != ItemStatus.CANCELLED
                || expectedStateRevision < 1 || itemId == null
                || outcome == ItemStatus.FAILED && (failureCode == null || !failureCode.matches("[A-Z][A-Z0-9_]{0,119}"))
                || outcome != ItemStatus.FAILED && failureCode != null) {
                return Mono.error(new IllegalArgumentException("A terminal diagnostic item outcome is required"));
            }
            return locked(projectId, runId).flatMap(job -> items(projectId, runId)
                .filter(item -> item.itemId().equals(itemId)).singleOrEmpty()
                .switchIfEmpty(Mono.error(failure("TEST_ITEM_NOT_FOUND"))).flatMap(item -> {
                    if (item.status() == outcome && Objects.equals(item.failureCode(), failureCode)) {
                        return snapshot(job);
                    }
                    if (item.status() != ItemStatus.RUNNING || item.stateRevision() != expectedStateRevision
                        || job.status() != Status.RUNNING && job.status() != Status.CANCEL_REQUESTED
                        || outcome == ItemStatus.CANCELLED && job.status() != Status.CANCEL_REQUESTED) {
                        return Mono.error(failure("TEST_ITEM_STATE_CONFLICT"));
                    }
                    var sql = database.sql("""
                            UPDATE push_evaluator_test_run_items SET status=:outcome, failure_code=:failure,
                                completed_at=:now, state_revision=state_revision+1
                             WHERE project_id=:project AND run_id=:run AND item_id=:item
                               AND status='RUNNING' AND state_revision=:expected
                            """)
                        .bind("project", projectId).bind("run", runId).bind("item", itemId)
                        .bind("outcome", outcome.name()).bind("expected", expectedStateRevision).bind("now", timestamp(now));
                    sql = failureCode == null ? sql.bindNull("failure", String.class) : sql.bind("failure", failureCode);
                    return sql.fetch().rowsUpdated().flatMap(count -> count == 1
                        ? refresh(job, false, now) : Mono.error(failure("TEST_ITEM_STATE_CONFLICT")));
                }));
        }).as(transactions::transactional);
    }

    @Override public Mono<Snapshot> cancel(UUID projectId, UUID runId, Instant now) {
        return Mono.defer(() -> locked(projectId, runId).flatMap(job -> {
            if (terminal(job.status()) || job.status() == Status.CANCEL_REQUESTED) return snapshot(job);
            return database.sql("""
                    UPDATE push_evaluator_test_run_items SET status='CANCELLED', completed_at=:now,
                        state_revision=state_revision+1
                     WHERE project_id=:project AND run_id=:run AND status='QUEUED'
                    """)
                .bind("project", projectId).bind("run", runId).bind("now", timestamp(now))
                .fetch().rowsUpdated().then(refresh(job, true, now));
        })).as(transactions::transactional);
    }

    @Override public Flux<SelectedInput> loadInputs(UUID projectId, UUID runId) {
        return Flux.defer(() -> find(projectId, runId).switchIfEmpty(Mono.error(failure("TEST_RUN_NOT_FOUND")))
            .flatMapMany(snapshot -> database.sql("""
                    SELECT selected.*,
                           CASE WHEN octet_length(source.input_snapshot::text) <= 262144
                                 AND source.input_snapshot->>'sourceRunId' IS NULL
                                 AND source.input_snapshot->>'artifactLocator' IS NULL
                                THEN source.input_snapshot::text ELSE NULL END AS input_json
                      FROM push_evaluator_test_run_items selected
                      JOIN push_quality_dataset_revision_items source
                        ON source.revision_id=selected.dataset_revision_id AND source.item_id=selected.item_id
                       AND source.project_id=selected.project_id AND source.dataset_id=selected.dataset_id
                       AND source.ordinal=selected.frozen_ordinal AND source.item_revision=selected.frozen_item_revision
                      JOIN push_quality_datasets dataset ON dataset.id=selected.dataset_id AND dataset.project_id=selected.project_id
                     WHERE selected.project_id=:project AND selected.run_id=:run
                       AND dataset.status='ACTIVE' AND dataset.purpose=:purpose
                       AND dataset.purpose IN ('REGRESSION','CALIBRATION')
                     ORDER BY selected.execution_ordinal
                    """)
                .bind("project", projectId).bind("run", runId).bind("purpose", snapshot.job().datasetPurpose())
                .map((row, metadata) -> new SelectedInput(item(row), row.get("input_json", String.class)))
                .all().collectList().flatMapMany(inputs -> inputs.size() != snapshot.job().itemCount()
                    || inputs.stream().anyMatch(input -> input.inputJson() == null)
                    ? Flux.error(failure("TEST_SELECTED_INPUT_UNAVAILABLE")) : Flux.fromIterable(inputs))));
    }

    private Mono<Snapshot> persist(Create command, UUID parentRunId, int attempt) {
        String fingerprint = fingerprint(command, parentRunId);
        var binding = command.material().bindings().getFirst();
        var sql = database.sql("""
                INSERT INTO push_evaluator_test_runs(id,project_id,dataset_id,dataset_revision_id,
                    evaluator_code,evaluator_version_id,execution_material,dependency_snapshot,dependency_fingerprint,
                    request_fingerprint,idempotency_key_hash,dataset_purpose,selection_mode,parent_run_id,
                    attempt,item_count,created_by,created_at,updated_at)
                SELECT :id,:project,:dataset,:revision,:code,:version,:material,:snapshot,:dependencies,:fingerprint,
                    :key,revision.purpose,:mode,:parent,:attempt,:count,:actor,:now,:now
                  FROM push_quality_dataset_revisions revision
                  JOIN push_quality_datasets dataset ON dataset.id=revision.dataset_id AND dataset.project_id=revision.project_id
                 WHERE revision.id=:revision AND revision.project_id=:project AND revision.dataset_id=:dataset
                   AND dataset.status='ACTIVE' AND dataset.purpose=revision.purpose
                   AND revision.purpose IN ('REGRESSION','CALIBRATION')
                   AND (SELECT count(*) FROM push_quality_dataset_revision_items item
                         WHERE item.revision_id=:revision AND item.project_id=:project AND item.dataset_id=:dataset
                           AND item.item_id=ANY(:items))=:count
                ON CONFLICT(project_id,created_by,idempotency_key_hash) DO NOTHING
                RETURNING *
                """)
            .bind("id", command.id()).bind("project", command.projectId()).bind("dataset", command.datasetId())
            .bind("revision", command.datasetRevisionId()).bind("code", binding.evaluatorCode())
            .bind("version", binding.evaluatorVersionId()).bind("material", Json.of(json(command.material())))
            .bind("snapshot", Json.of(json(command.dependencies())))
            .bind("dependencies", command.dependencyFingerprint()).bind("fingerprint", fingerprint)
            .bind("key", command.idempotencyKeyHash()).bind("mode", parentRunId == null ? "SELECTED" : "FAILED_ONLY")
            .bind("attempt", attempt).bind("count", command.itemIds().size()).bind("actor", command.actor())
            .bind("now", timestamp(command.now())).bind("items", command.itemIds().toArray(UUID[]::new));
        sql = parentRunId == null ? sql.bindNull("parent", UUID.class) : sql.bind("parent", parentRunId);
        return sql.map((row, metadata) -> job(row)).one().flatMap(job -> cloneSelection(job, command.itemIds())
                .flatMap(count -> count == job.itemCount() ? snapshot(job)
                    : Mono.error(failure("TEST_SELECTED_INPUT_UNAVAILABLE"))))
            .switchIfEmpty(Mono.defer(() -> database.sql("""
                    SELECT * FROM push_evaluator_test_runs
                     WHERE project_id=:project AND created_by=:actor AND idempotency_key_hash=:key FOR SHARE
                    """)
                .bind("project", command.projectId()).bind("actor", command.actor()).bind("key", command.idempotencyKeyHash())
                .map((row, metadata) -> job(row)).one()
                .switchIfEmpty(Mono.error(failure("TEST_SELECTED_INPUT_UNAVAILABLE")))
                .flatMap(existing -> existing.requestFingerprint().equals(fingerprint) ? snapshot(existing)
                    : Mono.error(failure("TEST_IDEMPOTENCY_CONFLICT")))));
    }

    private Mono<Long> cloneSelection(Job job, List<UUID> itemIds) {
        return database.sql("""
                INSERT INTO push_evaluator_test_run_items(run_id,project_id,dataset_id,dataset_revision_id,
                    item_id,execution_ordinal,frozen_ordinal,frozen_item_revision)
                SELECT :run,:project,:dataset,:revision,item.item_id,array_position(:items,item.item_id),
                    item.ordinal,item.item_revision
                  FROM push_quality_dataset_revision_items item
                 WHERE item.revision_id=:revision AND item.project_id=:project AND item.dataset_id=:dataset
                   AND item.item_id=ANY(:items)
                """)
            .bind("run", job.id()).bind("project", job.projectId()).bind("dataset", job.datasetId())
            .bind("revision", job.datasetRevisionId()).bind("items", itemIds.toArray(UUID[]::new))
            .fetch().rowsUpdated();
    }

    private Mono<Job> locked(UUID projectId, UUID runId) {
        return database.sql("SELECT * FROM push_evaluator_test_runs WHERE project_id=:project AND id=:run FOR UPDATE")
            .bind("project", Objects.requireNonNull(projectId)).bind("run", Objects.requireNonNull(runId))
            .map((row, metadata) -> job(row)).one().switchIfEmpty(Mono.error(failure("TEST_RUN_NOT_FOUND")));
    }

    private Flux<SelectedItem> items(UUID projectId, UUID runId) {
        return database.sql("SELECT * FROM push_evaluator_test_run_items WHERE project_id=:project AND run_id=:run ORDER BY execution_ordinal")
            .bind("project", projectId).bind("run", runId).map((row, metadata) -> item(row)).all();
    }

    private Mono<Snapshot> snapshot(Job job) {
        return items(job.projectId(), job.id()).collectList().map(items -> {
            if (items.size() != job.itemCount()) throw failure("TEST_SELECTION_CORRUPT");
            for (int i = 0; i < items.size(); i++) {
                if (items.get(i).executionOrdinal() != i + 1) throw failure("TEST_SELECTION_CORRUPT");
            }
            return new Snapshot(job, items);
        });
    }

    private Mono<Snapshot> refresh(Job job, boolean cancellation, Instant now) {
        return items(job.projectId(), job.id()).collectList().flatMap(items -> {
            boolean running = items.stream().anyMatch(item -> item.status() == ItemStatus.RUNNING);
            boolean queued = items.stream().anyMatch(item -> item.status() == ItemStatus.QUEUED);
            boolean failed = items.stream().anyMatch(item -> item.status() == ItemStatus.FAILED);
            boolean completed = items.stream().anyMatch(item -> item.status() == ItemStatus.COMPLETED);
            Status status = cancellation || job.status() == Status.CANCEL_REQUESTED
                ? running ? Status.CANCEL_REQUESTED : Status.CANCELLED
                : running || queued ? Status.RUNNING : failed ? completed ? Status.PARTIAL : Status.FAILED : Status.COMPLETED;
            return updateStatus(job, status, now).flatMap(this::snapshot);
        });
    }

    private Mono<Job> updateStatus(Job job, Status status, Instant now) {
        var sql = database.sql("""
                UPDATE push_evaluator_test_runs SET status=:status,revision=revision+1,updated_at=:now,completed_at=:completed
                 WHERE project_id=:project AND id=:run AND revision=:expected RETURNING *
                """)
            .bind("status", status.name()).bind("now", timestamp(now)).bind("project", job.projectId())
            .bind("run", job.id()).bind("expected", job.revision());
        sql = terminal(status) ? sql.bind("completed", timestamp(now)) : sql.bindNull("completed", OffsetDateTime.class);
        return sql.map((row, metadata) -> job(row)).one().switchIfEmpty(Mono.error(failure("TEST_RUN_STATE_CONFLICT")));
    }

    private String fingerprint(Create command, UUID parentRunId) {
        var identity = new LinkedHashMap<String, Object>();
        identity.put("schemaVersion", "push-evaluator-test-request-v1");
        identity.put("projectId", command.projectId());
        identity.put("datasetId", command.datasetId());
        identity.put("datasetRevisionId", command.datasetRevisionId());
        identity.put("material", command.material());
        identity.put("dependencies", command.dependencyFingerprint());
        identity.put("itemIds", command.itemIds());
        identity.put("parentRunId", parentRunId);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(json(identity).getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException error) {
            throw failure("TEST_FINGERPRINT_UNAVAILABLE");
        }
    }

    private Job job(Row row) {
        try {
            var material = mapper.readValue(row.get("execution_material", Json.class).asString(), PushEvaluatorExecutionMaterial.class);
            var dependencies = mapper.readValue(row.get("dependency_snapshot", Json.class).asString(), PushEvaluatorTestDependencies.class);
            UUID project = row.get("project_id", UUID.class);
            if (!material.projectId().equals(project) || material.bindings().size() != 1
                || !material.bindings().getFirst().evaluatorVersionId().equals(row.get("evaluator_version_id", UUID.class))
                || !dependencies.fingerprint().equals(row.get("dependency_fingerprint", String.class))) {
                throw failure("TEST_MATERIAL_CORRUPT");
            }
            return new Job(row.get("id", UUID.class), project, row.get("dataset_id", UUID.class), row.get("dataset_revision_id", UUID.class),
                material, dependencies, row.get("request_fingerprint", String.class),
                row.get("dataset_purpose", String.class), SelectionMode.valueOf(row.get("selection_mode", String.class)),
                row.get("parent_run_id", UUID.class), row.get("attempt", Integer.class), row.get("item_count", Integer.class),
                Status.valueOf(row.get("status", String.class)), row.get("revision", Long.class), row.get("created_by", String.class),
                instant(row, "created_at"), instant(row, "updated_at"), instant(row, "completed_at"));
        } catch (Exception error) {
            // Do not attach a JSON exception containing private configuration.
            throw failure("TEST_MATERIAL_CORRUPT");
        }
    }

    private static SelectedItem item(Row row) {
        return new SelectedItem(row.get("execution_item_id", UUID.class), row.get("item_id", UUID.class),
            row.get("execution_ordinal", Integer.class), row.get("frozen_ordinal", Integer.class),
            row.get("frozen_item_revision", Long.class), ItemStatus.valueOf(row.get("status", String.class)),
            row.get("state_revision", Long.class), row.get("failure_code", String.class),
            instant(row, "started_at"), instant(row, "completed_at"));
    }

    private String json(Object value) {
        try { return mapper.writeValueAsString(canonical(mapper.valueToTree(value), null)); }
        catch (Exception error) { throw failure("TEST_MATERIAL_INVALID"); }
    }

    private JsonNode canonical(JsonNode node, String field) {
        if (node.isObject()) {
            ObjectNode result = mapper.createObjectNode();
            node.fields().forEachRemaining(entry -> result.set(entry.getKey(), canonical(entry.getValue(), entry.getKey())));
            return result;
        }
        if (node.isArray()) {
            ArrayNode result = mapper.createArrayNode();
            // This is a Set in OutputContract. Preserve all ordered arrays,
            // especially selected IDs, bindings and input-variable mappings.
            if ("allowedOutcomes".equals(field)) {
                java.util.stream.StreamSupport.stream(node.spliterator(), false)
                    .map(JsonNode::asText).sorted().forEach(result::add);
            } else {
                node.forEach(value -> result.add(canonical(value, null)));
            }
            return result;
        }
        if (node.isFloatingPointNumber()) {
            var number = node.decimalValue().stripTrailingZeros();
            return DecimalNode.valueOf(number.scale() < 0 ? number.setScale(0) : number);
        }
        return node;
    }

    private static boolean terminal(Status status) {
        return status == Status.COMPLETED || status == Status.PARTIAL || status == Status.FAILED || status == Status.CANCELLED;
    }
    private static IllegalStateException failure(String code) { return new IllegalStateException(code); }
    private static OffsetDateTime timestamp(Instant value) { return Objects.requireNonNull(value).atOffset(ZoneOffset.UTC); }
    private static Instant instant(Row row, String key) {
        OffsetDateTime value = row.get(key, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
