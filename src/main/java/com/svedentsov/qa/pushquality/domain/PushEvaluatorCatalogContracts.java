package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.Applicability;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.MissingContextOutcome;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.OutcomeMapping;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.PenaltySeverity;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.ReferenceVersionField;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.RuleAuthorityStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.RuleMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.SourceClauseStatus;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Typed read contracts for the project-scoped push evaluator library.
 */
public final class PushEvaluatorCatalogContracts {

    public static final String CONTRACT_VERSION = "push-evaluator-catalog-api-v1";
    public static final String CATALOG_VERSION = "push-evaluator-catalog-ru-v1";

    private PushEvaluatorCatalogContracts() {
    }

    public enum ResultValueKind {
        CATEGORICAL,
        NUMERIC,
        ADVISORY
    }

    public enum ResultDirection {
        HIGHER_IS_BETTER,
        NEUTRAL
    }

    public enum UsageResolutionMode {
        EXPLICIT,
        INHERITED_FROM_GROUP
    }

    public enum EvaluatorActionCode {
        VIEW_DETAIL
    }

    public enum CapabilityCode {
        READ_LIBRARY,
        VIEW_EVALUATOR_DETAIL,
        VIEW_EVALUATOR_USAGE,
        VIEW_RAW_EVALUATOR_PROMPT,
        CONFIGURE_EVALUATOR_IN_PROFILE,
        CREATE_EVALUATOR,
        EDIT_EVALUATOR,
        ARCHIVE_EVALUATOR,
        RESTORE_EVALUATOR,
        DELETE_EVALUATOR
    }

    public record PolicyRef(
        String policyId,
        String policyVersion,
        String policyDigest,
        String ruleCatalogDigest
    ) {

        public PolicyRef {
            policyId = required(policyId, "policyId");
            policyVersion = required(policyVersion, "policyVersion");
            policyDigest = digest(policyDigest, "policyDigest");
            ruleCatalogDigest = digest(
                ruleCatalogDigest,
                "ruleCatalogDigest"
            );
        }
    }

    public record VersionRef(
        String policyId,
        String policyVersion,
        String policyDigest,
        String evaluatorCode,
        UUID evaluatorVersionId,
        String definitionDigest
    ) {

        public VersionRef {
            policyId = required(policyId, "policyId");
            policyVersion = required(policyVersion, "policyVersion");
            policyDigest = digest(policyDigest, "policyDigest");
            evaluatorCode = machineCode(evaluatorCode, "evaluatorCode");
            definitionDigest = digest(
                definitionDigest,
                "definitionDigest"
            );
        }
    }

    public record ResultContract(
        ResultValueKind valueKind,
        ResultDirection direction,
        List<String> categories,
        List<String> specialStates,
        OutcomeMapping outcomeMapping,
        boolean evidenceRequired,
        boolean reasoningStored,
        PushEvaluatorPromptContracts.ScoreScale scoreScale
    ) {

        public ResultContract(
            ResultValueKind valueKind,
            ResultDirection direction,
            List<String> categories,
            List<String> specialStates,
            OutcomeMapping outcomeMapping,
            boolean evidenceRequired,
            boolean reasoningStored
        ) {
            this(
                valueKind,
                direction,
                categories,
                specialStates,
                outcomeMapping,
                evidenceRequired,
                reasoningStored,
                null
            );
        }

        public ResultContract {
            valueKind = Objects.requireNonNull(valueKind, "valueKind");
            direction = Objects.requireNonNull(direction, "direction");
            categories = List.copyOf(Objects.requireNonNull(
                categories,
                "categories"
            ));
            if (valueKind != ResultValueKind.NUMERIC
                && categories.isEmpty()) {
                throw new IllegalArgumentException(
                    "categories cannot be empty for a non-numeric result"
                );
            }
            specialStates = immutableRequired(
                specialStates,
                "specialStates"
            );
            outcomeMapping = Objects.requireNonNull(
                outcomeMapping,
                "outcomeMapping"
            );
            if (reasoningStored) {
                throw new IllegalArgumentException(
                    "Evaluator catalog cannot expose provider reasoning"
                );
            }
            if (valueKind == ResultValueKind.NUMERIC) {
                if (scoreScale == null
                    || outcomeMapping != OutcomeMapping.NUMERIC_LLM_SCORE
                    || direction != ResultDirection.HIGHER_IS_BETTER) {
                    throw new IllegalArgumentException(
                        "Numeric evaluator result requires an anchored higher-is-better score contract"
                    );
                }
            } else if (scoreScale != null) {
                throw new IllegalArgumentException(
                    "Only a numeric evaluator result can expose a score scale"
                );
            }
        }
    }

    public record UsageSummary(
        boolean available,
        int publishedProfileCount,
        int activeDraftCount,
        int defaultProfileCount,
        int historicalPublishedProfileCount,
        UsageResolutionMode resolutionMode,
        String reasonCode
    ) {

        public UsageSummary {
            if (publishedProfileCount < 0 || activeDraftCount < 0
                || defaultProfileCount < 0
                || historicalPublishedProfileCount < 0) {
                throw new IllegalArgumentException(
                    "Evaluator usage counts cannot be negative"
                );
            }
            resolutionMode = Objects.requireNonNull(
                resolutionMode,
                "resolutionMode"
            );
            reasonCode = machineCode(reasonCode, "reasonCode");
            if (!available && (publishedProfileCount != 0
                || activeDraftCount != 0
                || defaultProfileCount != 0
                || historicalPublishedProfileCount != 0)) {
                throw new IllegalArgumentException(
                    "Unavailable usage must not invent counts"
                );
            }
        }
    }

    public enum UsageKind {
        ACTIVE_DRAFT,
        PUBLISHED,
        HISTORICAL
    }

    public enum UsageBindingMode {
        PINNED,
        UNRESOLVED
    }

    public enum UsageResolutionSource {
        DRAFT_EXACT_VERSION,
        EVALUATOR_PUBLICATION,
        PUBLICATION_SNAPSHOT,
        UNAVAILABLE
    }

    public record EvaluatorUsageRow(
        UsageKind kind,
        UUID profileFamilyId,
        UUID profileId,
        UUID draftId,
        Integer version,
        String profileName,
        boolean defaultProfile,
        UsageResolutionMode resolutionMode,
        String href,
        UUID declaredEvaluatorVersionId,
        UUID evaluatorVersionId,
        Integer evaluatorVersion,
        UsageBindingMode bindingMode,
        UsageResolutionSource resolutionSource,
        String resolutionReasonCode,
        Long draftRevision,
        String profileFingerprint,
        String definitionDigest,
        String promptDigest
    ) {

        public EvaluatorUsageRow {
            kind = Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(profileFamilyId, "profileFamilyId");
            profileName = required(profileName, "profileName");
            resolutionMode = Objects.requireNonNull(
                resolutionMode,
                "resolutionMode"
            );
            href = required(href, "href");
            bindingMode = Objects.requireNonNull(bindingMode, "bindingMode");
            resolutionSource = Objects.requireNonNull(
                resolutionSource, "resolutionSource"
            );
            resolutionReasonCode = machineCode(
                resolutionReasonCode, "resolutionReasonCode"
            );
            boolean resolved = bindingMode == UsageBindingMode.PINNED;
            if (resolved != (evaluatorVersionId != null && evaluatorVersion != null)
                || evaluatorVersion != null && evaluatorVersion < 1
                || resolved && !Objects.equals(declaredEvaluatorVersionId, evaluatorVersionId)
                || resolved != (resolutionSource != UsageResolutionSource.UNAVAILABLE)
                || !resolved && (evaluatorVersionId != null || evaluatorVersion != null
                    || definitionDigest != null || promptDigest != null)
                || draftRevision != null && (draftRevision < 1 || kind != UsageKind.ACTIVE_DRAFT)) {
                throw new IllegalArgumentException("Evaluator usage binding is invalid");
            }
            if (kind == UsageKind.ACTIVE_DRAFT
                && (draftId == null || profileId != null
                || version != null || defaultProfile)
                || kind != UsageKind.ACTIVE_DRAFT
                && (profileId == null || draftId != null
                || version == null || version < 1)) {
                throw new IllegalArgumentException(
                    "Evaluator usage identity is invalid"
                );
            }
        }
    }

    public record EvaluatorUsage(
        UUID projectId,
        String evaluatorCode,
        String policyVersion,
        UsageSummary summary,
        List<EvaluatorUsageRow> rows
    ) {

        public EvaluatorUsage {
            Objects.requireNonNull(projectId, "projectId");
            evaluatorCode = machineCode(evaluatorCode, "evaluatorCode");
            policyVersion = required(policyVersion, "policyVersion");
            summary = Objects.requireNonNull(summary, "summary");
            rows = List.copyOf(rows);
            if (!summary.available() && !rows.isEmpty()) {
                throw new IllegalArgumentException(
                    "Unavailable evaluator usage cannot expose rows"
                );
            }
        }
    }

    public record EvaluatorAction(
        EvaluatorActionCode code,
        boolean allowed,
        String href,
        String reasonCode
    ) {

        public EvaluatorAction {
            code = Objects.requireNonNull(code, "code");
            href = required(href, "href");
            reasonCode = machineCode(reasonCode, "reasonCode");
        }
    }

    public record EvaluatorSummary(
        String evaluatorCode,
        LifecycleState lifecycleState,
        long definitionRevision,
        String definitionEtag,
        String familyCode,
        String label,
        String description,
        List<RuleMechanism> mechanisms,
        ResultContract resultContract,
        RuleAuthorityStatus authority,
        Applicability applicability,
        MissingContextOutcome missingContextOutcome,
        PenaltySeverity severity,
        boolean referenceRequired,
        List<ReferenceType> requiredReferenceTypes,
        VersionRef versionRef,
        String maintainer,
        SourceClauseStatus sourceStatus,
        UsageSummary usageSummary,
        List<EvaluatorAction> actions
    ) {

        public EvaluatorSummary {
            evaluatorCode = machineCode(evaluatorCode, "evaluatorCode");
            lifecycleState = Objects.requireNonNull(
                lifecycleState,
                "lifecycleState"
            );
            if (definitionRevision < 1) {
                throw new IllegalArgumentException(
                    "definitionRevision must be positive"
                );
            }
            definitionEtag = required(definitionEtag, "definitionEtag");
            familyCode = machineCode(familyCode, "familyCode");
            label = required(label, "label");
            description = required(description, "description");
            mechanisms = immutableRequired(mechanisms, "mechanisms");
            resultContract = Objects.requireNonNull(
                resultContract,
                "resultContract"
            );
            authority = Objects.requireNonNull(authority, "authority");
            applicability = Objects.requireNonNull(
                applicability,
                "applicability"
            );
            missingContextOutcome = Objects.requireNonNull(
                missingContextOutcome,
                "missingContextOutcome"
            );
            severity = Objects.requireNonNull(severity, "severity");
            requiredReferenceTypes = List.copyOf(Objects.requireNonNull(
                requiredReferenceTypes,
                "requiredReferenceTypes"
            ));
            if (referenceRequired != !requiredReferenceTypes.isEmpty()) {
                throw new IllegalArgumentException(
                    "Evaluator reference requirement is inconsistent"
                );
            }
            versionRef = Objects.requireNonNull(versionRef, "versionRef");
            maintainer = required(maintainer, "maintainer");
            sourceStatus = Objects.requireNonNull(
                sourceStatus,
                "sourceStatus"
            );
            usageSummary = Objects.requireNonNull(
                usageSummary,
                "usageSummary"
            );
            actions = immutableRequired(actions, "actions");
        }
    }

    public record FacetOption(String value, int count) {

        public FacetOption {
            value = required(value, "value");
            if (count < 0) {
                throw new IllegalArgumentException(
                    "Facet count cannot be negative"
                );
            }
        }
    }

    public record EvaluatorFacets(
        List<FacetOption> families,
        List<FacetOption> mechanisms,
        List<FacetOption> authorities,
        List<FacetOption> applicabilities,
        List<FacetOption> sourceStatuses,
        List<FacetOption> lifecycleStates
    ) {

        public EvaluatorFacets {
            families = List.copyOf(families);
            mechanisms = List.copyOf(mechanisms);
            authorities = List.copyOf(authorities);
            applicabilities = List.copyOf(applicabilities);
            sourceStatuses = List.copyOf(sourceStatuses);
            lifecycleStates = List.copyOf(lifecycleStates);
        }
    }

    public record EvaluatorCatalog(
        String contractVersion,
        String catalogVersion,
        UUID projectId,
        String locale,
        Instant generatedAt,
        PolicyRef currentPolicyRef,
        int total,
        int filteredTotal,
        int limit,
        int offset,
        Map<String, String> filters,
        EvaluatorFacets facets,
        List<EvaluatorSummary> items
    ) {

        public EvaluatorCatalog {
            contractVersion = required(
                contractVersion,
                "contractVersion"
            );
            catalogVersion = required(catalogVersion, "catalogVersion");
            Objects.requireNonNull(projectId, "projectId");
            locale = required(locale, "locale");
            generatedAt = Objects.requireNonNull(generatedAt, "generatedAt");
            currentPolicyRef = Objects.requireNonNull(
                currentPolicyRef,
                "currentPolicyRef"
            );
            if (total < 0 || filteredTotal < 0 || filteredTotal > total
                || limit < 1 || offset < 0) {
                throw new IllegalArgumentException(
                    "Evaluator catalog pagination is invalid"
                );
            }
            filters = Map.copyOf(filters);
            facets = Objects.requireNonNull(facets, "facets");
            items = List.copyOf(items);
            if (items.size() > limit) {
                throw new IllegalArgumentException(
                    "Evaluator catalog page exceeds its limit"
                );
            }
        }
    }

    public record SourceClauseRef(
        String sourceClauseId,
        String positiveExampleRef,
        String negativeExampleRef,
        String exceptionRef
    ) {

        public SourceClauseRef {
            sourceClauseId = machineCode(
                sourceClauseId,
                "sourceClauseId"
            );
            positiveExampleRef = required(
                positiveExampleRef,
                "positiveExampleRef"
            );
            negativeExampleRef = required(
                negativeExampleRef,
                "negativeExampleRef"
            );
            exceptionRef = required(exceptionRef, "exceptionRef");
        }
    }

    public record EvaluatorOwnership(
        String sourceDecisionOwner,
        String findingOwner,
        String penaltyOwner
    ) {

        public EvaluatorOwnership {
            sourceDecisionOwner = machineCode(
                sourceDecisionOwner,
                "sourceDecisionOwner"
            );
            findingOwner = machineCode(findingOwner, "findingOwner");
            penaltyOwner = machineCode(penaltyOwner, "penaltyOwner");
        }
    }

    public record EvaluatorImplementation(
        List<RuleMechanism> mechanisms,
        String deterministicImplementationVersion,
        String semanticTaskType,
        String promptView,
        boolean executableCodeExposed
    ) {

        public EvaluatorImplementation {
            mechanisms = immutableRequired(mechanisms, "mechanisms");
            deterministicImplementationVersion = required(
                deterministicImplementationVersion,
                "deterministicImplementationVersion"
            );
            semanticTaskType = required(
                semanticTaskType,
                "semanticTaskType"
            );
            promptView = machineCode(promptView, "promptView");
            if (executableCodeExposed) {
                throw new IllegalArgumentException(
                    "Evaluator implementation code must remain server-owned"
                );
            }
        }
    }

    public record SecurityDisclosure(
        boolean rawPromptIncluded,
        boolean protectedEnvelopeIncluded,
        boolean providerPayloadIncluded,
        boolean chainOfThoughtIncluded
    ) {

        public SecurityDisclosure {
            if (rawPromptIncluded || protectedEnvelopeIncluded
                || providerPayloadIncluded || chainOfThoughtIncluded) {
                throw new IllegalArgumentException(
                    "Evaluator detail disclosure is unsafe"
                );
            }
        }
    }

    public record EvaluatorDetail(
        EvaluatorSummary summary,
        List<String> contextRequirements,
        List<ReferenceVersionField> referenceRequirements,
        EvaluatorOwnership ownership,
        List<SourceClauseRef> sourceClauses,
        EvaluatorImplementation implementation,
        List<VersionRef> versionHistory,
        SecurityDisclosure securityDisclosure
    ) {

        public EvaluatorDetail {
            summary = Objects.requireNonNull(summary, "summary");
            contextRequirements = List.copyOf(contextRequirements);
            referenceRequirements = List.copyOf(referenceRequirements);
            ownership = Objects.requireNonNull(ownership, "ownership");
            sourceClauses = immutableRequired(
                sourceClauses,
                "sourceClauses"
            );
            implementation = Objects.requireNonNull(
                implementation,
                "implementation"
            );
            versionHistory = immutableRequired(
                versionHistory,
                "versionHistory"
            );
            securityDisclosure = Objects.requireNonNull(
                securityDisclosure,
                "securityDisclosure"
            );
        }
    }

    public record Capability(
        CapabilityCode code,
        boolean allowed,
        String requiredPermission,
        String reasonCode
    ) {

        public Capability {
            code = Objects.requireNonNull(code, "code");
            requiredPermission = machineCode(
                requiredPermission,
                "requiredPermission"
            );
            reasonCode = machineCode(reasonCode, "reasonCode");
        }
    }

    public record EvaluatorCapabilities(
        UUID projectId,
        String contractVersion,
        boolean readOnly,
        List<Capability> operations
    ) {

        public EvaluatorCapabilities {
            Objects.requireNonNull(projectId, "projectId");
            contractVersion = required(
                contractVersion,
                "contractVersion"
            );
            operations = immutableRequired(operations, "operations");
        }
    }

    private static <T> List<T> immutableRequired(
        List<T> values,
        String field
    ) {
        List<T> copy = List.copyOf(Objects.requireNonNull(values, field));
        if (copy.isEmpty()) {
            throw new IllegalArgumentException(field + " cannot be empty");
        }
        return copy;
    }

    private static String required(String value, String field) {
        String normalized = Objects.requireNonNull(value, field).trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return normalized;
    }

    private static String machineCode(String value, String field) {
        String normalized = required(value, field);
        if (!normalized.matches("[A-Z][A-Z0-9_:-]*")) {
            throw new IllegalArgumentException(field + " is not a machine code");
        }
        return normalized;
    }

    private static String digest(String value, String field) {
        String normalized = required(value, field);
        if (!normalized.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(field + " must be SHA-256");
        }
        return normalized;
    }
}
