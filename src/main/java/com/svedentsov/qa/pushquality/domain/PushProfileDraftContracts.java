package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ConfigurableProfileForm;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Typed persistence and HTTP contracts for mutable configurable profiles.
 *
 * <p>Publication, runtime bindings and raw prompts intentionally do not live
 * in this boundary.</p>
 */
public final class PushProfileDraftContracts {

    private static final Pattern SHA_256 = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern MACHINE_CODE = Pattern.compile(
        "[A-Z][A-Z0-9_]{0,99}"
    );
    private static final Pattern FIELD_PATH = Pattern.compile(
        "[A-Za-z][A-Za-z0-9_.\\[\\]-]{0,239}"
    );

    private PushProfileDraftContracts() {
    }

    public enum DraftStatus {
        DRAFT,
        PUBLISHED,
        ABANDONED
    }

    public enum ValidationState {
        DIRTY,
        VALID,
        INVALID
    }

    public enum IssueSeverity {
        ERROR,
        WARNING
    }

    public record ValidationIssue(
        IssueSeverity severity,
        String code,
        String fieldPath,
        String message,
        String correction
    ) {

        public ValidationIssue {
            severity = Objects.requireNonNull(severity, "severity");
            code = bounded(code, "code", 100);
            fieldPath = bounded(fieldPath, "fieldPath", 240);
            message = bounded(message, "message", 1_000);
            correction = bounded(correction, "correction", 1_000);
            if (!MACHINE_CODE.matcher(code).matches()) {
                throw new IllegalArgumentException(
                    "Validation issue code must be a machine code"
                );
            }
            if (!FIELD_PATH.matcher(fieldPath).matches()) {
                throw new IllegalArgumentException(
                    "Validation issue fieldPath is invalid"
                );
            }
        }
    }

    public record ProfileDraft(
        UUID id,
        UUID projectId,
        UUID profileFamilyId,
        UUID baseProfileId,
        Integer baseProfileVersion,
        DraftStatus status,
        long revision,
        ConfigurableProfileForm form,
        ValidationState validationState,
        List<ValidationIssue> validationIssues,
        String configFingerprint,
        String createdBy,
        Instant createdAt,
        String updatedBy,
        Instant updatedAt
    ) {

        public ProfileDraft {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(profileFamilyId, "profileFamilyId");
            if ((baseProfileId == null) != (baseProfileVersion == null)) {
                throw new IllegalArgumentException(
                    "Base profile id and version must be provided together"
                );
            }
            if (baseProfileVersion != null && baseProfileVersion < 1) {
                throw new IllegalArgumentException(
                    "Base profile version must be positive"
                );
            }
            status = Objects.requireNonNull(status, "status");
            if (revision < 1) {
                throw new IllegalArgumentException(
                    "Draft revision must be positive"
                );
            }
            form = Objects.requireNonNull(form, "form");
            validationState = Objects.requireNonNull(
                validationState,
                "validationState"
            );
            validationIssues = List.copyOf(Objects.requireNonNull(
                validationIssues,
                "validationIssues"
            ));
            if (validationIssues.size() > 100) {
                throw new IllegalArgumentException(
                    "A draft cannot contain more than 100 issues"
                );
            }
            if (configFingerprint != null
                && !SHA_256.matcher(configFingerprint).matches()) {
                throw new IllegalArgumentException(
                    "Config fingerprint must be canonical SHA-256"
                );
            }
            if (validationState != ValidationState.VALID
                && configFingerprint != null) {
                throw new IllegalArgumentException(
                    "Only a valid draft can have a fingerprint"
                );
            }
            boolean hasError = validationIssues.stream().anyMatch(
                issue -> issue.severity() == IssueSeverity.ERROR
            );
            if (validationState == ValidationState.DIRTY
                && !validationIssues.isEmpty()) {
                throw new IllegalArgumentException(
                    "Dirty draft cannot retain validation issues"
                );
            }
            if (validationState == ValidationState.VALID
                && (configFingerprint == null || hasError)) {
                throw new IllegalArgumentException(
                    "Valid draft requires a fingerprint and no errors"
                );
            }
            if (validationState == ValidationState.INVALID && !hasError) {
                throw new IllegalArgumentException(
                    "Invalid draft requires an error issue"
                );
            }
            createdBy = bounded(createdBy, "createdBy", 255);
            Objects.requireNonNull(createdAt, "createdAt");
            updatedBy = bounded(updatedBy, "updatedBy", 255);
            Objects.requireNonNull(updatedAt, "updatedAt");
            if (updatedAt.isBefore(createdAt)) {
                throw new IllegalArgumentException(
                    "Draft update cannot precede creation"
                );
            }
        }

        public String etag() {
            return "\"push-profile-draft-v1-" + revision + "\"";
        }
    }

    public record CreateDraftCommand(
        UUID draftId,
        UUID projectId,
        UUID profileFamilyId,
        String familyStableKey,
        ConfigurableProfileForm form,
        String idempotencyKeyHash,
        String actorId,
        Instant occurredAt
    ) {

        public CreateDraftCommand {
            Objects.requireNonNull(draftId, "draftId");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(profileFamilyId, "profileFamilyId");
            familyStableKey = bounded(
                familyStableKey,
                "familyStableKey",
                200
            );
            form = Objects.requireNonNull(form, "form");
            idempotencyKeyHash = hash(
                idempotencyKeyHash,
                "idempotencyKeyHash"
            );
            actorId = bounded(actorId, "actorId", 255);
            Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    /**
     * Creates a mutable successor from one immutable published version.
     */
    public record CreateVersionDraftCommand(
        UUID draftId,
        UUID projectId,
        UUID profileFamilyId,
        UUID baseProfileId,
        int baseProfileVersion,
        ConfigurableProfileForm form,
        String idempotencyKeyHash,
        String requestFingerprint,
        String actorId,
        Instant occurredAt
    ) {

        public CreateVersionDraftCommand {
            Objects.requireNonNull(draftId, "draftId");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(profileFamilyId, "profileFamilyId");
            Objects.requireNonNull(baseProfileId, "baseProfileId");
            if (baseProfileVersion < 1) {
                throw new IllegalArgumentException(
                    "Base profile version must be positive"
                );
            }
            form = Objects.requireNonNull(form, "form");
            idempotencyKeyHash = hash(
                idempotencyKeyHash,
                "idempotencyKeyHash"
            );
            requestFingerprint = hash(
                requestFingerprint,
                "requestFingerprint"
            );
            actorId = bounded(actorId, "actorId", 255);
            Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    /**
     * Creates a fresh mutable successor from the latest abandoned draft in a
     * profile family. The abandoned source remains immutable and auditable.
     */
    public record ReopenAbandonedDraftCommand(
        UUID draftId,
        UUID projectId,
        UUID profileFamilyId,
        String idempotencyKeyHash,
        String requestFingerprint,
        String actorId,
        Instant occurredAt
    ) {

        public ReopenAbandonedDraftCommand {
            Objects.requireNonNull(draftId, "draftId");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(profileFamilyId, "profileFamilyId");
            idempotencyKeyHash = hash(
                idempotencyKeyHash,
                "idempotencyKeyHash"
            );
            requestFingerprint = hash(
                requestFingerprint,
                "requestFingerprint"
            );
            actorId = bounded(actorId, "actorId", 255);
            Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    public record UpdateDraftCommand(
        UUID projectId,
        UUID draftId,
        long expectedRevision,
        ConfigurableProfileForm form,
        String actorId,
        Instant occurredAt
    ) {

        public UpdateDraftCommand {
            actorId = commonMutation(
                projectId,
                draftId,
                expectedRevision,
                actorId,
                occurredAt
            );
            form = Objects.requireNonNull(form, "form");
        }
    }

    public record ValidateDraftCommand(
        UUID projectId,
        UUID draftId,
        long expectedRevision,
        ValidationState validationState,
        List<ValidationIssue> issues,
        String configFingerprint,
        String idempotencyKeyHash,
        String requestFingerprint,
        String actorId,
        Instant occurredAt
    ) {

        public ValidateDraftCommand {
            actorId = commonMutation(
                projectId,
                draftId,
                expectedRevision,
                actorId,
                occurredAt
            );
            validationState = Objects.requireNonNull(
                validationState,
                "validationState"
            );
            if (validationState == ValidationState.DIRTY) {
                throw new IllegalArgumentException(
                    "Validation command cannot persist DIRTY"
                );
            }
            issues = List.copyOf(Objects.requireNonNull(issues, "issues"));
            if (issues.size() > 100) {
                throw new IllegalArgumentException(
                    "A validation cannot contain more than 100 issues"
                );
            }
            boolean hasError = issues.stream().anyMatch(
                issue -> issue.severity() == IssueSeverity.ERROR
            );
            if (validationState == ValidationState.VALID && hasError) {
                throw new IllegalArgumentException(
                    "Valid command cannot contain error issues"
                );
            }
            if (validationState == ValidationState.INVALID && !hasError) {
                throw new IllegalArgumentException(
                    "Invalid command requires an error issue"
                );
            }
            if (validationState == ValidationState.VALID) {
                configFingerprint = hash(
                    configFingerprint,
                    "configFingerprint"
                );
            } else if (configFingerprint != null) {
                throw new IllegalArgumentException(
                    "Invalid draft cannot have a fingerprint"
                );
            }
            idempotencyKeyHash = hash(
                idempotencyKeyHash,
                "idempotencyKeyHash"
            );
            requestFingerprint = hash(
                requestFingerprint,
                "requestFingerprint"
            );
        }
    }

    public record AbandonDraftCommand(
        UUID projectId,
        UUID draftId,
        long expectedRevision,
        String idempotencyKeyHash,
        String requestFingerprint,
        String actorId,
        Instant occurredAt
    ) {

        public AbandonDraftCommand {
            actorId = commonMutation(
                projectId,
                draftId,
                expectedRevision,
                actorId,
                occurredAt
            );
            idempotencyKeyHash = hash(
                idempotencyKeyHash,
                "idempotencyKeyHash"
            );
            requestFingerprint = hash(
                requestFingerprint,
                "requestFingerprint"
            );
        }
    }

    private static String commonMutation(
        UUID projectId,
        UUID draftId,
        long expectedRevision,
        String actorId,
        Instant occurredAt
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(draftId, "draftId");
        if (expectedRevision < 1) {
            throw new IllegalArgumentException(
                "Expected revision must be positive"
            );
        }
        Objects.requireNonNull(occurredAt, "occurredAt");
        return bounded(actorId, "actorId", 255);
    }

    private static String required(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.trim();
    }

    private static String bounded(
        String value,
        String field,
        int maximumLength
    ) {
        String normalized = required(value, field);
        if (normalized.length() > maximumLength) {
            throw new IllegalArgumentException(field + " is too long");
        }
        return normalized;
    }

    private static String hash(String value, String field) {
        String normalized = required(value, field);
        if (!SHA_256.matcher(normalized).matches()) {
            throw new IllegalArgumentException(field + " must be SHA-256");
        }
        return normalized;
    }
}
