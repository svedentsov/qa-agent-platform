package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.*;

/** Проверяет официальный результат песочницы, SAST и каждого сценария. */
@Component
public final class SecurityExecutionReceiptVerifier {

    public SecurityExecutionRequest request(
        SecurityJourneySnapshot snapshot,
        UUID requestId,
        String idempotencyKey,
        Instant requestedAt
    ) {
        String approvalHash = snapshot.approval()
            .map(DangerousActionApproval::approvalHash)
            .orElse(NO_HASH);
        List<String> scenarioIds = snapshot.plan().scenarios().stream()
            .map(SecurityScenario::scenarioId).sorted().toList();
        ExecutionBinding unhashed = new ExecutionBinding(
            snapshot.scope().scopeHash(), snapshot.sources().bundleHash(), snapshot.plan().planHash(),
            snapshot.generatedTests().orElseThrow().bundleHash(), snapshot.environment().environmentHash(),
            approvalHash, SecurityJourneyHashing.scenarioSetHash(scenarioIds), NO_HASH
        );
        ExecutionBinding binding = new ExecutionBinding(
            unhashed.scopeHash(), unhashed.sourceBundleHash(), unhashed.planHash(),
            unhashed.generatedTestBundleHash(), unhashed.environmentHash(), unhashed.approvalHash(),
            unhashed.scenarioSetHash(), SecurityJourneyHashing.executionBindingHash(unhashed)
        );
        return new SecurityExecutionRequest(
            requestId, idempotencyKey, binding, scenarioIds, requestedAt
        );
    }

    public VerifiedSecurityExecutionReceipt verify(
        UUID receiptId,
        SecurityJourneySnapshot snapshot,
        SecurityExecutionRequest request,
        SecurityExecutionHandle handle,
        AuthoritativeSecurityExecution authoritative
    ) {
        Objects.requireNonNull(authoritative, "authoritative");
        SecurityExecutionRequest expected = request(
            snapshot, request.requestId(), request.idempotencyKey(), request.requestedAt()
        );
        if (!expected.equals(request)) {
            throw mismatch("SECURITY_EXECUTION_REQUEST_BINDING_MISMATCH");
        }
        if (!handle.requestBindingHash().equals(request.binding().bindingHash())
            || handle.acceptedAt().isBefore(request.requestedAt())
            || !handle.equals(authoritative.handle())
            || authoritative.startedAt().isBefore(handle.acceptedAt())) {
            throw mismatch("SECURITY_EXECUTION_HANDLE_INVALID");
        }
        if (!request.binding().equals(authoritative.binding())
            || !SecurityJourneyHashing.executionBindingHash(authoritative.binding())
                .equals(authoritative.binding().bindingHash())) {
            throw mismatch("SECURITY_EXECUTION_OFFICIAL_BINDING_MISMATCH");
        }
        requireScenarioResults(snapshot, authoritative);
        requireSast(snapshot, authoritative);
        String scopeHash = snapshot.scope().scopeHash();
        boolean officialEvidence = authoritative.evidence().stream().anyMatch(item -> item.verified()
            && item.scopeHash().equals(scopeHash)
            && item.kind() == EvidenceKind.EXECUTION_RESULT
            && item.contentHash().equals(authoritative.resultDigest())
            && !item.observedAt().isBefore(authoritative.finishedAt())
            && !item.observedAt().isAfter(authoritative.fetchedAt()));
        if (!officialEvidence || authoritative.evidence().stream()
            .anyMatch(item -> !item.scopeHash().equals(scopeHash))) {
            throw mismatch("SECURITY_EXECUTION_EVIDENCE_INVALID");
        }
        VerifiedSecurityExecutionReceipt unhashed = new VerifiedSecurityExecutionReceipt(
            receiptId, handle, authoritative.binding(), authoritative.executedScenarioIds(),
            authoritative.scenarioResults(), authoritative.sastReport(), authoritative.outcome(),
            authoritative.resultDigest(), authoritative.evidence(), authoritative.startedAt(),
            authoritative.finishedAt(), authoritative.fetchedAt(), NO_HASH
        );
        return new VerifiedSecurityExecutionReceipt(
            unhashed.receiptId(), unhashed.handle(), unhashed.binding(),
            unhashed.executedScenarioIds(), unhashed.scenarioResults(), unhashed.sastReport(),
            unhashed.outcome(), unhashed.resultDigest(), unhashed.evidence(), unhashed.startedAt(),
            unhashed.finishedAt(), unhashed.verifiedAt(),
            SecurityJourneyHashing.executionReceiptHash(unhashed)
        );
    }

    private void requireScenarioResults(
        SecurityJourneySnapshot snapshot,
        AuthoritativeSecurityExecution authoritative
    ) {
        Map<String, SecurityScenario> planned = new HashMap<>();
        snapshot.plan().scenarios().forEach(scenario -> planned.put(scenario.scenarioId(), scenario));
        Set<String> executed = new HashSet<>(authoritative.executedScenarioIds());
        if (!planned.keySet().containsAll(executed)) {
            throw mismatch("SECURITY_EXECUTED_SCENARIO_OUTSIDE_PLAN");
        }
        Set<String> resultIds = new HashSet<>();
        String scopeHash = snapshot.scope().scopeHash();
        for (ScenarioResult result : authoritative.scenarioResults()) {
            SecurityScenario scenario = planned.get(result.scenarioId());
            if (scenario == null || !executed.contains(result.scenarioId())
                || !SecurityJourneyHashing.scenarioResultHash(result).equals(result.resultHash())) {
                throw mismatch("SECURITY_SCENARIO_RESULT_BINDING_INVALID");
            }
            resultIds.add(result.scenarioId());
            boolean evidence = result.evidence().stream().anyMatch(item -> item.verified()
                && item.scopeHash().equals(scopeHash)
                && item.kind() == EvidenceKind.SCENARIO_RESULT
                && item.contentHash().equals(result.responseDigest())
                && !item.observedAt().isBefore(authoritative.startedAt())
                && !item.observedAt().isAfter(authoritative.fetchedAt()));
            if (!evidence || result.evidence().stream()
                .anyMatch(item -> !item.scopeHash().equals(scopeHash))) {
                throw mismatch("SECURITY_SCENARIO_RESULT_EVIDENCE_INVALID");
            }
            ScenarioStatus expectedStatus = expectedStatus(scenario.expectedOutcome(), result.observedOutcome());
            if (result.status() != expectedStatus) {
                throw mismatch("SECURITY_SCENARIO_FALSE_STATUS");
            }
        }
        if (!resultIds.equals(executed)) {
            throw mismatch("SECURITY_SCENARIO_RESULTS_INCOMPLETE_FOR_EXECUTED_SET");
        }
    }

    private void requireSast(
        SecurityJourneySnapshot snapshot,
        AuthoritativeSecurityExecution authoritative
    ) {
        SastReport report = authoritative.sastReport();
        String scopeHash = snapshot.scope().scopeHash();
        if (!report.codeSnapshotHash().equals(snapshot.sources().code().snapshotHash())
            || !SecurityJourneyHashing.sastReportHash(report).equals(report.reportHash())) {
            throw mismatch("SAST_REPORT_BINDING_INVALID");
        }
        boolean reportEvidence = report.evidence().stream().anyMatch(item -> item.verified()
            && item.scopeHash().equals(scopeHash)
            && item.kind() == EvidenceKind.SAST_REPORT
            && item.contentHash().equals(report.reportDigest())
            && !item.observedAt().isBefore(authoritative.startedAt())
            && !item.observedAt().isAfter(authoritative.fetchedAt()));
        if (!reportEvidence || report.evidence().stream()
            .anyMatch(item -> !item.scopeHash().equals(scopeHash))) {
            throw mismatch("SAST_REPORT_EVIDENCE_INVALID");
        }
        Set<String> codeHashes = new HashSet<>(snapshot.sources().code().files().stream()
            .map(CodeFile::contentHash).toList());
        if (!codeHashes.containsAll(report.analyzedFileHashes())) {
            throw mismatch("SAST_ANALYZED_FILES_OUTSIDE_CODE_SNAPSHOT");
        }
        for (SastFinding finding : report.findings()) {
            boolean evidence = finding.evidence().stream().anyMatch(item -> item.verified()
                && item.scopeHash().equals(scopeHash)
                && item.kind() == EvidenceKind.SAST_FINDING
                && item.contentHash().equals(finding.findingArtifactHash())
                && !item.observedAt().isBefore(authoritative.startedAt())
                && !item.observedAt().isAfter(authoritative.fetchedAt()));
            if (!codeHashes.contains(finding.sourceFileHash())
                || !SecurityJourneyHashing.sastFindingHash(finding).equals(finding.findingHash())
                || !evidence
                || finding.evidence().stream().anyMatch(item -> !item.scopeHash().equals(scopeHash))) {
                throw mismatch("SAST_FINDING_INVALID");
            }
        }
    }

    private ScenarioStatus expectedStatus(ExpectedOutcome expected, ObservedOutcome observed) {
        if (observed == ObservedOutcome.EXECUTION_ERROR || observed == ObservedOutcome.UNKNOWN) {
            return ScenarioStatus.NOT_EVALUATED;
        }
        boolean match = switch (expected) {
            case ACCESS_DENIED -> observed == ObservedOutcome.ACCESS_DENIED;
            case SCHEMA_REJECTED -> observed == ObservedOutcome.SCHEMA_REJECTED;
            case SCHEMA_MATCH -> observed == ObservedOutcome.SCHEMA_MATCH;
        };
        return match ? ScenarioStatus.PASSED : ScenarioStatus.FAILED;
    }

    private IllegalStateException mismatch(String code) {
        return new IllegalStateException(code);
    }
}
