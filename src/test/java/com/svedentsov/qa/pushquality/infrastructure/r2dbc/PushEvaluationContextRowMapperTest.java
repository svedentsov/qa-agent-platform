package com.svedentsov.qa.pushquality.infrastructure.r2dbc;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application
        .PushEvaluatorProfilePublicationCompiler;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .PublishedProfile;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunType;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PushEvaluationContextRowMapperTest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper()
            .findAndRegisterModules();

    private final PushEvaluationContextRowMapper mapper;

    PushEvaluationContextRowMapperTest() {
        PushR2dbcJsonCodec json = new PushR2dbcJsonCodec(OBJECT_MAPPER);
        mapper = new PushEvaluationContextRowMapper(
                OBJECT_MAPPER,
                new PushR2dbcRowReaders(json)
        );
    }

    @Test
    void mapsCorrectionProviderAndSemanticSnapshots() throws Exception {
        UUID runId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID rootRunId = UUID.randomUUID();
        UUID parentRunId = UUID.randomUUID();
        UUID rowEvaluationId = UUID.randomUUID();
        UUID semanticApprovalId = UUID.randomUUID();
        Instant startedAt = Instant.parse("2026-08-02T01:02:03Z");
        Instant retentionDeadline = Instant.parse(
                "2026-08-09T01:02:03Z"
        );
        Map<String, Object> values = requiredValues(
                runId,
                projectId,
                rootRunId,
                RunType.ROW_CORRECTION
        );
        values.put("parent_run_id", parentRunId);
        values.put("platform_profile", Json.of("""
                {"providerLimitProfile": {
                  "providerFamily": "fcm",
                  "profileVersion": "fcm-v2",
                  "titleGraphemeHardMax": 65,
                  "payloadFixedUtf8Bytes": 12
                }}
                """));
        values.put(
                "rules_json",
                Json.of("{\"duplicateRecipientPolicy\":\"ALLOW_MULTIPLE\"}")
        );
        values.put("started_at", OffsetDateTime.parse(startedAt.toString()));
        values.put("selected_row_evaluation_id", rowEvaluationId);
        values.put("correction_parent_run_id", parentRunId);
        values.put("correction_source_row_id", UUID.randomUUID());
        values.put("correction_origin_row_id", UUID.randomUUID());
        values.put("selected_content_revision_id", UUID.randomUUID());
        values.put("correction_row_number", 7);
        values.put("correction_user_id_hmac", "b".repeat(64));
        values.put("correction_content_hash", "c".repeat(64));
        values.put("correction_artifact_locator", "sealed://artifact");
        values.put(
                "thresholds_json",
                Json.of("{\"semanticEvaluation\":{\"enabled\":true}}")
        );
        values.put("semantic_approval_id", semanticApprovalId);
        values.put(
                "semantic_retention_deadline",
                OffsetDateTime.parse(retentionDeadline.toString())
        );
        ProfileRuntimeSnapshot profileRuntime = profileRuntime();
        values.put("input_snapshot_json", Json.of(
                OBJECT_MAPPER.writeValueAsString(Map.of(
                        "campaignType", "PROMOTIONAL",
                        "campaignContext", "Три отправки за семь дней",
                        "locale", "ru-RU",
                        "platform", "ANDROID",
                        "semanticVersions", Map.of(
                                "promptVersion", "prompt-v4",
                                "rubricVersion", "rubric-v3",
                                "modelCapabilityProfileVersion", "cap-v2",
                                "modelFingerprint", "d".repeat(64)
                        ),
                        "profileRuntime", profileRuntime
                ))
        ));
        values.put("campaign_context", "Три отправки за семь дней");

        var result = mapper.map(row(values));

        assertThat(result.runId()).isEqualTo(runId);
        assertThat(result.projectId()).isEqualTo(projectId);
        assertThat(result.rootRunId()).isEqualTo(rootRunId);
        assertThat(result.parentRunId()).isEqualTo(parentRunId);
        assertThat(result.runType()).isEqualTo(RunType.ROW_CORRECTION);
        assertThat(result.columnMapping().selectedHeaders())
                .containsExactly("user_id", "title", "description");
        assertThat(result.providerLimits().providerFamily()).isEqualTo("FCM");
        assertThat(result.providerLimits().profileVersion()).isEqualTo("fcm-v2");
        assertThat(result.providerLimits().titleGraphemeHardMax())
                .isEqualTo(65);
        assertThat(result.providerLimits().payloadFixedUtf8Bytes())
                .isEqualTo(12);
        assertThat(result.duplicateRecipientHardGate()).isFalse();
        assertThat(result.startedAt()).isEqualTo(startedAt);
        assertThat(result.selectedCorrection().rowEvaluationId())
                .isEqualTo(rowEvaluationId);
        assertThat(result.selectedCorrection().rowNumber()).isEqualTo(7);
        assertThat(result.batchSemantic().approvalId())
                .isEqualTo(semanticApprovalId);
        assertThat(result.batchSemantic().platformProfileVersion())
                .isEqualTo("android-v3");
        assertThat(result.batchSemantic().retentionDeadline())
                .isEqualTo(retentionDeadline);
        assertThat(result.batchSemantic().cachePolicy())
                .isEqualTo(SemanticCachePolicy.ALLOW_REUSE);
        assertThat(result.batchSemantic().profileRuntime())
                .isEqualTo(profileRuntime);
        assertThat(result.batchSemantic().campaignContext())
                .isEqualTo("Три отправки за семь дней");
        assertThat(result.batchSemantic().profileRuntime()
                .evaluatorPublication().bindings()).hasSize(1);
    }

    @Test
    void mapsUnboundedAndDisabledDefaults() {
        Map<String, Object> values = requiredValues(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                RunType.INITIAL
        );
        values.put("platform_profile", Json.of("{}"));
        values.put("rules_json", Json.of("{}"));
        values.put(
                "thresholds_json",
                Json.of("{\"semanticEvaluation\":{\"enabled\":false}}")
        );

        var result = mapper.map(row(values));

        assertThat(result.providerLimits().providerFamily())
                .isEqualTo("UNSPECIFIED");
        assertThat(result.duplicateRecipientHardGate()).isTrue();
        assertThat(result.selectedCorrection()).isNull();
        assertThat(result.batchSemantic()).isNull();
    }

    @Test
    void rejectsAnInvalidPersistedColumnMappingAtItsOwnerBoundary() {
        Map<String, Object> values = requiredValues(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                RunType.INITIAL
        );
        values.put("column_mapping_json", Json.of("[]"));

        assertThatThrownBy(() -> mapper.map(row(values)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Stored column mapping is invalid");
    }

    private static Map<String, Object> requiredValues(
            UUID runId,
            UUID projectId,
            UUID rootRunId,
            RunType runType
    ) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("id", runId);
        values.put("project_id", projectId);
        values.put("root_run_id", rootRunId);
        values.put("parent_run_id", null);
        values.put("run_type", runType.name());
        values.put("owner_id", "owner-42");
        values.put("column_mapping_json", Json.of("""
                {
                  "userId": "user_id",
                  "title": "title",
                  "description": "description"
                }
                """));
        values.put("total_rows", 21);
        values.put("profile_version", 3);
        values.put("config_fingerprint", "a".repeat(64));
        values.put("platform_profile", Json.of("{}"));
        values.put("rules_json", Json.of("{}"));
        values.put(
                "thresholds_json",
                Json.of("{\"semanticEvaluation\":{\"enabled\":false}}")
        );
        values.put(
                "started_at",
                OffsetDateTime.parse("2026-08-02T01:02:03Z")
        );
        return values;
    }

    private static ProfileRuntimeSnapshot profileRuntime() {
        UUID profileId = UUID.fromString(
                "72000000-0000-0000-0000-000000000001"
        );
        UUID familyId = UUID.fromString(
                "72000000-0000-0000-0000-000000000002"
        );
        PublishedProfile source = new PublishedProfile(
                profileId,
                UUID.fromString("72000000-0000-0000-0000-000000000003"),
                familyId,
                3,
                "PUBLISHED",
                "push-evaluation-profile-v1",
                "9".repeat(64),
                "DECISION",
                true,
                null
        );
        var publication = new PushEvaluatorProfilePublicationCompiler()
                .compileBindings(
                        source.projectId(),
                        profileId,
                        3,
                        List.of(new com.svedentsov.qa.pushquality.domain
                                .PushEvaluatorProfileContracts.EvaluatorBinding(
                                "TOV_TITLE_LENGTH",
                                "TONE_OF_VOICE",
                                com.svedentsov.qa.pushquality.domain
                                        .PushSemanticRubricContracts.SemanticTaskType
                                        .CONFIGURABLE_EVALUATOR_EXECUTE,
                                UUID.fromString(
                                        "10000000-0000-0000-0000-000000000001"
                                ),
                                1,
                                "a".repeat(64)
                        )),
                        com.svedentsov.qa.pushquality.domain
                                .PushEvaluatorProfileContracts
                                .RuntimeConfiguration.from(source),
                        Instant.parse("2026-08-02T01:02:03Z")
                );
        return new ProfileRuntimeSnapshot(
                "push-profile-run-lineage-v1",
                profileId,
                familyId,
                3,
                "push-evaluation-profile-v2",
                "9".repeat(64),
                "DECISION",
                "ADVISORY",
                Instant.parse("2026-08-02T01:02:03Z"),
                null,
                publication
        );
    }

    private static Row row(Map<String, Object> values) {
        Row row = mock(Row.class);
        when(row.get(anyString())).thenAnswer(invocation ->
                values.get(invocation.getArgument(0, String.class)));
        when(row.get(anyString(), eq(UUID.class))).thenAnswer(invocation ->
                values.get(invocation.getArgument(0, String.class)));
        return row;
    }
}
