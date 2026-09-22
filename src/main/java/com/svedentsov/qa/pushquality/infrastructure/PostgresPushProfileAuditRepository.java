package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushProfileAuditPort;
import com.svedentsov.qa.pushquality.domain.PushProfileAuditContracts.PushProfileAuditItem;
import com.svedentsov.qa.pushquality.domain.PushProfileAuditContracts.PushProfileAuditPage;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * PostgreSQL read projection for profile-family audit lineage.
 *
 * <p>The product run view is the retention and deletion boundary. The
 * immutable profile binding and profile row provide the exact family and
 * version identity; no source payload or audit recalculation is loaded.</p>
 */
@Repository
public class PostgresPushProfileAuditRepository
    implements PushProfileAuditPort {

    private static final String AUDIT_API_VERSION = "V1";

    static final String SQL = """
        WITH matched AS (
            SELECT run.id AS run_id,
                   run.preflight_summary_json ->> 'sourceFilename'
                       AS source_filename,
                   run.profile_id,
                   run.profile_version,
                   run.created_at
              FROM push_quality_product_runs_v1_api run
              JOIN push_evaluation_profile_version_bindings binding
                ON binding.project_id = run.project_id
               AND binding.profile_id = run.profile_id
              JOIN push_evaluation_profiles profile
                ON profile.project_id = run.project_id
               AND profile.id = run.profile_id
               AND profile.version = run.profile_version
             WHERE run.project_id = :projectId
               AND binding.project_id = :projectId
               AND binding.profile_family_id = :profileFamilyId
               AND binding.availability_status IN ('PUBLISHED', 'RETIRED')
               AND profile.status IN ('PUBLISHED', 'RETIRED')
               AND run.audit_api_version = :auditApiVersion
               AND run.started_at IS NOT NULL
               AND run.status <> 'UPLOADED'
        ),
        total AS (
            SELECT count(*)::bigint AS total_items
              FROM matched
        ),
        page AS (
            SELECT matched.*
              FROM matched
             ORDER BY matched.created_at DESC, matched.run_id DESC
             LIMIT :size
            OFFSET :offset
        )
        SELECT page.run_id,
               page.source_filename,
               page.profile_id,
               page.profile_version,
               page.created_at,
               total.total_items
          FROM total
          LEFT JOIN page ON TRUE
         ORDER BY page.created_at DESC NULLS LAST,
                  page.run_id DESC NULLS LAST
        """;

    private final DatabaseClient database;

    public PostgresPushProfileAuditRepository(DatabaseClient database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    @Override
    public Mono<PushProfileAuditPage> list(
        UUID projectId,
        UUID profileFamilyId,
        int page,
        int size
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(profileFamilyId, "profileFamilyId");
        if (page < 0 || size < 1 || size > 200) {
            return Mono.error(new IllegalArgumentException(
                "profile audit page is invalid"
            ));
        }
        long offset = Math.multiplyExact((long) page, size);
        return database.sql(SQL)
            .bind("projectId", projectId)
            .bind("profileFamilyId", profileFamilyId)
            .bind("auditApiVersion", AUDIT_API_VERSION)
            .bind("size", size)
            .bind("offset", offset)
            .map((row, metadata) -> read(row, projectId, profileFamilyId,
                page, size))
            .all()
            .collectList()
            .map(PostgresPushProfileAuditRepository::page);
    }

    private static ResultRow read(
        Row row,
        UUID projectId,
        UUID profileFamilyId,
        int page,
        int size
    ) {
        UUID runId = row.get("run_id", UUID.class);
        long totalItems = ((Number) Objects.requireNonNull(
            row.get("total_items"),
            "total_items"
        )).longValue();
        if (runId == null) {
            return new ResultRow(
                projectId,
                profileFamilyId,
                page,
                size,
                totalItems,
                null
            );
        }
        OffsetDateTime createdAt = Objects.requireNonNull(
            row.get("created_at", OffsetDateTime.class),
            "created_at"
        );
        return new ResultRow(
            projectId,
            profileFamilyId,
            page,
            size,
            totalItems,
            new PushProfileAuditItem(
                runId,
                row.get("source_filename", String.class),
                Objects.requireNonNull(
                    row.get("profile_id", UUID.class),
                    "profile_id"
                ),
                Objects.requireNonNull(
                    row.get("profile_version", Integer.class),
                    "profile_version"
                ),
                createdAt.toInstant()
            )
        );
    }

    private static PushProfileAuditPage page(List<ResultRow> rows) {
        ResultRow first = rows.getFirst();
        List<PushProfileAuditItem> items = rows.stream()
            .map(ResultRow::item)
            .filter(Objects::nonNull)
            .toList();
        long totalItems = first.totalItems();
        int totalPages = totalItems == 0
            ? 0
            : Math.toIntExact((totalItems + first.size() - 1) / first.size());
        return new PushProfileAuditPage(
            first.projectId(),
            first.profileFamilyId(),
            first.page(),
            first.size(),
            totalItems,
            totalPages,
            items
        );
    }

    private record ResultRow(
        UUID projectId,
        UUID profileFamilyId,
        int page,
        int size,
        long totalItems,
        PushProfileAuditItem item
    ) {
    }
}
