package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.svedentsov.qa.pushquality.application.PushEvaluatorUsagePort;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts.UsageKind;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ConfigurableProfileForm;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.ResolvedEvaluator;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.FORM_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.PROFILE_SCHEMA_VERSION;

/**
 * One-query rebuildable usage projection over draft/publication JSON.
 */
@Repository
public class PostgresPushEvaluatorUsageRepository
    implements PushEvaluatorUsagePort {

    private final DatabaseClient database;
    private final ObjectMapper objectMapper;

    public PostgresPushEvaluatorUsageRepository(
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
    public Flux<UsageDocument> load(UUID projectId) {
        return database.sql("""
                SELECT usage_kind, profile_family_id, profile_id,
                       draft_id, profile_version, profile_name,
                       is_default, form_json, draft_revision,
                       profile_fingerprint, resolved_evaluators_json, evaluator_bindings_json
                  FROM (
                      SELECT 'ACTIVE_DRAFT' AS usage_kind,
                             draft.profile_family_id,
                             NULL::uuid AS profile_id,
                             draft.id AS draft_id,
                             NULL::integer AS profile_version,
                             family.display_name AS profile_name,
                             FALSE AS is_default,
                             draft.form_json,
                             draft.revision AS draft_revision,
                             NULL::text AS profile_fingerprint,
                             NULL::jsonb AS resolved_evaluators_json,
                             NULL::jsonb AS evaluator_bindings_json
                        FROM push_evaluation_profile_drafts draft
                        JOIN push_evaluation_profile_families family
                          ON family.project_id = draft.project_id
                         AND family.id = draft.profile_family_id
                       WHERE draft.project_id = :projectId
                         AND draft.status = 'DRAFT'
                         AND draft.form_schema_version
                             = :formSchemaVersion
                      UNION ALL
                      SELECT CASE binding.availability_status
                                 WHEN 'PUBLISHED' THEN 'PUBLISHED'
                                 ELSE 'HISTORICAL'
                             END AS usage_kind,
                             binding.profile_family_id,
                             binding.profile_id,
                             NULL::uuid AS draft_id,
                             profile.version AS profile_version,
                             profile.name AS profile_name,
                             EXISTS (
                                 SELECT 1
                                   FROM push_evaluation_profile_defaults d
                                  WHERE d.project_id = binding.project_id
                                    AND d.profile_id = binding.profile_id
                             ) AS is_default,
                             snapshot.publication_snapshot_json
                                 -> 'form' AS form_json,
                             NULL::bigint AS draft_revision,
                             snapshot.publication_snapshot_json
                                 ->> 'snapshotFingerprint' AS profile_fingerprint,
                             snapshot.publication_snapshot_json
                                 -> 'resolvedEvaluators' AS resolved_evaluators_json,
                             NULL::jsonb AS evaluator_bindings_json
                        FROM push_evaluation_profile_version_bindings binding
                        JOIN push_evaluation_profiles profile
                          ON profile.project_id = binding.project_id
                         AND profile.id = binding.profile_id
                        JOIN push_profile_publication_snapshots snapshot
                          ON snapshot.project_id = binding.project_id
                         AND snapshot.profile_id = binding.profile_id
                       WHERE binding.project_id = :projectId
                         AND binding.profile_schema_version
                             IN (
                                 'push-evaluation-profile-v1',
                                 :profileSchemaVersion
                             )
                         AND NOT EXISTS (
                             SELECT 1
                               FROM push_evaluator_profile_publications current
                              WHERE current.project_id = binding.project_id
                                AND current.profile_id = binding.profile_id
                                AND current.profile_version = profile.version
                         )
                      UNION ALL
                      SELECT CASE
                                 WHEN profile.version = publication.profile_version
                                      AND COALESCE(binding.availability_status, 'PUBLISHED') = 'PUBLISHED'
                                 THEN 'PUBLISHED'
                                 ELSE 'HISTORICAL'
                             END AS usage_kind,
                             COALESCE(
                                 (publication.runtime_configuration_json ->> 'profileFamilyId')::uuid,
                                 binding.profile_family_id
                             ) AS profile_family_id,
                             publication.profile_id,
                             NULL::uuid AS draft_id,
                             publication.profile_version AS profile_version,
                             COALESCE(profile.name, family.display_name) AS profile_name,
                             EXISTS (
                                 SELECT 1
                                   FROM push_evaluation_profile_defaults d
                                  WHERE d.project_id = publication.project_id
                                    AND d.profile_id = profile.id
                                    AND profile.version = publication.profile_version
                             ) AS is_default,
                             NULL::jsonb AS form_json,
                             NULL::bigint AS draft_revision,
                             publication.runtime_configuration_json
                                 ->> 'profileConfigFingerprint' AS profile_fingerprint,
                             NULL::jsonb AS resolved_evaluators_json,
                             publication.evaluator_bindings_json
                        FROM push_evaluator_profile_publications publication
                        LEFT JOIN LATERAL (
                            SELECT candidate.*
                              FROM push_evaluation_profiles candidate
                              LEFT JOIN push_evaluation_profile_version_bindings candidate_binding
                                ON candidate_binding.project_id = candidate.project_id
                               AND candidate_binding.profile_id = candidate.id
                             WHERE candidate.project_id = publication.project_id
                               AND (candidate.id = publication.profile_id
                                    OR candidate_binding.profile_family_id = publication.profile_id
                                       AND candidate.version = publication.profile_version)
                             ORDER BY CASE WHEN candidate.id = publication.profile_id THEN 0 ELSE 1 END
                             LIMIT 1
                        ) profile ON TRUE
                        LEFT JOIN push_evaluation_profile_version_bindings binding
                          ON binding.project_id = publication.project_id
                         AND binding.profile_id = profile.id
                        LEFT JOIN push_evaluation_profile_families family
                          ON family.project_id = publication.project_id
                         AND family.id = (publication.runtime_configuration_json ->> 'profileFamilyId')::uuid
                       WHERE publication.project_id = :projectId
                  ) usage_documents
                 ORDER BY usage_kind, profile_family_id,
                          profile_version NULLS LAST, draft_id
                 LIMIT :limit
                """)
            .bind("projectId", projectId)
            .bind("formSchemaVersion", FORM_SCHEMA_VERSION)
            .bind("profileSchemaVersion", PROFILE_SCHEMA_VERSION)
            .bind("limit", MAX_DOCUMENTS + 1)
            .map((row, metadata) -> document(row))
            .all()
            .index()
            .handle((indexed, sink) -> {
                if (indexed.getT1() >= MAX_DOCUMENTS) {
                    sink.error(new ProjectionLimitExceeded());
                } else {
                    sink.next(indexed.getT2());
                }
            });
    }

    private UsageDocument document(Row row) {
        return new UsageDocument(
            UsageKind.valueOf(required(row, "usage_kind")),
            requiredUuid(row, "profile_family_id"),
            row.get("profile_id", UUID.class),
            row.get("draft_id", UUID.class),
            integer(row.get("profile_version")),
            required(row, "profile_name"),
            Boolean.TRUE.equals(row.get("is_default", Boolean.class)),
            row.get("form_json") == null ? null : readForm(row.get("form_json")),
            longValue(row.get("draft_revision")),
            row.get("profile_fingerprint", String.class),
            readResolvedEvaluators(row.get("resolved_evaluators_json")),
            readExecutionBindings(row.get("evaluator_bindings_json"))
        );
    }

    private List<EvaluatorBinding> readExecutionBindings(Object value) {
        if (value == null) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json(value), new TypeReference<>() { });
        } catch (Exception error) {
            throw new IllegalStateException("Cannot read standalone evaluator usage lineage", error);
        }
    }

    private List<ResolvedEvaluator> readResolvedEvaluators(Object value) {
        if (value == null) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json(value), new TypeReference<>() { });
        } catch (Exception error) {
            throw new IllegalStateException("Cannot read evaluator usage publication lineage", error);
        }
    }

    private static String json(Object value) {
        return switch (value) {
            case Json postgres -> postgres.asString();
            case byte[] bytes -> new String(bytes, StandardCharsets.UTF_8);
            case String text -> text;
            case null -> throw new IllegalStateException("Evaluator usage form is missing");
            default -> value.toString();
        };
    }

    private ConfigurableProfileForm readForm(Object value) {
        try {
            return objectMapper.readValue(json(value), ConfigurableProfileForm.class);
        } catch (Exception error) {
            throw new IllegalStateException(
                "Cannot read evaluator usage form",
                error
            );
        }
    }

    private static String required(Row row, String column) {
        String value = row.get(column, String.class);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(column + " is missing");
        }
        return value;
    }

    private static UUID requiredUuid(Row row, String column) {
        return Objects.requireNonNull(row.get(column, UUID.class), column);
    }

    private static Integer integer(Object value) {
        return value == null ? null : Math.toIntExact(((Number) value).longValue());
    }

    private static Long longValue(Object value) {
        return value == null ? null : ((Number) value).longValue();
    }
}
