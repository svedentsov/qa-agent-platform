package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .AiMode;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .CompiledProfile;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .ProfileForm;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .ProfilePromptSnapshot;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Typed publication/default/retirement contracts for profile builder v2. */
public final class PushProfileLifecycleContracts {

    private PushProfileLifecycleContracts() {
    }

    public enum AvailabilityStatus {
        PUBLISHED,
        RETIRED
    }

    public record ProfileVersionView(
            UUID profileFamilyId,
            UUID profileId,
            int version,
            String name,
            String description,
            AvailabilityStatus availabilityStatus,
            String profileSchemaVersion,
            String configFingerprint,
            AiMode aiMode,
            boolean defaultProfile,
            boolean exactPromptLineage,
            List<ProfilePromptSnapshot> prompts,
            String publishedBy,
            Instant publishedAt,
            String retiredBy,
            Instant retiredAt,
            String retirementReasonCode
    ) {

        public ProfileVersionView {
            Objects.requireNonNull(profileFamilyId, "profileFamilyId");
            Objects.requireNonNull(profileId, "profileId");
            if (version < 1) {
                throw new IllegalArgumentException(
                        "Profile version must be positive"
                );
            }
            name = required(name, "name", 160);
            description = description == null ? "" : description.trim();
            if (description.length() > 1_000) {
                throw new IllegalArgumentException("description is invalid");
            }
            availabilityStatus = Objects.requireNonNull(
                    availabilityStatus,
                    "availabilityStatus"
            );
            profileSchemaVersion = required(
                    profileSchemaVersion,
                    "profileSchemaVersion",
                    80
            );
            hash(configFingerprint, "configFingerprint");
            aiMode = Objects.requireNonNull(aiMode, "aiMode");
            prompts = List.copyOf(prompts);
            if ((exactPromptLineage && prompts.size() != 5)
                    || (!exactPromptLineage && !prompts.isEmpty())) {
                throw new IllegalArgumentException(
                        "Published prompt lineage is inconsistent"
                );
            }
            publishedBy = required(publishedBy, "publishedBy", 255);
            Objects.requireNonNull(publishedAt, "publishedAt");
            if (availabilityStatus == AvailabilityStatus.PUBLISHED
                    && (retiredBy != null || retiredAt != null
                    || retirementReasonCode != null)) {
                throw new IllegalArgumentException(
                        "Published version cannot have retirement metadata"
                );
            }
            if (availabilityStatus == AvailabilityStatus.RETIRED) {
                retiredBy = required(retiredBy, "retiredBy", 255);
                Objects.requireNonNull(retiredAt, "retiredAt");
                retirementReasonCode = machineCode(
                        retirementReasonCode,
                        "retirementReasonCode"
                );
            }
        }
    }

    /** Raw task instruction paired with its immutable publication metadata. */
    public record ProfilePromptContentView(
            ProfilePromptSnapshot metadata,
            String promptText
    ) {

        public ProfilePromptContentView {
            metadata = Objects.requireNonNull(metadata, "metadata");
            promptText = Objects.requireNonNull(promptText, "promptText");
        }
    }

    /** Read-only, human-facing content of one immutable profile version. */
    public record ProfileVersionDetailView(
            ProfileVersionView version,
            boolean contentAvailable,
            String unavailableReasonCode,
            ProfileForm form,
            List<ProfilePromptContentView> prompts
    ) {

        public ProfileVersionDetailView {
            version = Objects.requireNonNull(version, "version");
            prompts = List.copyOf(prompts);
            if (contentAvailable) {
                Objects.requireNonNull(form, "form");
                if (unavailableReasonCode != null
                        || !version.exactPromptLineage()
                        || prompts.size() != version.prompts().size()
                        || prompts.isEmpty()) {
                    throw new IllegalArgumentException(
                            "Available profile content is inconsistent"
                    );
                }
            } else {
                if (form != null || !prompts.isEmpty()) {
                    throw new IllegalArgumentException(
                            "Unavailable profile content must be empty"
                    );
                }
                unavailableReasonCode = machineCode(
                        unavailableReasonCode,
                        "unavailableReasonCode"
                );
            }
        }
    }

    public record PublishProfileCommand(
            UUID projectId,
            UUID draftId,
            long expectedRevision,
            com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
                    .ProfileForm form,
            CompiledProfile compiledProfile,
            String idempotencyKeyHash,
            String requestFingerprint,
            String actorId,
            Instant occurredAt
    ) {

        public PublishProfileCommand {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(draftId, "draftId");
            if (expectedRevision < 1) {
                throw new IllegalArgumentException(
                        "Expected revision must be positive"
                );
            }
            Objects.requireNonNull(form, "form");
            Objects.requireNonNull(compiledProfile, "compiledProfile");
            hash(idempotencyKeyHash, "idempotencyKeyHash");
            hash(requestFingerprint, "requestFingerprint");
            actorId = required(actorId, "actorId", 255);
            Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    public record VersionCommand(
            UUID projectId,
            UUID profileFamilyId,
            int version,
            String reasonCode,
            String idempotencyKeyHash,
            String requestFingerprint,
            String actorId,
            Instant occurredAt
    ) {

        public VersionCommand {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(profileFamilyId, "profileFamilyId");
            if (version < 1) {
                throw new IllegalArgumentException(
                        "Profile version must be positive"
                );
            }
            if (reasonCode != null) {
                reasonCode = machineCode(reasonCode, "reasonCode");
            }
            hash(idempotencyKeyHash, "idempotencyKeyHash");
            hash(requestFingerprint, "requestFingerprint");
            actorId = required(actorId, "actorId", 255);
            Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    private static String required(String value, String field, int maximum) {
        if (value == null || value.isBlank() || value.length() > maximum) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return value.trim();
    }

    private static String hash(String value, String field) {
        String normalized = required(value, field, 64);
        if (!normalized.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    private static String machineCode(String value, String field) {
        String normalized = required(value, field, 100).toUpperCase();
        if (!normalized.matches("[A-Z][A-Z0-9_]{0,99}")) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }
}
