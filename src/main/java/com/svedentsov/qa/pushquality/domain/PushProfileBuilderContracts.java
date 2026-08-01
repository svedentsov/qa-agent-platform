package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptProtection;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptQualityState;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptSource;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Typed public and persistence contracts for the Push evaluation profile
 * builder. Raw prompts deliberately use a separate command boundary.
 */
public final class PushProfileBuilderContracts {

    public static final String UI_CONTRACT_VERSION =
            "push-profile-builder-ui-v1";
    public static final String FORM_SCHEMA_VERSION =
            "push-profile-builder-form-v1";
    public static final String PROFILE_SCHEMA_VERSION =
            "push-evaluation-profile-v2";
    public static final String CATALOG_VERSION =
            "push-profile-builder-catalog-v1";
    public static final String SAFETY_ENVELOPE_VERSION =
            "push-semantic-safety-envelope-v1";

    private PushProfileBuilderContracts() {
    }

    public enum PresetCode {
        RECOMMENDED,
        PROMO,
        SERVICE,
        WINBACK
    }

    public enum CheckType {
        CLAIMS("CLAIM_EXTRACT"),
        LANGUAGE("LANGUAGE_RELATION_EVALUATE"),
        TONE("TONE_SAFETY_CLASSIFY"),
        VERIFICATION("FINDING_VERIFY"),
        REMEDIATION("REMEDIATION_PLAN");

        private final String taskType;

        CheckType(String taskType) {
            this.taskType = taskType;
        }

        public String taskType() {
            return taskType;
        }
    }

    public enum Strictness {
        CAREFUL,
        BALANCED,
        STRICT
    }

    public enum Reaction {
        SHOW,
        REVIEW,
        TIGHTEN
    }

    public enum AiMode {
        ADVISORY,
        DECISION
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

    public enum FamilyStatus {
        PUBLISHED,
        DRAFT,
        ADVISORY,
        ATTENTION
    }

    public enum IssueSeverity {
        ERROR,
        WARNING
    }

    public record ProfileScope(
            List<String> campaignTypes,
            List<String> locales,
            List<String> platforms,
            List<String> providers
    ) implements StrictJsonInput {

        public ProfileScope {
            campaignTypes = values(campaignTypes, 16, "campaignTypes");
            locales = values(locales, 16, "locales");
            platforms = values(platforms, 16, "platforms");
            providers = values(providers, 16, "providers");
        }
    }

    public record ContentAllowances(
            boolean emojiAllowed,
            boolean discountsAllowed,
            boolean freeDeliveryAllowed,
            boolean limitedUrgencyAllowed
    ) implements StrictJsonInput {
    }

    public record DecisionPolicy(
            Map<CheckType, Integer> weights,
            int rowThreshold,
            int batchThreshold,
            Reaction reaction,
            AiMode aiMode
    ) implements StrictJsonInput {

        public DecisionPolicy {
            weights = enumMap(weights, "weights");
            reaction = Objects.requireNonNull(reaction, "reaction");
            aiMode = Objects.requireNonNull(aiMode, "aiMode");
        }
    }

    public record ProfileForm(
            String schemaVersion,
            String name,
            String description,
            PresetCode presetCode,
            ProfileScope scope,
            ContentAllowances allowances,
            Map<CheckType, Strictness> checkStrictness,
            DecisionPolicy decision
    ) implements StrictJsonInput {

        public ProfileForm {
            schemaVersion = requiredText(
                    schemaVersion,
                    "schemaVersion",
                    80,
                    true
            );
            name = text(name, "name", 160);
            description = text(description, "description", 1_000);
            presetCode = Objects.requireNonNull(presetCode, "presetCode");
            scope = Objects.requireNonNull(scope, "scope");
            allowances = Objects.requireNonNull(allowances, "allowances");
            checkStrictness = enumMap(
                    checkStrictness,
                    "checkStrictness"
            );
            decision = Objects.requireNonNull(decision, "decision");
        }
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
            code = machineCode(code, "code");
            fieldPath = requiredText(
                    fieldPath,
                    "fieldPath",
                    200,
                    true
            );
            message = requiredText(message, "message", 500, false);
            correction = requiredText(
                    correction,
                    "correction",
                    500,
                    false
            );
        }
    }

    public record ProfileDraft(
            UUID id,
            UUID projectId,
            UUID profileFamilyId,
            UUID baseProfileId,
            DraftStatus status,
            long revision,
            ProfileForm form,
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
            status = Objects.requireNonNull(status, "status");
            if (revision < 1) {
                throw new IllegalArgumentException(
                        "Profile draft revision must be positive"
                );
            }
            form = Objects.requireNonNull(form, "form");
            validationState = Objects.requireNonNull(
                    validationState,
                    "validationState"
            );
            validationIssues = List.copyOf(
                    Objects.requireNonNull(
                            validationIssues,
                            "validationIssues"
                    )
            );
            configFingerprint = nullableHash(configFingerprint);
            createdBy = requiredText(
                    createdBy,
                    "createdBy",
                    255,
                    false
            );
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
            updatedBy = requiredText(
                    updatedBy,
                    "updatedBy",
                    255,
                    false
            );
            updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
        }

        @JsonIgnore
        public String etag() {
            return "\"push-profile-draft-" + revision + "\"";
        }
    }

    /**
     * Trusted metadata for the exact prompt used by one semantic task. Raw
     * prompt text is deliberately absent from the profile snapshot.
     */
    public record ProfilePromptSnapshot(
            CheckType checkType,
            PromptSource source,
            UUID promptVersionId,
            Integer promptVersion,
            String builtInVersion,
            String promptDigest,
            PromptQualityState qualityState,
            PromptProtection protection
    ) {

        public ProfilePromptSnapshot {
            checkType = Objects.requireNonNull(checkType, "checkType");
            source = Objects.requireNonNull(source, "source");
            promptDigest = hash(promptDigest, "promptDigest");
            qualityState = Objects.requireNonNull(
                    qualityState,
                    "qualityState"
            );
            protection = Objects.requireNonNull(protection, "protection");
            if (source == PromptSource.BUILT_IN) {
                if (promptVersionId != null || promptVersion != null) {
                    throw new IllegalArgumentException(
                            "Built-in prompt cannot reference a draft version"
                    );
                }
                builtInVersion = requiredText(
                        builtInVersion,
                        "builtInVersion",
                        80,
                        true
                );
            } else {
                Objects.requireNonNull(
                        promptVersionId,
                        "promptVersionId"
                );
                if (promptVersion == null || promptVersion < 1) {
                    throw new IllegalArgumentException(
                            "Prompt version must be positive"
                    );
                }
                if (builtInVersion != null) {
                    throw new IllegalArgumentException(
                            "Draft prompt cannot use a built-in version"
                    );
                }
            }
        }
    }

    /** Canonical server-owned payload ready for immutable publication. */
    public record CompiledProfile(
            Map<String, Object> platformProfile,
            Map<String, Object> brandPolicy,
            Map<String, Object> rules,
            Map<String, Object> thresholds,
            Map<String, Object> modelCapabilityProfile,
            Map<String, Object> calibrationPolicy,
            List<ProfilePromptSnapshot> prompts,
            String configFingerprint
    ) {

        public CompiledProfile {
            platformProfile = Map.copyOf(platformProfile);
            brandPolicy = Map.copyOf(brandPolicy);
            rules = Map.copyOf(rules);
            thresholds = Map.copyOf(thresholds);
            modelCapabilityProfile = Map.copyOf(modelCapabilityProfile);
            calibrationPolicy = Map.copyOf(calibrationPolicy);
            prompts = List.copyOf(prompts);
            configFingerprint = hash(
                    configFingerprint,
                    "configFingerprint"
            );
        }
    }

    public record ProfileFamilySummary(
            UUID familyId,
            String name,
            String description,
            FamilyStatus status,
            Integer publishedVersion,
            UUID publishedProfileId,
            UUID draftId,
            Long draftRevision,
            boolean defaultProfile,
            String calibrationLabel,
            Instant updatedAt,
            String updatedBy,
            long auditCount
    ) {

        public ProfileFamilySummary {
            Objects.requireNonNull(familyId, "familyId");
            name = requiredText(name, "name", 160, false);
            description = text(description, "description", 1_000);
            status = Objects.requireNonNull(status, "status");
            if (publishedVersion != null && publishedVersion < 1) {
                throw new IllegalArgumentException(
                        "Published profile version must be positive"
                );
            }
            if (draftRevision != null && draftRevision < 1) {
                throw new IllegalArgumentException(
                        "Draft revision must be positive"
                );
            }
            calibrationLabel = requiredText(
                    calibrationLabel,
                    "calibrationLabel",
                    240,
                    false
            );
            Objects.requireNonNull(updatedAt, "updatedAt");
            updatedBy = requiredText(
                    updatedBy,
                    "updatedBy",
                    255,
                    false
            );
            if (auditCount < 0) {
                throw new IllegalArgumentException(
                        "Audit count cannot be negative"
                );
            }
        }
    }

    public record CatalogOption(
            String code,
            String label,
            String description
    ) {

        public CatalogOption {
            code = requiredText(code, "code", 100, true);
            label = requiredText(label, "label", 160, false);
            description = text(description, "description", 500);
        }
    }

    public record PresetDefinition(
            PresetCode code,
            String label,
            String description,
            String effect,
            String reviewBias
    ) {

        public PresetDefinition {
            code = Objects.requireNonNull(code, "code");
            label = requiredText(label, "label", 160, false);
            description = requiredText(
                    description,
                    "description",
                    500,
                    false
            );
            effect = requiredText(effect, "effect", 500, false);
            reviewBias = requiredText(
                    reviewBias,
                    "reviewBias",
                    500,
                    false
            );
        }
    }

    public record CheckDefinition(
            CheckType code,
            String taskType,
            String label,
            String description,
            String example,
            String recommended,
            boolean protectedSetting
    ) {

        public CheckDefinition {
            code = Objects.requireNonNull(code, "code");
            taskType = machineCode(taskType, "taskType");
            label = requiredText(label, "label", 160, false);
            description = requiredText(
                    description,
                    "description",
                    500,
                    false
            );
            example = requiredText(example, "example", 500, false);
            recommended = requiredText(
                    recommended,
                    "recommended",
                    500,
                    false
            );
        }
    }

    public record NumberRange(int minimum, int maximum, int step) {

        public NumberRange {
            if (minimum > maximum || step < 1) {
                throw new IllegalArgumentException("Invalid numeric range");
            }
        }
    }

    public record ScopeCatalog(
            List<CatalogOption> campaignTypes,
            List<CatalogOption> locales,
            List<CatalogOption> platforms,
            List<CatalogOption> providers
    ) {

        public ScopeCatalog {
            campaignTypes = List.copyOf(campaignTypes);
            locales = List.copyOf(locales);
            platforms = List.copyOf(platforms);
            providers = List.copyOf(providers);
        }
    }

    public record BuilderCatalog(
            String contractVersion,
            String catalogVersion,
            String formSchemaVersion,
            String profileSchemaVersion,
            String safetyEnvelopeVersion,
            List<PresetDefinition> presets,
            ScopeCatalog scope,
            List<CheckDefinition> checks,
            NumberRange weightRange,
            NumberRange thresholdRange,
            List<CatalogOption> strictnessOptions,
            List<CatalogOption> reactionOptions,
            List<CatalogOption> aiModeOptions,
            List<String> promptVariables
    ) {

        public BuilderCatalog {
            contractVersion = requiredText(
                    contractVersion,
                    "contractVersion",
                    80,
                    true
            );
            catalogVersion = requiredText(
                    catalogVersion,
                    "catalogVersion",
                    80,
                    true
            );
            formSchemaVersion = requiredText(
                    formSchemaVersion,
                    "formSchemaVersion",
                    80,
                    true
            );
            profileSchemaVersion = requiredText(
                    profileSchemaVersion,
                    "profileSchemaVersion",
                    80,
                    true
            );
            safetyEnvelopeVersion = requiredText(
                    safetyEnvelopeVersion,
                    "safetyEnvelopeVersion",
                    80,
                    true
            );
            presets = List.copyOf(presets);
            scope = Objects.requireNonNull(scope, "scope");
            checks = List.copyOf(checks);
            weightRange = Objects.requireNonNull(
                    weightRange,
                    "weightRange"
            );
            thresholdRange = Objects.requireNonNull(
                    thresholdRange,
                    "thresholdRange"
            );
            strictnessOptions = List.copyOf(strictnessOptions);
            reactionOptions = List.copyOf(reactionOptions);
            aiModeOptions = List.copyOf(aiModeOptions);
            promptVariables = List.copyOf(promptVariables);
        }
    }

    public record CreateDraftCommand(
            UUID draftId,
            UUID projectId,
            UUID profileFamilyId,
            UUID baseProfileId,
            String familyStableKey,
            ProfileForm form,
            String idempotencyKeyHash,
            String actorId,
            Instant occurredAt
    ) {

        public CreateDraftCommand {
            Objects.requireNonNull(draftId, "draftId");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(profileFamilyId, "profileFamilyId");
            familyStableKey = requiredText(
                    familyStableKey,
                    "familyStableKey",
                    200,
                    true
            );
            form = Objects.requireNonNull(form, "form");
            idempotencyKeyHash = hash(
                    idempotencyKeyHash,
                    "idempotencyKeyHash"
            );
            actorId = requiredText(actorId, "actorId", 255, false);
            occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    /** Reconstructable v2 source used to create a new mutable version. */
    public record PublishedProfileBase(
            UUID profileFamilyId,
            UUID profileId,
            ProfileForm form
    ) {

        public PublishedProfileBase {
            Objects.requireNonNull(profileFamilyId, "profileFamilyId");
            Objects.requireNonNull(profileId, "profileId");
            form = Objects.requireNonNull(form, "form");
        }
    }

    public record UpdateDraftCommand(
            UUID projectId,
            UUID draftId,
            long expectedRevision,
            ProfileForm form,
            String actorId,
            Instant occurredAt
    ) {

        public UpdateDraftCommand {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(draftId, "draftId");
            if (expectedRevision < 1) {
                throw new IllegalArgumentException(
                        "Expected revision must be positive"
                );
            }
            form = Objects.requireNonNull(form, "form");
            actorId = requiredText(actorId, "actorId", 255, false);
            occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    public record ValidateDraftCommand(
            UUID projectId,
            UUID draftId,
            long expectedRevision,
            ValidationState validationState,
            List<ValidationIssue> issues,
            String configFingerprint,
            String requestFingerprint,
            String actorId,
            Instant occurredAt
    ) {

        public ValidateDraftCommand {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(draftId, "draftId");
            if (expectedRevision < 1) {
                throw new IllegalArgumentException(
                        "Expected revision must be positive"
                );
            }
            validationState = Objects.requireNonNull(
                    validationState,
                    "validationState"
            );
            issues = List.copyOf(issues);
            configFingerprint = nullableHash(configFingerprint);
            requestFingerprint = hash(
                    requestFingerprint,
                    "requestFingerprint"
            );
            actorId = requiredText(actorId, "actorId", 255, false);
            occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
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
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(draftId, "draftId");
            if (expectedRevision < 1) {
                throw new IllegalArgumentException(
                        "Expected revision must be positive"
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
            actorId = requiredText(actorId, "actorId", 255, false);
            occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    private static <V> Map<CheckType, V> enumMap(
            Map<CheckType, V> source,
            String field
    ) {
        Objects.requireNonNull(source, field);
        EnumMap<CheckType, V> copy = new EnumMap<>(CheckType.class);
        source.forEach((key, value) -> copy.put(
                Objects.requireNonNull(key, field + " key"),
                Objects.requireNonNull(value, field + " value")
        ));
        return Collections.unmodifiableMap(copy);
    }

    private static List<String> values(
            List<String> source,
            int maximum,
            String field
    ) {
        Objects.requireNonNull(source, field);
        if (source.size() > maximum) {
            throw new IllegalArgumentException(field + " is too large");
        }
        LinkedHashSet<String> normalized = new LinkedHashSet<>();
        for (String value : source) {
            normalized.add(requiredText(value, field, 80, true));
        }
        return List.copyOf(new ArrayList<>(normalized));
    }

    private static String text(String value, String field, int maximum) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.length() > maximum) {
            throw new IllegalArgumentException(field + " is too long");
        }
        return normalized;
    }

    private static String requiredText(
            String value,
            String field,
            int maximum,
            boolean machineSafe
    ) {
        String normalized = text(value, field, maximum);
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(field + " is required");
        }
        if (machineSafe
                && !normalized.matches("[A-Za-z0-9._:{}-]+")) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    private static String machineCode(String value, String field) {
        String normalized = requiredText(value, field, 100, true);
        if (!normalized.matches("[A-Z][A-Z0-9_]{0,99}")) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    private static String hash(String value, String field) {
        String normalized = requiredText(value, field, 64, true);
        if (!normalized.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    private static String nullableHash(String value) {
        return value == null ? null : hash(value, "hash");
    }
}
