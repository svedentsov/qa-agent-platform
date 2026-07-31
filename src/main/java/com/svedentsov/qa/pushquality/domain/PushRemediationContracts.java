package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleFinding;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Versioned, bounded remediation records. These records are advisory output and
 * cannot carry replacement content or release decisions.
 */
public final class PushRemediationContracts {

    public static final String REMEDIATION_VERSION = "push-remediation-v1";

    private PushRemediationContracts() {
    }

    public enum RemediationStatus {
        AVAILABLE,
        NEEDS_CONTEXT,
        NOT_AVAILABLE,
        NOT_APPLICABLE
    }

    public enum ImprovementPlanStatus {
        AVAILABLE,
        PARTIAL,
        NOT_AVAILABLE,
        NOT_APPLICABLE
    }

    public enum RemediationReason {
        REFERENCE_SOURCE_MISSING,
        SENSITIVE_CONTEXT_REQUIRED,
        SAFE_TEMPLATE_UNAVAILABLE,
        SEMANTIC_EVALUATION_INCOMPLETE,
        SOURCE_EXPIRED,
        CONFLICTING_REMEDIATIONS,
        NO_ACTION_REQUIRED
    }

    public enum RemediationAction {
        SHORTEN_TO_PROVIDER_LIMIT,
        REPLACE_PLACEHOLDER,
        REMOVE_RECIPIENT_IDENTIFIER,
        REMOVE_OR_MASK_PII,
        VERIFY_OR_REMOVE_CLAIM,
        REPLACE_PRESSURE_WITH_NEUTRAL_CTA,
        CLARIFY_BENEFIT_AND_ACTION,
        ALIGN_TITLE_AND_BODY,
        FIX_LANGUAGE_OR_GRAMMAR
    }

    public enum RemediationConstraint {
        PRESERVE_VERIFIED_FACTS,
        NO_NEW_COMMERCIAL_FACTS,
        NO_RECIPIENT_IDENTIFIER,
        NO_PII_OR_SECRET,
        NO_HTML_MARKDOWN_URL_OR_TOOL_INSTRUCTION,
        RESPECT_PROVIDER_LIMIT,
        KEEP_MANUAL_REVIEW,
        DO_NOT_AUTO_APPLY
    }

    public enum RemediationSource {
        RULE_TEMPLATE,
        SEMANTIC_TEMPLATE
    }

    public enum RemediationValidationStatus {
        VALIDATED
    }

    public record Remediation(
            RemediationStatus status,
            RemediationReason reasonCode,
            RemediationAction actionCode,
            List<String> targetFields,
            String guidance,
            List<RemediationConstraint> constraints,
            boolean requiresExternalFact,
            RemediationSource source,
            RemediationValidationStatus validationStatus,
            String definitionVersion
    ) {

        public Remediation {
            Objects.requireNonNull(status, "status");
            targetFields = canonicalTargets(targetFields);
            constraints = List.copyOf(
                    constraints == null ? List.of() : constraints
            );
            if (constraints.stream().distinct().count()
                    != constraints.size()) {
                throw new IllegalArgumentException(
                        "remediation constraints must be unique"
                );
            }
            guidance = nullablePlainText(guidance, "guidance", 500);
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(validationStatus, "validationStatus");
            if (!REMEDIATION_VERSION.equals(definitionVersion)) {
                throw new IllegalArgumentException(
                        "unsupported remediation definition version"
                );
            }
            validateStatus(
                    status,
                    reasonCode,
                    actionCode,
                    targetFields,
                    guidance,
                    constraints,
                    requiresExternalFact
            );
        }
    }

    public record ImprovementPlan(
            ImprovementPlanStatus status,
            RemediationReason reasonCode,
            String summary,
            List<UUID> orderedFindingIds,
            boolean generatedRewriteAvailable,
            String definitionVersion
    ) {

        public ImprovementPlan {
            Objects.requireNonNull(status, "status");
            summary = nullablePlainText(summary, "summary", 500);
            orderedFindingIds = List.copyOf(
                    orderedFindingIds == null
                            ? List.of()
                            : orderedFindingIds
            );
            if (orderedFindingIds.stream().anyMatch(Objects::isNull)
                    || orderedFindingIds.stream().distinct().count()
                    != orderedFindingIds.size()) {
                throw new IllegalArgumentException(
                        "orderedFindingIds must be unique and non-null"
                );
            }
            if (generatedRewriteAvailable) {
                throw new IllegalArgumentException(
                        "generated rewrite is unavailable in remediation v1"
                );
            }
            if (!REMEDIATION_VERSION.equals(definitionVersion)) {
                throw new IllegalArgumentException(
                        "unsupported improvement-plan definition version"
                );
            }
            validatePlan(status, reasonCode, summary, orderedFindingIds);
        }
    }

    public record PreparedFinding(
            UUID findingId,
            RuleFinding finding,
            Remediation remediation
    ) {

        public PreparedFinding {
            Objects.requireNonNull(findingId, "findingId");
            Objects.requireNonNull(finding, "finding");
            Objects.requireNonNull(remediation, "remediation");
        }
    }

    public record PreparedPlan(
            ImprovementPlan improvementPlan,
            List<PreparedFinding> findings
    ) {

        public PreparedPlan {
            Objects.requireNonNull(improvementPlan, "improvementPlan");
            findings = List.copyOf(findings == null ? List.of() : findings);
            Map<UUID, Long> counts = findings.stream().collect(
                    java.util.stream.Collectors.groupingBy(
                            PreparedFinding::findingId,
                            java.util.stream.Collectors.counting()
                    )
            );
            if (counts.values().stream().anyMatch(count -> count != 1)) {
                throw new IllegalArgumentException(
                        "prepared finding ids must be unique"
                );
            }
        }

        public Remediation remediation(UUID findingId) {
            return findings.stream()
                    .filter(item -> item.findingId().equals(findingId))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException(
                            "prepared remediation is missing"
                    ))
                    .remediation();
        }
    }

    public static Locale supportedLocale(Locale requested) {
        if (requested != null
                && "en".equalsIgnoreCase(requested.getLanguage())) {
            return Locale.ENGLISH;
        }
        return Locale.forLanguageTag("ru");
    }

    private static void validateStatus(
            RemediationStatus status,
            RemediationReason reason,
            RemediationAction action,
            List<String> targets,
            String guidance,
            List<RemediationConstraint> constraints,
            boolean requiresExternalFact
    ) {
        switch (status) {
            case AVAILABLE -> {
                requireAction(action, targets, guidance, constraints);
                if (reason != null || requiresExternalFact) {
                    throw new IllegalArgumentException(
                            "AVAILABLE remediation cannot require context"
                    );
                }
            }
            case NEEDS_CONTEXT -> {
                requireAction(action, targets, guidance, constraints);
                if ((reason != RemediationReason.REFERENCE_SOURCE_MISSING
                        && reason
                        != RemediationReason.SENSITIVE_CONTEXT_REQUIRED)
                        || !requiresExternalFact) {
                    throw new IllegalArgumentException(
                            "NEEDS_CONTEXT remediation is invalid"
                    );
                }
            }
            case NOT_AVAILABLE -> {
                if (reason != RemediationReason.SAFE_TEMPLATE_UNAVAILABLE
                        && reason
                        != RemediationReason.SEMANTIC_EVALUATION_INCOMPLETE
                        && reason != RemediationReason.SOURCE_EXPIRED
                        && reason
                        != RemediationReason.CONFLICTING_REMEDIATIONS) {
                    throw new IllegalArgumentException(
                            "NOT_AVAILABLE reason is invalid"
                    );
                }
                requireNoAction(
                        action,
                        targets,
                        guidance,
                        constraints,
                        requiresExternalFact
                );
            }
            case NOT_APPLICABLE -> {
                if (reason != RemediationReason.NO_ACTION_REQUIRED) {
                    throw new IllegalArgumentException(
                            "NOT_APPLICABLE reason is invalid"
                    );
                }
                requireNoAction(
                        action,
                        targets,
                        guidance,
                        constraints,
                        requiresExternalFact
                );
            }
        }
    }

    private static void validatePlan(
            ImprovementPlanStatus status,
            RemediationReason reason,
            String summary,
            List<UUID> findingIds
    ) {
        switch (status) {
            case AVAILABLE, PARTIAL -> {
                if (summary == null || findingIds.isEmpty()) {
                    throw new IllegalArgumentException(
                            "available improvement plan requires steps"
                    );
                }
                if (status == ImprovementPlanStatus.AVAILABLE
                        && reason != null) {
                    throw new IllegalArgumentException(
                            "available improvement plan cannot have a reason"
                    );
                }
                if (status == ImprovementPlanStatus.PARTIAL
                        && !unavailableReason(reason)) {
                    throw new IllegalArgumentException(
                            "partial improvement plan requires a reason"
                    );
                }
            }
            case NOT_AVAILABLE -> {
                if (!unavailableReason(reason) || summary != null) {
                    throw new IllegalArgumentException(
                            "unavailable improvement plan is invalid"
                    );
                }
            }
            case NOT_APPLICABLE -> {
                if (reason != RemediationReason.NO_ACTION_REQUIRED
                        || summary != null
                        || !findingIds.isEmpty()) {
                    throw new IllegalArgumentException(
                            "not-applicable improvement plan is invalid"
                    );
                }
            }
        }
    }

    private static boolean unavailableReason(RemediationReason reason) {
        return reason == RemediationReason.SAFE_TEMPLATE_UNAVAILABLE
                || reason
                == RemediationReason.SEMANTIC_EVALUATION_INCOMPLETE
                || reason == RemediationReason.SOURCE_EXPIRED
                || reason
                == RemediationReason.CONFLICTING_REMEDIATIONS;
    }

    private static void requireAction(
            RemediationAction action,
            List<String> targets,
            String guidance,
            List<RemediationConstraint> constraints
    ) {
        if (action == null || targets.isEmpty() || guidance == null
                || constraints.isEmpty()) {
            throw new IllegalArgumentException(
                    "actionable remediation payload is incomplete"
            );
        }
    }

    private static void requireNoAction(
            RemediationAction action,
            List<String> targets,
            String guidance,
            List<RemediationConstraint> constraints,
            boolean requiresExternalFact
    ) {
        if (action != null || !targets.isEmpty() || guidance != null
                || !constraints.isEmpty() || requiresExternalFact) {
            throw new IllegalArgumentException(
                    "non-actionable remediation contains action payload"
            );
        }
    }

    private static List<String> canonicalTargets(List<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        java.util.LinkedHashSet<String> values =
                new java.util.LinkedHashSet<>();
        for (String value : raw) {
            if (value == null) {
                throw new IllegalArgumentException(
                        "remediation target cannot be null"
                );
            }
            String canonical = value.trim().toLowerCase(Locale.ROOT);
            if (!"title".equals(canonical)
                    && !"description".equals(canonical)) {
                throw new IllegalArgumentException(
                        "unsupported remediation target"
                );
            }
            values.add(canonical);
        }
        if (values.size() == 2) {
            return List.of("title", "description");
        }
        return values.contains("title")
                ? List.of("title")
                : List.of("description");
    }

    private static String nullablePlainText(
            String value,
            String name,
            int maxLength
    ) {
        if (value == null) {
            return null;
        }
        String result = value.trim();
        String lower = result.toLowerCase(Locale.ROOT);
        if (result.isEmpty() || result.length() > maxLength
                || result.chars().anyMatch(character ->
                Character.isISOControl(character))
                || result.indexOf('<') >= 0
                || result.indexOf('>') >= 0
                || result.indexOf('`') >= 0
                || lower.contains("http://")
                || lower.contains("https://")
                || lower.contains("www.")
                || result.contains("](")) {
            throw new IllegalArgumentException(
                    name + " must be bounded safe plain text"
            );
        }
        return result;
    }
}
