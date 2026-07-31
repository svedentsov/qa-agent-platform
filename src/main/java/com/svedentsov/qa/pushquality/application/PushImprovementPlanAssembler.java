package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.Severity;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.ImprovementPlan;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.ImprovementPlanStatus;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.PreparedFinding;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.PreparedPlan;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.Remediation;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationAction;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationReason;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationSource;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationStatus;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushRemediationContracts.REMEDIATION_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushRemediationContracts.supportedLocale;

/**
 * Deterministically assembles one revision-specific improvement plan without
 * changing evaluation findings, scores, verdicts or content.
 */
@Component
public final class PushImprovementPlanAssembler {

    private static final int MAX_SUMMARY_LENGTH = 500;
    private static final Set<ActionPair> CONFLICTS = Set.of(
            ActionPair.of(
                    RemediationAction.REPLACE_PLACEHOLDER,
                    RemediationAction.VERIFY_OR_REMOVE_CLAIM
            ),
            ActionPair.of(
                    RemediationAction.REPLACE_PLACEHOLDER,
                    RemediationAction.REMOVE_OR_MASK_PII
            )
    );

    private final PushRemediationDefinitionRegistry registry;

    public PushImprovementPlanAssembler(
            PushRemediationDefinitionRegistry registry
    ) {
        this.registry = java.util.Objects.requireNonNull(
                registry,
                "registry"
        );
    }

    public PreparedPlan assemble(
            UUID rowEvaluationId,
            List<RuleFinding> findings,
            Locale locale
    ) {
        if (rowEvaluationId == null) {
            throw new IllegalArgumentException(
                    "rowEvaluationId is required"
            );
        }
        List<RuleFinding> safeFindings = List.copyOf(
                findings == null ? List.of() : findings
        );
        List<PreparedFinding> prepared = new ArrayList<>(
                safeFindings.size()
        );
        for (int index = 0; index < safeFindings.size(); index++) {
            RuleFinding finding = safeFindings.get(index);
            UUID findingId = findingId(rowEvaluationId, index, finding);
            prepared.add(new PreparedFinding(
                    findingId,
                    finding,
                    registry.render(finding, locale)
            ));
        }
        PlanResolution resolution = resolve(
                prepared.stream()
                        .map(PlanFinding::from)
                        .toList(),
                locale
        );
        Map<UUID, Remediation> resolved = new LinkedHashMap<>();
        for (PlanFinding finding : resolution.findings()) {
            resolved.put(finding.findingId(), finding.remediation());
        }
        List<PreparedFinding> resolvedFindings = prepared.stream()
                .map(item -> new PreparedFinding(
                        item.findingId(),
                        item.finding(),
                        resolved.get(item.findingId())
                ))
                .toList();
        return new PreparedPlan(
                resolution.improvementPlan(),
                resolvedFindings
        );
    }

    /**
     * Rebuilds a plan from immutable, backend-validated finding projections.
     * This path never renders model-provided text or changes persisted
     * findings; it only orders and summarizes their trusted remediation.
     */
    public ImprovementPlan assembleStored(
            List<StoredFinding> findings,
            Locale locale
    ) {
        List<StoredFinding> safeFindings = List.copyOf(
                findings == null ? List.of() : findings
        );
        return resolve(
                safeFindings.stream()
                        .map(PlanFinding::from)
                        .toList(),
                locale
        ).improvementPlan();
    }

    private PlanResolution resolve(
            List<PlanFinding> candidates,
            Locale locale
    ) {
        List<PlanFinding> prepared = new ArrayList<>(candidates);
        List<PlanFinding> ordered = prepared.stream()
                .sorted(priority())
                .toList();
        Set<UUID> conflicts = conflictingFindingIds(ordered);
        if (!conflicts.isEmpty()) {
            List<PlanFinding> resolved = new ArrayList<>(
                    prepared.size()
            );
            for (PlanFinding item : prepared) {
                Remediation remediation = conflicts.contains(
                        item.findingId()
                )
                        ? registry.unavailable(
                                RemediationReason
                                        .CONFLICTING_REMEDIATIONS,
                                item.remediation().source()
                        )
                        : item.remediation();
                resolved.add(item.withRemediation(remediation));
            }
            prepared = resolved;
            ordered = prepared.stream().sorted(priority()).toList();
        }
        return new PlanResolution(
                plan(ordered, locale),
                List.copyOf(prepared)
        );
    }

    private ImprovementPlan plan(
            List<PlanFinding> ordered,
            Locale locale
    ) {
        List<PlanFinding> actionable = ordered.stream()
                .filter(item -> item.remediation().status()
                        != RemediationStatus.NOT_APPLICABLE)
                .toList();
        if (actionable.isEmpty()) {
            return new ImprovementPlan(
                    ImprovementPlanStatus.NOT_APPLICABLE,
                    RemediationReason.NO_ACTION_REQUIRED,
                    null,
                    List.of(),
                    false,
                    REMEDIATION_VERSION
            );
        }
        List<PlanFinding> deduplicated = deduplicate(actionable);
        List<PlanFinding> usable = deduplicated.stream()
                .filter(item -> item.remediation().status()
                        != RemediationStatus.NOT_AVAILABLE)
                .toList();
        List<PlanFinding> unavailable = deduplicated.stream()
                .filter(item -> item.remediation().status()
                        == RemediationStatus.NOT_AVAILABLE)
                .toList();
        List<UUID> orderedIds = deduplicated.stream()
                .map(PlanFinding::findingId)
                .toList();
        if (usable.isEmpty()) {
            return new ImprovementPlan(
                    ImprovementPlanStatus.NOT_AVAILABLE,
                    unavailable.getFirst().remediation().reasonCode(),
                    null,
                    orderedIds,
                    false,
                    REMEDIATION_VERSION
            );
        }
        ImprovementPlanStatus status = unavailable.isEmpty()
                ? ImprovementPlanStatus.AVAILABLE
                : ImprovementPlanStatus.PARTIAL;
        RemediationReason reason = unavailable.isEmpty()
                ? null
                : unavailable.getFirst().remediation().reasonCode();
        return new ImprovementPlan(
                status,
                reason,
                summary(usable, locale),
                orderedIds,
                false,
                REMEDIATION_VERSION
        );
    }

    private static List<PlanFinding> deduplicate(
            List<PlanFinding> findings
    ) {
        Map<String, PlanFinding> unique = new LinkedHashMap<>();
        for (PlanFinding finding : findings) {
            Remediation remediation = finding.remediation();
            String actionKey = remediation.actionCode() == null
                    ? finding.fallbackActionCode()
                    : remediation.actionCode().name();
            String key = remediation.status() + "|"
                    + remediation.reasonCode() + "|"
                    + actionKey + "|"
                    + String.join(",", remediation.targetFields());
            unique.putIfAbsent(key, finding);
        }
        return List.copyOf(unique.values());
    }

    private static String summary(
            List<PlanFinding> usable,
            Locale requestedLocale
    ) {
        Locale locale = supportedLocale(requestedLocale);
        boolean english = "en".equals(locale.getLanguage());
        String firstPrefix = english ? "First: " : "Сначала: ";
        String nextPrefix = english ? " Next: " : " Затем: ";
        StringBuilder result = new StringBuilder();
        Set<String> guidanceSeen = new HashSet<>();
        for (PlanFinding item : usable) {
            String guidance = item.remediation().guidance();
            if (guidance == null || !guidanceSeen.add(guidance)) {
                continue;
            }
            String fragment = (result.isEmpty()
                    ? firstPrefix
                    : nextPrefix) + guidance;
            if (result.length() + fragment.length()
                    > MAX_SUMMARY_LENGTH) {
                break;
            }
            result.append(fragment);
        }
        if (result.isEmpty()) {
            throw new IllegalStateException(
                    "usable remediation has no trusted guidance"
            );
        }
        return result.toString();
    }

    private static Set<UUID> conflictingFindingIds(
            List<PlanFinding> ordered
    ) {
        Set<UUID> result = new HashSet<>();
        for (int leftIndex = 0;
             leftIndex < ordered.size();
             leftIndex++) {
            PlanFinding left = ordered.get(leftIndex);
            if (!hasAction(left.remediation())) {
                continue;
            }
            for (int rightIndex = leftIndex + 1;
                 rightIndex < ordered.size();
                 rightIndex++) {
                PlanFinding right = ordered.get(rightIndex);
                if (!hasAction(right.remediation())
                        || !overlaps(
                                left.remediation().targetFields(),
                                right.remediation().targetFields()
                        )) {
                    continue;
                }
                ActionPair pair = ActionPair.of(
                        left.remediation().actionCode(),
                        right.remediation().actionCode()
                );
                if (CONFLICTS.contains(pair)) {
                    result.add(left.findingId());
                    result.add(right.findingId());
                }
            }
        }
        return Set.copyOf(result);
    }

    private static boolean hasAction(Remediation remediation) {
        return remediation.actionCode() != null;
    }

    private static boolean overlaps(
            List<String> left,
            List<String> right
    ) {
        return left.stream().anyMatch(right::contains);
    }

    private static Comparator<PlanFinding> priority() {
        return Comparator
                .comparingInt((PlanFinding item) ->
                        item.hardGate() ? 0 : 1)
                .thenComparingInt(item ->
                        severityOrder(item.severity()))
                .thenComparingInt(item ->
                        item.remediation().source()
                                == RemediationSource.RULE_TEMPLATE
                                ? 0
                                : 1)
                .thenComparing(item -> item.findingId().toString());
    }

    private static int severityOrder(Severity severity) {
        return switch (severity) {
            case CRITICAL -> 0;
            case HIGH -> 1;
            case MEDIUM -> 2;
            case LOW -> 3;
            case INFO -> 4;
        };
    }

    private static UUID findingId(
            UUID rowEvaluationId,
            int index,
            RuleFinding finding
    ) {
        return PushStableIds.forFact(
                rowEvaluationId,
                "finding",
                index + ":" + finding.ruleCode()
                        + ":" + finding.ruleVersion()
        );
    }

    public record StoredFinding(
            UUID findingId,
            Severity severity,
            boolean hardGate,
            String fallbackActionCode,
            Remediation remediation
    ) {

        public StoredFinding {
            java.util.Objects.requireNonNull(findingId, "findingId");
            java.util.Objects.requireNonNull(severity, "severity");
            if (fallbackActionCode != null
                    && !fallbackActionCode.matches(
                    "[A-Z][A-Z0-9_]{1,79}"
            )) {
                throw new IllegalArgumentException(
                        "fallbackActionCode is invalid"
                );
            }
            java.util.Objects.requireNonNull(remediation, "remediation");
        }
    }

    private record PlanFinding(
            UUID findingId,
            Severity severity,
            boolean hardGate,
            String fallbackActionCode,
            Remediation remediation
    ) {

        private static PlanFinding from(PreparedFinding finding) {
            return new PlanFinding(
                    finding.findingId(),
                    finding.finding().severity(),
                    finding.finding().hardGate(),
                    finding.finding().remediationActionCode(),
                    finding.remediation()
            );
        }

        private static PlanFinding from(StoredFinding finding) {
            return new PlanFinding(
                    finding.findingId(),
                    finding.severity(),
                    finding.hardGate(),
                    finding.fallbackActionCode(),
                    finding.remediation()
            );
        }

        private PlanFinding withRemediation(Remediation value) {
            return new PlanFinding(
                    findingId,
                    severity,
                    hardGate,
                    fallbackActionCode,
                    value
            );
        }
    }

    private record PlanResolution(
            ImprovementPlan improvementPlan,
            List<PlanFinding> findings
    ) {
    }

    private record ActionPair(
            RemediationAction first,
            RemediationAction second
    ) {

        private static ActionPair of(
                RemediationAction left,
                RemediationAction right
        ) {
            return left.compareTo(right) <= 0
                    ? new ActionPair(left, right)
                    : new ActionPair(right, left);
        }
    }
}
