package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushProfilePublicationCompiler;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.*;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.*;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;

/** Shared pure row mapping for publication reads within both adapters. */
final class PushProfilePublicationRowMapper {

    private final ObjectMapper objectMapper;
    private final PushProfilePublicationCompiler compiler;

    PushProfilePublicationRowMapper(
        ObjectMapper objectMapper,
        PushProfilePublicationCompiler compiler
    ) {
        this.objectMapper = java.util.Objects.requireNonNull(
            objectMapper,
            "objectMapper"
        );
        this.compiler = java.util.Objects.requireNonNull(
            compiler,
            "compiler"
        );
    }

    static final String VERSION_COLUMNS = """
        binding.project_id,
        binding.profile_family_id,
        profile.id AS profile_id,
        profile.version AS profile_version,
        profile.name AS profile_name,
        family.description AS profile_description,
        binding.availability_status,
        profile.config_fingerprint,
        defaults.profile_id IS NOT NULL AS is_default,
        profile.created_by AS published_by,
        binding.published_at,
        binding.retired_by,
        binding.retired_at,
        binding.retirement_reason_code,
        snapshot.publication_snapshot_json
        """;

    static String versionSelect(String predicate) {
        return """
            SELECT %s
              FROM push_evaluation_profile_version_bindings binding
              JOIN push_evaluation_profiles profile
                ON profile.project_id = binding.project_id
               AND profile.id = binding.profile_id
              JOIN push_evaluation_profile_families family
                ON family.project_id = binding.project_id
               AND family.id = binding.profile_family_id
              JOIN push_profile_publication_snapshots snapshot
                ON snapshot.project_id = binding.project_id
               AND snapshot.profile_id = binding.profile_id
              LEFT JOIN push_evaluation_profile_defaults defaults
                ON defaults.project_id = binding.project_id
               AND defaults.profile_id = binding.profile_id
            %s
            """.formatted(VERSION_COLUMNS, predicate);
    }

    Mono<ProfileVersion> hydrate(VersionRow row) {
        PublicationSnapshot snapshot = row.snapshot();
        // snapshot(Object) already verifies the exact persisted JSON,
        // including historical fields no longer present in the current
        // domain record. Re-serializing that mapped record here would reject
        // an otherwise intact append-only historical snapshot.
        if (!row.configFingerprint().equals(
            snapshot.snapshotFingerprint()
        )) {
            return Mono.error(new IllegalStateException(
                "Stored profile publication snapshot is invalid"
            ));
        }
        return Mono.just(new ProfileVersion(
            row.profileFamilyId(),
            row.profileId(),
            row.version(),
            row.name(),
            row.description(),
            row.availabilityStatus(),
            row.defaultProfile(),
            row.configFingerprint(),
            snapshot.policy(),
            snapshot.score(),
            row.publishedBy(),
            row.publishedAt(),
            row.retiredBy(),
            row.retiredAt(),
            row.retirementReasonCode()
        ));
    }

    ProfileFamilySummary family(Row row) {
        String draftStatus = row.get("draft_status", String.class);
        String availability = row.get(
            "availability_status",
            String.class
        );
        FamilyStatus status;
        if ("DRAFT".equals(draftStatus)) {
            status = FamilyStatus.DRAFT;
        } else if ("PUBLISHED".equals(availability)) {
            status = FamilyStatus.PUBLISHED;
        } else if ("RETIRED".equals(availability)) {
            status = FamilyStatus.RETIRED;
        } else {
            status = FamilyStatus.ABANDONED;
        }
        UUID draftId = status == FamilyStatus.DRAFT
            || status == FamilyStatus.ABANDONED
            ? row.get("draft_id", UUID.class)
            : null;
        Long draftRevision = status == FamilyStatus.DRAFT
            || status == FamilyStatus.ABANDONED
            ? nullableLong(row.get("draft_revision"))
            : null;
        return new ProfileFamilySummary(
            requiredUuid(row, "profile_family_id"),
            requiredText(row, "display_name"),
            text(row, "description"),
            status,
            draftId,
            draftRevision,
            row.get("latest_profile_id", UUID.class),
            nullableInt(row.get("latest_version")),
            Boolean.TRUE.equals(row.get("is_default", Boolean.class)),
            requiredInstant(row, "created_at"),
            requiredInstant(row, "effective_updated_at"),
            requiredText(row, "effective_updated_by")
        );
    }

    VersionRow versionRow(Row row) {
        return new VersionRow(
            requiredUuid(row, "project_id"),
            requiredUuid(row, "profile_family_id"),
            requiredUuid(row, "profile_id"),
            requiredInt(row, "profile_version"),
            requiredText(row, "profile_name"),
            text(row, "profile_description"),
            requiredEnum(
                row,
                "availability_status",
                AvailabilityStatus.class
            ),
            requiredBoolean(row, "is_default"),
            requiredText(row, "config_fingerprint"),
            requiredText(row, "published_by"),
            requiredInstant(row, "published_at"),
            row.get("retired_by", String.class),
            nullableInstant(row.get("retired_at")),
            row.get("retirement_reason_code", String.class),
            snapshot(row.get("publication_snapshot_json"))
        );
    }

    PublicationSnapshot snapshot(Object value) {
        try {
            JsonNode stored = objectMapper.readTree(jsonString(value));
            if (!compiler.validStoredSnapshot(stored)) {
                throw new IllegalStateException(
                    "Stored profile publication fingerprint is invalid"
                );
            }
            return objectMapper.treeToValue(
                stored,
                PublicationSnapshot.class
            );
        } catch (IllegalStateException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalStateException(
                "Stored profile lifecycle metadata is invalid",
                error
            );
        }
    }

    static String jsonString(Object value) {
        if (value instanceof Json postgres) {
            return postgres.asString();
        }
        if (value == null) {
            throw new IllegalStateException("Stored JSON value is required");
        }
        return String.valueOf(value);
    }

    static UUID requiredUuid(Row row, String column) {
        UUID value = row.get(column, UUID.class);
        if (value == null) {
            throw new IllegalStateException(column + " is required");
        }
        return value;
    }

    static String requiredText(Row row, String column) {
        String value = row.get(column, String.class);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(column + " is required");
        }
        return value;
    }

    static String text(Row row, String column) {
        String value = row.get(column, String.class);
        return value == null ? "" : value;
    }

    static boolean requiredBoolean(Row row, String column) {
        Boolean value = row.get(column, Boolean.class);
        if (value == null) {
            throw new IllegalStateException(column + " is required");
        }
        return value;
    }

    static long requiredLong(Row row, String column) {
        Object value = row.get(column);
        if (value instanceof Number number) {
            return number.longValue();
        }
        throw new IllegalStateException(column + " is required");
    }

    static int requiredInt(Row row, String column) {
        Object value = row.get(column);
        if (value instanceof Number number) {
            return number.intValue();
        }
        throw new IllegalStateException(column + " is required");
    }

    static Integer nullableInt(Object value) {
        return value instanceof Number number ? number.intValue() : null;
    }

    static Long nullableLong(Object value) {
        return value instanceof Number number ? number.longValue() : null;
    }

    static Instant requiredInstant(Row row, String column) {
        Instant value = nullableInstant(row.get(column));
        if (value == null) {
            throw new IllegalStateException(column + " is required");
        }
        return value;
    }

    static Instant nullableInstant(Object value) {
        if (value instanceof OffsetDateTime timestamp) {
            return timestamp.toInstant();
        }
        return value instanceof Instant instant ? instant : null;
    }

    static <E extends Enum<E>> E requiredEnum(
        Row row,
        String column,
        Class<E> type
    ) {
        try {
            return Enum.valueOf(type, requiredText(row, column));
        } catch (IllegalArgumentException error) {
            throw new IllegalStateException(
                column + " has an unsupported value",
                error
            );
        }
    }

    record VersionRow(
        UUID projectId,
        UUID profileFamilyId,
        UUID profileId,
        int version,
        String name,
        String description,
        AvailabilityStatus availabilityStatus,
        boolean defaultProfile,
        String configFingerprint,
        String publishedBy,
        Instant publishedAt,
        String retiredBy,
        Instant retiredAt,
        String retirementReasonCode,
        PublicationSnapshot snapshot
    ) {
    }
}
