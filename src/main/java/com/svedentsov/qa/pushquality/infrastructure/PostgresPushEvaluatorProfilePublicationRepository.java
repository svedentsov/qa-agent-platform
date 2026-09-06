package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfilePublicationPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.Publication;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.RuntimeConfiguration;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * PostgreSQL append-only writer for evaluator evaluator publication lineage.
 */
@Component
public class PostgresPushEvaluatorProfilePublicationRepository
    implements PushEvaluatorProfilePublicationPort {

    private final DatabaseClient database;
    private final ObjectMapper objectMapper;

    public PostgresPushEvaluatorProfilePublicationRepository(
        DatabaseClient database,
        ObjectMapper objectMapper
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
    }

    @Override
    public Mono<StoredPublication> append(Publication publication, String actorId) {
        Publication required = Objects.requireNonNull(publication, "publication");
        String actor = actor(actorId);
        UUID id = UUID.randomUUID();
        return database.sql("""
                INSERT INTO push_evaluator_profile_publications (
                    id, project_id, profile_id, profile_version,
                    publication_version, evaluator_bindings_json,
                    execution_plan_digest, runtime_configuration_json,
                    published_by, published_at
                ) VALUES (
                    :id, :projectId, :profileId, :profileVersion,
                    :publicationVersion, :bindings, :planDigest,
                    :runtimeConfiguration, :publishedBy, :publishedAt
                )
                ON CONFLICT (project_id, profile_id, profile_version)
                DO NOTHING
                RETURNING id, project_id, profile_id, profile_version,
                          publication_version, evaluator_bindings_json,
                          execution_plan_digest, runtime_configuration_json,
                          published_by, published_at
                """)
            .bind("id", id)
            .bind("projectId", required.projectId())
            .bind("profileId", required.profileId())
            .bind("profileVersion", required.profileVersion())
            .bind("publicationVersion", required.publicationVersion())
            .bind("bindings", Json.of(bindings(required.bindings())))
            .bind("planDigest", required.executionPlanDigest())
            .bind("runtimeConfiguration", Json.of(runtimeConfiguration(
                required.runtimeConfiguration()
            )))
            .bind("publishedBy", actor)
            .bind("publishedAt", timestamp(required.publishedAt()))
            .map((row, metadata) -> stored(row))
            .one()
            .switchIfEmpty(find(
                required.projectId(), required.profileId(),
                required.profileVersion()
            ).flatMap(existing -> equivalent(existing.publication(), required)
                ? Mono.just(existing)
                : Mono.error(new IllegalStateException(
                "evaluator publication replay conflicts with stored lineage"
            ))));
    }

    @Override
    public Mono<StoredPublication> find(
        UUID projectId,
        UUID profileId,
        long profileVersion
    ) {
        return database.sql(publicationSelect() + """
                 WHERE publication.project_id = :projectId
                   AND publication.profile_id = :profileId
                   AND publication.profile_version = :profileVersion
                """)
            .bind("projectId", projectId)
            .bind("profileId", profileId)
            .bind("profileVersion", profileVersion)
            .map((row, metadata) -> stored(row))
            .one();
    }

    @Override
    public Mono<StoredPublication> findPublished(
        UUID projectId,
        UUID profileId,
        long profileVersion
    ) {
        return database.sql(publicationSelect() + """
                JOIN push_evaluation_profile_version_bindings binding
                   ON binding.project_id = publication.project_id
                  AND binding.profile_id = publication.profile_id
                WHERE publication.project_id = :projectId
                  AND publication.profile_id = :profileId
                  AND publication.profile_version = :profileVersion
                  AND binding.availability_status = 'PUBLISHED'
                """)
            .bind("projectId", projectId)
            .bind("profileId", profileId)
            .bind("profileVersion", profileVersion)
            .map((row, metadata) -> stored(row))
            .one();
    }

    @Override
    public Mono<StoredPublication> findById(
        UUID projectId,
        UUID publicationId
    ) {
        return database.sql(publicationSelect() + """
                 WHERE publication.project_id = :projectId
                   AND publication.id = :publicationId
                """)
            .bind("projectId", projectId)
            .bind("publicationId", publicationId)
            .map((row, metadata) -> stored(row))
            .one();
    }

    private StoredPublication stored(Row row) {
        UUID projectId = row.get("project_id", UUID.class);
        UUID profileId = row.get("profile_id", UUID.class);
        long profileVersion = row.get("profile_version", Long.class);
        Publication publication = new Publication(
            row.get("publication_version", String.class), projectId,
            profileId, profileVersion, bindings(row.get(
            "evaluator_bindings_json", Json.class
        )), row.get("execution_plan_digest", String.class), instant(
            row.get("published_at", OffsetDateTime.class)
        ), runtimeConfiguration(row.get(
            "runtime_configuration_json", Json.class
        ))
        );
        return new StoredPublication(
            row.get("id", UUID.class), publication,
            row.get("published_by", String.class), publication.publishedAt()
        );
    }

    /**
     * Every configurable publication owns its complete runtime directly.
     */
    private static String publicationSelect() {
        return """
            SELECT publication.id, publication.project_id,
                   publication.profile_id, publication.profile_version,
                   publication.publication_version,
                   publication.evaluator_bindings_json,
                   publication.execution_plan_digest,
                   publication.runtime_configuration_json,
                   publication.published_by, publication.published_at
              FROM push_evaluator_profile_publications publication
            """;
    }

    private String bindings(List<EvaluatorBinding> bindings) {
        try {
            return objectMapper.writeValueAsString(bindings);
        } catch (Exception error) {
            throw new IllegalStateException("Could not encode evaluator bindings", error);
        }
    }

    private List<EvaluatorBinding> bindings(Json value) {
        try {
            return objectMapper.readValue(value.asString(),
                new TypeReference<List<EvaluatorBinding>>() {
                });
        } catch (Exception error) {
            throw new IllegalStateException("Could not decode evaluator bindings", error);
        }
    }

    private String runtimeConfiguration(RuntimeConfiguration value) {
        try {
            return value == null
                ? "null"
                : objectMapper.writeValueAsString(value);
        } catch (Exception error) {
            throw new IllegalStateException(
                "Could not encode evaluator runtime configuration",
                error
            );
        }
    }

    private RuntimeConfiguration runtimeConfiguration(Json value) {
        if (value == null || "null".equals(value.asString().trim())) {
            return null;
        }
        try {
            return objectMapper.readValue(
                value.asString(),
                RuntimeConfiguration.class
            );
        } catch (Exception error) {
            throw new IllegalStateException(
                "Could not decode evaluator runtime configuration",
                error
            );
        }
    }

    private static boolean equivalent(Publication left, Publication right) {
        return left.equals(right);
    }

    private static String actor(String value) {
        if (value == null || value.isBlank() || value.trim().length() > 255) {
            throw new IllegalArgumentException("actorId is invalid");
        }
        return value.trim();
    }

    private static OffsetDateTime timestamp(Instant value) {
        return value.atOffset(ZoneOffset.UTC);
    }

    private static Instant instant(OffsetDateTime value) {
        return value.toInstant();
    }
}
