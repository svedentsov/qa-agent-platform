package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushProfilePageWindow;
import com.svedentsov.qa.pushquality.application.PushProfilePublicationCompiler;
import com.svedentsov.qa.pushquality.application.PushProfilePublicationReadPort;
import com.svedentsov.qa.pushquality.infrastructure.PushProfilePublicationRowMapper.VersionRow;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.*;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.FORM_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.PROFILE_SCHEMA_VERSION;

/**
 * Read-only PostgreSQL projections for immutable profile publications.
 */
@Repository
public class PostgresPushProfilePublicationReadRepository
    implements PushProfilePublicationReadPort {

    private final DatabaseClient database;
    private final PushProfilePublicationRowMapper rows;

    public PostgresPushProfilePublicationReadRepository(
        DatabaseClient database,
        ObjectMapper objectMapper,
        PushProfilePublicationCompiler compiler
    ) {
        this.database = Objects.requireNonNull(database, "database");
        Objects.requireNonNull(objectMapper, "objectMapper");
        Objects.requireNonNull(compiler, "compiler");
        this.rows = new PushProfilePublicationRowMapper(
            objectMapper,
            compiler
        );
    }

    @Override
    public Flux<ProfileFamilySummary> listFamilies(
        UUID projectId,
        PushProfilePageWindow page
    ) {
        return database.sql("""
                SELECT family.id AS profile_family_id,
                       family.display_name,
                       family.description,
                       draft.id AS draft_id,
                       draft.revision AS draft_revision,
                       draft.status AS draft_status,
                       latest.profile_id AS latest_profile_id,
                       latest.profile_version AS latest_version,
                       latest.availability_status,
                       latest.is_default,
                       family.created_at AS created_at,
                       GREATEST(
                           COALESCE(draft.updated_at,
                                    family.updated_at),
                           COALESCE(latest.published_at,
                                    family.updated_at)
                       ) AS effective_updated_at,
                       CASE
                           WHEN draft.updated_at IS NOT NULL
                            AND draft.updated_at >= COALESCE(
                                latest.published_at,
                                draft.updated_at
                            ) THEN draft.updated_by
                           ELSE family.updated_by
                       END AS effective_updated_by
                  FROM push_evaluation_profile_families family
                  LEFT JOIN LATERAL (
                      SELECT candidate.id, candidate.revision,
                             candidate.status,
                             candidate.updated_at,
                             candidate.updated_by
                        FROM push_evaluation_profile_drafts candidate
                       WHERE candidate.project_id = family.project_id
                         AND candidate.profile_family_id = family.id
                         AND candidate.form_schema_version
                             = :formSchemaVersion
                       ORDER BY
                             (candidate.status = 'DRAFT') DESC,
                             candidate.updated_at DESC,
                             candidate.id
                       LIMIT 1
                  ) draft ON TRUE
                  LEFT JOIN LATERAL (
                      SELECT profile.id AS profile_id,
                             profile.version AS profile_version,
                             binding.availability_status,
                             binding.published_at,
                             EXISTS (
                                 SELECT 1
                                   FROM push_evaluation_profile_defaults d
                                  WHERE d.project_id = family.project_id
                                    AND d.profile_id = profile.id
                             ) AS is_default
                        FROM push_evaluation_profile_version_bindings
                             binding
                        JOIN push_evaluation_profiles profile
                          ON profile.project_id = binding.project_id
                         AND profile.id = binding.profile_id
                       WHERE binding.project_id = family.project_id
                         AND binding.profile_family_id = family.id
                         AND binding.profile_schema_version
                             IN (
                                 'push-evaluation-profile-v1',
                                 :profileSchemaVersion
                             )
                       ORDER BY profile.version DESC, profile.id
                       LIMIT 1
                 ) latest ON TRUE
                 WHERE family.project_id = :projectId
                   AND family.removed_at IS NULL
                   AND (draft.id IS NOT NULL
                        OR latest.profile_id IS NOT NULL)
                 ORDER BY effective_updated_at DESC, family.id
                 LIMIT :limit
                OFFSET :offset
                """)
            .bind("formSchemaVersion", FORM_SCHEMA_VERSION)
            .bind("profileSchemaVersion", PROFILE_SCHEMA_VERSION)
            .bind("projectId", projectId)
            .bind("limit", page.limit())
            .bind("offset", page.offset())
            .map((row, metadata) -> rows.family(row))
            .all();
    }

    @Override
    public Flux<ProfileVersion> listVersions(
        UUID projectId,
        UUID profileFamilyId,
        PushProfilePageWindow page
    ) {
        return database.sql(PushProfilePublicationRowMapper.versionSelect("""
                 WHERE binding.project_id = :projectId
                   AND binding.profile_family_id = :familyId
                   AND binding.profile_schema_version
                       IN (
                           'push-evaluation-profile-v1',
                           :profileSchemaVersion
                       )
                 ORDER BY profile.version DESC, profile.id
                 LIMIT :limit
                OFFSET :offset
                """))
            .bind("projectId", projectId)
            .bind("familyId", profileFamilyId)
            .bind("profileSchemaVersion", PROFILE_SCHEMA_VERSION)
            .bind("limit", page.limit())
            .bind("offset", page.offset())
            .map((row, metadata) -> rows.versionRow(row))
            .all()
            .concatMap(rows::hydrate);
    }

    @Override
    public Mono<ProfileVersion> findVersion(
        UUID projectId,
        UUID profileFamilyId,
        int version
    ) {
        return versionByFamilyAndNumber(
            projectId,
            profileFamilyId,
            version
        ).flatMap(rows::hydrate);
    }

    @Override
    public Mono<PublicationSnapshot> findSnapshot(
        UUID projectId,
        UUID profileId
    ) {
        return database.sql("""
                SELECT publication_snapshot_json
                  FROM push_profile_publication_snapshots
                 WHERE project_id = :projectId
                   AND profile_id = :profileId
                   AND profile_schema_version IN (
                       'push-evaluation-profile-v1', :schemaVersion
                   )
                """)
            .bind("projectId", projectId)
            .bind("profileId", profileId)
            .bind("schemaVersion", PROFILE_SCHEMA_VERSION)
            .map((row, metadata) -> rows.snapshot(
                row.get("publication_snapshot_json")
            ))
            .one();
    }

    private Mono<VersionRow> versionByFamilyAndNumber(
        UUID projectId,
        UUID familyId,
        int version
    ) {
        return database.sql(PushProfilePublicationRowMapper.versionSelect("""
                 WHERE binding.project_id = :projectId
                   AND binding.profile_family_id = :familyId
                   AND profile.version = :version
                   AND binding.profile_schema_version
                       IN (
                           'push-evaluation-profile-v1',
                           :profileSchemaVersion
                       )
                """))
            .bind("projectId", projectId)
            .bind("familyId", familyId)
            .bind("version", version)
            .bind("profileSchemaVersion", PROFILE_SCHEMA_VERSION)
            .map((row, metadata) -> rows.versionRow(row))
            .one();
    }
}
