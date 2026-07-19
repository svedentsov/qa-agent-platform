package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.*;

/** Формирует итог без «успеха по умолчанию» и отделяет подтверждённое от гипотез. */
@Component
public final class SecurityAssessmentEvaluator {

    private final int confirmedSastConfidence;

    public SecurityAssessmentEvaluator(SecurityJourneyProperties properties) {
        SecurityJourneyProperties safe = properties == null ? new SecurityJourneyProperties() : properties;
        this.confirmedSastConfidence = safe.getMinimumConfirmedSastConfidenceBasisPoints() < 1
            || safe.getMinimumConfirmedSastConfidenceBasisPoints() > 10_000
            ? 8_000
            : safe.getMinimumConfirmedSastConfidenceBasisPoints();
    }

    public SecurityAssessment evaluate(
        SecurityJourneySnapshot planned,
        VerifiedSecurityExecutionReceipt receipt
    ) {
        Map<String, SecurityScenario> scenarios = new HashMap<>();
        planned.plan().scenarios().forEach(item -> scenarios.put(item.scenarioId(), item));
        Map<String, ScenarioResult> results = new HashMap<>();
        receipt.scenarioResults().forEach(result -> results.put(result.scenarioId(), result));

        List<RiskFinding> findings = new ArrayList<>();
        for (ScenarioResult result : receipt.scenarioResults()) {
            if (result.status() != ScenarioStatus.FAILED) {
                continue;
            }
            SecurityScenario scenario = scenarios.get(result.scenarioId());
            FindingCertainty certainty = scenario.basis() == ScenarioBasis.HYPOTHESIS_RULE
                ? FindingCertainty.HYPOTHESIS
                : FindingCertainty.CONFIRMED;
            Severity severity = severity(scenario.criticality());
            String seed = SecurityJourneyHashing.derivedHash(
                "scenario-risk", List.of(result.resultHash(), scenario.scenarioHash())
            );
            RiskFinding unhashed = new RiskFinding(
                "risk:scenario:" + seed.substring(0, 24), FindingSource.SCENARIO, certainty,
                severity, scenario.ruleId(), scenario.scenarioId(), result.resultHash(),
                result.evidence().stream().filter(EvidenceRef::verified)
                    .map(EvidenceRef::contentHash).sorted().toList(), NO_HASH
            );
            findings.add(withHash(unhashed));
        }
        for (SastFinding sast : receipt.sastReport().findings()) {
            FindingCertainty certainty = sast.confidenceBasisPoints() >= confirmedSastConfidence
                ? FindingCertainty.CONFIRMED
                : FindingCertainty.HYPOTHESIS;
            String seed = SecurityJourneyHashing.derivedHash(
                "sast-risk", List.of(sast.findingHash(), sast.scannerRuleId())
            );
            RiskFinding unhashed = new RiskFinding(
                "risk:sast:" + seed.substring(0, 24), FindingSource.SAST, certainty,
                sast.severity(), "", "", sast.findingHash(),
                sast.evidence().stream().filter(EvidenceRef::verified)
                    .map(EvidenceRef::contentHash).sorted().toList(), NO_HASH
            );
            findings.add(withHash(unhashed));
        }
        findings.sort(java.util.Comparator.comparing(RiskFinding::findingId));

        List<AccessRule> confirmedCritical = planned.ruleModel().rules().stream()
            .filter(rule -> rule.certainty() == RuleCertainty.CONFIRMED)
            .filter(rule -> rule.criticality() == Criticality.CRITICAL)
            .toList();
        Set<String> coveredRules = new HashSet<>();
        for (SecurityScenario scenario : planned.plan().scenarios()) {
            if (!scenario.ruleId().isBlank() && results.containsKey(scenario.scenarioId())
                && results.get(scenario.scenarioId()).status() != ScenarioStatus.NOT_EVALUATED) {
                coveredRules.add(scenario.ruleId());
            }
        }
        List<String> uncovered = confirmedCritical.stream()
            .map(AccessRule::ruleId)
            .filter(ruleId -> !coveredRules.contains(ruleId))
            .sorted()
            .toList();

        Set<String> plannedIds = scenarios.keySet();
        Set<String> executedIds = new HashSet<>(receipt.executedScenarioIds());
        Set<String> codeFiles = new HashSet<>(planned.sources().code().files().stream()
            .map(CodeFile::contentHash).toList());
        Set<String> scannedFiles = new HashSet<>(receipt.sastReport().analyzedFileHashes());
        boolean complete = receipt.outcome() == ExecutionOutcome.COMPLETE
            && executedIds.equals(plannedIds)
            && receipt.scenarioResults().size() == plannedIds.size()
            && receipt.scenarioResults().stream().noneMatch(item -> item.status() == ScenarioStatus.NOT_EVALUATED)
            && receipt.sastReport().status() == ScanStatus.COMPLETE
            && scannedFiles.equals(codeFiles);
        boolean confirmedVulnerability = findings.stream().anyMatch(finding ->
            finding.certainty() == FindingCertainty.CONFIRMED
                && (finding.severity() == Severity.HIGH || finding.severity() == Severity.CRITICAL));
        boolean hypothesisBlocks = !planned.ruleModel().unknownOperationIds().isEmpty()
            || planned.ruleModel().rules().stream().anyMatch(rule ->
                rule.certainty() == RuleCertainty.HYPOTHESIS
                    && (rule.criticality() == Criticality.HIGH
                        || rule.criticality() == Criticality.CRITICAL))
            || findings.stream().anyMatch(finding -> finding.certainty() == FindingCertainty.HYPOTHESIS
                && (finding.severity() == Severity.HIGH || finding.severity() == Severity.CRITICAL));

        AssessmentStatus status;
        String reason;
        if (confirmedVulnerability) {
            status = AssessmentStatus.FAILED;
            reason = "CONFIRMED_SECURITY_FINDING";
        } else if (!complete) {
            status = AssessmentStatus.NOT_EVALUATED;
            reason = "EXECUTION_OR_SAST_INCOMPLETE";
        } else if (confirmedCritical.isEmpty()) {
            status = AssessmentStatus.NOT_EVALUATED;
            reason = "CONFIRMED_CRITICAL_RULE_DENOMINATOR_MISSING";
        } else if (!uncovered.isEmpty()) {
            status = AssessmentStatus.NOT_EVALUATED;
            reason = "CONFIRMED_CRITICAL_RULES_UNCOVERED";
        } else if (hypothesisBlocks) {
            status = AssessmentStatus.NOT_EVALUATED;
            reason = "CRITICAL_HYPOTHESES_REMAIN";
        } else {
            status = AssessmentStatus.PASSED;
            reason = "VERIFIED_SECURITY_SCOPE_PASSED";
        }
        SecurityAssessment unhashed = new SecurityAssessment(
            planned.plan().planHash(), receipt.receiptHash(), status, reason,
            confirmedCritical.size(), confirmedCritical.size() - uncovered.size(),
            executedIds.size(), plannedIds.size(), findings, uncovered,
            receipt.verifiedAt(), NO_HASH
        );
        return new SecurityAssessment(
            unhashed.planHash(), unhashed.executionReceiptHash(), unhashed.status(),
            unhashed.reasonCode(), unhashed.confirmedCriticalRuleCount(),
            unhashed.coveredConfirmedCriticalRuleCount(), unhashed.executedScenarioCount(),
            unhashed.plannedScenarioCount(), unhashed.findings(), unhashed.uncoveredRuleIds(),
            unhashed.assessedAt(), SecurityJourneyHashing.assessmentHash(unhashed)
        );
    }

    private RiskFinding withHash(RiskFinding value) {
        return new RiskFinding(
            value.findingId(), value.source(), value.certainty(), value.severity(), value.ruleId(),
            value.scenarioId(), value.sourceFindingHash(), value.evidenceHashes(),
            SecurityJourneyHashing.riskFindingHash(value)
        );
    }

    private Severity severity(Criticality criticality) {
        return switch (criticality) {
            case LOW -> Severity.LOW;
            case MEDIUM -> Severity.MEDIUM;
            case HIGH -> Severity.HIGH;
            case CRITICAL -> Severity.CRITICAL;
        };
    }
}
