package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushSourceRowSummaryPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.ContentVisibility;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SourceState;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts.ContentField;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts.RowSelection;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts.StoredSourceRowSummary;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

/**
 * PostgreSQL bulk lookup for exact source-row page identities.
 */
@Repository
public class PostgresPushSourceRowSummaryRepository
    implements PushSourceRowSummaryPort {

    private static final int MAX_PAGE_SIZE = 200;

    private static final String SUMMARY_SQL = """
        WITH requested AS (
            SELECT selection.ordinal,
                   selection."rowId"::uuid AS row_id,
                   selection."rowEvaluationId"::uuid
                       AS row_evaluation_id
              FROM jsonb_to_recordset(
                       CAST(:selectionsJson AS jsonb)
                   ) AS selection(
                       ordinal integer,
                       "rowId" text,
                       "rowEvaluationId" text
                   )
        ),
        routed AS (
            SELECT requested.ordinal,
                   requested.row_id,
                   requested.row_evaluation_id,
                   route_run.project_id,
                   route_run.id AS route_run_id,
                   COALESCE(
                       route_run.root_run_id,
                       route_run.id
                   ) AS canonical_root_run_id,
                   route_run.effective_source_state
                       AS route_source_state,
                   route_row.origin_row_id,
                   route_row.user_id,
                   route_row.user_id_hmac,
                   route_row.content_hash AS route_content_hash,
                   route_row.source_state AS row_source_state,
                   route_row.content_visibility
                       AS row_content_visibility
              FROM requested
              JOIN push_quality_product_runs_v1 route_run
                ON route_run.project_id = :projectId
               AND route_run.id = :runId
              JOIN push_evaluation_rows route_row
                ON route_row.project_id = route_run.project_id
               AND route_row.run_id = route_run.id
               AND route_row.id = requested.row_id
        )
        SELECT routed.ordinal,
               routed.row_id,
               evaluation.id AS row_evaluation_id,
               routed.user_id,
               routed.user_id_hmac,
               CASE
                   WHEN content.id IS NULL
                   THEN 'EXPIRED'
                   WHEN evaluation.id IS NULL THEN
                       CASE
                           WHEN routed.route_source_state
                               <> 'AVAILABLE'
                           THEN 'EXPIRED'
                           ELSE routed.row_source_state
                       END
                   WHEN source_run.source_state <> 'AVAILABLE'
                     OR (
                        source_run.status IN (
                            'COMPLETED', 'FAILED', 'CANCELLED'
                        )
                        AND (
                            source_run.source_expires_at IS NULL
                            OR source_run.source_expires_at
                                <= statement_timestamp()
                        )
                     )
                   THEN 'EXPIRED'
                   WHEN evaluation.contributes_to_batch_verdict
                   THEN routed.row_source_state
                   WHEN content.content_visibility <> 'AVAILABLE'
                     OR content.retention_deadline
                        <= statement_timestamp()
                   THEN 'EXPIRED'
                   ELSE routed.row_source_state
               END AS effective_source_state,
                CASE
                    WHEN content.id IS NULL
                    THEN 'EXPIRED'
                    WHEN evaluation.id IS NULL THEN
                        CASE
                           WHEN routed.route_source_state
                               <> 'AVAILABLE'
                           THEN 'EXPIRED'
                           ELSE routed.row_content_visibility
                       END
                    WHEN source_run.source_state <> 'AVAILABLE'
                      OR (
                         source_run.status IN (
                             'COMPLETED', 'FAILED', 'CANCELLED'
                         )
                         AND (
                             source_run.source_expires_at IS NULL
                             OR source_run.source_expires_at
                                 <= statement_timestamp()
                         )
                      )
                    THEN 'EXPIRED'
                    WHEN evaluation.contributes_to_batch_verdict
                    THEN routed.row_content_visibility
                    WHEN content.content_visibility <> 'AVAILABLE'
                      OR content.retention_deadline
                         <= statement_timestamp()
                    THEN 'EXPIRED'
                   ELSE 'AVAILABLE'
               END AS effective_content_visibility,
               content.content_hash,
               CASE
                   WHEN evaluation.id IS NULL
                     OR evaluation.contributes_to_batch_verdict
                   THEN concat(
                       'pushquality://projects/',
                       routed.project_id,
                       '/runs/',
                       COALESCE(
                           evaluation.source_run_id,
                           routed.route_run_id
                       ),
                       '/normalized/',
                       routed.origin_row_id
                   )
                   ELSE content.encrypted_artifact_locator
               END AS encrypted_artifact_locator,
               COALESCE(
                   sensitive.has_sensitive_finding,
                   FALSE
               ) AS has_sensitive_finding,
               COALESCE(sensitive.has_sensitive_title, FALSE)
                   AS has_sensitive_title,
               COALESCE(sensitive.has_sensitive_description, FALSE)
                   AS has_sensitive_description
          FROM routed
          LEFT JOIN push_row_evaluations evaluation
            ON evaluation.project_id = routed.project_id
           AND evaluation.id = routed.row_evaluation_id
           AND evaluation.root_run_id =
               routed.canonical_root_run_id
           AND evaluation.origin_row_id = routed.origin_row_id
          LEFT JOIN push_quality_product_runs_v1 source_run
            ON source_run.project_id = evaluation.project_id
           AND source_run.id = evaluation.source_run_id
          LEFT JOIN push_content_revisions content
            ON content.project_id = routed.project_id
           AND content.origin_row_id = routed.origin_row_id
           AND (
               (
                   evaluation.id IS NOT NULL
                   AND content.id = evaluation.content_revision_id
               )
               OR (
                   evaluation.id IS NULL
                   AND content.content_hash = routed.route_content_hash
               )
           )
          LEFT JOIN LATERAL (
              SELECT COALESCE(bool_or(TRUE), FALSE)
                         AS has_sensitive_finding,
                     COALESCE(bool_or(
                         evidence.item ->> 'field' = 'TITLE'
                     ), FALSE) AS has_sensitive_title,
                     COALESCE(bool_or(
                         evidence.item ->> 'field' = 'DESCRIPTION'
                     ), FALSE) AS has_sensitive_description
                FROM push_evaluation_findings finding
                LEFT JOIN LATERAL jsonb_array_elements(
                    CASE
                        WHEN jsonb_typeof(finding.evidence) = 'array'
                        THEN finding.evidence
                        ELSE '[]'::jsonb
                    END
                ) evidence(item) ON TRUE
               WHERE finding.project_id = evaluation.project_id
                 AND finding.row_evaluation_id = evaluation.id
                 AND finding.rule_code IN (
                     'PII_CONFIRMED',
                     'PII_CANDIDATE',
                     'SECRET_EXPOSED'
                 )
                 AND (
                     CAST(:dataWatermark AS timestamptz) IS NULL
                     OR finding.created_at <= CAST(
                         :dataWatermark AS timestamptz
                     )
                 )
          ) sensitive ON TRUE
         ORDER BY routed.ordinal
        """;

    private final DatabaseClient database;
    private final ObjectMapper objectMapper;

    public PostgresPushSourceRowSummaryRepository(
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
    public Mono<List<StoredSourceRowSummary>> find(
        UUID projectId,
        UUID runId,
        List<RowSelection> selections,
        Instant dataWatermark
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(runId, "runId");
        validateSelections(selections);
        if (selections.isEmpty()) {
            return Mono.just(List.of());
        }
        DatabaseClient.GenericExecuteSpec query = database.sql(SUMMARY_SQL)
            .bind("projectId", projectId)
            .bind("runId", runId)
            .bind("selectionsJson", json(selections));
        query = dataWatermark == null
            ? query.bindNull("dataWatermark", OffsetDateTime.class)
            : query.bind(
            "dataWatermark",
            dataWatermark.atOffset(ZoneOffset.UTC)
        );
        return query.map((row, metadata) -> map(projectId, row))
            .all()
            .collectList();
    }

    private StoredSourceRowSummary map(UUID projectId, Row row) {
        UUID evaluationId = row.get("row_evaluation_id", UUID.class);
        String locator = row.get(
            "encrypted_artifact_locator",
            String.class
        );
        ArtifactCoordinate artifact = locator == null
            ? null
            : artifactCoordinate(
            projectId,
            locator
        );
        boolean hasSensitive = requiredBoolean(
            row,
            "has_sensitive_finding"
        );
        EnumSet<ContentField> fields = EnumSet.noneOf(ContentField.class);
        if (requiredBoolean(row, "has_sensitive_title")) {
            fields.add(ContentField.TITLE);
        }
        if (requiredBoolean(row, "has_sensitive_description")) {
            fields.add(ContentField.DESCRIPTION);
        }
        return new StoredSourceRowSummary(
            row.get("row_id", UUID.class),
            evaluationId,
            row.get("user_id", String.class),
            row.get("user_id_hmac", String.class),
            requiredEnum(
                row,
                "effective_source_state",
                SourceState.class
            ),
            requiredEnum(
                row,
                "effective_content_visibility",
                ContentVisibility.class
            ),
            artifact == null ? null : artifact.runId(),
            artifact == null ? null : artifact.artifactId(),
            row.get("content_hash", String.class),
            hasSensitive,
            fields
        );
    }

    private String json(List<RowSelection> selections) {
        try {
            return objectMapper.writeValueAsString(selections);
        } catch (Exception error) {
            throw new IllegalStateException(
                "Could not encode Push source-row selections",
                error
            );
        }
    }

    private static void validateSelections(List<RowSelection> selections) {
        Objects.requireNonNull(selections, "selections");
        if (selections.size() > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException(
                "source-row summary page exceeds 200 rows"
            );
        }
        Set<UUID> rowIds = new HashSet<>();
        for (int index = 0; index < selections.size(); index++) {
            RowSelection selection = Objects.requireNonNull(
                selections.get(index),
                "selection"
            );
            if (selection.ordinal() != index
                || !rowIds.add(selection.rowId())) {
                throw new IllegalArgumentException(
                    "source-row summary selections are not stable"
                );
            }
        }
    }

    private static ArtifactCoordinate artifactCoordinate(
        UUID projectId,
        String locator
    ) {
        String prefix = "pushquality://projects/" + projectId + "/runs/";
        if (locator == null || !locator.startsWith(prefix)) {
            throw invalidLocator();
        }
        String coordinate = locator.substring(prefix.length());
        if (coordinate.contains("\\")) {
            throw invalidLocator();
        }
        String[] components = coordinate.split("/", -1);
        if (components.length != 3
            || !"normalized".equals(components[1])) {
            throw invalidLocator();
        }
        try {
            return new ArtifactCoordinate(
                UUID.fromString(components[0]),
                UUID.fromString(components[2])
            );
        } catch (RuntimeException error) {
            throw invalidLocator();
        }
    }

    private static IllegalStateException invalidLocator() {
        return new IllegalStateException(
            "Stored Push Quality content locator is invalid"
        );
    }

    private static boolean requiredBoolean(Row row, String column) {
        Boolean value = row.get(column, Boolean.class);
        if (value == null) {
            throw new IllegalStateException(
                "Required Push source-row boolean is missing: " + column
            );
        }
        return value;
    }

    private static <T extends Enum<T>> T requiredEnum(
        Row row,
        String column,
        Class<T> type
    ) {
        String raw = row.get(column, String.class);
        if (raw == null) {
            throw new IllegalStateException(
                "Required Push source-row enum is missing: " + column
            );
        }
        return Enum.valueOf(type, raw.toUpperCase(Locale.ROOT));
    }

    private record ArtifactCoordinate(UUID runId, UUID artifactId) {
    }
}
