package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenAiExecution;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenDatasetPort;
import com.svedentsov.qa.pushquality.infrastructure.r2dbc.PushR2dbcJsonCodec;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure
    .FailureKind.CONFLICT;

@Repository
public class PostgresPushGoldenDatasetRepository
    implements PushGoldenDatasetPort {

    private static final String SUMMARY_SELECT = """
        SELECT dataset.id, dataset.program_id, dataset.evaluator_plan_id,
               dataset.project_id, dataset.evaluator_code,
               dataset.anchor_evaluator_version_id,
               dataset.anchor_evaluator_version_number,
               dataset.oracle_contract_hash,
               dataset.compatibility_policy_hash,
               dataset.authority_model, dataset.authority_manifest_hash,
               dataset.status,
               dataset.source_cutoff_at,
               (SELECT count(*)::INTEGER
                  FROM push_quality_golden_dataset_participants participant
                 WHERE participant.golden_dataset_id = dataset.id
                   AND participant.project_id = dataset.project_id
                   AND participant.revoked_at IS NULL
               ) AS participant_count,
               dataset.source_item_count, dataset.current_wave_number,
               dataset.required_target, dataset.maximum_target,
               (SELECT count(*)::INTEGER
                  FROM push_quality_golden_dataset_oracles oracle
                 WHERE oracle.golden_dataset_id = dataset.id
                   AND oracle.project_id = dataset.project_id
               ) AS labeled_count,
               dataset.overlap_status,
               dataset.pending_overlap_count, dataset.readiness_hash,
               dataset.contamination_status,
               (SELECT candidate.dataset_id
                  FROM push_quality_golden_dataset_release_candidates candidate
                 WHERE candidate.golden_dataset_id = dataset.id
                   AND candidate.project_id = dataset.project_id
                   AND candidate.evaluator_code = dataset.evaluator_code
               ) AS materialized_dataset_id,
               (SELECT candidate.revision_id
                  FROM push_quality_golden_dataset_release_candidates candidate
                 WHERE candidate.golden_dataset_id = dataset.id
                   AND candidate.project_id = dataset.project_id
                   AND candidate.evaluator_code = dataset.evaluator_code
               ) AS materialized_revision_id,
               dataset.published_dataset_id,
               dataset.published_revision_id,
               dataset.published_release_hash,
               dataset.aggregate_revision, dataset.updated_at
          FROM push_quality_golden_datasets dataset
        """;

    private final DatabaseClient database;
    private final PushR2dbcJsonCodec json;
    private final TransactionalOperator transactions;

    public PostgresPushGoldenDatasetRepository(
        DatabaseClient database,
        ObjectMapper mapper,
        ReactiveTransactionManager transactionManager
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.json = new PushR2dbcJsonCodec(
            Objects.requireNonNull(mapper, "mapper")
        );
        this.transactions = TransactionalOperator.create(
            Objects.requireNonNull(transactionManager, "transactionManager")
        );
    }

    @Override
    public Flux<DatasetSummary> list(UUID projectId, UUID programId) {
        return database.sql(SUMMARY_SELECT + """
                 WHERE dataset.project_id = :projectId
                   AND dataset.program_id = :programId
                 ORDER BY dataset.evaluator_code
                """)
            .bind("projectId", projectId)
            .bind("programId", programId)
            .map((row, ignored) -> summary(row))
            .all();
    }

    @Override
    public Flux<UUID> listBackingDatasetIds(UUID projectId) {
        return database.sql("""
                SELECT dataset.id
                  FROM push_quality_golden_datasets dataset
                 WHERE dataset.project_id = :projectId
                UNION
                SELECT candidate.dataset_id
                  FROM push_quality_golden_dataset_release_candidates candidate
                 WHERE candidate.project_id = :projectId
                   AND candidate.dataset_id IS NOT NULL
                UNION
                SELECT dataset.published_dataset_id
                  FROM push_quality_golden_datasets dataset
                 WHERE dataset.project_id = :projectId
                   AND dataset.published_dataset_id IS NOT NULL
                 ORDER BY 1
                """)
            .bind("projectId", projectId)
            .map((row, ignored) -> required(row, "id", UUID.class))
            .all();
    }

    @Override
    public Mono<UUID> findLatestProgramId(UUID projectId) {
        return database.sql("""
                SELECT program.id
                 FROM push_quality_golden_programs program
                 WHERE program.project_id = :projectId
                   AND program.status <> 'CANCELLED'
                   AND EXISTS (
                       SELECT 1
                         FROM push_quality_golden_datasets dataset
                        WHERE dataset.project_id = program.project_id
                          AND dataset.program_id = program.id
                   )
                 ORDER BY program.updated_at DESC, program.id DESC
                 LIMIT 1
                """)
            .bind("projectId", projectId)
            .map((row, ignored) -> required(row, "id", UUID.class))
            .one();
    }

    @Override
    public Mono<DatasetSummary> find(
        UUID projectId,
        UUID goldenDatasetId
    ) {
        return findDataset(projectId, goldenDatasetId);
    }

    @Override
    public Flux<SourceValueReference> listSourceValues(
        UUID projectId,
        UUID goldenDatasetId,
        int offset,
        int limit
    ) {
        if (offset < 0 || limit < 1 || limit > 100) {
            return Flux.error(new IllegalArgumentException(
                "Invalid Golden source value page"
            ));
        }
        return database.sql("""
                SELECT source.id, source.golden_dataset_id,
                       source.project_id, source.evaluator_code,
                       source.ordinal, source.source_key,
                       source.source_created_at,
                       source.artifact_locator,
                       source.slice_codes, source.eligibility_status,
                       source.exclusion_reason, source.aggregate_revision,
                       source.updated_at
                  FROM push_quality_golden_dataset_source_items source
                  JOIN push_quality_golden_datasets dataset
                    ON dataset.id = source.golden_dataset_id
                   AND dataset.project_id = source.project_id
                   AND dataset.evaluator_code = source.evaluator_code
                 WHERE source.project_id = :projectId
                   AND source.golden_dataset_id = :goldenDatasetId
                   AND dataset.status <> 'CANCELLED'
                   AND EXISTS (
                       SELECT 1
                         FROM push_quality_golden_programs program
                        WHERE program.id = dataset.program_id
                          AND program.project_id = dataset.project_id
                          AND program.status <> 'CANCELLED'
                   )
                 ORDER BY source.created_at, source.ordinal, source.id
                 OFFSET :offset LIMIT :limit
                """)
            .bind("projectId", projectId)
            .bind("goldenDatasetId", goldenDatasetId)
            .bind("offset", offset)
            .bind("limit", limit)
            .map((row, ignored) -> new SourceValueReference(
                required(row, "id", UUID.class),
                required(row, "golden_dataset_id", UUID.class),
                required(row, "project_id", UUID.class),
                required(row, "evaluator_code", String.class),
                number(row, "ordinal"),
                required(row, "source_key", String.class),
                instant(row, "source_created_at"),
                required(row, "artifact_locator", String.class),
                json.read(row.get("slice_codes"), "slice_codes"),
                required(row, "eligibility_status", String.class),
                row.get("exclusion_reason", String.class),
                required(row, "aggregate_revision", Long.class),
                instant(row, "updated_at")
            )).all();
    }

    @Override
    public Mono<Long> countSourceValues(
        UUID projectId,
        UUID goldenDatasetId
    ) {
        return database.sql("""
                SELECT count(*) AS value_count
                  FROM push_quality_golden_dataset_source_items source
                  JOIN push_quality_golden_datasets dataset
                    ON dataset.id = source.golden_dataset_id
                   AND dataset.project_id = source.project_id
                   AND dataset.evaluator_code = source.evaluator_code
                 WHERE source.project_id = :projectId
                   AND source.golden_dataset_id = :goldenDatasetId
                   AND dataset.status <> 'CANCELLED'
                   AND EXISTS (
                       SELECT 1
                         FROM push_quality_golden_programs program
                        WHERE program.id = dataset.program_id
                          AND program.project_id = dataset.project_id
                          AND program.status <> 'CANCELLED'
                   )
                """)
            .bind("projectId", projectId)
            .bind("goldenDatasetId", goldenDatasetId)
            .map((row, ignored) -> required(row, "value_count", Long.class))
            .one();
    }

    @Override
    public Flux<DatasetSummary> listForEvaluator(UUID projectId, String evaluatorCode, UUID afterId, int limit) {
        if (limit < 1 || limit > 101) return Flux.error(new IllegalArgumentException("Invalid dataset page size"));
        var query = database.sql(SUMMARY_SELECT + " WHERE dataset.project_id = :projectId AND dataset.evaluator_code = :evaluatorCode"
            + " AND dataset.status <> 'CANCELLED'"
            + " AND EXISTS (SELECT 1 FROM push_quality_golden_programs program"
            + " WHERE program.id = dataset.program_id"
            + " AND program.project_id = dataset.project_id"
            + " AND program.status <> 'CANCELLED')"
            + (afterId == null ? "" : " AND dataset.id > :afterId ") + " ORDER BY dataset.id LIMIT :limit")
            .bind("projectId", projectId).bind("evaluatorCode", evaluatorCode).bind("limit", limit);
        if (afterId != null) query = query.bind("afterId", afterId);
        return query.map((row, ignored) -> summary(row)).all();
    }

    private Mono<DatasetSummary> findDataset(
        UUID projectId,
        UUID goldenDatasetId
    ) {
        // A rejected control ends the dataset lifecycle, not its readable history.
        // Mutation eligibility remains enforced by the command-specific state guards.
        return database.sql(SUMMARY_SELECT + """
                 WHERE dataset.project_id = :projectId
                   AND dataset.id = :goldenDatasetId
                   AND EXISTS (
                       SELECT 1
                         FROM push_quality_golden_programs program
                        WHERE program.id = dataset.program_id
                          AND program.project_id = dataset.project_id
                          AND program.status <> 'CANCELLED'
                   )
                """)
            .bind("projectId", projectId)
            .bind("goldenDatasetId", goldenDatasetId)
            .map((row, ignored) -> summary(row))
            .one();
    }

    @Override
    public Mono<ImportDataset> findImportDataset(
        UUID projectId,
        UUID goldenDatasetId
    ) {
        return database.sql("""
                SELECT id, project_id, evaluator_code, status,
                       source_cutoff_at, source_manifest_hash,
                       source_item_count, required_target, maximum_target,
                       overlap_status, pending_overlap_count,
                       contamination_status, latest_attestation_id,
                       aggregate_revision
                  FROM push_quality_golden_datasets
                 WHERE id = :goldenDatasetId
                   AND project_id = :projectId
                """)
            .bind("goldenDatasetId", goldenDatasetId)
            .bind("projectId", projectId)
            .map((row, ignored) -> new ImportDataset(
                required(row, "id", UUID.class),
                required(row, "project_id", UUID.class),
                required(row, "evaluator_code", String.class),
                required(row, "status", String.class),
                nullableInstant(row, "source_cutoff_at"),
                row.get("source_manifest_hash", String.class),
                number(row, "source_item_count"),
                number(row, "required_target"),
                number(row, "maximum_target"),
                required(row, "overlap_status", String.class),
                number(row, "pending_overlap_count"),
                required(row, "contamination_status", String.class),
                row.get("latest_attestation_id", UUID.class),
                required(row, "aggregate_revision", Long.class)
            )).one();
    }

    @Override
    public Mono<JsonNode> findFrozenInputBinding(
        UUID projectId,
        UUID goldenDatasetId
    ) {
        return database.sql("""
                SELECT plan.profile_binding_snapshot
                  FROM push_quality_golden_datasets dataset
                  JOIN push_quality_golden_evaluator_plans plan
                    ON plan.id = dataset.evaluator_plan_id
                   AND plan.program_id = dataset.program_id
                   AND plan.project_id = dataset.project_id
                   AND plan.evaluator_code = dataset.evaluator_code
                   AND plan.evaluator_version_id =
                       dataset.anchor_evaluator_version_id
                 WHERE dataset.id = :goldenDatasetId
                   AND dataset.project_id = :projectId
                   AND dataset.source_cutoff_at IS NOT NULL
                """)
            .bind("goldenDatasetId", goldenDatasetId)
            .bind("projectId", projectId)
            .map((row, ignored) -> json.read(
                row.get("profile_binding_snapshot"),
                "profile_binding_snapshot"
            ))
            .one();
    }

    @Override
    public Flux<IsolationReference> listIsolationReferences(
        UUID projectId,
        UUID goldenDatasetId,
        Instant sourceCutoffAt
    ) {
        Flux<IsolationReference> operational = database.sql("""
                SELECT DISTINCT ON (revision.content_hash)
                       CASE WHEN EXISTS (
                           SELECT 1
                             FROM push_quality_annotation_units unit
                            WHERE unit.project_id = revision.project_id
                              AND unit.source_run_id = row.run_id
                              AND unit.source_row_id = row.id
                       ) THEN 'PRODUCTION_RUN' ELSE 'WORK_SYSTEM' END AS scope,
                       'push-run:' || row.run_id::TEXT || ':row:'
                           || row.id::TEXT AS candidate_key,
                       revision.content_hash, row.run_id AS owner_id,
                       row.id AS source_item_id,
                       revision.artifact_locator
                  FROM push_content_revisions revision
                  JOIN push_evaluation_rows row
                    ON row.project_id = revision.project_id
                   AND row.origin_row_id = revision.origin_row_id
                   AND row.content_hash = revision.content_hash
                 WHERE revision.project_id = :projectId
                   AND revision.created_at <= :cutoff
                 ORDER BY revision.content_hash,
                          revision.created_at DESC, revision.id
                """)
            .bind("projectId", projectId)
            .bind("cutoff", at(sourceCutoffAt))
            .map((row, ignored) -> new IsolationReference(
                "RUN", required(row, "scope", String.class),
                required(row, "candidate_key", String.class),
                required(row, "content_hash", String.class),
                null, null, null,
                required(row, "owner_id", UUID.class),
                required(row, "source_item_id", UUID.class),
                required(row, "artifact_locator", String.class),
                null
            )).all();

        Flux<IsolationReference> reusableDatasets = database.sql("""
                SELECT item.id, item.dataset_id, item.push_title,
                       item.push_body, item.insight_title,
                       item.insight_description
                  FROM push_quality_dataset_items item
                 WHERE item.project_id = :projectId
                   AND item.created_at <= :cutoff
                   AND item.lifecycle = 'ACTIVE'
                   AND NOT (item.dataset_id = :goldenDatasetId
                            AND item.updated_by = 'golden-working-sync')
                 ORDER BY item.dataset_id, item.id
                """)
            .bind("projectId", projectId)
            .bind("goldenDatasetId", goldenDatasetId)
            .bind("cutoff", at(sourceCutoffAt))
            .map((row, ignored) -> new IsolationReference(
                "INLINE", "EXISTING_DATASET",
                "dataset:" + required(row, "dataset_id", UUID.class)
                    + ":item:" + required(row, "id", UUID.class),
                null, null, null, null,
                required(row, "dataset_id", UUID.class),
                required(row, "id", UUID.class), null,
                new com.svedentsov.qa.pushquality.domain
                    .PushIngestionContracts.NormalizedContent(
                        required(row, "push_title", String.class),
                        required(row, "push_body", String.class),
                        row.get("insight_title", String.class),
                        row.get("insight_description", String.class)
                    )
            )).all();

        Flux<IsolationReference> historicalGolden = database.sql("""
                SELECT historical.source_program_id, historical.source_item_id,
                       historical.content_sha256, historical.normalized_sha256
                  FROM push_quality_golden_historical_source_facts historical
                 WHERE historical.project_id = :projectId
                   AND historical.source_recorded_at <= :cutoff
                 ORDER BY historical.source_program_id,
                          historical.source_created_at,
                          historical.source_item_id
                """)
            .bind("projectId", projectId)
            .bind("cutoff", at(sourceCutoffAt))
            .map((row, ignored) -> new IsolationReference(
                "HISTORICAL_GOLDEN", "HISTORICAL_GOLDEN",
                "historical-golden:"
                    + required(row, "source_program_id", UUID.class)
                    + ":source:" + required(row, "source_item_id", UUID.class),
                required(row, "content_sha256", String.class),
                required(row, "normalized_sha256", String.class),
                null, null,
                required(row, "source_program_id", UUID.class),
                required(row, "source_item_id", UUID.class),
                null,
                null
            )).all();

        Flux<IsolationReference> independentGolden = database.sql("""
                SELECT source.golden_dataset_id, source.id,
                       source.content_sha256, source.normalized_sha256,
                       source.semantic_fingerprint,
                       source.template_family_fingerprint,
                       source.artifact_locator,
                       CASE WHEN source.golden_dataset_id = :goldenDatasetId
                            THEN 'IMPORT_ARTIFACT'
                            ELSE 'OTHER_GOLDEN_DATASET' END AS scope
                 FROM push_quality_golden_dataset_source_items source
                 WHERE source.project_id = :projectId
                   AND source.created_at <= :cutoff
                 ORDER BY source.golden_dataset_id, source.ordinal, source.id
                """)
            .bind("projectId", projectId)
            .bind("goldenDatasetId", goldenDatasetId)
            .bind("cutoff", at(sourceCutoffAt))
            .map((row, ignored) -> new IsolationReference(
                "PER_EVALUATOR_GOLDEN",
                required(row, "scope", String.class),
                "golden-dataset:"
                    + required(row, "golden_dataset_id", UUID.class)
                    + ":source:" + required(row, "id", UUID.class),
                required(row, "content_sha256", String.class),
                required(row, "normalized_sha256", String.class),
                required(row, "semantic_fingerprint", String.class),
                required(row, "template_family_fingerprint", String.class),
                required(row, "golden_dataset_id", UUID.class),
                required(row, "id", UUID.class),
                required(row, "artifact_locator", String.class),
                null
            )).all();

        return Flux.concat(
            operational, reusableDatasets, historicalGolden, independentGolden,
            revisionIsolationReferences(projectId, null, sourceCutoffAt)
        );
    }

    @Override
    public Flux<IsolationReference> listControlIsolationReferences(
        UUID projectId,
        UUID goldenDatasetId,
        UUID excludeDatasetId,
        UUID excludeRevisionId,
        Instant controlCutoffAt
    ) {
        Flux<IsolationReference> activeItems = database.sql("""
                SELECT id, dataset_id, push_title, push_body,
                       insight_title, insight_description
                  FROM push_quality_dataset_items
                 WHERE project_id = :projectId AND lifecycle = 'ACTIVE'
                   AND dataset_id <> :excludeDatasetId
                   AND NOT (dataset_id = :goldenDatasetId
                            AND updated_by = 'golden-working-sync')
                 ORDER BY dataset_id, id
                """)
            .bind("projectId", projectId)
            .bind("goldenDatasetId", goldenDatasetId)
            .bind("excludeDatasetId", excludeDatasetId)
            .map((row, ignored) -> new IsolationReference(
                "INLINE", "EXISTING_DATASET",
                "dataset:" + required(row, "dataset_id", UUID.class)
                    + ":item:" + required(row, "id", UUID.class),
                null, null, null, null,
                required(row, "dataset_id", UUID.class),
                required(row, "id", UUID.class), null,
                new com.svedentsov.qa.pushquality.domain
                    .PushIngestionContracts.NormalizedContent(
                        required(row, "push_title", String.class),
                        required(row, "push_body", String.class),
                        row.get("insight_title", String.class),
                        row.get("insight_description", String.class)
                    )
            )).all();
        return Flux.concat(
            listIsolationReferences(projectId, goldenDatasetId, controlCutoffAt)
                .filter(reference -> !("EXISTING_DATASET".equals(
                    reference.candidateScope())
                    && excludeDatasetId.equals(reference.ownerId()))
                    && !(reference.candidateKey().startsWith(
                    "dataset-revision:")
                    && excludeRevisionId.equals(reference.ownerId()))),
            activeItems,
            revisionIsolationReferences(projectId, excludeRevisionId, null)
        ).distinct(IsolationReference::candidateKey);
    }

    @Override
    public Flux<IsolationReference> listStandaloneControlIsolationReferences(
        UUID projectId,
        UUID excludeDatasetId,
        UUID excludeRevisionId,
        Instant sourceCutoffAt
    ) {
        if (projectId == null || excludeDatasetId == null
            || excludeRevisionId == null || sourceCutoffAt == null) {
            return Flux.error(new PushQualityFailure(
                CONFLICT, "PUSH_DATASET_CONTROL_CENSUS_SCOPE_INVALID"
            ));
        }
        Mono<Set<UUID>> excludedRevisionIds = database.sql("""
                SELECT id
                  FROM push_quality_dataset_revisions
                 WHERE project_id = :projectId AND dataset_id = :datasetId
                """)
            .bind("projectId", projectId)
            .bind("datasetId", excludeDatasetId)
            .map((row, ignored) -> required(row, "id", UUID.class))
            .all()
            .collect(HashSet::new, Set::add);

        // Identity rows are mutable. A previous input can have reached an
        // evaluator even when its current title/body no longer match. Census
        // every immutable temporal input created before the source cutoff.
        Flux<IsolationReference> temporalItems = database.sql("""
                SELECT version.id, version.dataset_id, version.item_id,
                       version.input_payload
                  FROM push_quality_dataset_item_versions version
                 WHERE version.project_id = :projectId
                   AND version.dataset_id <> :excludeDatasetId
                   AND version.created_at <= :cutoff
                 ORDER BY version.dataset_id, version.item_id,
                          version.created_at, version.id
                """)
            .bind("projectId", projectId)
            .bind("excludeDatasetId", excludeDatasetId)
            .bind("cutoff", at(sourceCutoffAt))
            .map((row, ignored) -> {
                JsonNode input = json.read(row.get("input_payload"),
                    "input_payload");
                String title = input.path("title").asText(null);
                String body = input.path("body").asText(null);
                if (title == null || body == null) {
                    throw new PushQualityFailure(CONFLICT,
                        "PUSH_DATASET_CONTROL_CENSUS_INPUT_INVALID");
                }
                UUID versionId = required(row, "id", UUID.class);
                UUID datasetId = required(row, "dataset_id", UUID.class);
                UUID itemId = required(row, "item_id", UUID.class);
                return new IsolationReference(
                    "INLINE", "EXISTING_DATASET",
                    "dataset-item-version:" + versionId,
                    null, null, null, null, datasetId, itemId, null,
                    new com.svedentsov.qa.pushquality.domain
                        .PushIngestionContracts.NormalizedContent(
                            title, body,
                            input.path("insightTitle").asText(null),
                            input.path("insightDescription").asText(null)
                        )
                );
            }).all();

        // Historical identity-only items have no temporal version. Keep their
        // available input in the census without double-counting versioned rows.
        Flux<IsolationReference> identityOnlyItems = database.sql("""
                SELECT item.id, item.dataset_id, item.push_title,
                       item.push_body, item.insight_title,
                       item.insight_description
                  FROM push_quality_dataset_items item
                 WHERE item.project_id = :projectId
                   AND item.lifecycle = 'ACTIVE'
                   AND item.dataset_id <> :excludeDatasetId
                   AND item.created_at <= :cutoff
                   AND NOT EXISTS (
                       SELECT 1
                         FROM push_quality_dataset_item_versions version
                        WHERE version.project_id = item.project_id
                          AND version.dataset_id = item.dataset_id
                          AND version.item_id = item.id
                          AND version.created_at <= :cutoff
                   )
                 ORDER BY item.dataset_id, item.id
                """)
            .bind("projectId", projectId)
            .bind("excludeDatasetId", excludeDatasetId)
            .bind("cutoff", at(sourceCutoffAt))
            .map((row, ignored) -> new IsolationReference(
                "INLINE", "EXISTING_DATASET",
                "dataset:" + required(row, "dataset_id", UUID.class)
                    + ":item:" + required(row, "id", UUID.class),
                null, null, null, null,
                required(row, "dataset_id", UUID.class),
                required(row, "id", UUID.class), null,
                new com.svedentsov.qa.pushquality.domain
                    .PushIngestionContracts.NormalizedContent(
                        required(row, "push_title", String.class),
                        required(row, "push_body", String.class),
                        row.get("insight_title", String.class),
                        row.get("insight_description", String.class)
                    )
            )).all();

        return excludedRevisionIds.flatMapMany(revisions -> Flux.concat(
                listIsolationReferences(projectId, excludeDatasetId,
                    sourceCutoffAt).filter(reference -> {
                        if ("EXISTING_DATASET".equals(
                            reference.candidateScope())
                            && (excludeDatasetId.equals(reference.ownerId())
                                || reference.candidateKey().startsWith(
                                    "dataset:"))) {
                            return false;
                        }
                        return !reference.candidateKey().startsWith(
                                "dataset-revision:")
                            || !revisions.contains(reference.ownerId());
                    }),
                temporalItems,
                identityOnlyItems,
                revisionIsolationReferences(projectId, excludeRevisionId,
                    sourceCutoffAt, excludeDatasetId)
            ).distinct(IsolationReference::candidateKey));
    }

    private Flux<IsolationReference> revisionIsolationReferences(
        UUID projectId,
        UUID excludeRevisionId,
        Instant cutoff
    ) {
        return revisionIsolationReferences(projectId, excludeRevisionId,
            cutoff, null);
    }

    private Flux<IsolationReference> revisionIsolationReferences(
        UUID projectId,
        UUID excludeRevisionId,
        Instant cutoff,
        UUID excludeDatasetId
    ) {
        var query = database.sql("""
                SELECT item.item_id AS id, item.revision_id, item.input_snapshot,
                       item.dataset_id
                  FROM push_quality_dataset_revision_items item
                  JOIN push_quality_dataset_revisions revision
                    ON revision.id = item.revision_id
                   AND revision.dataset_id = item.dataset_id
                   AND revision.project_id = item.project_id
                 WHERE item.project_id = :projectId
                   AND (:excludeRevisionId::uuid IS NULL
                        OR item.revision_id <> :excludeRevisionId)
                   AND (:excludeDatasetId::uuid IS NULL
                        OR item.dataset_id <> :excludeDatasetId)
                   AND (:cutoff::timestamptz IS NULL
                        OR revision.created_at <= :cutoff)
                 ORDER BY item.revision_id, item.ordinal, item.item_id
                """)
            .bind("projectId", projectId);
        query = excludeRevisionId == null
            ? query.bindNull("excludeRevisionId", UUID.class)
            : query.bind("excludeRevisionId", excludeRevisionId);
        query = cutoff == null
            ? query.bindNull("cutoff", OffsetDateTime.class)
            : query.bind("cutoff", at(cutoff));
        query = excludeDatasetId == null
            ? query.bindNull("excludeDatasetId", UUID.class)
            : query.bind("excludeDatasetId", excludeDatasetId);
        return query.map((row, ignored) -> {
            JsonNode input = json.read(
                row.get("input_snapshot"), "input_snapshot"
            );
            String title = input.path("title").asText(null);
            String body = input.path("body").asText(null);
            // Earlier Golden materializations used these explicit field names.
            if (title == null) title = input.path("pushTitle").asText(null);
            if (body == null) body = input.path("pushText").asText(null);
            if (body == null) body = input.path("description").asText(null);
            if (title == null || body == null) {
                throw new PushQualityFailure(CONFLICT,
                    "GOLDEN_DATASET_OVERLAP_REFERENCE_INPUT_INVALID");
            }
            UUID revisionId = required(row, "revision_id", UUID.class);
            UUID itemId = required(row, "id", UUID.class);
            return new IsolationReference(
                "INLINE", "EXISTING_DATASET",
                "dataset-revision:" + revisionId + ":item:" + itemId,
                null, null, null, null, revisionId, itemId, null,
                new com.svedentsov.qa.pushquality.domain
                    .PushIngestionContracts.NormalizedContent(
                        title, body,
                        input.path("insightTitle").asText(null),
                        input.path("insightDescription").asText(null)
                    )
            );
        }).all();
    }

    @Override
    public Mono<Progress> progress(UUID projectId, UUID programId) {
        return database.sql("""
                WITH scoped AS (
                    SELECT dataset.*
                      FROM push_quality_golden_datasets dataset
                     WHERE dataset.project_id = :projectId
                       AND dataset.program_id = :programId
                ), base AS (
                    SELECT program.id AS program_id,
                           program.project_id,
                           program.created_at AS started_at,
                           count(scoped.id)::INTEGER AS total,
                           count(*) FILTER (
                               WHERE scoped.status = 'PUBLISHED'
                           )::INTEGER AS published,
                           count(*) FILTER (
                               WHERE scoped.status = 'READY_TO_PUBLISH'
                           )::INTEGER AS ready,
                           count(*) FILTER (
                               WHERE scoped.status IN (
                                   'BLOCKED', 'INSUFFICIENT_EVIDENCE'
                               )
                           )::INTEGER AS blocked,
                           count(*) FILTER (
                               WHERE scoped.status IN (
                                   'CANCELLED', 'SUPERSEDED'
                               )
                           )::INTEGER AS cancelled,
                           count(*) FILTER (
                               WHERE scoped.status NOT IN (
                                   'PUBLISHED', 'READY_TO_PUBLISH',
                                   'BLOCKED', 'INSUFFICIENT_EVIDENCE',
                                   'CANCELLED', 'SUPERSEDED'
                               )
                           )::INTEGER AS in_progress,
                           count(*) FILTER (
                               WHERE scoped.status IN (
                                   'LABELING', 'READY_TO_PUBLISH',
                                   'PUBLISHED', 'BLOCKED',
                                   'INSUFFICIENT_EVIDENCE'
                               )
                           )::INTEGER AS corpus_completed,
                           coalesce(sum(scoped.maximum_target), 0)::INTEGER
                               AS required_source_items
                      FROM push_quality_golden_programs program
                      LEFT JOIN scoped ON TRUE
                     WHERE program.project_id = :projectId
                       AND program.id = :programId
                       AND program.status <> 'CANCELLED'
                     GROUP BY program.id, program.project_id,
                              program.created_at
                ), activity AS (
                    SELECT id AS golden_dataset_id, evaluator_code,
                           updated_at AS activity_at
                      FROM scoped
                    UNION ALL
                    SELECT vote.golden_dataset_id, vote.evaluator_code,
                           vote.submitted_at
                      FROM push_quality_golden_dataset_votes vote
                      JOIN scoped ON scoped.id = vote.golden_dataset_id
                    UNION ALL
                    SELECT oracle.golden_dataset_id, oracle.evaluator_code,
                           oracle.finalized_at
                      FROM push_quality_golden_dataset_oracles oracle
                      JOIN scoped ON scoped.id = oracle.golden_dataset_id
                    UNION ALL
                    SELECT readiness.golden_dataset_id,
                           readiness.evaluator_code, readiness.assessed_at
                      FROM push_quality_golden_dataset_readiness_assessments
                           readiness
                      JOIN scoped
                        ON scoped.id = readiness.golden_dataset_id
                    UNION ALL
                    SELECT release.golden_dataset_id,
                           release.evaluator_code, release.created_at
                      FROM push_quality_golden_dataset_release_candidates
                           release
                      JOIN scoped ON scoped.id = release.golden_dataset_id
                    UNION ALL
                    SELECT control.golden_dataset_id, scoped.evaluator_code, control.updated_at
                      FROM push_quality_golden_native_controls control
                      JOIN scoped ON scoped.id=control.golden_dataset_id
                    UNION ALL
                    SELECT receipt.golden_dataset_id, receipt.evaluator_code, receipt.released_at
                      FROM push_quality_golden_working_release_receipts receipt
                      JOIN scoped ON scoped.id=receipt.golden_dataset_id AND scoped.project_id=receipt.project_id
                ), counters AS (
                    SELECT (
                        SELECT count(*)::INTEGER
                          FROM push_quality_golden_dataset_source_items value
                          JOIN scoped
                            ON scoped.id = value.golden_dataset_id
                    ) AS source_items,
                    (
                        SELECT count(*)::INTEGER
                          FROM push_quality_golden_dataset_annotation_units unit
                          JOIN scoped
                            ON scoped.id = unit.golden_dataset_id
                    ) AS annotation_units,
                    (
                        SELECT count(*)::INTEGER
                          FROM push_quality_golden_dataset_votes vote
                          JOIN scoped
                            ON scoped.id = vote.golden_dataset_id
                    ) AS review_votes,
                    (
                        SELECT count(*)::INTEGER
                          FROM push_quality_golden_dataset_oracles oracle
                          JOIN scoped
                            ON scoped.id = oracle.golden_dataset_id
                    ) AS oracle_items,
                    (
                        SELECT count(DISTINCT readiness.golden_dataset_id)
                                   ::INTEGER
                          FROM push_quality_golden_dataset_readiness_assessments
                               readiness
                          JOIN scoped
                            ON scoped.id = readiness.golden_dataset_id
                    ) AS readiness_datasets,
                    (
                        SELECT count(*)::INTEGER
                          FROM push_quality_golden_dataset_release_candidates
                               release
                          JOIN scoped
                            ON scoped.id = release.golden_dataset_id
                    ) AS release_candidates,
                    (SELECT count(*)::INTEGER FROM (
                        SELECT DISTINCT ON (control.golden_dataset_id) control.state
                          FROM push_quality_golden_native_controls control
                          JOIN scoped ON scoped.id=control.golden_dataset_id
                         ORDER BY control.golden_dataset_id, control.created_at DESC, control.id DESC
                    ) latest WHERE state='COMPLETED') AS completed_controls,
                    (SELECT count(*)::INTEGER FROM (
                        SELECT DISTINCT ON (control.golden_dataset_id) control.state
                          FROM push_quality_golden_native_controls control
                          JOIN scoped ON scoped.id=control.golden_dataset_id
                         ORDER BY control.golden_dataset_id, control.created_at DESC, control.id DESC
                    ) latest WHERE state='FAILED') AS failed_controls,
                    (SELECT count(DISTINCT receipt.golden_dataset_id)::INTEGER
                       FROM push_quality_golden_working_release_receipts receipt
                       JOIN scoped ON scoped.id=receipt.golden_dataset_id AND scoped.project_id=receipt.project_id
                        AND scoped.published_revision_id=receipt.dataset_revision_id
                        AND scoped.published_release_hash=receipt.release_hash) AS published_revisions,
                    (SELECT max(activity_at) FROM activity)
                        AS last_activity_at,
                    (
                        SELECT evaluator_code
                          FROM activity
                         ORDER BY activity_at DESC, evaluator_code
                         LIMIT 1
                    ) AS current_evaluator_code,
                    (
                        SELECT coalesce(
                                   event.event_snapshot ->> 'failureCode',
                                   event.event_snapshot ->> 'reasonCode'
                               )
                          FROM push_quality_golden_dataset_events event
                          JOIN scoped
                            ON scoped.id = event.golden_dataset_id
                         WHERE event.to_status IN (
                             'BLOCKED', 'INSUFFICIENT_EVIDENCE'
                         )
                         ORDER BY event.occurred_at DESC, event.id DESC
                         LIMIT 1
                    ) AS failure_code
                ), projected AS (
                    SELECT base.*, counters.*,
                           coalesce(
                               counters.last_activity_at, base.started_at
                           ) AS effective_updated_at
                      FROM base CROSS JOIN counters
                )
                SELECT projected.*,
                       total > 0 AND published_revisions = total AS all_published,
                       coalesce(run.stage,'NOT_STARTED') AS stage,
                       coalesce(run.status,'NOT_STARTED') AS run_status,
                       coalesce(run.stage_completed,0) AS stage_completed,
                       coalesce(run.stage_required,0) AS stage_required,
                       run.current_evaluator_code AS run_evaluator_code,
                       run.failure_code AS run_failure_code,
                       coalesce(run.started_at,projected.started_at) AS run_started_at,
                       coalesce(run.updated_at,projected.effective_updated_at) AS run_updated_at,
                       coalesce(run.status='RUNNING' AND run.heartbeat_at >=
                           clock_timestamp() - INTERVAL '15 minutes',false) AS activity_fresh
                  FROM projected
                  LEFT JOIN LATERAL (
                      SELECT value.* FROM push_quality_golden_pipeline_runs value
                       WHERE value.project_id=projected.project_id AND value.program_id=projected.program_id
                       ORDER BY value.started_at DESC,value.id DESC LIMIT 1
                  ) run ON TRUE
                """)
            .bind("projectId", projectId)
            .bind("programId", programId)
            .map((row, ignored) -> progress(row))
            .one();
    }

    @Override
    public Mono<FrozenRegistry> freezeRegistry(FreezeRegistry command) {
        Objects.requireNonNull(command, "command");
        return transactions.transactional(Mono.defer(() ->
            requireRegistryEnvelope(command)
                .then(lockCommand(command))
                .then(findReceipt(command))
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty())
                .flatMap(receipt -> receipt.isPresent()
                    ? replayFreeze(command, receipt.get())
                    : freezeRegistryOnce(command))
        ));
    }

    private Mono<Void> requireRegistryEnvelope(FreezeRegistry command) {
        return database.sql("""
                SELECT authority_model
                  FROM push_quality_golden_datasets
                 WHERE id = :goldenDatasetId
                   AND project_id = :projectId
                """)
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .map((row, ignored) -> required(
                row, "authority_model", String.class
            ))
            .one()
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_DATASET_NOT_FOUND"
            )))
            .flatMap(authority -> {
                boolean machine = "AI_OPERATED".equals(authority);
                if (machine && command.aiExecution() == null) {
                    return Mono.error(new PushQualityFailure(
                        CONFLICT, "GOLDEN_DATASET_AI_EXECUTION_REQUIRED"
                    ));
                }
                if (!machine && command.aiExecution() != null) {
                    return Mono.error(new PushQualityFailure(
                        CONFLICT,
                        "GOLDEN_DATASET_AI_EXECUTION_NOT_ALLOWED"
                    ));
                }
                return Mono.empty();
            });
    }

    @Override
    public Mono<CorpusImportReceipt> importCorpus(ImportCorpus command) {
        Objects.requireNonNull(command, "command");
        return transactions.transactional(Mono.defer(() ->
            jsonHash(command.importManifest(), "importManifest")
                .flatMap(outputHash -> effectiveImport(
                    command, "IMPORT_CORPUS", command.id(), outputHash,
                    "CURATOR"
                ))
                .flatMap(effective -> lockProjectImport(effective)
                    .then(findImportReceipt(effective))
                    .map(Optional::of)
                    .defaultIfEmpty(Optional.empty())
                    .flatMap(existing -> existing.isPresent()
                        ? replayImport(effective, existing.get())
                        : importCorpusOnce(effective)))
        )).onErrorMap(
            DataIntegrityViolationException.class,
            ignored -> new PushQualityFailure(
                CONFLICT,
                "GOLDEN_DATASET_IMPORT_OVERLAP_OR_CONSTRAINT_CONFLICT"
            )
        );
    }

    @Override
    public Mono<StoredCorpusImport> findStoredCorpusImport(
        UUID projectId,
        UUID goldenDatasetId,
        String idempotencyKeyHash
    ) {
        return database.sql("""
                SELECT imported.id, imported.import_manifest::TEXT AS manifest_json,
                       imported.request_fingerprint, imported.artifact_locator,
                       imported.imported_by, imported.imported_by_user_id,
                       execution.id AS execution_id, execution.principal_grant_id,
                       execution.trace_id, execution.input_hash,
                       execution.attestation_strength, execution.initiated_by_user_id
                  FROM push_quality_golden_dataset_imports imported
                  JOIN push_quality_golden_datasets dataset
                    ON dataset.id = imported.golden_dataset_id
                   AND dataset.project_id = imported.project_id
                   AND dataset.evaluator_code = imported.evaluator_code
                  JOIN push_quality_golden_evaluator_plans plan
                    ON plan.id = dataset.evaluator_plan_id
                   AND plan.project_id = dataset.project_id
                   AND plan.program_id = dataset.program_id
                   AND plan.evaluator_code = dataset.evaluator_code
                   AND plan.evaluator_version_id = dataset.anchor_evaluator_version_id
             LEFT JOIN push_quality_golden_ai_execution_receipts execution
                    ON execution.subject_id = imported.id
                   AND execution.operation_type = 'IMPORT_CORPUS'
                   AND execution.golden_dataset_id = imported.golden_dataset_id
                   AND execution.project_id = imported.project_id
                   AND execution.evaluator_code = imported.evaluator_code
                   AND execution.principal_user_id = imported.imported_by_user_id
                   AND execution.idempotency_key_hash = imported.idempotency_key_hash
                 WHERE imported.project_id = :projectId
                   AND imported.golden_dataset_id = :goldenDatasetId
                   AND imported.idempotency_key_hash = :idempotencyKeyHash
                """)
            .bind("projectId", projectId)
            .bind("goldenDatasetId", goldenDatasetId)
            .bind("idempotencyKeyHash", idempotencyKeyHash)
            .map((row, ignored) -> {
                UUID executionId = row.get("execution_id", UUID.class);
                return new StoredCorpusImport(
                    required(row, "id", UUID.class),
                    json.read(required(row, "manifest_json", String.class), "importManifest"),
                    required(row, "request_fingerprint", String.class),
                    required(row, "artifact_locator", String.class),
                    required(row, "imported_by", String.class),
                    required(row, "imported_by_user_id", UUID.class),
                    row.get("initiated_by_user_id", UUID.class),
                    executionId == null ? null : new PushGoldenAiExecution(
                        executionId, required(row, "principal_grant_id", UUID.class),
                        required(row, "trace_id", String.class),
                        required(row, "input_hash", String.class),
                        required(row, "attestation_strength", String.class)
                    )
                );
            }).one();
    }

    @Override
    public Flux<DatasetOverlapCandidate> listOverlapCandidates(
        UUID projectId,
        UUID goldenDatasetId,
        boolean pendingOnly
    ) {
        return database.sql("""
                SELECT candidate.id, candidate.golden_dataset_id,
                       candidate.project_id, candidate.evaluator_code,
                       candidate.source_item_id, source.ordinal,
                       source.source_key, candidate.match_kind,
                       candidate.candidate_scope, candidate.candidate_key,
                       candidate.candidate_hash, candidate.similarity,
                       candidate.status, candidate.aggregate_revision,
                       candidate.created_at
                  FROM push_quality_golden_dataset_overlap_candidates candidate
                  JOIN push_quality_golden_dataset_source_items source
                    ON source.id = candidate.source_item_id
                   AND source.golden_dataset_id = candidate.golden_dataset_id
                   AND source.project_id = candidate.project_id
                   AND source.evaluator_code = candidate.evaluator_code
                 WHERE candidate.project_id = :projectId
                   AND candidate.golden_dataset_id = :goldenDatasetId
                   AND (:pendingOnly = FALSE OR candidate.status = 'PENDING')
                 ORDER BY source.ordinal, candidate.similarity DESC,
                          candidate.id
                """)
            .bind("projectId", projectId)
            .bind("goldenDatasetId", goldenDatasetId)
            .bind("pendingOnly", pendingOnly)
            .map((row, ignored) -> datasetOverlapCandidate(row))
            .all();
    }

    @Override
    public Mono<DatasetOverlapCandidate> findOverlapCandidate(
        UUID projectId,
        UUID goldenDatasetId,
        UUID candidateId
    ) {
        return database.sql("""
                SELECT candidate.id, candidate.golden_dataset_id,
                       candidate.project_id, candidate.evaluator_code,
                       candidate.source_item_id, source.ordinal,
                       source.source_key, candidate.match_kind,
                       candidate.candidate_scope, candidate.candidate_key,
                       candidate.candidate_hash, candidate.similarity,
                       candidate.status, candidate.aggregate_revision,
                       candidate.created_at
                  FROM push_quality_golden_dataset_overlap_candidates candidate
                  JOIN push_quality_golden_dataset_source_items source
                    ON source.id = candidate.source_item_id
                   AND source.golden_dataset_id = candidate.golden_dataset_id
                   AND source.project_id = candidate.project_id
                   AND source.evaluator_code = candidate.evaluator_code
                 WHERE candidate.id = :candidateId
                   AND candidate.project_id = :projectId
                   AND candidate.golden_dataset_id = :goldenDatasetId
                """)
            .bind("candidateId", candidateId)
            .bind("projectId", projectId)
            .bind("goldenDatasetId", goldenDatasetId)
            .map((row, ignored) -> datasetOverlapCandidate(row))
            .one();
    }

    @Override
    public Mono<DatasetOverlapDecision> reviewOverlap(
        ReviewOverlap command
    ) {
        Objects.requireNonNull(command, "command");
        return transactions.transactional(Mono.defer(() ->
            jsonHash(command.reviewSnapshot(), "datasetOverlapReview")
                .flatMap(outputHash -> effectiveReview(
                    command, "REVIEW_OVERLAP", command.reviewId(),
                    outputHash, "CURATOR"
                ))
                .flatMap(effective -> lockOverlapCandidate(effective)
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                    CONFLICT,
                    "GOLDEN_DATASET_OVERLAP_NOT_FOUND_OR_NOT_CURATOR"
                )))
                .flatMap(locked -> {
                    if ("REVIEWED".equals(locked.status())) {
                        if (effective.requestFingerprint().equals(
                            locked.requestFingerprint()
                        )) {
                            return overlapDecision(
                                effective.projectId(),
                                effective.goldenDatasetId(),
                                effective.candidateId()
                            ).map(DatasetOverlapDecision::replayed);
                        }
                        return Mono.error(new PushQualityFailure(
                            CONFLICT,
                            "GOLDEN_DATASET_OVERLAP_ALREADY_DECIDED_DIFFERENTLY"
                        ));
                    }
                    if (locked.candidateRevision()
                        != effective.expectedCandidateRevision()) {
                        return Mono.error(new PushQualityFailure(
                            CONFLICT,
                            "GOLDEN_DATASET_OVERLAP_REVISION_CONFLICT"
                        ));
                    }
                    return insertDatasetOverlapReview(effective, locked)
                        .then(updateDatasetOverlapCandidate(effective))
                        .then(resolveDatasetOverlapSource(effective, locked))
                        .then(updateDatasetAfterOverlapReview(
                            effective, locked
                        ))
                        .flatMap(state -> insertDatasetOverlapEvent(
                                effective, locked, state
                            )
                            .then(overlapDecision(
                                effective.projectId(),
                                effective.goldenDatasetId(),
                                effective.candidateId()
                            )));
                }))
        )).onErrorMap(
            DataIntegrityViolationException.class,
            ignored -> new PushQualityFailure(
                CONFLICT,
                "GOLDEN_DATASET_OVERLAP_REVIEW_CONSTRAINT_CONFLICT"
            )
        );
    }

    private record LockedDatasetOverlap(
        UUID sourceItemId,
        String evaluatorCode,
        String status,
        long candidateRevision,
        String requestFingerprint
    ) {
    }

    private record ReviewedDatasetState(
        String evaluatorCode,
        String sourceEligibilityStatus,
        int remainingCandidatesForSource,
        int remainingCandidatesForDataset,
        long aggregateRevision,
        Instant updatedAt
    ) {
    }

    private Mono<LockedDatasetOverlap> lockOverlapCandidate(
        ReviewOverlap command
    ) {
        return database.sql("""
                SELECT candidate.source_item_id,
                       candidate.evaluator_code, candidate.status,
                       candidate.aggregate_revision,
                       review.review_snapshot ->> 'requestFingerprint'
                           AS request_fingerprint
                  FROM push_quality_golden_dataset_overlap_candidates candidate
                  JOIN push_quality_golden_datasets dataset
                    ON dataset.id = candidate.golden_dataset_id
                   AND dataset.project_id = candidate.project_id
                   AND dataset.evaluator_code = candidate.evaluator_code
                  JOIN push_quality_golden_dataset_participants curator
                    ON curator.golden_dataset_id = dataset.id
                   AND curator.project_id = dataset.project_id
                   AND curator.evaluator_code = dataset.evaluator_code
                   AND curator.participant_role = 'CURATOR'
                   AND curator.participant_user_id = :actorUserId
                   AND curator.revoked_at IS NULL
             LEFT JOIN push_quality_golden_dataset_overlap_reviews review
                    ON review.id = candidate.review_id
                   AND review.golden_dataset_id = candidate.golden_dataset_id
                   AND review.project_id = candidate.project_id
                 WHERE candidate.id = :candidateId
                   AND candidate.golden_dataset_id = :goldenDatasetId
                   AND candidate.project_id = :projectId
                   AND dataset.status = 'CORPUS_IMPORTED'
                   AND :actorId IN (
                       :actorUserId::TEXT,
                       (SELECT username FROM iam_users
                         WHERE id = :actorUserId)
                   )
                 FOR UPDATE OF candidate, dataset
                """)
            .bind("actorUserId", command.actorUserId())
            .bind("candidateId", command.candidateId())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("actorId", command.actorId())
            .map((row, ignored) -> new LockedDatasetOverlap(
                required(row, "source_item_id", UUID.class),
                required(row, "evaluator_code", String.class),
                required(row, "status", String.class),
                required(row, "aggregate_revision", Long.class),
                row.get("request_fingerprint", String.class)
            )).one();
    }

    private Mono<Long> insertDatasetOverlapReview(
        ReviewOverlap command,
        LockedDatasetOverlap locked
    ) {
        return database.sql("""
                WITH snapshot(value) AS (SELECT CAST(:snapshot AS JSONB))
                INSERT INTO push_quality_golden_dataset_overlap_reviews (
                    id, candidate_id, golden_dataset_id, project_id,
                    evaluator_code, source_item_id, decision, rationale,
                    review_snapshot, review_hash, reviewer_id, reviewed_at
                )
                SELECT :id, :candidateId, :goldenDatasetId, :projectId,
                       :evaluatorCode, :sourceItemId, :decision, :rationale,
                       snapshot.value, encode(digest(convert_to(
                           snapshot.value::TEXT, 'UTF8'
                       ), 'sha256'), 'hex'), :reviewerId, :reviewedAt
                  FROM snapshot
                """)
            .bind("snapshot", json.write(
                command.reviewSnapshot(), "datasetOverlapReview"
            ))
            .bind("id", command.reviewId())
            .bind("candidateId", command.candidateId())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", locked.evaluatorCode())
            .bind("sourceItemId", locked.sourceItemId())
            .bind("decision", command.decision())
            .bind("rationale", command.rationale())
            .bind("reviewerId", command.actorUserId())
            .bind("reviewedAt", at(command.reviewedAt()))
            .fetch().rowsUpdated();
    }

    private Mono<Long> updateDatasetOverlapCandidate(
        ReviewOverlap command
    ) {
        return database.sql("""
                UPDATE push_quality_golden_dataset_overlap_candidates
                   SET status = 'REVIEWED', decision = :decision,
                       review_id = :reviewId, aggregate_revision = 2,
                       reviewed_at = :reviewedAt
                 WHERE id = :candidateId
                   AND golden_dataset_id = :goldenDatasetId
                   AND project_id = :projectId
                   AND status = 'PENDING'
                   AND aggregate_revision = :expectedRevision
                """)
            .bind("decision", command.decision())
            .bind("reviewId", command.reviewId())
            .bind("reviewedAt", at(command.reviewedAt()))
            .bind("candidateId", command.candidateId())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("expectedRevision", command.expectedCandidateRevision())
            .fetch().rowsUpdated()
            .flatMap(updated -> updated == 1L ? Mono.just(updated)
                : Mono.error(new PushQualityFailure(
                    CONFLICT,
                    "GOLDEN_DATASET_OVERLAP_REVISION_CONFLICT"
                )));
    }

    private Mono<Long> resolveDatasetOverlapSource(
        ReviewOverlap command,
        LockedDatasetOverlap locked
    ) {
        return database.sql("""
                WITH resolution AS (
                    SELECT count(*) FILTER (
                               WHERE candidate.status = 'PENDING'
                           )::INTEGER AS pending,
                           bool_or(
                               candidate.status = 'REVIEWED'
                               AND candidate.decision = 'EXCLUDE_DUPLICATE'
                           ) AS excluded
                      FROM push_quality_golden_dataset_overlap_candidates
                           candidate
                     WHERE candidate.source_item_id = :sourceItemId
                       AND candidate.golden_dataset_id = :goldenDatasetId
                       AND candidate.project_id = :projectId
                )
                UPDATE push_quality_golden_dataset_source_items source
                   SET eligibility_status = CASE
                           WHEN resolution.excluded THEN 'EXCLUDED'
                           ELSE 'ELIGIBLE' END,
                       exclusion_reason = CASE
                           WHEN resolution.excluded
                           THEN 'NEAR_DUPLICATE_REVIEW_EXCLUDED'
                           ELSE NULL END,
                       aggregate_revision = source.aggregate_revision + 1,
                       updated_by = :actorId,
                       updated_at = :reviewedAt
                  FROM resolution
                 WHERE source.id = :sourceItemId
                   AND source.golden_dataset_id = :goldenDatasetId
                   AND source.project_id = :projectId
                   AND source.eligibility_status = 'NEAR_REVIEW'
                   AND (resolution.excluded OR resolution.pending = 0)
                """)
            .bind("sourceItemId", locked.sourceItemId())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("actorId", command.actorId())
            .bind("reviewedAt", at(command.reviewedAt()))
            .fetch().rowsUpdated();
    }

    private Mono<ReviewedDatasetState> updateDatasetAfterOverlapReview(
        ReviewOverlap command,
        LockedDatasetOverlap locked
    ) {
        return database.sql("""
                WITH source_state AS (
                    SELECT source.eligibility_status
                      FROM push_quality_golden_dataset_source_items source
                     WHERE source.id = :sourceItemId
                       AND source.golden_dataset_id = :goldenDatasetId
                       AND source.project_id = :projectId
                ), source_pending AS (
                    SELECT count(*) FILTER (
                               WHERE candidate.status = 'PENDING'
                           )::INTEGER AS value
                      FROM push_quality_golden_dataset_overlap_candidates
                           candidate
                     WHERE candidate.source_item_id = :sourceItemId
                       AND candidate.golden_dataset_id = :goldenDatasetId
                       AND candidate.project_id = :projectId
                ), dataset_state AS (
                    SELECT count(*) FILTER (
                               WHERE source.eligibility_status <> 'EXCLUDED'
                           )::INTEGER AS active_sources
                      FROM push_quality_golden_dataset_source_items source
                     WHERE source.golden_dataset_id = :goldenDatasetId
                       AND source.project_id = :projectId
                ), dataset_pending AS (
                    SELECT count(*) FILTER (
                               WHERE candidate.status = 'PENDING'
                           )::INTEGER AS value
                      FROM push_quality_golden_dataset_overlap_candidates
                           candidate
                     WHERE candidate.golden_dataset_id = :goldenDatasetId
                       AND candidate.project_id = :projectId
                )
                UPDATE push_quality_golden_datasets dataset
                   SET source_item_count = dataset_state.active_sources,
                       pending_overlap_count = dataset_pending.value,
                       overlap_status = CASE
                           WHEN dataset_pending.value = 0
                           THEN 'PASS' ELSE 'PENDING' END,
                       aggregate_revision = dataset.aggregate_revision + 1,
                       updated_by = :actorId,
                       updated_at = :reviewedAt
                  FROM source_state, source_pending,
                       dataset_state, dataset_pending
                 WHERE dataset.id = :goldenDatasetId
                   AND dataset.project_id = :projectId
                   AND dataset.evaluator_code = :evaluatorCode
                   AND dataset.status = 'CORPUS_IMPORTED'
             RETURNING dataset.evaluator_code,
                       source_state.eligibility_status,
                       source_pending.value AS source_pending,
                       dataset_pending.value AS dataset_pending,
                       dataset.aggregate_revision, dataset.updated_at
                """)
            .bind("sourceItemId", locked.sourceItemId())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", locked.evaluatorCode())
            .bind("actorId", command.actorId())
            .bind("reviewedAt", at(command.reviewedAt()))
            .map((row, ignored) -> new ReviewedDatasetState(
                required(row, "evaluator_code", String.class),
                required(row, "eligibility_status", String.class),
                number(row, "source_pending"),
                number(row, "dataset_pending"),
                required(row, "aggregate_revision", Long.class),
                instant(row, "updated_at")
            )).one()
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_DATASET_OVERLAP_DATASET_CONFLICT"
            )));
    }

    private Mono<Void> insertDatasetOverlapEvent(
        ReviewOverlap command,
        LockedDatasetOverlap locked,
        ReviewedDatasetState state
    ) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("schemaVersion",
            "push-quality-golden-dataset-event-v1");
        snapshot.put("eventType", "GOLDEN_DATASET_OVERLAP_REVIEWED");
        snapshot.put("goldenDatasetId", command.goldenDatasetId());
        snapshot.put("evaluatorCode", state.evaluatorCode());
        snapshot.put("candidateId", command.candidateId());
        snapshot.put("sourceItemId", locked.sourceItemId());
        snapshot.put("decision", command.decision());
        snapshot.put("sourceEligibilityStatus",
            state.sourceEligibilityStatus());
        snapshot.put("remainingCandidatesForSource",
            state.remainingCandidatesForSource());
        snapshot.put("remainingCandidatesForDataset",
            state.remainingCandidatesForDataset());
        snapshot.put("requestFingerprint", command.requestFingerprint());
        snapshot.put("idempotencyKeyHash", command.idempotencyKeyHash());
        return database.sql("""
                INSERT INTO push_quality_golden_dataset_events (
                    id, golden_dataset_id, project_id, evaluator_code,
                    aggregate_revision, event_type, from_status, to_status,
                    event_snapshot, event_hash, actor_id, correlation_id,
                    occurred_at
                ) VALUES (
                    :id, :goldenDatasetId, :projectId, :evaluatorCode,
                    :aggregateRevision, 'GOLDEN_DATASET_OVERLAP_REVIEWED',
                    'CORPUS_IMPORTED', 'CORPUS_IMPORTED',
                    CAST(:snapshot AS JSONB), encode(digest(convert_to(
                        CAST(:snapshot AS JSONB)::TEXT, 'UTF8'
                    ), 'sha256'), 'hex'), :actorId, :correlationId,
                    :occurredAt
                )
                """)
            .bind("id", command.eventId())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", state.evaluatorCode())
            .bind("aggregateRevision", state.aggregateRevision())
            .bind("snapshot", json.write(snapshot, "overlapEvent"))
            .bind("actorId", command.actorId())
            .bind("correlationId", command.correlationId())
            .bind("occurredAt", at(state.updatedAt()))
            .fetch().rowsUpdated()
            .filter(updated -> updated == 1L)
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "Independent Golden overlap event was not recorded"
            )))
            .then();
    }

    private Mono<DatasetOverlapDecision> overlapDecision(
        UUID projectId,
        UUID goldenDatasetId,
        UUID candidateId
    ) {
        return database.sql("""
                SELECT candidate.id, candidate.golden_dataset_id,
                       candidate.source_item_id, candidate.evaluator_code,
                       candidate.decision, source.eligibility_status,
                       candidate.aggregate_revision AS candidate_revision,
                       candidate.reviewed_at,
                       dataset.aggregate_revision AS dataset_revision,
                       (SELECT count(*)
                          FROM push_quality_golden_dataset_overlap_candidates p
                         WHERE p.source_item_id = source.id
                           AND p.golden_dataset_id = source.golden_dataset_id
                           AND p.status = 'PENDING') AS source_pending,
                       (SELECT count(*)
                          FROM push_quality_golden_dataset_overlap_candidates p
                         WHERE p.golden_dataset_id = dataset.id
                           AND p.project_id = dataset.project_id
                           AND p.status = 'PENDING') AS dataset_pending
                  FROM push_quality_golden_dataset_overlap_candidates candidate
                  JOIN push_quality_golden_dataset_source_items source
                    ON source.id = candidate.source_item_id
                   AND source.golden_dataset_id = candidate.golden_dataset_id
                   AND source.project_id = candidate.project_id
                  JOIN push_quality_golden_datasets dataset
                    ON dataset.id = source.golden_dataset_id
                   AND dataset.project_id = source.project_id
                 WHERE candidate.id = :candidateId
                   AND candidate.golden_dataset_id = :goldenDatasetId
                   AND candidate.project_id = :projectId
                   AND candidate.status = 'REVIEWED'
                """)
            .bind("candidateId", candidateId)
            .bind("goldenDatasetId", goldenDatasetId)
            .bind("projectId", projectId)
            .map((row, ignored) -> new DatasetOverlapDecision(
                required(row, "id", UUID.class),
                required(row, "golden_dataset_id", UUID.class),
                required(row, "source_item_id", UUID.class),
                required(row, "evaluator_code", String.class),
                required(row, "decision", String.class),
                required(row, "eligibility_status", String.class),
                number(row, "source_pending"),
                number(row, "dataset_pending"),
                required(row, "candidate_revision", Long.class),
                required(row, "dataset_revision", Long.class),
                instant(row, "reviewed_at"), false
            )).one();
    }

    @Override
    public Mono<DatasetCorpusAttestation> attestCorpus(
        AttestCorpus command
    ) {
        Objects.requireNonNull(command, "command");
        return transactions.transactional(Mono.defer(() ->
            jsonHash(command.evidence(), "attestation")
                .flatMap(outputHash -> effectiveAttestation(
                    command, "ATTEST_CORPUS", command.id(), outputHash,
                    "CURATOR"
                ))
                .flatMap(effective -> lockDatasetOperation(
                    "attest", effective.projectId(),
                    effective.goldenDatasetId()
                )
                .then(findDatasetAttestation(effective))
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty())
                .flatMap(existing -> {
                    if (existing.isPresent()) {
                        StoredDatasetAttestation stored = existing.get();
                        if (!stored.requestFingerprint().equals(
                            effective.requestFingerprint()
                        )) {
                            return Mono.error(new PushQualityFailure(
                                CONFLICT,
                                "GOLDEN_DATASET_ATTESTATION_IDEMPOTENCY_CONFLICT"
                            ));
                        }
                        return Mono.just(stored.value().replayed());
                    }
                    return lockAttestableDataset(effective)
                        .switchIfEmpty(Mono.error(new PushQualityFailure(
                            CONFLICT,
                            "GOLDEN_DATASET_ATTESTATION_NOT_ALLOWED_OR_STALE"
                        )))
                        .flatMap(locked -> insertDatasetAttestation(
                                effective, locked
                            )
                            .then(updateDatasetAttestation(
                                effective, locked
                            ))
                            .flatMap(state -> insertDatasetAttestationEvent(
                                    effective, state
                                )
                                .then(findDatasetAttestation(effective))
                                .map(StoredDatasetAttestation::value)));
                }))
        )).onErrorMap(
            DataIntegrityViolationException.class,
            ignored -> new PushQualityFailure(
                CONFLICT,
                "GOLDEN_DATASET_ATTESTATION_CONSTRAINT_CONFLICT"
            )
        );
    }

    @Override
    public Mono<FrozenCorpus> freezeCorpus(FreezeCorpus command) {
        Objects.requireNonNull(command, "command");
        return transactions.transactional(Mono.defer(() ->
            sourceManifestHash(command.projectId(), command.goldenDatasetId())
                .flatMap(outputHash -> effectiveFreeze(
                    command, "FREEZE_CORPUS", command.goldenDatasetId(),
                    outputHash, "CURATOR"
                ))
                .flatMap(effective -> lockDatasetOperation(
                    "freeze", effective.projectId(),
                    effective.goldenDatasetId()
                )
                .then(findDatasetFreezeReceipt(effective))
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty())
                .flatMap(existing -> existing.isPresent()
                    ? replayDatasetFreeze(effective, existing.get())
                    : updateFrozenDataset(effective)
                        .switchIfEmpty(Mono.error(new PushQualityFailure(
                            CONFLICT,
                            "GOLDEN_DATASET_FREEZE_NOT_ALLOWED_OR_STALE"
                        )))
                        .flatMap(result -> insertDatasetFreezeEvent(
                                effective, result
                            )
                            .then(insertDatasetFreezeReceipt(
                                effective, result
                            ))
                            .thenReturn(result))))
        )).onErrorMap(
            DataIntegrityViolationException.class,
            ignored -> new PushQualityFailure(
                CONFLICT, "GOLDEN_DATASET_FREEZE_CONSTRAINT_CONFLICT"
            )
        );
    }

    private record StoredDatasetAttestation(
        String requestFingerprint,
        DatasetCorpusAttestation value
    ) {
    }

    private record AttestableDataset(
        String evaluatorCode,
        String status
    ) {
    }

    private record AttestedDatasetState(
        String evaluatorCode,
        String status,
        long aggregateRevision,
        Instant updatedAt
    ) {
    }

    private Mono<Void> lockDatasetOperation(
        String operation,
        UUID projectId,
        UUID goldenDatasetId
    ) {
        return database.sql("""
                SELECT pg_advisory_xact_lock(hashtextextended(
                    'push-quality-golden-dataset:' || :operation || ':'
                    || :projectId::TEXT || ':' || :goldenDatasetId::TEXT,
                    769
                ))
                """)
            .bind("operation", operation)
            .bind("projectId", projectId)
            .bind("goldenDatasetId", goldenDatasetId)
            .fetch().rowsUpdated().then();
    }

    private Mono<StoredDatasetAttestation> findDatasetAttestation(
        AttestCorpus command
    ) {
        return database.sql("""
                SELECT attestation.id, attestation.golden_dataset_id,
                       attestation.project_id, attestation.evaluator_code,
                       attestation.event_sequence,
                       attestation.target_status, attestation.reason_code,
                       attestation.evidence_hash,
                       attestation.request_fingerprint,
                       attestation.occurred_at, event.aggregate_revision
                  FROM push_quality_golden_dataset_attestations attestation
                  JOIN push_quality_golden_dataset_events event
                    ON event.golden_dataset_id = attestation.golden_dataset_id
                   AND event.project_id = attestation.project_id
                   AND event.evaluator_code = attestation.evaluator_code
                   AND event.event_type = 'GOLDEN_DATASET_CORPUS_ATTESTED'
                   AND event.event_snapshot ->> 'attestationId'
                       = attestation.id::TEXT
                 WHERE attestation.golden_dataset_id = :goldenDatasetId
                   AND attestation.project_id = :projectId
                   AND attestation.attested_by = :actorUserId
                   AND attestation.idempotency_key_hash = :idempotencyKeyHash
                """)
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("actorUserId", command.actorUserId())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .map((row, ignored) -> new StoredDatasetAttestation(
                required(row, "request_fingerprint", String.class),
                new DatasetCorpusAttestation(
                    required(row, "id", UUID.class),
                    required(row, "golden_dataset_id", UUID.class),
                    required(row, "project_id", UUID.class),
                    required(row, "evaluator_code", String.class),
                    number(row, "event_sequence"),
                    required(row, "target_status", String.class),
                    required(row, "reason_code", String.class),
                    required(row, "evidence_hash", String.class),
                    required(row, "aggregate_revision", Long.class),
                    instant(row, "occurred_at"), false
                )
            )).one();
    }

    private Mono<AttestableDataset> lockAttestableDataset(
        AttestCorpus command
    ) {
        return database.sql("""
                SELECT dataset.evaluator_code, dataset.status
                  FROM push_quality_golden_datasets dataset
                  JOIN push_quality_golden_dataset_participants curator
                    ON curator.golden_dataset_id = dataset.id
                   AND curator.project_id = dataset.project_id
                   AND curator.evaluator_code = dataset.evaluator_code
                   AND curator.participant_role = 'CURATOR'
                   AND curator.participant_user_id = :actorUserId
                   AND curator.revoked_at IS NULL
                 WHERE dataset.id = :goldenDatasetId
                   AND dataset.project_id = :projectId
                   AND dataset.aggregate_revision = :expectedRevision
                   AND dataset.status IN (
                       'CORPUS_IMPORTED', 'LABELING',
                       'INSUFFICIENT_EVIDENCE', 'READY_TO_PUBLISH'
                   )
                   AND :actorId IN (
                       :actorUserId::TEXT,
                       (SELECT username FROM iam_users
                         WHERE id = :actorUserId)
                   )
                 FOR UPDATE OF dataset
                """)
            .bind("actorUserId", command.actorUserId())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("expectedRevision", command.expectedRevision())
            .bind("actorId", command.actorId())
            .map((row, ignored) -> new AttestableDataset(
                required(row, "evaluator_code", String.class),
                required(row, "status", String.class)
            )).one();
    }

    private Mono<Long> insertDatasetAttestation(
        AttestCorpus command,
        AttestableDataset locked
    ) {
        return database.sql("""
                WITH evidence(value) AS (SELECT CAST(:evidence AS JSONB)),
                sequence(value) AS (
                    SELECT COALESCE(max(attestation.event_sequence), 0) + 1
                      FROM push_quality_golden_dataset_attestations attestation
                     WHERE attestation.golden_dataset_id = :goldenDatasetId
                )
                INSERT INTO push_quality_golden_dataset_attestations (
                    id, golden_dataset_id, project_id, evaluator_code,
                    event_sequence, target_status, reason_code, rationale,
                    evidence, evidence_hash, request_fingerprint,
                    idempotency_key_hash, attested_by, correlation_id,
                    occurred_at
                )
                SELECT :id, :goldenDatasetId, :projectId, :evaluatorCode,
                       sequence.value, :targetStatus, :reasonCode, :rationale,
                       evidence.value, encode(digest(convert_to(
                           evidence.value::TEXT, 'UTF8'
                       ), 'sha256'), 'hex'), :requestFingerprint,
                       :idempotencyKeyHash, :actorUserId, :correlationId,
                       :occurredAt
                  FROM evidence CROSS JOIN sequence
                """)
            .bind("evidence", json.write(command.evidence(), "attestation"))
            .bind("id", command.id())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", locked.evaluatorCode())
            .bind("targetStatus", command.targetStatus())
            .bind("reasonCode", command.reasonCode())
            .bind("rationale", command.rationale())
            .bind("requestFingerprint", command.requestFingerprint())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .bind("actorUserId", command.actorUserId())
            .bind("correlationId", command.correlationId())
            .bind("occurredAt", at(command.occurredAt()))
            .fetch().rowsUpdated();
    }

    private Mono<AttestedDatasetState> updateDatasetAttestation(
        AttestCorpus command,
        AttestableDataset locked
    ) {
        return database.sql("""
                UPDATE push_quality_golden_datasets dataset
                   SET latest_attestation_id = :attestationId,
                       contamination_status = :targetStatus,
                       aggregate_revision = dataset.aggregate_revision + 1,
                       updated_by = :actorId,
                       updated_at = :occurredAt
                 WHERE dataset.id = :goldenDatasetId
                   AND dataset.project_id = :projectId
                   AND dataset.evaluator_code = :evaluatorCode
                   AND dataset.status = :status
                   AND dataset.aggregate_revision = :expectedRevision
             RETURNING dataset.evaluator_code, dataset.status,
                       dataset.aggregate_revision, dataset.updated_at
                """)
            .bind("attestationId", command.id())
            .bind("targetStatus", command.targetStatus())
            .bind("actorId", command.actorId())
            .bind("occurredAt", at(command.occurredAt()))
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", locked.evaluatorCode())
            .bind("status", locked.status())
            .bind("expectedRevision", command.expectedRevision())
            .map((row, ignored) -> new AttestedDatasetState(
                required(row, "evaluator_code", String.class),
                required(row, "status", String.class),
                required(row, "aggregate_revision", Long.class),
                instant(row, "updated_at")
            )).one()
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_DATASET_ATTESTATION_REVISION_CONFLICT"
            )));
    }

    private Mono<Void> insertDatasetAttestationEvent(
        AttestCorpus command,
        AttestedDatasetState state
    ) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("schemaVersion",
            "push-quality-golden-dataset-event-v1");
        snapshot.put("eventType", "GOLDEN_DATASET_CORPUS_ATTESTED");
        snapshot.put("attestationId", command.id());
        snapshot.put("goldenDatasetId", command.goldenDatasetId());
        snapshot.put("evaluatorCode", state.evaluatorCode());
        snapshot.put("targetStatus", command.targetStatus());
        snapshot.put("reasonCode", command.reasonCode());
        snapshot.put("requestFingerprint", command.requestFingerprint());
        snapshot.put("idempotencyKeyHash", command.idempotencyKeyHash());
        return database.sql("""
                INSERT INTO push_quality_golden_dataset_events (
                    id, golden_dataset_id, project_id, evaluator_code,
                    aggregate_revision, event_type, from_status, to_status,
                    event_snapshot, event_hash, actor_id, correlation_id,
                    occurred_at
                ) VALUES (
                    :id, :goldenDatasetId, :projectId, :evaluatorCode,
                    :aggregateRevision, 'GOLDEN_DATASET_CORPUS_ATTESTED',
                    :status, :status, CAST(:snapshot AS JSONB),
                    encode(digest(convert_to(
                        CAST(:snapshot AS JSONB)::TEXT, 'UTF8'
                    ), 'sha256'), 'hex'), :actorId, :correlationId,
                    :occurredAt
                )
                """)
            .bind("id", command.eventId())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", state.evaluatorCode())
            .bind("aggregateRevision", state.aggregateRevision())
            .bind("status", state.status())
            .bind("snapshot", json.write(snapshot, "attestationEvent"))
            .bind("actorId", command.actorId())
            .bind("correlationId", command.correlationId())
            .bind("occurredAt", at(state.updatedAt()))
            .fetch().rowsUpdated()
            .filter(updated -> updated == 1L)
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "Independent Golden attestation event was not recorded"
            )))
            .then();
    }

    private Mono<Receipt> findDatasetFreezeReceipt(
        FreezeCorpus command
    ) {
        return database.sql("""
                SELECT resource_id, request_hash, response_json
                  FROM push_evaluator_quality_command_receipts
                 WHERE project_id = :projectId
                   AND actor_id = :actorId
                   AND command_type = 'GOLDEN_DATASET_CORPUS_FREEZE'
                   AND idempotency_key_hash = :idempotencyKeyHash
                """)
            .bind("projectId", command.projectId())
            .bind("actorId", command.actorId())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .map((row, ignored) -> new Receipt(
                required(row, "resource_id", UUID.class),
                required(row, "request_hash", String.class),
                json.read(row.get("response_json"), "response_json")
            )).one();
    }

    private Mono<FrozenCorpus> replayDatasetFreeze(
        FreezeCorpus command,
        Receipt receipt
    ) {
        if (!receipt.resourceId().equals(command.goldenDatasetId())
            || !receipt.requestHash().equals(command.requestFingerprint())) {
            return Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_DATASET_FREEZE_IDEMPOTENCY_CONFLICT"
            ));
        }
        JsonNode value = receipt.response();
        return Mono.just(new FrozenCorpus(
            UUID.fromString(value.path("goldenDatasetId").asText()),
            UUID.fromString(value.path("projectId").asText()),
            value.path("evaluatorCode").asText(),
            value.path("status").asText(),
            value.path("sourceManifestHash").asText(),
            value.path("sourceItemCount").asInt(),
            value.path("contaminationStatus").asText(),
            UUID.fromString(value.path("contaminationAttestationId").asText()),
            value.path("aggregateRevision").asLong(),
            Instant.parse(value.path("frozenAt").asText()), true
        ));
    }

    private Mono<FrozenCorpus> updateFrozenDataset(FreezeCorpus command) {
        return database.sql("""
                UPDATE push_quality_golden_datasets dataset
                   SET status = 'CORPUS_FROZEN',
                       aggregate_revision = dataset.aggregate_revision + 1,
                       updated_by = :actorId,
                       updated_at = :occurredAt
                  FROM push_quality_golden_dataset_participants curator
                 WHERE dataset.id = :goldenDatasetId
                   AND dataset.project_id = :projectId
                   AND dataset.status = 'CORPUS_IMPORTED'
                   AND dataset.aggregate_revision = :expectedRevision
                   AND dataset.contamination_status = 'CLEAN'
                   AND dataset.latest_attestation_id IS NOT NULL
                   AND curator.golden_dataset_id = dataset.id
                   AND curator.project_id = dataset.project_id
                   AND curator.evaluator_code = dataset.evaluator_code
                   AND curator.participant_role = 'CURATOR'
                   AND curator.participant_user_id = :actorUserId
                   AND curator.revoked_at IS NULL
                   AND :actorId IN (
                       :actorUserId::TEXT,
                       (SELECT username FROM iam_users
                         WHERE id = :actorUserId)
                   )
             RETURNING dataset.id, dataset.project_id,
                       dataset.evaluator_code, dataset.status,
                       dataset.source_manifest_hash,
                       dataset.source_item_count,
                       dataset.contamination_status,
                       dataset.latest_attestation_id,
                       dataset.aggregate_revision, dataset.updated_at
                """)
            .bind("actorId", command.actorId())
            .bind("occurredAt", at(command.occurredAt()))
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("expectedRevision", command.expectedRevision())
            .bind("actorUserId", command.actorUserId())
            .map((row, ignored) -> new FrozenCorpus(
                required(row, "id", UUID.class),
                required(row, "project_id", UUID.class),
                required(row, "evaluator_code", String.class),
                required(row, "status", String.class),
                required(row, "source_manifest_hash", String.class),
                number(row, "source_item_count"),
                required(row, "contamination_status", String.class),
                required(row, "latest_attestation_id", UUID.class),
                required(row, "aggregate_revision", Long.class),
                instant(row, "updated_at"), false
            )).one();
    }

    private Mono<Void> insertDatasetFreezeEvent(
        FreezeCorpus command,
        FrozenCorpus result
    ) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("schemaVersion",
            "push-quality-golden-dataset-event-v1");
        snapshot.put("eventType", "GOLDEN_DATASET_CORPUS_FROZEN");
        snapshot.put("goldenDatasetId", result.goldenDatasetId());
        snapshot.put("evaluatorCode", result.evaluatorCode());
        snapshot.put("sourceManifestHash", result.sourceManifestHash());
        snapshot.put("sourceItemCount", result.sourceItemCount());
        snapshot.put("contaminationStatus", result.contaminationStatus());
        snapshot.put("contaminationAttestationId",
            result.contaminationAttestationId());
        snapshot.put("requestFingerprint", command.requestFingerprint());
        snapshot.put("idempotencyKeyHash", command.idempotencyKeyHash());
        return database.sql("""
                INSERT INTO push_quality_golden_dataset_events (
                    id, golden_dataset_id, project_id, evaluator_code,
                    aggregate_revision, event_type, from_status, to_status,
                    event_snapshot, event_hash, actor_id, correlation_id,
                    occurred_at
                ) VALUES (
                    :id, :goldenDatasetId, :projectId, :evaluatorCode,
                    :aggregateRevision, 'GOLDEN_DATASET_CORPUS_FROZEN',
                    'CORPUS_IMPORTED', 'CORPUS_FROZEN',
                    CAST(:snapshot AS JSONB), encode(digest(convert_to(
                        CAST(:snapshot AS JSONB)::TEXT, 'UTF8'
                    ), 'sha256'), 'hex'), :actorId, :correlationId,
                    :occurredAt
                )
                """)
            .bind("id", command.eventId())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", result.evaluatorCode())
            .bind("aggregateRevision", result.aggregateRevision())
            .bind("snapshot", json.write(snapshot, "freezeEvent"))
            .bind("actorId", command.actorId())
            .bind("correlationId", command.correlationId())
            .bind("occurredAt", at(result.frozenAt()))
            .fetch().rowsUpdated()
            .filter(updated -> updated == 1L)
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "Independent Golden corpus freeze event was not recorded"
            )))
            .then();
    }

    private Mono<Void> insertDatasetFreezeReceipt(
        FreezeCorpus command,
        FrozenCorpus result
    ) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("goldenDatasetId", result.goldenDatasetId());
        response.put("projectId", result.projectId());
        response.put("evaluatorCode", result.evaluatorCode());
        response.put("status", result.status());
        response.put("sourceManifestHash", result.sourceManifestHash());
        response.put("sourceItemCount", result.sourceItemCount());
        response.put("contaminationStatus", result.contaminationStatus());
        response.put("contaminationAttestationId",
            result.contaminationAttestationId());
        response.put("aggregateRevision", result.aggregateRevision());
        response.put("frozenAt", result.frozenAt().toString());
        return database.sql("""
                INSERT INTO push_evaluator_quality_command_receipts (
                    id, project_id, actor_id, command_type,
                    idempotency_key_hash, request_hash, resource_id,
                    response_json, correlation_id, created_at
                ) VALUES (
                    :id, :projectId, :actorId,
                    'GOLDEN_DATASET_CORPUS_FREEZE',
                    :idempotencyKeyHash, :requestHash, :resourceId,
                    CAST(:responseJson AS JSONB), :correlationId, :createdAt
                )
                """)
            .bind("id", UUID.randomUUID())
            .bind("projectId", command.projectId())
            .bind("actorId", command.actorId())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .bind("requestHash", command.requestFingerprint())
            .bind("resourceId", command.goldenDatasetId())
            .bind("responseJson", json.write(response, "freezeReceipt"))
            .bind("correlationId", command.correlationId())
            .bind("createdAt", at(command.occurredAt()))
            .fetch().rowsUpdated().then();
    }

    private record StoredImportReceipt(
        UUID goldenDatasetId,
        String requestFingerprint,
        CorpusImportReceipt receipt
    ) {
    }

    private record ImportedDatasetState(
        String evaluatorCode,
        String fromStatus,
        String status,
        int sourceItemCount,
        int eligibleCount,
        int pendingSourceCount,
        int pendingCandidateCount,
        String sourceManifestHash,
        long aggregateRevision,
        Instant updatedAt
    ) {
    }

    private Mono<Void> lockProjectImport(ImportCorpus command) {
        return database.sql("""
                SELECT pg_advisory_xact_lock(hashtextextended(
                    'push-quality-golden-dataset-import-project:'
                    || :projectId::TEXT,
                    769
                ))
                """)
            .bind("projectId", command.projectId())
            .fetch().rowsUpdated().then();
    }

    private Mono<StoredImportReceipt> findImportReceipt(
        ImportCorpus command
    ) {
        return database.sql("""
                SELECT imported.id, imported.golden_dataset_id,
                       imported.project_id, imported.evaluator_code,
                       imported.artifact_sha256, imported.row_count,
                       imported.import_manifest_hash,
                       imported.request_fingerprint, imported.imported_at,
                       event.aggregate_revision,
                       event.event_snapshot ->> 'status' AS status,
                       (event.event_snapshot ->> 'eligibleCount')::INTEGER
                           AS eligible_count,
                       (event.event_snapshot ->> 'pendingNearSourceCount')::INTEGER
                           AS pending_source_count,
                       (event.event_snapshot ->> 'nearCandidateCount')::INTEGER
                           AS near_candidate_count
                  FROM push_quality_golden_dataset_imports imported
                  JOIN push_quality_golden_dataset_events event
                    ON event.golden_dataset_id = imported.golden_dataset_id
                   AND event.project_id = imported.project_id
                   AND event.evaluator_code = imported.evaluator_code
                   AND event.event_type = 'GOLDEN_DATASET_CORPUS_IMPORTED'
                   AND event.event_snapshot ->> 'importId' = imported.id::TEXT
                 WHERE imported.golden_dataset_id = :goldenDatasetId
                   AND imported.project_id = :projectId
                   AND imported.imported_by = :actorId
                   AND imported.idempotency_key_hash = :idempotencyKeyHash
                """)
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("actorId", command.actorId())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .map((row, ignored) -> new StoredImportReceipt(
                required(row, "golden_dataset_id", UUID.class),
                required(row, "request_fingerprint", String.class),
                new CorpusImportReceipt(
                    required(row, "id", UUID.class),
                    required(row, "golden_dataset_id", UUID.class),
                    required(row, "project_id", UUID.class),
                    required(row, "evaluator_code", String.class),
                    required(row, "status", String.class),
                    required(row, "artifact_sha256", String.class),
                    number(row, "row_count"),
                    number(row, "eligible_count"),
                    number(row, "pending_source_count"),
                    number(row, "near_candidate_count"),
                    required(row, "import_manifest_hash", String.class),
                    required(row, "aggregate_revision", Long.class),
                    instant(row, "imported_at"), false
                )
            )).one();
    }

    private Mono<CorpusImportReceipt> replayImport(
        ImportCorpus command,
        StoredImportReceipt stored
    ) {
        if (!stored.goldenDatasetId().equals(command.goldenDatasetId())
            || !stored.requestFingerprint().equals(
                command.requestFingerprint()
            )) {
            return Mono.error(new PushQualityFailure(
                CONFLICT,
                "GOLDEN_DATASET_IMPORT_IDEMPOTENCY_KEY_REUSED"
            ));
        }
        return Mono.just(stored.receipt().replayed());
    }

    private Mono<CorpusImportReceipt> importCorpusOnce(
        ImportCorpus command
    ) {
        return validateImportDataset(command)
            .flatMap(fromStatus -> insertDatasetImport(command)
                .thenMany(Flux.fromIterable(command.items())
                    .concatMap(item -> insertDatasetSource(command, item)))
                .reduce(0L, Long::sum)
                .filter(inserted -> inserted == command.items().size())
                .switchIfEmpty(Mono.error(new IllegalStateException(
                    "Independent Golden source import is incomplete"
                )))
                .thenMany(Flux.fromIterable(command.nearMatches())
                    .concatMap(match -> insertDatasetOverlap(command, match)))
                .reduce(0L, Long::sum)
                .filter(inserted -> inserted == command.nearMatches().size())
                .switchIfEmpty(Mono.error(new IllegalStateException(
                    "Independent Golden overlap queue is incomplete"
                )))
                .then(updateDatasetSourceEligibility(command))
                .then(updateDatasetAfterImport(command, fromStatus))
                .flatMap(state -> insertDatasetImportEvent(command, state)
                    .then(findImportReceipt(command))
                    .map(StoredImportReceipt::receipt)));
    }

    private Mono<String> validateImportDataset(ImportCorpus command) {
        return database.sql("""
                SELECT dataset.status
                  FROM push_quality_golden_datasets dataset
                  JOIN push_quality_golden_dataset_participants curator
                    ON curator.golden_dataset_id = dataset.id
                   AND curator.project_id = dataset.project_id
                   AND curator.evaluator_code = dataset.evaluator_code
                   AND curator.participant_role = 'CURATOR'
                   AND curator.participant_user_id = :actorUserId
                   AND curator.revoked_at IS NULL
                 WHERE dataset.id = :goldenDatasetId
                   AND dataset.project_id = :projectId
                   AND dataset.evaluator_code = :evaluatorCode
                   AND dataset.status IN (
                       'REGISTRY_FROZEN', 'CORPUS_IMPORTED',
                       'INSUFFICIENT_EVIDENCE'
                   )
                   AND dataset.aggregate_revision = :expectedRevision
                   AND dataset.source_cutoff_at IS NOT NULL
                   AND :sourceCreatedAt > dataset.source_cutoff_at
                   AND dataset.source_item_count + :rowCount
                       <= dataset.maximum_target
                   AND (dataset.status <> 'REGISTRY_FROZEN'
                        OR :rowCount >= dataset.required_target)
                   AND :actorId IN (
                       :actorUserId::TEXT,
                       (SELECT username FROM iam_users
                         WHERE id = :actorUserId)
                   )
                 FOR UPDATE OF dataset
                """)
            .bind("actorUserId", command.actorUserId())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", command.evaluatorCode())
            .bind("expectedRevision", command.expectedRevision())
            .bind("sourceCreatedAt", at(command.sourceCreatedAt()))
            .bind("rowCount", command.items().size())
            .bind("actorId", command.actorId())
            .map((row, ignored) -> required(row, "status", String.class))
            .one()
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                CONFLICT,
                "GOLDEN_DATASET_IMPORT_NOT_ALLOWED_OR_STALE"
            )));
    }

    private Mono<Long> insertDatasetImport(ImportCorpus command) {
        return database.sql("""
                WITH manifest(value) AS (SELECT CAST(:manifest AS JSONB))
                INSERT INTO push_quality_golden_dataset_imports (
                    id, golden_dataset_id, project_id, evaluator_code,
                    artifact_name, artifact_sha256, artifact_size_bytes,
                    artifact_locator, source_created_at, row_count,
                    import_manifest, import_manifest_hash,
                    request_fingerprint, idempotency_key_hash,
                    imported_by, imported_by_user_id, correlation_id,
                    imported_at
                )
                SELECT :id, :goldenDatasetId, :projectId, :evaluatorCode,
                       :artifactName, :artifactSha256, :artifactSizeBytes,
                       :artifactLocator, :sourceCreatedAt, :rowCount,
                       manifest.value, encode(digest(convert_to(
                           manifest.value::TEXT, 'UTF8'
                       ), 'sha256'), 'hex'),
                       :requestFingerprint, :idempotencyKeyHash,
                       :actorId, :actorUserId, :correlationId, :importedAt
                  FROM manifest
                """)
            .bind("manifest", json.write(
                command.importManifest(), "importManifest"
            ))
            .bind("id", command.id())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", command.evaluatorCode())
            .bind("artifactName", command.artifactName())
            .bind("artifactSha256", command.artifactSha256())
            .bind("artifactSizeBytes", command.artifactSizeBytes())
            .bind("artifactLocator", command.artifactLocator())
            .bind("sourceCreatedAt", at(command.sourceCreatedAt()))
            .bind("rowCount", command.items().size())
            .bind("requestFingerprint", command.requestFingerprint())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .bind("actorId", command.actorId())
            .bind("actorUserId", command.actorUserId())
            .bind("correlationId", command.correlationId())
            .bind("importedAt", at(command.importedAt()))
            .fetch().rowsUpdated();
    }

    private Mono<Long> insertDatasetSource(
        ImportCorpus command,
        ImportSourceItem item
    ) {
        return database.sql("""
                INSERT INTO push_quality_golden_dataset_source_items (
                    id, import_id, golden_dataset_id, project_id,
                    evaluator_code, ordinal, source_key, source_created_at,
                    artifact_locator, content_sha256,
                    normalized_sha256, semantic_fingerprint,
                    template_family_fingerprint, slice_codes,
                    eligibility_status, aggregate_revision,
                    created_by, created_at, updated_by, updated_at
                ) VALUES (
                    :id, :importId, :goldenDatasetId, :projectId,
                    :evaluatorCode, :ordinal, :sourceKey, :sourceCreatedAt,
                    :artifactLocator, :contentSha256, :normalizedSha256,
                    :semanticFingerprint, :templateFingerprint,
                    CAST(:sliceCodes AS JSONB), 'PENDING', 1,
                    :actorId, :importedAt, :actorId, :importedAt
                )
                """)
            .bind("id", item.id())
            .bind("importId", command.id())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", command.evaluatorCode())
            .bind("ordinal", item.ordinal())
            .bind("sourceKey", item.sourceKey())
            .bind("sourceCreatedAt", at(item.sourceCreatedAt()))
            .bind("artifactLocator", item.artifactLocator())
            .bind("contentSha256", item.contentSha256())
            .bind("normalizedSha256", item.normalizedSha256())
            .bind("semanticFingerprint", item.semanticFingerprint())
            .bind("templateFingerprint", item.templateFamilyFingerprint())
            .bind("sliceCodes", json.write(item.sliceCodes(), "sliceCodes"))
            .bind("actorId", command.actorId())
            .bind("importedAt", at(command.importedAt()))
            .fetch().rowsUpdated();
    }

    private Mono<Long> insertDatasetOverlap(
        ImportCorpus command,
        OverlapCandidate match
    ) {
        return database.sql("""
                INSERT INTO push_quality_golden_dataset_overlap_candidates (
                    id, import_id, golden_dataset_id, project_id,
                    evaluator_code, source_item_id, match_kind,
                    candidate_scope, candidate_key, candidate_hash,
                    similarity, status, aggregate_revision, created_at
                ) VALUES (
                    :id, :importId, :goldenDatasetId, :projectId,
                    :evaluatorCode, :sourceItemId, :matchKind,
                    :candidateScope, :candidateKey, :candidateHash,
                    :similarity, 'PENDING', 1, :createdAt
                )
                """)
            .bind("id", match.id())
            .bind("importId", command.id())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", command.evaluatorCode())
            .bind("sourceItemId", match.sourceItemId())
            .bind("matchKind", match.matchKind())
            .bind("candidateScope", match.candidateScope())
            .bind("candidateKey", match.candidateKey())
            .bind("candidateHash", match.candidateHash())
            .bind("similarity", java.math.BigDecimal.valueOf(
                match.similarity()
            ))
            .bind("createdAt", at(command.importedAt()))
            .fetch().rowsUpdated();
    }

    private Mono<Long> updateDatasetSourceEligibility(
        ImportCorpus command
    ) {
        return database.sql("""
                UPDATE push_quality_golden_dataset_source_items source
                   SET eligibility_status = CASE WHEN EXISTS (
                           SELECT 1
                             FROM push_quality_golden_dataset_overlap_candidates
                                  candidate
                            WHERE candidate.source_item_id = source.id
                              AND candidate.golden_dataset_id =
                                  source.golden_dataset_id
                              AND candidate.status = 'PENDING'
                       ) THEN 'NEAR_REVIEW' ELSE 'ELIGIBLE' END,
                       aggregate_revision = aggregate_revision + 1,
                       updated_by = :actorId,
                       updated_at = :updatedAt
                 WHERE source.import_id = :importId
                   AND source.golden_dataset_id = :goldenDatasetId
                   AND source.project_id = :projectId
                   AND source.eligibility_status = 'PENDING'
                """)
            .bind("actorId", command.actorId())
            .bind("updatedAt", at(command.importedAt()))
            .bind("importId", command.id())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .fetch().rowsUpdated();
    }

    private Mono<ImportedDatasetState> updateDatasetAfterImport(
        ImportCorpus command,
        String fromStatus
    ) {
        return database.sql("""
                WITH import_hashes AS (
                    SELECT jsonb_agg(jsonb_build_object(
                               'importId', imported.id,
                               'manifestHash', imported.import_manifest_hash,
                               'artifactSha256', imported.artifact_sha256,
                               'rowCount', imported.row_count
                           ) ORDER BY imported.imported_at, imported.id) value
                      FROM push_quality_golden_dataset_imports imported
                     WHERE imported.golden_dataset_id = :goldenDatasetId
                       AND imported.project_id = :projectId
                ), source_manifest AS (
                    SELECT jsonb_build_object(
                        'schemaVersion',
                            'push-quality-golden-dataset-source-manifest-v1',
                        'goldenDatasetId', :goldenDatasetId::TEXT,
                        'evaluatorCode', :evaluatorCode,
                        'imports', import_hashes.value
                    ) value
                      FROM import_hashes
                ), counts AS (
                    SELECT count(*) FILTER (
                               WHERE source.eligibility_status <> 'EXCLUDED'
                           )::INTEGER AS source_count,
                           count(*) FILTER (WHERE source.eligibility_status =
                               'ELIGIBLE')::INTEGER AS eligible_count,
                           count(*) FILTER (WHERE source.eligibility_status =
                               'NEAR_REVIEW')::INTEGER AS pending_sources
                      FROM push_quality_golden_dataset_source_items source
                     WHERE source.golden_dataset_id = :goldenDatasetId
                       AND source.project_id = :projectId
                ), candidates AS (
                    SELECT count(*) FILTER (WHERE candidate.status = 'PENDING')
                               ::INTEGER AS pending_candidates
                      FROM push_quality_golden_dataset_overlap_candidates
                           candidate
                     WHERE candidate.golden_dataset_id = :goldenDatasetId
                       AND candidate.project_id = :projectId
                )
                UPDATE push_quality_golden_datasets dataset
                   SET status = 'CORPUS_IMPORTED',
                       contamination_status = 'UNKNOWN',
                       latest_attestation_id = NULL,
                       source_manifest = source_manifest.value,
                       source_manifest_hash = encode(digest(convert_to(
                           source_manifest.value::TEXT, 'UTF8'
                       ), 'sha256'), 'hex'),
                       source_item_count = counts.source_count,
                       pending_overlap_count = candidates.pending_candidates,
                       overlap_status = CASE
                           WHEN candidates.pending_candidates = 0
                           THEN 'PASS' ELSE 'PENDING' END,
                       aggregate_revision = dataset.aggregate_revision + 1,
                       updated_by = :actorId,
                       updated_at = :updatedAt
                  FROM source_manifest, counts, candidates
                 WHERE dataset.id = :goldenDatasetId
                   AND dataset.project_id = :projectId
                   AND dataset.evaluator_code = :evaluatorCode
                   AND dataset.aggregate_revision = :expectedRevision
                   AND dataset.status IN (
                       'REGISTRY_FROZEN', 'CORPUS_IMPORTED',
                       'INSUFFICIENT_EVIDENCE'
                   )
             RETURNING dataset.evaluator_code,
                       :fromStatus AS from_status,
                       dataset.status, dataset.source_item_count,
                       counts.eligible_count, counts.pending_sources,
                       candidates.pending_candidates,
                       dataset.source_manifest_hash,
                       dataset.aggregate_revision, dataset.updated_at
                """)
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", command.evaluatorCode())
            .bind("actorId", command.actorId())
            .bind("updatedAt", at(command.importedAt()))
            .bind("expectedRevision", command.expectedRevision())
            .bind("fromStatus", fromStatus)
            .map((row, ignored) -> new ImportedDatasetState(
                required(row, "evaluator_code", String.class),
                required(row, "from_status", String.class),
                required(row, "status", String.class),
                number(row, "source_item_count"),
                number(row, "eligible_count"),
                number(row, "pending_sources"),
                number(row, "pending_candidates"),
                required(row, "source_manifest_hash", String.class),
                required(row, "aggregate_revision", Long.class),
                instant(row, "updated_at")
            )).one()
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_DATASET_IMPORT_NOT_ALLOWED_OR_STALE"
            )));
    }

    private Mono<Void> insertDatasetImportEvent(
        ImportCorpus command,
        ImportedDatasetState state
    ) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("schemaVersion",
            "push-quality-golden-dataset-event-v1");
        snapshot.put("eventType", "GOLDEN_DATASET_CORPUS_IMPORTED");
        snapshot.put("importId", command.id());
        snapshot.put("goldenDatasetId", command.goldenDatasetId());
        snapshot.put("evaluatorCode", state.evaluatorCode());
        snapshot.put("status", state.status());
        snapshot.put("artifactSha256", command.artifactSha256());
        snapshot.put("rowCount", command.items().size());
        snapshot.put("eligibleCount", state.eligibleCount());
        snapshot.put("pendingNearSourceCount", state.pendingSourceCount());
        snapshot.put("nearCandidateCount", state.pendingCandidateCount());
        snapshot.put("sourceItemCount", state.sourceItemCount());
        snapshot.put("sourceManifestHash", state.sourceManifestHash());
        snapshot.put("requestFingerprint", command.requestFingerprint());
        snapshot.put("idempotencyKeyHash", command.idempotencyKeyHash());
        return database.sql("""
                INSERT INTO push_quality_golden_dataset_events (
                    id, golden_dataset_id, project_id, evaluator_code,
                    aggregate_revision, event_type, from_status, to_status,
                    event_snapshot, event_hash, actor_id, correlation_id,
                    occurred_at
                ) VALUES (
                    :id, :goldenDatasetId, :projectId, :evaluatorCode,
                    :aggregateRevision, 'GOLDEN_DATASET_CORPUS_IMPORTED',
                    :fromStatus, :toStatus, CAST(:snapshot AS JSONB),
                    encode(digest(convert_to(
                        CAST(:snapshot AS JSONB)::TEXT, 'UTF8'
                    ), 'sha256'), 'hex'),
                    :actorId, :correlationId, :occurredAt
                )
                """)
            .bind("id", command.eventId())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", state.evaluatorCode())
            .bind("aggregateRevision", state.aggregateRevision())
            .bind("fromStatus", state.fromStatus())
            .bind("toStatus", state.status())
            .bind("snapshot", json.write(snapshot, "importEvent"))
            .bind("actorId", command.actorId())
            .bind("correlationId", command.correlationId())
            .bind("occurredAt", at(state.updatedAt()))
            .fetch().rowsUpdated()
            .filter(updated -> updated == 1)
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "Independent Golden import event was not recorded"
            )))
            .then();
    }

    private Mono<Void> lockCommand(FreezeRegistry command) {
        return database.sql("""
                SELECT pg_advisory_xact_lock(hashtextextended(
                    'push-quality-golden-dataset-registry:'
                    || :goldenDatasetId::TEXT || ':' || :actorId || ':'
                    || :idempotencyKeyHash,
                    769
                ))
                """)
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("actorId", command.actorId())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .fetch().rowsUpdated().then();
    }

    private record Receipt(
        UUID resourceId,
        String requestHash,
        JsonNode response
    ) {
    }

    private record LockedDataset(
        String evaluatorCode,
        String status,
        long aggregateRevision,
        int participantCount
    ) {
    }

    private Mono<Receipt> findReceipt(FreezeRegistry command) {
        return database.sql("""
                SELECT resource_id, request_hash, response_json
                  FROM push_evaluator_quality_command_receipts
                 WHERE project_id = :projectId
                   AND actor_id = :actorId
                   AND command_type = 'GOLDEN_DATASET_REGISTRY_FREEZE'
                   AND idempotency_key_hash = :idempotencyKeyHash
                """)
            .bind("projectId", command.projectId())
            .bind("actorId", command.actorId())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .map((row, ignored) -> new Receipt(
                required(row, "resource_id", UUID.class),
                required(row, "request_hash", String.class),
                json.read(row.get("response_json"), "response_json")
            )).one();
    }

    private Mono<FrozenRegistry> replayFreeze(
        FreezeRegistry command,
        Receipt receipt
    ) {
        if (!receipt.resourceId().equals(command.goldenDatasetId())
            || !receipt.requestHash().equals(command.requestFingerprint())) {
            return Mono.error(new PushQualityFailure(
                CONFLICT,
                "GOLDEN_DATASET_REGISTRY_FREEZE_IDEMPOTENCY_KEY_REUSED"
            ));
        }
        JsonNode value = receipt.response();
        return Mono.just(new FrozenRegistry(
            UUID.fromString(value.path("goldenDatasetId").asText()),
            UUID.fromString(value.path("projectId").asText()),
            value.path("evaluatorCode").asText(),
            value.path("status").asText(),
            value.path("participantCount").asInt(),
            value.path("registryHash").asText(),
            value.path("authorityModel").asText("HUMAN_INDEPENDENT"),
            value.path("authorityManifestHash").isMissingNode()
                || value.path("authorityManifestHash").isNull()
                ? null : value.path("authorityManifestHash").asText(),
            Instant.parse(value.path("sourceCutoffAt").asText()),
            value.path("aggregateRevision").asLong(),
            Instant.parse(value.path("updatedAt").asText()), true
        ));
    }

    private Mono<FrozenRegistry> freezeRegistryOnce(FreezeRegistry command) {
        return lockDataset(command)
            .filter(value -> "DRAFT".equals(value.status())
                && value.aggregateRevision() == command.expectedRevision()
                && value.participantCount() == 0)
            .flatMap(locked -> Flux.fromIterable(command.participants())
                .concatMap(participant -> insertParticipant(
                    command, locked.evaluatorCode(), participant
                ))
                .reduce(0L, Long::sum)
                .filter(inserted -> inserted == 5)
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                    CONFLICT, "GOLDEN_DATASET_PARTICIPANT_ROSTER_CONFLICT"
                )))
                .then(registryExecutionOutputHash(command))
                .flatMap(outputHash -> effectiveRegistry(
                    command, outputHash
                ))
                .flatMap(effective -> updateFrozenRegistry(effective)
                    .flatMap(result -> insertEvent(effective, result)
                        .then(insertReceipt(command, result))
                        .thenReturn(result)))
            );
    }

    private Mono<String> registryExecutionOutputHash(
        FreezeRegistry command
    ) {
        return database.sql("""
                WITH values AS (
                    SELECT dataset.authority_model,
                           encode(digest(convert_to(
                               CAST(:registrySnapshot AS JSONB)::TEXT,
                               'UTF8'
                           ), 'sha256'), 'hex') AS registry_hash,
                           CASE WHEN dataset.authority_model = 'AI_OPERATED'
                               THEN encode(digest(convert_to(
                                   push_quality_golden_ai_authority_manifest_v771(
                                       dataset.id
                                   )::TEXT, 'UTF8'
                               ), 'sha256'), 'hex')
                               ELSE NULL END AS authority_hash
                      FROM push_quality_golden_datasets dataset
                     WHERE dataset.id = :goldenDatasetId
                       AND dataset.project_id = :projectId
                )
                SELECT registry_hash AS value
                  FROM values
                 WHERE authority_model <> 'AI_OPERATED'
                    OR CAST(:registrySnapshot AS JSONB)
                           ->> 'authorityModel' = 'AI_OPERATED'
                   AND CAST(:registrySnapshot AS JSONB)
                           ->> 'authorityManifestHash' = authority_hash
                """)
            .bind("registrySnapshot", json.write(
                command.registrySnapshot(), "registrySnapshot"
            ))
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .map((row, ignored) -> required(row, "value", String.class))
            .one()
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_DATASET_AI_REGISTRY_SNAPSHOT_INVALID"
            )));
    }

    private Mono<LockedDataset> lockDataset(FreezeRegistry command) {
        return database.sql("""
                SELECT dataset.evaluator_code, dataset.status,
                       dataset.aggregate_revision,
                       (SELECT count(*)::INTEGER
                          FROM push_quality_golden_dataset_participants member
                         WHERE member.golden_dataset_id = dataset.id
                           AND member.project_id = dataset.project_id
                           AND member.revoked_at IS NULL) AS participant_count
                  FROM push_quality_golden_datasets dataset
                 WHERE dataset.id = :goldenDatasetId
                   AND dataset.project_id = :projectId
                 FOR UPDATE
                """)
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .map((row, ignored) -> new LockedDataset(
                required(row, "evaluator_code", String.class),
                required(row, "status", String.class),
                required(row, "aggregate_revision", Long.class),
                number(row, "participant_count")
            )).one();
    }

    private Mono<Long> insertParticipant(
        FreezeRegistry command,
        String evaluatorCode,
        ParticipantAssignment participant
    ) {
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                INSERT INTO push_quality_golden_dataset_participants (
                    id, golden_dataset_id, project_id, evaluator_code,
                    membership_id, participant_user_id, participant_role,
                    assigned_by, assignment_reason, assigned_at,
                    principal_type, ai_principal_grant_id
                )
                SELECT :id, :goldenDatasetId, :projectId, :evaluatorCode,
                       membership.id, :participantUserId, :participantRole,
                       :assignedBy, :assignmentReason, :assignedAt,
                       'HUMAN', NULL::UUID
                  FROM project_memberships membership
                 WHERE membership.project_id = :projectId
                   AND membership.user_id = :participantUserId
                   AND membership.revoked_at IS NULL
                   AND :principalType = 'HUMAN'
                   AND (:membershipId::UUID IS NULL
                        OR membership.id = :membershipId)
                UNION ALL
                SELECT :id, :goldenDatasetId, :projectId, :evaluatorCode,
                       NULL::UUID, :participantUserId, :participantRole,
                       :assignedBy, :assignmentReason, :assignedAt,
                       'AI_AGENT', principal_grant.id
                  FROM push_quality_golden_ai_principal_grants principal_grant
                 WHERE principal_grant.id = :aiPrincipalGrantId
                   AND principal_grant.project_id = :projectId
                   AND principal_grant.principal_user_id = :participantUserId
                   AND principal_grant.workflow_role = :participantRole
                   AND principal_grant.revoked_at IS NULL
                   AND :principalType = 'AI_AGENT'
                """)
            .bind("id", participant.id())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", evaluatorCode)
            .bind("participantUserId", participant.userId())
            .bind("participantRole", participant.role())
            .bind("principalType", participant.principalType())
            .bind("assignedBy", command.actorUserId())
            .bind("assignmentReason", participant.assignmentReason())
            .bind("assignedAt", at(command.occurredAt()));
        statement = participant.membershipId() == null
            ? statement.bindNull("membershipId", UUID.class)
            : statement.bind("membershipId", participant.membershipId());
        statement = participant.aiPrincipalGrantId() == null
            ? statement.bindNull("aiPrincipalGrantId", UUID.class)
            : statement.bind(
                "aiPrincipalGrantId", participant.aiPrincipalGrantId()
            );
        return statement.fetch().rowsUpdated();
    }

    private Mono<FrozenRegistry> updateFrozenRegistry(FreezeRegistry command) {
        return database.sql("""
                UPDATE push_quality_golden_datasets
                   SET status = 'REGISTRY_FROZEN',
                       registry_snapshot = CAST(:registrySnapshot AS JSONB),
                       registry_hash = encode(digest(convert_to(
                           CAST(:registrySnapshot AS JSONB)::TEXT,
                           'UTF8'
                       ), 'sha256'), 'hex'),
                       authority_manifest = CASE
                           WHEN authority_model = 'AI_OPERATED' THEN
                               push_quality_golden_ai_authority_manifest_v771(id)
                           ELSE authority_manifest
                       END,
                       authority_manifest_hash = CASE
                           WHEN authority_model = 'AI_OPERATED' THEN
                               encode(digest(convert_to(
                                   push_quality_golden_ai_authority_manifest_v771(id)::TEXT,
                                   'UTF8'
                               ), 'sha256'), 'hex')
                           ELSE authority_manifest_hash
                       END,
                       source_cutoff_at = :sourceCutoffAt,
                       aggregate_revision = aggregate_revision + 1,
                       updated_by = :actorId,
                       updated_at = :updatedAt
                 WHERE id = :goldenDatasetId
                   AND project_id = :projectId
                   AND status = 'DRAFT'
                   AND aggregate_revision = :expectedRevision
             RETURNING id, project_id, evaluator_code, status,
                       (SELECT count(*)::INTEGER
                          FROM push_quality_golden_dataset_participants member
                         WHERE member.golden_dataset_id =
                               push_quality_golden_datasets.id
                           AND member.project_id =
                               push_quality_golden_datasets.project_id
                           AND member.revoked_at IS NULL) AS participant_count,
                       registry_hash, authority_model,
                       authority_manifest_hash, source_cutoff_at,
                       aggregate_revision,
                       updated_at
                """)
            .bind("registrySnapshot",
                json.write(command.registrySnapshot(), "registrySnapshot"))
            .bind("sourceCutoffAt", at(command.occurredAt()))
            .bind("actorId", command.actorId())
            .bind("updatedAt", at(command.occurredAt()))
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("expectedRevision", command.expectedRevision())
            .map((row, ignored) -> frozenRegistry(row, false))
            .one();
    }

    private Mono<Void> insertEvent(
        FreezeRegistry command,
        FrozenRegistry result
    ) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("schemaVersion",
            "push-quality-golden-dataset-event-v1");
        snapshot.put("eventType", "GOLDEN_DATASET_REGISTRY_FROZEN");
        snapshot.put("goldenDatasetId", result.goldenDatasetId());
        snapshot.put("evaluatorCode", result.evaluatorCode());
        snapshot.put("registryHash", result.registryHash());
        snapshot.put("sourceCutoffAt", result.sourceCutoffAt());
        snapshot.put("participantCount", result.participantCount());
        snapshot.put("requestFingerprint", command.requestFingerprint());
        snapshot.put("idempotencyKeyHash", command.idempotencyKeyHash());
        return database.sql("""
                INSERT INTO push_quality_golden_dataset_events (
                    id, golden_dataset_id, project_id, evaluator_code,
                    aggregate_revision, event_type, from_status, to_status,
                    event_snapshot, event_hash, actor_id,
                    correlation_id, occurred_at
                ) VALUES (
                    :id, :goldenDatasetId, :projectId, :evaluatorCode,
                    :aggregateRevision, 'GOLDEN_DATASET_REGISTRY_FROZEN',
                    'DRAFT', 'REGISTRY_FROZEN',
                    CAST(:eventSnapshot AS JSONB),
                    encode(digest(convert_to(
                        CAST(:eventSnapshot AS JSONB)::TEXT, 'UTF8'
                    ), 'sha256'), 'hex'),
                    :actorId, :correlationId, :occurredAt
                )
                """)
            .bind("id", command.eventId())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", result.evaluatorCode())
            .bind("aggregateRevision", result.aggregateRevision())
            .bind("eventSnapshot", json.write(snapshot, "eventSnapshot"))
            .bind("actorId", command.actorId())
            .bind("correlationId", command.correlationId())
            .bind("occurredAt", at(command.occurredAt()))
            .fetch().rowsUpdated()
            .filter(updated -> updated == 1)
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "Golden dataset registry event was not recorded"
            )))
            .then();
    }

    private Mono<Void> insertReceipt(
        FreezeRegistry command,
        FrozenRegistry result
    ) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("goldenDatasetId", result.goldenDatasetId());
        response.put("projectId", result.projectId());
        response.put("evaluatorCode", result.evaluatorCode());
        response.put("status", result.status());
        response.put("participantCount", result.participantCount());
        response.put("registryHash", result.registryHash());
        response.put("authorityModel", result.authorityModel());
        response.put("authorityManifestHash",
            result.authorityManifestHash());
        response.put("sourceCutoffAt", result.sourceCutoffAt().toString());
        response.put("aggregateRevision", result.aggregateRevision());
        response.put("updatedAt", result.updatedAt().toString());
        return database.sql("""
                INSERT INTO push_evaluator_quality_command_receipts (
                    id, project_id, actor_id, command_type,
                    idempotency_key_hash, request_hash, resource_id,
                    response_json, correlation_id, created_at
                ) VALUES (
                    :id, :projectId, :actorId,
                    'GOLDEN_DATASET_REGISTRY_FREEZE',
                    :idempotencyKeyHash, :requestHash, :resourceId,
                    CAST(:responseJson AS JSONB), :correlationId, :createdAt
                )
                """)
            .bind("id", UUID.randomUUID())
            .bind("projectId", command.projectId())
            .bind("actorId", command.actorId())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .bind("requestHash", command.requestFingerprint())
            .bind("resourceId", command.goldenDatasetId())
            .bind("responseJson", json.write(response, "registryReceipt"))
            .bind("correlationId", command.correlationId())
            .bind("createdAt", at(command.occurredAt()))
            .fetch().rowsUpdated().then();
    }

    private record EffectiveActor(String actorId, UUID actorUserId) {
    }

    private Mono<String> jsonHash(JsonNode value, String field) {
        return database.sql("""
                SELECT encode(digest(convert_to(
                           CAST(:value AS JSONB)::TEXT, 'UTF8'
                       ), 'sha256'), 'hex') AS value
                """)
            .bind("value", json.write(value, field))
            .map((row, ignored) -> required(row, "value", String.class))
            .one();
    }

    private Mono<String> sourceManifestHash(
        UUID projectId,
        UUID goldenDatasetId
    ) {
        return database.sql("""
                SELECT source_manifest_hash
                  FROM push_quality_golden_datasets
                 WHERE id = :goldenDatasetId
                   AND project_id = :projectId
                """)
            .bind("goldenDatasetId", goldenDatasetId)
            .bind("projectId", projectId)
            .map((row, ignored) -> required(
                row, "source_manifest_hash", String.class
            ))
            .one();
    }

    private Mono<EffectiveActor> effectiveActor(
        UUID projectId,
        UUID goldenDatasetId,
        String operation,
        UUID subjectId,
        String outputHash,
        String requestFingerprint,
        String idempotencyKeyHash,
        UUID initiatedByUserId,
        Instant occurredAt,
        PushGoldenAiExecution execution,
        String requiredRole,
        String humanActorId
    ) {
        return database.sql("""
                SELECT authority_model
                  FROM push_quality_golden_datasets
                 WHERE id = :goldenDatasetId
                   AND project_id = :projectId
                """)
            .bind("goldenDatasetId", goldenDatasetId)
            .bind("projectId", projectId)
            .map((row, ignored) -> required(
                row, "authority_model", String.class
            ))
            .one()
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_DATASET_NOT_FOUND"
            )))
            .flatMap(authority -> {
                if ("HUMAN_INDEPENDENT".equals(authority)) {
                    if (execution != null) {
                        return Mono.error(new PushQualityFailure(
                            CONFLICT,
                            "GOLDEN_DATASET_AI_EXECUTION_NOT_ALLOWED"
                        ));
                    }
                    return Mono.just(new EffectiveActor(
                        humanActorId, initiatedByUserId
                    ));
                }
                if (!"AI_OPERATED".equals(authority)) {
                    return Mono.error(new PushQualityFailure(
                        CONFLICT, "GOLDEN_DATASET_AUTHORITY_INVALID"
                    ));
                }
                if (execution == null) {
                    return Mono.error(new PushQualityFailure(
                        CONFLICT, "GOLDEN_DATASET_AI_EXECUTION_REQUIRED"
                    ));
                }
                return recordAiExecution(
                    projectId, goldenDatasetId, operation, subjectId,
                    outputHash, requestFingerprint, idempotencyKeyHash,
                    initiatedByUserId, occurredAt, execution, requiredRole
                );
            });
    }

    private Mono<EffectiveActor> recordAiExecution(
        UUID projectId,
        UUID goldenDatasetId,
        String operation,
        UUID subjectId,
        String outputHash,
        String requestFingerprint,
        String idempotencyKeyHash,
        UUID initiatedByUserId,
        Instant occurredAt,
        PushGoldenAiExecution execution,
        String requiredRole
    ) {
        return database.sql("""
                SELECT principal.id AS principal_user_id
                  FROM push_quality_golden_datasets dataset
                  JOIN push_quality_golden_ai_principal_grants grant_row
                    ON grant_row.id = :principalGrantId
                   AND grant_row.project_id = dataset.project_id
                   AND grant_row.workflow_role = :requiredRole
                   AND grant_row.revoked_at IS NULL
                  JOIN push_quality_golden_dataset_participants participant
                    ON participant.golden_dataset_id = dataset.id
                   AND participant.project_id = dataset.project_id
                   AND participant.evaluator_code = dataset.evaluator_code
                   AND participant.participant_user_id =
                       grant_row.principal_user_id
                   AND participant.participant_role = grant_row.workflow_role
                   AND participant.principal_type = 'AI_AGENT'
                   AND participant.ai_principal_grant_id = grant_row.id
                   AND participant.revoked_at IS NULL
                  JOIN iam_users principal
                    ON principal.id = grant_row.principal_user_id
                   AND principal.account_type = 'SERVICE'
                   AND principal.identity_source = 'SERVICE'
                   AND principal.status = 'ACTIVE'
                   AND NOT principal.interactive_login_allowed
                 WHERE dataset.id = :goldenDatasetId
                   AND dataset.project_id = :projectId
                   AND dataset.authority_model = 'AI_OPERATED'
                   AND push_quality_golden_record_ai_execution_v771(
                       :receiptId, dataset.id, dataset.project_id,
                       dataset.evaluator_code, grant_row.id, :operation,
                       :subjectId, :inputHash, :outputHash, :traceId,
                       :attestationStrength, :initiatedByUserId,
                       :requestFingerprint, :idempotencyKeyHash,
                       :occurredAt
                   ) = :receiptId
                """)
            .bind("principalGrantId", execution.principalGrantId())
            .bind("requiredRole", requiredRole)
            .bind("goldenDatasetId", goldenDatasetId)
            .bind("projectId", projectId)
            .bind("receiptId", execution.receiptId())
            .bind("operation", operation)
            .bind("subjectId", subjectId)
            .bind("inputHash", execution.inputHash())
            .bind("outputHash", outputHash)
            .bind("traceId", execution.traceId())
            .bind("attestationStrength", execution.attestationStrength())
            .bind("initiatedByUserId", initiatedByUserId)
            .bind("requestFingerprint", requestFingerprint)
            .bind("idempotencyKeyHash", idempotencyKeyHash)
            .bind("occurredAt", at(occurredAt))
            .map((row, ignored) -> {
                UUID principal = required(
                    row, "principal_user_id", UUID.class
                );
                return new EffectiveActor(principal.toString(), principal);
            })
            .one()
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_DATASET_AI_PRINCIPAL_GRANT_INVALID"
            )));
    }

    private Mono<ImportCorpus> effectiveImport(
        ImportCorpus command,
        String operation,
        UUID subjectId,
        String outputHash,
        String role
    ) {
        return effectiveActor(
            command.projectId(), command.goldenDatasetId(), operation,
            subjectId, outputHash, command.requestFingerprint(),
            command.idempotencyKeyHash(), command.actorUserId(),
            command.importedAt(), command.aiExecution(), role,
            command.actorId()
        ).map(actor -> new ImportCorpus(
            command.id(), command.eventId(), command.goldenDatasetId(),
            command.projectId(), command.evaluatorCode(),
            command.expectedRevision(), command.artifactName(),
            command.artifactSha256(), command.artifactSizeBytes(),
            command.artifactLocator(), command.sourceCreatedAt(),
            command.importManifest(), command.requestFingerprint(),
            command.idempotencyKeyHash(), actor.actorId(),
            actor.actorUserId(), command.correlationId(),
            command.importedAt(), command.items(), command.nearMatches(),
            command.aiExecution()
        ));
    }

    private Mono<FreezeRegistry> effectiveRegistry(
        FreezeRegistry command,
        String outputHash
    ) {
        return effectiveActor(
            command.projectId(), command.goldenDatasetId(),
            "FREEZE_REGISTRY", command.goldenDatasetId(), outputHash,
            command.requestFingerprint(), command.idempotencyKeyHash(),
            command.actorUserId(), command.occurredAt(),
            command.aiExecution(), "CURATOR", command.actorId()
        ).map(actor -> new FreezeRegistry(
            command.eventId(), command.projectId(),
            command.goldenDatasetId(), command.expectedRevision(),
            command.participants(), command.registrySnapshot(),
            command.requestFingerprint(), command.idempotencyKeyHash(),
            actor.actorId(), actor.actorUserId(), command.correlationId(),
            command.occurredAt(), command.aiExecution()
        ));
    }

    private Mono<ReviewOverlap> effectiveReview(
        ReviewOverlap command,
        String operation,
        UUID subjectId,
        String outputHash,
        String role
    ) {
        return effectiveActor(
            command.projectId(), command.goldenDatasetId(), operation,
            subjectId, outputHash, command.requestFingerprint(),
            command.idempotencyKeyHash(), command.actorUserId(),
            command.reviewedAt(), command.aiExecution(), role,
            command.actorId()
        ).map(actor -> new ReviewOverlap(
            command.reviewId(), command.eventId(), command.projectId(),
            command.goldenDatasetId(), command.candidateId(),
            command.expectedCandidateRevision(), command.decision(),
            command.rationale(), command.reviewSnapshot(),
            command.requestFingerprint(), command.idempotencyKeyHash(),
            actor.actorId(), actor.actorUserId(), command.correlationId(),
            command.reviewedAt(), command.aiExecution()
        ));
    }

    private Mono<AttestCorpus> effectiveAttestation(
        AttestCorpus command,
        String operation,
        UUID subjectId,
        String outputHash,
        String role
    ) {
        return effectiveActor(
            command.projectId(), command.goldenDatasetId(), operation,
            subjectId, outputHash, command.requestFingerprint(),
            command.idempotencyKeyHash(), command.actorUserId(),
            command.occurredAt(), command.aiExecution(), role,
            command.actorId()
        ).map(actor -> new AttestCorpus(
            command.id(), command.eventId(), command.projectId(),
            command.goldenDatasetId(), command.expectedRevision(),
            command.targetStatus(), command.reasonCode(),
            command.rationale(), command.evidence(),
            command.requestFingerprint(), command.idempotencyKeyHash(),
            actor.actorId(), actor.actorUserId(), command.correlationId(),
            command.occurredAt(), command.aiExecution()
        ));
    }

    private Mono<FreezeCorpus> effectiveFreeze(
        FreezeCorpus command,
        String operation,
        UUID subjectId,
        String outputHash,
        String role
    ) {
        return effectiveActor(
            command.projectId(), command.goldenDatasetId(), operation,
            subjectId, outputHash, command.requestFingerprint(),
            command.idempotencyKeyHash(), command.actorUserId(),
            command.occurredAt(), command.aiExecution(), role,
            command.actorId()
        ).map(actor -> new FreezeCorpus(
            command.eventId(), command.projectId(),
            command.goldenDatasetId(), command.expectedRevision(),
            command.requestFingerprint(), command.idempotencyKeyHash(),
            actor.actorId(), actor.actorUserId(), command.correlationId(),
            command.occurredAt(), command.aiExecution()
        ));
    }

    private static FrozenRegistry frozenRegistry(Row row, boolean replay) {
        return new FrozenRegistry(
            required(row, "id", UUID.class),
            required(row, "project_id", UUID.class),
            required(row, "evaluator_code", String.class),
            required(row, "status", String.class),
            number(row, "participant_count"),
            required(row, "registry_hash", String.class),
            required(row, "authority_model", String.class),
            row.get("authority_manifest_hash", String.class),
            instant(row, "source_cutoff_at"),
            required(row, "aggregate_revision", Long.class),
            instant(row, "updated_at"), replay
        );
    }

    private static DatasetSummary summary(Row row) {
        return new DatasetSummary(
            required(row, "id", UUID.class),
            required(row, "program_id", UUID.class),
            required(row, "evaluator_plan_id", UUID.class),
            required(row, "project_id", UUID.class),
            required(row, "evaluator_code", String.class),
            required(row, "anchor_evaluator_version_id", UUID.class),
            number(row, "anchor_evaluator_version_number"),
            required(row, "oracle_contract_hash", String.class),
            required(row, "compatibility_policy_hash", String.class),
            required(row, "authority_model", String.class),
            row.get("authority_manifest_hash", String.class),
            required(row, "status", String.class),
            nullableInstant(row, "source_cutoff_at"),
            number(row, "participant_count"),
            number(row, "source_item_count"),
            number(row, "current_wave_number"),
            number(row, "required_target"),
            number(row, "maximum_target"),
            number(row, "labeled_count"),
            required(row, "overlap_status", String.class),
            number(row, "pending_overlap_count"),
            row.get("readiness_hash", String.class),
            required(row, "contamination_status", String.class),
            row.get("materialized_dataset_id", UUID.class),
            row.get("materialized_revision_id", UUID.class),
            row.get("published_dataset_id", UUID.class),
            row.get("published_revision_id", UUID.class),
            row.get("published_release_hash", String.class),
            required(row, "aggregate_revision", Long.class),
            instant(row, "updated_at")
        );
    }

    private static Progress progress(Row row) {
        int total = number(row, "total");
        int published = number(row, "published");
        int ready = number(row, "ready");
        int blocked = number(row, "blocked");
        int inProgress = number(row, "in_progress");
        int sourceItems = number(row, "source_items");
        int requiredSourceItems = number(row, "required_source_items");
        int annotationUnits = number(row, "annotation_units");
        int reviewVotes = number(row, "review_votes");
        int oracleItems = number(row, "oracle_items");
        int readinessDatasets = number(row, "readiness_datasets");
        int releaseCandidates = number(row, "release_candidates");
        int completedControls = number(row, "completed_controls");
        int failedControls = number(row, "failed_controls");
        int publishedRevisions = number(row, "published_revisions");
        String stage = required(row, "stage", String.class);
        int stageCompleted = number(row, "stage_completed");
        int stageRequired = number(row, "stage_required");
        return new Progress(
            required(row, "project_id", UUID.class),
            required(row, "program_id", UUID.class),
            published, ready, blocked, inProgress, total,
            Boolean.TRUE.equals(row.get("all_published", Boolean.class)),
            stage, required(row, "run_status", String.class),
            stageCompleted, stageRequired, sourceItems, requiredSourceItems,
            annotationUnits, reviewVotes, oracleItems, readinessDatasets,
            releaseCandidates, completedControls, failedControls,
            publishedRevisions, row.get("run_evaluator_code", String.class),
            instant(row, "run_started_at"), instant(row, "run_updated_at"),
            Boolean.TRUE.equals(row.get("activity_fresh", Boolean.class)),
            900, row.get("run_failure_code", String.class)
        );
    }

    private static DatasetOverlapCandidate datasetOverlapCandidate(Row row) {
        return new DatasetOverlapCandidate(
            required(row, "id", UUID.class),
            required(row, "golden_dataset_id", UUID.class),
            required(row, "project_id", UUID.class),
            required(row, "evaluator_code", String.class),
            required(row, "source_item_id", UUID.class),
            number(row, "ordinal"),
            required(row, "source_key", String.class),
            required(row, "match_kind", String.class),
            required(row, "candidate_scope", String.class),
            required(row, "candidate_key", String.class),
            required(row, "candidate_hash", String.class),
            required(row, "similarity", java.math.BigDecimal.class)
                .doubleValue(),
            required(row, "status", String.class),
            required(row, "aggregate_revision", Long.class),
            instant(row, "created_at")
        );
    }

    private static int number(Row row, String column) {
        Number value = row.get(column, Number.class);
        if (value == null) {
            throw new IllegalStateException(column + " is required");
        }
        return value.intValue();
    }

    private static Instant instant(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class);
        if (value == null) {
            throw new IllegalStateException(column + " is required");
        }
        return value.toInstant();
    }

    private static Instant nullableInstant(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static OffsetDateTime at(Instant value) {
        return OffsetDateTime.ofInstant(value, ZoneOffset.UTC);
    }

    private static <T> T required(Row row, String column, Class<T> type) {
        T value = row.get(column, type);
        if (value == null) {
            throw new IllegalStateException(column + " is required");
        }
        return value;
    }
}
