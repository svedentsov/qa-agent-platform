package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.*;

/** Канонические SHA-256 для точной связи стадий J5. */
public final class SecurityJourneyHashing {

    private SecurityJourneyHashing() {
    }

    public static String scopeHash(DataScope scope) {
        return new Canonical("j5-scope-v1")
            .add(scope.tenantId()).add(scope.projectId()).add(scope.workspaceId()).digest();
    }

    public static String endpointHash(ApiEndpoint endpoint) {
        Canonical value = new Canonical("j5-endpoint-v1")
            .add(endpoint.operationId()).add(endpoint.pathTemplate()).add(endpoint.method())
            .add(endpoint.sensitivity()).add(endpoint.requestSchemaHash())
            .add(endpoint.responseSchemaHash());
        endpoint.pathParameters().stream().sorted().forEach(value::add);
        endpoint.resourceIdentifierParameters().stream().sorted().forEach(value::add);
        return value.digest();
    }

    public static String openApiSnapshotHash(OpenApiSnapshot snapshot) {
        Canonical value = new Canonical("j5-openapi-v1")
            .add(snapshot.specificationId()).add(snapshot.version()).add(snapshot.documentHash())
            .add(snapshot.observedAt());
        snapshot.endpoints().stream().sorted(Comparator.comparing(ApiEndpoint::operationId))
            .forEach(endpoint -> value.add(endpoint.endpointHash()));
        appendEvidence(value, snapshot.evidence());
        return value.digest();
    }

    public static String codeSnapshotHash(CodeSnapshot snapshot) {
        Canonical value = new Canonical("j5-code-v1")
            .add(snapshot.repositoryId()).add(snapshot.commitHash()).add(snapshot.treeHash())
            .add(snapshot.observedAt());
        snapshot.files().stream().sorted(Comparator.comparing(CodeFile::path))
            .forEach(file -> value.add(file.path()).add(file.contentHash()));
        appendEvidence(value, snapshot.evidence());
        return value.digest();
    }

    public static String sourceBundleHash(AuthoritativeSourceBundle bundle) {
        return new Canonical("j5-source-bundle-v1")
            .add(bundle.scope().scopeHash()).add(bundle.openApi().snapshotHash())
            .add(bundle.code().snapshotHash()).add(bundle.fetchedAt()).digest();
    }

    public static String ruleHash(AccessRule rule) {
        Canonical value = new Canonical("j5-access-rule-v1")
            .add(rule.ruleId()).add(rule.operationId()).add(rule.effect()).add(rule.principal())
            .add(rule.resourceBoundary()).add(rule.certainty()).add(rule.criticality());
        appendEvidence(value, rule.evidence());
        return value.digest();
    }

    public static String ruleModelHash(AccessRuleModel model) {
        Canonical value = new Canonical("j5-rule-model-v1")
            .add(model.sourceBundleHash()).add(model.status()).add(model.reasonCode())
            .add(model.createdAt());
        model.rules().stream().sorted(Comparator.comparing(AccessRule::ruleId))
            .forEach(rule -> value.add(rule.ruleHash()));
        model.unknownOperationIds().stream().sorted().forEach(value::add);
        return value.digest();
    }

    public static String scenarioHash(SecurityScenario scenario) {
        return new Canonical("j5-scenario-v1")
            .add(scenario.scenarioId()).add(scenario.kind()).add(scenario.basis())
            .add(scenario.operationId()).add(scenario.ruleId()).add(scenario.criticality())
            .add(scenario.risk()).add(scenario.expectedOutcome())
            .add(scenario.personaArtifactHash()).add(scenario.targetResourceArtifactHash()).digest();
    }

    public static String scenarioSetHash(List<String> scenarioIds) {
        Canonical value = new Canonical("j5-scenario-set-v1");
        scenarioIds.stream().sorted().forEach(value::add);
        return value.digest();
    }

    public static String derivedHash(String domain, List<String> values) {
        Canonical value = new Canonical("j5-derived:" + domain);
        values.forEach(value::add);
        return value.digest();
    }

    public static String planHash(SecurityTestPlan plan) {
        Canonical value = new Canonical("j5-plan-v1")
            .add(plan.sourceBundleHash()).add(plan.ruleModelHash()).add(plan.status())
            .add(plan.reasonCode()).add(plan.dangerousScenarioSetHash()).add(plan.createdAt());
        plan.scenarios().stream().sorted(Comparator.comparing(SecurityScenario::scenarioId))
            .forEach(scenario -> value.add(scenario.scenarioHash()));
        plan.confirmedRuleIds().stream().sorted().forEach(value::add);
        plan.hypothesisRuleIds().stream().sorted().forEach(value::add);
        plan.dangerousScenarioIds().stream().sorted().forEach(value::add);
        return value.digest();
    }

    public static String generatedTestBundleHash(GeneratedTestBundle bundle) {
        Canonical value = new Canonical("j5-generated-tests-v1")
            .add(bundle.scopeHash()).add(bundle.sourceBundleHash()).add(bundle.planHash())
            .add(bundle.generatorVersion()).add(bundle.codeArtifactHash())
            .add(bundle.changeSetHash()).add(bundle.createdAt());
        bundle.scenarioHashes().stream().sorted().forEach(value::add);
        appendEvidence(value, bundle.evidence());
        return value.digest();
    }

    public static String environmentHash(SecurityEnvironment environment) {
        Canonical value = new Canonical("j5-environment-v1")
            .add(environment.scopeHash()).add(environment.environmentId())
            .add(environment.environmentClass()).add(environment.baseUrlHash())
            .add(environment.credentialProfileHash()).add(environment.expiresAt());
        environment.allowedScenarioKinds().stream().sorted().forEach(value::add);
        return value.digest();
    }

    public static String approvalHash(DangerousActionApproval approval) {
        Canonical value = new Canonical("j5-dangerous-approval-v1")
            .add(approval.approvalId()).add(approval.scopeHash()).add(approval.journeyId())
            .add(approval.plannedSnapshotHash()).add(approval.planHash())
            .add(approval.environmentHash()).add(approval.dangerousScenarioSetHash())
            .add(approval.actorId()).add(approval.decision()).add(approval.decidedAt());
        appendEvidence(value, List.of(approval.evidence()));
        return value.digest();
    }

    public static String sastFindingHash(SastFinding finding) {
        Canonical value = new Canonical("j5-sast-finding-v1")
            .add(finding.findingId()).add(finding.scannerRuleId()).add(finding.severity())
            .add(finding.confidenceBasisPoints()).add(finding.sourceFileHash())
            .add(finding.findingArtifactHash());
        appendEvidence(value, finding.evidence());
        return value.digest();
    }

    public static String sastReportHash(SastReport report) {
        Canonical value = new Canonical("j5-sast-report-v1")
            .add(report.codeSnapshotHash()).add(report.scannerId()).add(report.scannerVersion())
            .add(report.status()).add(report.reportDigest());
        report.analyzedFileHashes().stream().sorted().forEach(value::add);
        report.findings().stream().sorted(Comparator.comparing(SastFinding::findingId))
            .forEach(finding -> value.add(finding.findingHash()));
        appendEvidence(value, report.evidence());
        return value.digest();
    }

    public static String scenarioResultHash(ScenarioResult result) {
        Canonical value = new Canonical("j5-scenario-result-v1")
            .add(result.scenarioId()).add(result.status()).add(result.observedOutcome())
            .add(result.httpStatus()).add(result.responseDigest());
        appendEvidence(value, result.evidence());
        return value.digest();
    }

    public static String executionBindingHash(ExecutionBinding binding) {
        return new Canonical("j5-execution-binding-v1")
            .add(binding.scopeHash()).add(binding.sourceBundleHash()).add(binding.planHash())
            .add(binding.generatedTestBundleHash()).add(binding.environmentHash())
            .add(binding.approvalHash()).add(binding.scenarioSetHash()).digest();
    }

    public static String executionReceiptHash(VerifiedSecurityExecutionReceipt receipt) {
        Canonical value = new Canonical("j5-execution-receipt-v1")
            .add(receipt.receiptId()).add(receipt.handle().provider()).add(receipt.handle().project())
            .add(receipt.handle().externalRunId()).add(receipt.handle().requestBindingHash())
            .add(receipt.handle().acceptedAt()).add(receipt.binding().bindingHash())
            .add(receipt.sastReport().reportHash()).add(receipt.outcome())
            .add(receipt.resultDigest()).add(receipt.startedAt()).add(receipt.finishedAt())
            .add(receipt.verifiedAt());
        receipt.executedScenarioIds().stream().sorted().forEach(value::add);
        receipt.scenarioResults().stream().sorted(Comparator.comparing(ScenarioResult::scenarioId))
            .forEach(result -> value.add(result.resultHash()));
        appendEvidence(value, receipt.evidence());
        return value.digest();
    }

    public static String riskFindingHash(RiskFinding finding) {
        Canonical value = new Canonical("j5-risk-finding-v1")
            .add(finding.findingId()).add(finding.source()).add(finding.certainty())
            .add(finding.severity()).add(finding.ruleId()).add(finding.scenarioId())
            .add(finding.sourceFindingHash());
        finding.evidenceHashes().stream().sorted().forEach(value::add);
        return value.digest();
    }

    public static String assessmentHash(SecurityAssessment assessment) {
        Canonical value = new Canonical("j5-assessment-v1")
            .add(assessment.planHash()).add(assessment.executionReceiptHash())
            .add(assessment.status()).add(assessment.reasonCode())
            .add(assessment.confirmedCriticalRuleCount())
            .add(assessment.coveredConfirmedCriticalRuleCount())
            .add(assessment.executedScenarioCount()).add(assessment.plannedScenarioCount())
            .add(assessment.assessedAt());
        assessment.findings().stream().sorted(Comparator.comparing(RiskFinding::findingId))
            .forEach(finding -> value.add(finding.findingHash()));
        assessment.uncoveredRuleIds().stream().sorted().forEach(value::add);
        return value.digest();
    }

    public static String snapshotHash(SecurityJourneySnapshot snapshot) {
        return new Canonical("j5-snapshot-v1")
            .add(snapshot.journeyId()).add(snapshot.scope().scopeHash()).add(snapshot.sequence())
            .add(snapshot.stage()).add(snapshot.previousSnapshotHash())
            .add(snapshot.sources().bundleHash()).add(snapshot.ruleModel().modelHash())
            .add(snapshot.plan().planHash())
            .add(snapshot.generatedTests().map(GeneratedTestBundle::bundleHash).orElse(""))
            .add(snapshot.environment().environmentHash())
            .add(snapshot.approval().map(DangerousActionApproval::approvalHash).orElse(""))
            .add(snapshot.executionReceipt().map(VerifiedSecurityExecutionReceipt::receiptHash).orElse(""))
            .add(snapshot.assessment().map(SecurityAssessment::assessmentHash).orElse(""))
            .add(snapshot.lastIdempotencyKey()).add(snapshot.lastCommandHash())
            .add(snapshot.createdAt()).digest();
    }

    public static String prepareCommandHash(PrepareCommand command) {
        SourceRequest request = command.sourceRequest();
        return new Canonical("j5-prepare-command-v1")
            .add(command.journeyId()).add(request.scope().scopeHash())
            .add(request.specificationId()).add(request.expectedSpecificationVersion())
            .add(request.expectedOpenApiDocumentHash()).add(request.repositoryId())
            .add(request.expectedCommitHash()).add(request.expectedTreeHash())
            .add(request.requestedAt()).add(command.environment().environmentHash())
            .add(command.idempotencyKey()).add(command.requestedAt()).digest();
    }

    public static String approveCommandHash(ApproveDangerousActionsCommand command) {
        return new Canonical("j5-approve-command-v1")
            .add(command.snapshot().snapshotHash()).add(command.approvalId())
            .add(command.actorId()).add(command.decision())
            .add(command.approvalEvidence().evidenceId())
            .add(command.approvalEvidence().contentHash())
            .add(command.idempotencyKey()).add(command.requestedAt()).digest();
    }

    public static String executeCommandHash(ExecuteCommand command) {
        return new Canonical("j5-execute-command-v1")
            .add(command.snapshot().snapshotHash()).add(command.requestId())
            .add(command.receiptId()).add(command.idempotencyKey())
            .add(command.requestedAt()).digest();
    }

    private static void appendEvidence(Canonical value, List<EvidenceRef> evidence) {
        evidence.stream().sorted(Comparator.comparing(item -> item.evidenceId().toString()))
            .forEach(item -> value.add(item.evidenceId()).add(item.scopeHash()).add(item.kind())
                .add(item.contentHash()).add(item.integrity()).add(item.source())
                .add(item.subjectId()).add(item.observedAt()));
    }

    private static final class Canonical {
        private final StringBuilder value = new StringBuilder();

        private Canonical(String schema) {
            add(schema);
        }

        private Canonical add(Object item) {
            String text = item == null ? "" : item instanceof Instant instant
                ? instant.toString()
                : String.valueOf(item);
            value.append(text.length()).append(':').append(text).append(';');
            return this;
        }

        private String digest() {
            try {
                byte[] bytes = MessageDigest.getInstance("SHA-256")
                    .digest(value.toString().getBytes(StandardCharsets.UTF_8));
                return HexFormat.of().formatHex(bytes);
            } catch (NoSuchAlgorithmException error) {
                throw new IllegalStateException("SHA-256 недоступен", error);
            }
        }
    }
}
