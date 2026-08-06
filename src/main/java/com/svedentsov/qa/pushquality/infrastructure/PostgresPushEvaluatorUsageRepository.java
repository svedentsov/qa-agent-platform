package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluatorUsagePort;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts
        .UsageKind;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .ConfigurableProfileForm;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain
        .PushProfileCatalogContracts.FORM_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushProfileCatalogContracts.PROFILE_SCHEMA_VERSION;

/** One-query rebuildable usage projection over draft/publication JSON. */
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
                               is_default, form_json
                          FROM (
                              SELECT 'ACTIVE_DRAFT' AS usage_kind,
                                     draft.profile_family_id,
                                     NULL::uuid AS profile_id,
                                     draft.id AS draft_id,
                                     NULL::integer AS profile_version,
                                     family.display_name AS profile_name,
                                     FALSE AS is_default,
                                     draft.form_json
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
                                         -> 'form' AS form_json
                                FROM push_evaluation_profile_version_bindings binding
                                JOIN push_evaluation_profiles profile
                                  ON profile.project_id = binding.project_id
                                 AND profile.id = binding.profile_id
                                JOIN push_profile_publication_snapshots snapshot
                                  ON snapshot.project_id = binding.project_id
                                 AND snapshot.profile_id = binding.profile_id
                               WHERE binding.project_id = :projectId
                                 AND binding.profile_schema_version
                                     = :profileSchemaVersion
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
                        sink.error(new IllegalStateException(
                                "Evaluator usage projection exceeds bound"
                        ));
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
                readForm(row.get("form_json"))
        );
    }

    private ConfigurableProfileForm readForm(Object value) {
        try {
            String json = switch (value) {
                case Json postgres -> postgres.asString();
                case byte[] bytes -> new String(bytes, StandardCharsets.UTF_8);
                case String text -> text;
                case null -> throw new IllegalStateException(
                        "Evaluator usage form is missing"
                );
                default -> value.toString();
            };
            return objectMapper.readValue(json, ConfigurableProfileForm.class);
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
        return value == null ? null : ((Number) value).intValue();
    }
}
