package com.svedentsov.qa.pushquality.infrastructure.r2dbc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts.SelectedCorrection;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.InputSchemaSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunType;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts.BatchSemanticContext;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts.EvaluationContext;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.SemanticVersionSnapshot;
import io.r2dbc.spi.Row;

import java.util.Objects;
import java.util.UUID;


/**
 * Maps the complete immutable context required by an evaluation stage.
 */
public final class PushEvaluationContextRowMapper {

    private final ObjectMapper objectMapper;
    private final PushR2dbcRowReaders rows;

    public PushEvaluationContextRowMapper(
        ObjectMapper objectMapper,
        PushR2dbcRowReaders rows
    ) {
        this.objectMapper = Objects.requireNonNull(
            objectMapper,
            "objectMapper"
        );
        this.rows = Objects.requireNonNull(rows, "rows");
    }

    public EvaluationContext map(Row row) {
        PushR2dbcRowReader values = rows.read(row);
        return new EvaluationContext(
            values.requiredUuid("id"),
            values.requiredUuid("project_id"),
            values.requiredUuid("root_run_id"),
            values.nullableUuid("parent_run_id"),
            values.requiredEnum("run_type", RunType.class, "run type"),
            values.requiredText("owner_id", "owner id"),
            inputSchema(values),
            values.requiredInt("total_rows"),
            values.requiredInt("profile_version"),
            values.requiredText(
                "config_fingerprint",
                "config fingerprint"
            ),
            values.requiredInstant("started_at"),
            selectedCorrection(values),
            batchSemanticContext(values)
        );
    }

    private InputSchemaSnapshot inputSchema(PushR2dbcRowReader values) {
        try {
            return objectMapper.treeToValue(
                values.requiredJson(
                    "column_mapping_json",
                    "input schema"
                ),
                InputSchemaSnapshot.class
            );
        } catch (Exception error) {
            throw new IllegalStateException(
                "Stored input schema is invalid",
                error
            );
        }
    }

    private BatchSemanticContext batchSemanticContext(
        PushR2dbcRowReader values
    ) {
        JsonNode thresholds = values.requiredJson(
            "thresholds_json",
            "evaluation thresholds"
        );
        if (!thresholds.path("semanticEvaluation")
            .path("enabled")
            .asBoolean(true)) {
            return null;
        }
        UUID approvalId = values.nullableUuid("semantic_approval_id");
        var retentionDeadline = values.nullableInstant(
            "semantic_retention_deadline"
        );
        if (approvalId == null || retentionDeadline == null) {
            return null;
        }
        JsonNode snapshot = values.requiredJson(
            "input_snapshot_json",
            "evaluation input snapshot"
        );
        JsonNode versions = snapshot.path("semanticVersions");
        return new BatchSemanticContext(
            approvalId,
            retentionDeadline,
            SemanticCachePolicy.ALLOW_REUSE,
            new SemanticVersionSnapshot(
                nullableJsonText(versions, "promptVersion"),
                nullableJsonText(versions, "rubricVersion"),
                nullableJsonText(
                    versions,
                    "modelCapabilityProfileVersion"
                ),
                nullableJsonText(versions, "modelFingerprint")
            ),
            profileRuntime(snapshot),
            values.optionalText("campaign_context")
        );
    }

    private ProfileRuntimeSnapshot profileRuntime(JsonNode snapshot) {
        JsonNode value = snapshot.path("profileRuntime");
        if (value.isMissingNode() || value.isNull()) {
            return null;
        }
        try {
            return objectMapper.treeToValue(
                value,
                ProfileRuntimeSnapshot.class
            );
        } catch (Exception error) {
            throw new IllegalStateException(
                "Stored Push profile runtime lineage is invalid",
                error
            );
        }
    }

    private SelectedCorrection selectedCorrection(
        PushR2dbcRowReader values
    ) {
        UUID rowEvaluationId = values.nullableUuid(
            "selected_row_evaluation_id"
        );
        if (rowEvaluationId == null) {
            return null;
        }
        return new SelectedCorrection(
            values.requiredUuid("correction_parent_run_id"),
            values.requiredUuid("correction_source_row_id"),
            values.requiredUuid("correction_origin_row_id"),
            rowEvaluationId,
            values.requiredUuid("selected_content_revision_id"),
            values.requiredInt("correction_row_number"),
            values.requiredText(
                "correction_user_id_hmac",
                "correction user id hmac"
            ),
            values.requiredText(
                "correction_content_hash",
                "correction content hash"
            ),
            values.requiredText(
                "correction_artifact_locator",
                "correction artifact locator"
            )
        );
    }

    private static String nullableJsonText(
        JsonNode source,
        String field
    ) {
        JsonNode value = source.path(field);
        return value.isTextual() && !value.textValue().isBlank()
            ? value.textValue()
            : null;
    }

    private static String text(
        JsonNode node,
        String field,
        String fallback
    ) {
        String value = node.path(field).asText(null);
        return value == null || value.isBlank() ? fallback : value;
    }

    private static Integer integer(JsonNode node, String field) {
        return node.hasNonNull(field) ? node.path(field).intValue() : null;
    }

    private static int integer(
        JsonNode node,
        String field,
        int fallback
    ) {
        return node.hasNonNull(field)
            ? node.path(field).intValue()
            : fallback;
    }
}
