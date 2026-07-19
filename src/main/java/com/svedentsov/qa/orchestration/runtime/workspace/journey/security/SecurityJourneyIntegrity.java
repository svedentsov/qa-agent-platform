package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.*;

/** Повторная проверка всей цепочки перед выполнением и сохранением. */
public final class SecurityJourneyIntegrity {

    private SecurityJourneyIntegrity() {
    }

    public static void requireSnapshot(SecurityJourneySnapshot snapshot) {
        SecurityJourneySnapshot value = Objects.requireNonNull(snapshot, "snapshot");
        String scopeHash = value.scope().scopeHash();
        requireSources(value.sources(), scopeHash);
        requireModel(value.ruleModel(), value.sources(), scopeHash);
        requirePlan(value.plan(), value.ruleModel(), value.sources());
        value.generatedTests().ifPresent(generated ->
            requireGenerated(generated, value.plan(), value.sources(), scopeHash));
        if (!value.environment().scopeHash().equals(scopeHash)
            || !SecurityJourneyHashing.environmentHash(value.environment())
                .equals(value.environment().environmentHash())) {
            throw invalid("SECURITY_ENVIRONMENT_INTEGRITY_INVALID");
        }
        requireStageShape(value);
        value.approval().ifPresent(approval -> requireApproval(value, approval));
        value.executionReceipt().ifPresent(receipt -> requireReceipt(value, receipt));
        value.assessment().ifPresent(assessment -> requireAssessment(value, assessment));
        if (!SecurityJourneyHashing.snapshotHash(value).equals(value.snapshotHash())) {
            throw invalid("SECURITY_SNAPSHOT_HASH_INVALID");
        }
        if ((value.plan().status() == PlanStatus.READY) != value.generatedTests().isPresent()) {
            throw invalid("SECURITY_PLAN_GENERATED_TEST_SHAPE_INVALID");
        }
        if (value.sequence() == 1 && !value.previousSnapshotHash().equals(NO_HASH)) {
            throw invalid("SECURITY_INITIAL_PREVIOUS_HASH_INVALID");
        }
        if (value.sequence() > 1 && value.previousSnapshotHash().equals(NO_HASH)) {
            throw invalid("SECURITY_PREVIOUS_HASH_MISSING");
        }
    }

    public static void requireRuleModel(
        DataScope scope,
        AuthoritativeSourceBundle sources,
        AccessRuleModel model
    ) {
        requireSources(sources, scope.scopeHash());
        requireModel(model, sources, scope.scopeHash());
    }

    public static void requireSourceBundle(
        DataScope scope,
        AuthoritativeSourceBundle sources
    ) {
        requireSources(Objects.requireNonNull(sources, "sources"),
            Objects.requireNonNull(scope, "scope").scopeHash());
    }

    public static void requireGeneratedTests(
        DataScope scope,
        AuthoritativeSourceBundle sources,
        SecurityTestPlan plan,
        GeneratedTestBundle generated
    ) {
        requireGenerated(generated, plan, sources, scope.scopeHash());
    }

    private static void requireSources(AuthoritativeSourceBundle sources, String scopeHash) {
        boolean endpoints = sources.openApi().endpoints().stream().allMatch(endpoint ->
            SecurityJourneyHashing.endpointHash(endpoint).equals(endpoint.endpointHash()));
        boolean evidenceScope = sources.openApi().evidence().stream()
            .allMatch(item -> item.scopeHash().equals(scopeHash))
            && sources.code().evidence().stream().allMatch(item -> item.scopeHash().equals(scopeHash));
        boolean openApiEvidence = sources.openApi().evidence().stream().anyMatch(item -> item.verified()
            && item.kind() == EvidenceKind.OPENAPI_SOURCE
            && item.contentHash().equals(sources.openApi().documentHash()));
        boolean codeEvidence = sources.code().evidence().stream().anyMatch(item -> item.verified()
            && item.kind() == EvidenceKind.CODE_SOURCE
            && item.contentHash().equals(sources.code().treeHash()));
        boolean timeOrder = !sources.fetchedAt().isBefore(sources.openApi().observedAt())
            && !sources.fetchedAt().isBefore(sources.code().observedAt())
            && sources.openApi().evidence().stream()
                .noneMatch(item -> item.observedAt().isAfter(sources.fetchedAt()))
            && sources.code().evidence().stream()
                .noneMatch(item -> item.observedAt().isAfter(sources.fetchedAt()));
        if (!sources.scope().scopeHash().equals(scopeHash)
            || !endpoints || !evidenceScope || !openApiEvidence || !codeEvidence || !timeOrder
            || !SecurityJourneyHashing.openApiSnapshotHash(sources.openApi())
                .equals(sources.openApi().snapshotHash())
            || !SecurityJourneyHashing.codeSnapshotHash(sources.code())
                .equals(sources.code().snapshotHash())
            || !SecurityJourneyHashing.sourceBundleHash(sources).equals(sources.bundleHash())) {
            throw invalid("SECURITY_SOURCE_INTEGRITY_INVALID");
        }
    }

    private static void requireModel(
        AccessRuleModel model,
        AuthoritativeSourceBundle sources,
        String scopeHash
    ) {
        Set<String> operations = new HashSet<>(sources.openApi().endpoints().stream()
            .map(ApiEndpoint::operationId).toList());
        Set<String> ruledOperations = new HashSet<>(model.rules().stream()
            .map(AccessRule::operationId).toList());
        if (!model.sourceBundleHash().equals(sources.bundleHash())
            || !SecurityJourneyHashing.ruleModelHash(model).equals(model.modelHash())
            || !operations.containsAll(model.unknownOperationIds())
            || model.unknownOperationIds().stream().anyMatch(ruledOperations::contains)
            || model.createdAt().isBefore(sources.fetchedAt())) {
            throw invalid("SECURITY_RULE_MODEL_BINDING_INVALID");
        }
        for (AccessRule rule : model.rules()) {
            if (!operations.contains(rule.operationId())
                || !SecurityJourneyHashing.ruleHash(rule).equals(rule.ruleHash())
                || rule.evidence().stream().anyMatch(item ->
                    !item.scopeHash().equals(scopeHash)
                        || item.observedAt().isAfter(model.createdAt()))) {
                throw invalid("SECURITY_RULE_INVALID");
            }
            boolean confirmed = rule.evidence().stream().anyMatch(item -> item.verified()
                && (item.kind() == EvidenceKind.CODE_RULE || item.kind() == EvidenceKind.POLICY_RULE));
            boolean inferred = rule.evidence().stream().anyMatch(item ->
                item.kind() == EvidenceKind.RULE_INFERENCE);
            if ((rule.certainty() == RuleCertainty.CONFIRMED && !confirmed)
                || (rule.certainty() == RuleCertainty.HYPOTHESIS && !inferred)) {
                throw invalid("SECURITY_RULE_CERTAINTY_EVIDENCE_INVALID");
            }
        }
    }

    private static void requirePlan(
        SecurityTestPlan plan,
        AccessRuleModel model,
        AuthoritativeSourceBundle sources
    ) {
        if (!plan.sourceBundleHash().equals(sources.bundleHash())
            || !plan.ruleModelHash().equals(model.modelHash())
            || !SecurityJourneyHashing.planHash(plan).equals(plan.planHash())) {
            throw invalid("SECURITY_PLAN_BINDING_INVALID");
        }
        Map<String, AccessRule> rules = new HashMap<>();
        model.rules().forEach(rule -> rules.put(rule.ruleId(), rule));
        Map<String, ApiEndpoint> endpoints = new HashMap<>();
        sources.openApi().endpoints().forEach(endpoint ->
            endpoints.put(endpoint.operationId(), endpoint));
        Set<String> dangerous = new HashSet<>();
        Set<String> actualScenarioKeys = new HashSet<>();
        for (SecurityScenario scenario : plan.scenarios()) {
            ApiEndpoint endpoint = endpoints.get(scenario.operationId());
            AccessRule rule = scenario.ruleId().isBlank() ? null : rules.get(scenario.ruleId());
            if (endpoint == null
                || !SecurityJourneyHashing.scenarioHash(scenario).equals(scenario.scenarioHash())) {
                throw invalid("SECURITY_SCENARIO_BINDING_INVALID");
            }
            if (scenario.basis() != ScenarioBasis.OPENAPI_CONTRACT) {
                ScenarioBasis expected = rule != null && rule.certainty() == RuleCertainty.CONFIRMED
                    ? ScenarioBasis.CONFIRMED_RULE
                    : ScenarioBasis.HYPOTHESIS_RULE;
                if (rule == null || !rule.operationId().equals(scenario.operationId())
                    || scenario.basis() != expected) {
                    throw invalid("SECURITY_SCENARIO_RULE_BINDING_INVALID");
                }
            }
            requireScenarioSemantics(endpoint, rule, scenario);
            actualScenarioKeys.add(scenarioKey(
                scenario.kind(), scenario.operationId(), scenario.ruleId()
            ));
            if (scenario.risk() != ActionRisk.SAFE_READ) {
                dangerous.add(scenario.scenarioId());
            }
        }
        Set<String> confirmed = new HashSet<>(model.rules().stream()
            .filter(rule -> rule.certainty() == RuleCertainty.CONFIRMED)
            .map(AccessRule::ruleId).toList());
        Set<String> hypotheses = new HashSet<>(model.rules().stream()
            .filter(rule -> rule.certainty() == RuleCertainty.HYPOTHESIS)
            .map(AccessRule::ruleId).toList());
        if (!confirmed.equals(new HashSet<>(plan.confirmedRuleIds()))
            || !hypotheses.equals(new HashSet<>(plan.hypothesisRuleIds()))
            || !dangerous.equals(new HashSet<>(plan.dangerousScenarioIds()))
            || !SecurityJourneyHashing.scenarioSetHash(plan.dangerousScenarioIds())
                .equals(plan.dangerousScenarioSetHash())) {
            throw invalid("SECURITY_PLAN_DENOMINATOR_OR_DANGER_SET_INVALID");
        }
        if (actualScenarioKeys.size() != plan.scenarios().size()
            || (plan.status() == PlanStatus.READY
                && !actualScenarioKeys.equals(expectedScenarioKeys(sources, model)))) {
            throw invalid("SECURITY_PLAN_SCENARIO_COVERAGE_INVALID");
        }
    }

    private static void requireGenerated(
        GeneratedTestBundle generated,
        SecurityTestPlan plan,
        AuthoritativeSourceBundle sources,
        String scopeHash
    ) {
        Set<String> expectedScenarios = new HashSet<>(plan.scenarios().stream()
            .map(SecurityScenario::scenarioHash).toList());
        boolean evidence = generated.evidence().stream().anyMatch(item -> item.verified()
            && item.kind() == EvidenceKind.GENERATED_TEST
            && item.contentHash().equals(generated.codeArtifactHash()));
        if (!generated.scopeHash().equals(scopeHash)
            || !generated.sourceBundleHash().equals(sources.bundleHash())
            || !generated.planHash().equals(plan.planHash())
            || !expectedScenarios.equals(new HashSet<>(generated.scenarioHashes()))
            || generated.evidence().stream().anyMatch(item -> !item.scopeHash().equals(scopeHash))
            || generated.createdAt().isBefore(plan.createdAt())
            || generated.evidence().stream()
                .anyMatch(item -> item.observedAt().isAfter(generated.createdAt()))
            || !evidence
            || !SecurityJourneyHashing.generatedTestBundleHash(generated).equals(generated.bundleHash())) {
            throw invalid("GENERATED_SECURITY_TEST_BUNDLE_INVALID");
        }
    }

    private static void requireStageShape(SecurityJourneySnapshot snapshot) {
        boolean approval = snapshot.approval().isPresent();
        boolean receipt = snapshot.executionReceipt().isPresent();
        boolean assessment = snapshot.assessment().isPresent();
        boolean valid = switch (snapshot.stage()) {
            case PLANNED -> !approval && !receipt && !assessment;
            case DANGEROUS_ACTIONS_APPROVED, DANGEROUS_ACTIONS_REJECTED ->
                approval && !receipt && !assessment;
            case EXECUTED -> receipt && assessment
                && (snapshot.plan().dangerousScenarioIds().isEmpty() || approval);
        };
        if (!valid) {
            throw invalid("SECURITY_STAGE_ARTIFACT_SHAPE_INVALID");
        }
    }

    private static void requireApproval(
        SecurityJourneySnapshot snapshot,
        DangerousActionApproval approval
    ) {
        boolean initialApprovalStage = snapshot.stage() == JourneyStage.DANGEROUS_ACTIONS_APPROVED
            || snapshot.stage() == JourneyStage.DANGEROUS_ACTIONS_REJECTED;
        if (!approval.scopeHash().equals(snapshot.scope().scopeHash())
            || !approval.journeyId().equals(snapshot.journeyId())
            || !approval.planHash().equals(snapshot.plan().planHash())
            || !approval.environmentHash().equals(snapshot.environment().environmentHash())
            || !approval.dangerousScenarioSetHash().equals(snapshot.plan().dangerousScenarioSetHash())
            || !SecurityJourneyHashing.approvalHash(approval).equals(approval.approvalHash())
            || !approval.evidence().verified()
            || approval.evidence().kind() != EvidenceKind.APPROVAL
            || !approval.evidence().scopeHash().equals(snapshot.scope().scopeHash())
            || !approval.evidence().contentHash().equals(snapshot.plan().dangerousScenarioSetHash())
            || approval.evidence().observedAt().isAfter(approval.decidedAt())
            || approval.decidedAt().isAfter(snapshot.createdAt())
            || (initialApprovalStage
                && !approval.plannedSnapshotHash().equals(snapshot.previousSnapshotHash()))) {
            throw invalid("DANGEROUS_ACTION_APPROVAL_INTEGRITY_INVALID");
        }
        if ((snapshot.stage() == JourneyStage.DANGEROUS_ACTIONS_REJECTED
                && approval.decision() != ApprovalDecision.REJECTED)
            || (snapshot.stage() != JourneyStage.DANGEROUS_ACTIONS_REJECTED
                && approval.decision() != ApprovalDecision.APPROVED)) {
            throw invalid("DANGEROUS_ACTION_APPROVAL_DECISION_INVALID");
        }
    }

    private static void requireReceipt(
        SecurityJourneySnapshot snapshot,
        VerifiedSecurityExecutionReceipt receipt
    ) {
        String approvalHash = snapshot.approval()
            .map(DangerousActionApproval::approvalHash).orElse(NO_HASH);
        String scopeHash = snapshot.scope().scopeHash();
        Map<String, SecurityScenario> planned = new HashMap<>();
        snapshot.plan().scenarios().forEach(item -> planned.put(item.scenarioId(), item));
        Set<String> plannedIds = planned.keySet();
        Set<String> executedIds = new HashSet<>(receipt.executedScenarioIds());
        Set<String> resultIds = new HashSet<>(receipt.scenarioResults().stream()
            .map(ScenarioResult::scenarioId).toList());
        if (!receipt.binding().scopeHash().equals(snapshot.scope().scopeHash())
            || !receipt.binding().sourceBundleHash().equals(snapshot.sources().bundleHash())
            || !receipt.binding().planHash().equals(snapshot.plan().planHash())
            || !receipt.binding().generatedTestBundleHash()
                .equals(snapshot.generatedTests().orElseThrow().bundleHash())
            || !receipt.binding().environmentHash().equals(snapshot.environment().environmentHash())
            || !receipt.binding().approvalHash().equals(approvalHash)
            || !SecurityJourneyHashing.executionBindingHash(receipt.binding())
                .equals(receipt.binding().bindingHash())
            || !receipt.binding().scenarioSetHash().equals(
                SecurityJourneyHashing.scenarioSetHash(plannedIds.stream().toList()))
            || !plannedIds.containsAll(executedIds)
            || !resultIds.equals(executedIds)
            || receipt.startedAt().isBefore(receipt.handle().acceptedAt())
            || !SecurityJourneyHashing.executionReceiptHash(receipt).equals(receipt.receiptHash())) {
            throw invalid("SECURITY_EXECUTION_RECEIPT_INTEGRITY_INVALID");
        }
        for (ScenarioResult result : receipt.scenarioResults()) {
            SecurityScenario scenario = planned.get(result.scenarioId());
            if (scenario == null
                || !SecurityJourneyHashing.scenarioResultHash(result).equals(result.resultHash())
                || result.status() != expectedStatus(
                    scenario.expectedOutcome(), result.observedOutcome())
                || !hasFreshEvidence(
                    result.evidence(), scopeHash, EvidenceKind.SCENARIO_RESULT,
                    result.responseDigest(), receipt.startedAt(), receipt.verifiedAt())) {
                throw invalid("SECURITY_SCENARIO_RESULT_INTEGRITY_INVALID");
            }
        }
        requireSastReceipt(snapshot, receipt, scopeHash);
        if (!hasFreshEvidence(
            receipt.evidence(), scopeHash, EvidenceKind.EXECUTION_RESULT,
            receipt.resultDigest(), receipt.finishedAt(), receipt.verifiedAt())) {
            throw invalid("SECURITY_EXECUTION_EVIDENCE_INTEGRITY_INVALID");
        }
    }

    private static void requireScenarioSemantics(
        ApiEndpoint endpoint,
        AccessRule rule,
        SecurityScenario scenario
    ) {
        ActionRisk endpointRisk = switch (endpoint.method()) {
            case GET, HEAD, OPTIONS -> ActionRisk.SAFE_READ;
            case POST, PUT, PATCH, DELETE -> ActionRisk.MUTATING;
        };
        Criticality endpointCriticality = switch (endpoint.sensitivity()) {
            case PUBLIC -> Criticality.LOW;
            case AUTHENTICATED -> Criticality.HIGH;
            case SENSITIVE -> Criticality.CRITICAL;
        };
        boolean idor = scenario.kind() == ScenarioKind.CROSS_OWNER_IDOR
            || scenario.kind() == ScenarioKind.CROSS_TENANT_IDOR;
        boolean valid = !scenario.personaArtifactHash().isBlank()
            && (idor == !scenario.targetResourceArtifactHash().isBlank())
            && switch (scenario.kind()) {
                case CONTRACT_RESPONSE_SCHEMA -> rule == null
                    && scenario.basis() == ScenarioBasis.OPENAPI_CONTRACT
                    && scenario.expectedOutcome() == ExpectedOutcome.SCHEMA_MATCH
                    && scenario.risk() == endpointRisk
                    && scenario.criticality() == endpointCriticality;
                case CONTRACT_INVALID_REQUEST -> rule == null
                    && !endpoint.requestSchemaHash().isBlank()
                    && scenario.basis() == ScenarioBasis.OPENAPI_CONTRACT
                    && scenario.expectedOutcome() == ExpectedOutcome.SCHEMA_REJECTED
                    && scenario.risk() == endpointRisk
                    && scenario.criticality() == endpointCriticality;
                case UNAUTHENTICATED_NEGATIVE, WRONG_ROLE_NEGATIVE -> rule != null
                    && endpoint.sensitivity() != EndpointSensitivity.PUBLIC
                    && !rule.principal().equalsIgnoreCase("PUBLIC")
                    && scenario.expectedOutcome() == ExpectedOutcome.ACCESS_DENIED
                    && scenario.risk() == endpointRisk
                    && scenario.criticality() == rule.criticality();
                case CROSS_OWNER_IDOR -> rule != null
                    && rule.effect() == RuleEffect.ALLOW
                    && rule.resourceBoundary() == ResourceBoundary.OWN_RESOURCE
                    && !endpoint.resourceIdentifierParameters().isEmpty()
                    && scenario.expectedOutcome() == ExpectedOutcome.ACCESS_DENIED
                    && scenario.risk() == ActionRisk.ATTACK_LIKE
                    && scenario.criticality() == rule.criticality();
                case CROSS_TENANT_IDOR -> rule != null
                    && rule.effect() == RuleEffect.ALLOW
                    && rule.resourceBoundary() == ResourceBoundary.TENANT_RESOURCE
                    && !endpoint.resourceIdentifierParameters().isEmpty()
                    && scenario.expectedOutcome() == ExpectedOutcome.ACCESS_DENIED
                    && scenario.risk() == ActionRisk.ATTACK_LIKE
                    && scenario.criticality() == rule.criticality();
            };
        if (!valid) {
            throw invalid("SECURITY_SCENARIO_SEMANTICS_INVALID");
        }
    }

    private static Set<String> expectedScenarioKeys(
        AuthoritativeSourceBundle sources,
        AccessRuleModel model
    ) {
        Set<String> expected = new HashSet<>();
        Map<String, ApiEndpoint> endpoints = new HashMap<>();
        sources.openApi().endpoints().forEach(endpoint -> {
            endpoints.put(endpoint.operationId(), endpoint);
            expected.add(scenarioKey(
                ScenarioKind.CONTRACT_RESPONSE_SCHEMA, endpoint.operationId(), ""
            ));
            if (!endpoint.requestSchemaHash().isBlank()) {
                expected.add(scenarioKey(
                    ScenarioKind.CONTRACT_INVALID_REQUEST, endpoint.operationId(), ""
                ));
            }
        });
        for (AccessRule rule : model.rules()) {
            ApiEndpoint endpoint = endpoints.get(rule.operationId());
            if (endpoint == null || endpoint.sensitivity() == EndpointSensitivity.PUBLIC
                || rule.principal().equalsIgnoreCase("PUBLIC")) {
                continue;
            }
            expected.add(scenarioKey(
                ScenarioKind.UNAUTHENTICATED_NEGATIVE, rule.operationId(), rule.ruleId()
            ));
            expected.add(scenarioKey(
                ScenarioKind.WRONG_ROLE_NEGATIVE, rule.operationId(), rule.ruleId()
            ));
            if (rule.effect() == RuleEffect.ALLOW
                && rule.resourceBoundary() == ResourceBoundary.OWN_RESOURCE
                && !endpoint.resourceIdentifierParameters().isEmpty()) {
                expected.add(scenarioKey(
                    ScenarioKind.CROSS_OWNER_IDOR, rule.operationId(), rule.ruleId()
                ));
            }
            if (rule.effect() == RuleEffect.ALLOW
                && rule.resourceBoundary() == ResourceBoundary.TENANT_RESOURCE
                && !endpoint.resourceIdentifierParameters().isEmpty()) {
                expected.add(scenarioKey(
                    ScenarioKind.CROSS_TENANT_IDOR, rule.operationId(), rule.ruleId()
                ));
            }
        }
        return expected;
    }

    private static String scenarioKey(
        ScenarioKind kind,
        String operationId,
        String ruleId
    ) {
        return kind.name() + "\u0000" + operationId + "\u0000" + ruleId;
    }

    private static void requireSastReceipt(
        SecurityJourneySnapshot snapshot,
        VerifiedSecurityExecutionReceipt receipt,
        String scopeHash
    ) {
        SastReport report = receipt.sastReport();
        Set<String> sourceFiles = new HashSet<>(snapshot.sources().code().files().stream()
            .map(CodeFile::contentHash).toList());
        if (!report.codeSnapshotHash().equals(snapshot.sources().code().snapshotHash())
            || !SecurityJourneyHashing.sastReportHash(report).equals(report.reportHash())
            || !sourceFiles.containsAll(report.analyzedFileHashes())
            || !hasFreshEvidence(
                report.evidence(), scopeHash, EvidenceKind.SAST_REPORT,
                report.reportDigest(), receipt.startedAt(), receipt.verifiedAt())) {
            throw invalid("SAST_REPORT_INTEGRITY_INVALID");
        }
        for (SastFinding finding : report.findings()) {
            if (!sourceFiles.contains(finding.sourceFileHash())
                || !SecurityJourneyHashing.sastFindingHash(finding).equals(finding.findingHash())
                || !hasFreshEvidence(
                    finding.evidence(), scopeHash, EvidenceKind.SAST_FINDING,
                    finding.findingArtifactHash(), receipt.startedAt(), receipt.verifiedAt())) {
                throw invalid("SAST_FINDING_INTEGRITY_INVALID");
            }
        }
    }

    private static boolean hasFreshEvidence(
        java.util.List<EvidenceRef> evidence,
        String scopeHash,
        EvidenceKind kind,
        String contentHash,
        java.time.Instant notBefore,
        java.time.Instant notAfter
    ) {
        return evidence.stream().allMatch(item -> item.scopeHash().equals(scopeHash))
            && evidence.stream().anyMatch(item -> item.verified()
                && item.kind() == kind
                && item.contentHash().equals(contentHash)
                && !item.observedAt().isBefore(notBefore)
                && !item.observedAt().isAfter(notAfter));
    }

    private static ScenarioStatus expectedStatus(
        ExpectedOutcome expected,
        ObservedOutcome observed
    ) {
        if (observed == ObservedOutcome.EXECUTION_ERROR
            || observed == ObservedOutcome.UNKNOWN) {
            return ScenarioStatus.NOT_EVALUATED;
        }
        boolean matches = switch (expected) {
            case ACCESS_DENIED -> observed == ObservedOutcome.ACCESS_DENIED;
            case SCHEMA_REJECTED -> observed == ObservedOutcome.SCHEMA_REJECTED;
            case SCHEMA_MATCH -> observed == ObservedOutcome.SCHEMA_MATCH;
        };
        return matches ? ScenarioStatus.PASSED : ScenarioStatus.FAILED;
    }

    private static void requireAssessment(
        SecurityJourneySnapshot snapshot,
        SecurityAssessment assessment
    ) {
        VerifiedSecurityExecutionReceipt receipt = snapshot.executionReceipt().orElse(null);
        if (!assessment.planHash().equals(snapshot.plan().planHash())
            || receipt == null
            || !assessment.executionReceiptHash()
                .equals(receipt.receiptHash())
            || assessment.assessedAt().isBefore(receipt.verifiedAt())
            || assessment.assessedAt().isAfter(snapshot.createdAt())
            || !SecurityJourneyHashing.assessmentHash(assessment).equals(assessment.assessmentHash())) {
            throw invalid("SECURITY_ASSESSMENT_INTEGRITY_INVALID");
        }
        boolean confirmedBlocker = assessment.findings().stream().anyMatch(finding ->
            finding.certainty() == FindingCertainty.CONFIRMED
                && (finding.severity() == Severity.HIGH || finding.severity() == Severity.CRITICAL));
        Map<String, SecurityScenario> scenarios = new HashMap<>();
        snapshot.plan().scenarios().forEach(item -> scenarios.put(item.scenarioId(), item));
        Map<String, ScenarioResult> results = new HashMap<>();
        receipt.scenarioResults().forEach(item -> results.put(item.scenarioId(), item));
        Set<String> confirmedCriticalRules = new HashSet<>(snapshot.ruleModel().rules().stream()
            .filter(rule -> rule.certainty() == RuleCertainty.CONFIRMED)
            .filter(rule -> rule.criticality() == Criticality.CRITICAL)
            .map(AccessRule::ruleId).toList());
        Set<String> coveredRules = new HashSet<>();
        for (SecurityScenario scenario : snapshot.plan().scenarios()) {
            ScenarioResult result = results.get(scenario.scenarioId());
            if (!scenario.ruleId().isBlank() && result != null
                && result.status() != ScenarioStatus.NOT_EVALUATED) {
                coveredRules.add(scenario.ruleId());
            }
        }
        Set<String> uncoveredRules = new HashSet<>(confirmedCriticalRules);
        uncoveredRules.removeAll(coveredRules);
        Set<String> sourceFiles = new HashSet<>(snapshot.sources().code().files().stream()
            .map(CodeFile::contentHash).toList());
        boolean complete = receipt.outcome() == ExecutionOutcome.COMPLETE
            && new HashSet<>(receipt.executedScenarioIds()).equals(scenarios.keySet())
            && results.keySet().equals(scenarios.keySet())
            && results.values().stream()
                .noneMatch(item -> item.status() == ScenarioStatus.NOT_EVALUATED)
            && receipt.sastReport().status() == ScanStatus.COMPLETE
            && new HashSet<>(receipt.sastReport().analyzedFileHashes()).equals(sourceFiles);
        boolean receiptConfirmedBlocker = receipt.scenarioResults().stream().anyMatch(result -> {
            SecurityScenario scenario = scenarios.get(result.scenarioId());
            return result.status() == ScenarioStatus.FAILED
                && scenario != null
                && scenario.basis() != ScenarioBasis.HYPOTHESIS_RULE
                && (scenario.criticality() == Criticality.HIGH
                    || scenario.criticality() == Criticality.CRITICAL);
        });
        boolean unresolvedHighRisk = !snapshot.ruleModel().unknownOperationIds().isEmpty()
            || snapshot.ruleModel().rules().stream().anyMatch(rule ->
                rule.certainty() == RuleCertainty.HYPOTHESIS
                    && (rule.criticality() == Criticality.HIGH
                        || rule.criticality() == Criticality.CRITICAL))
            || receipt.sastReport().findings().stream().anyMatch(finding ->
                finding.severity() == Severity.HIGH || finding.severity() == Severity.CRITICAL);
        boolean exactCounters = assessment.confirmedCriticalRuleCount()
                == confirmedCriticalRules.size()
            && assessment.coveredConfirmedCriticalRuleCount()
                == confirmedCriticalRules.size() - uncoveredRules.size()
            && assessment.executedScenarioCount()
                == new HashSet<>(receipt.executedScenarioIds()).size()
            && assessment.plannedScenarioCount() == scenarios.size()
            && new HashSet<>(assessment.uncoveredRuleIds()).equals(uncoveredRules);
        if (!exactCounters
            || (assessment.status() == AssessmentStatus.PASSED
                && (!complete
                    || confirmedCriticalRules.isEmpty()
                    || !uncoveredRules.isEmpty()
                    || confirmedBlocker
                    || receiptConfirmedBlocker
                    || unresolvedHighRisk))
            || (assessment.status() == AssessmentStatus.FAILED && !confirmedBlocker)) {
            throw invalid("SECURITY_ASSESSMENT_FALSE_STATUS");
        }
        if (assessment.findings().stream().anyMatch(finding ->
            !SecurityJourneyHashing.riskFindingHash(finding).equals(finding.findingHash()))) {
            throw invalid("SECURITY_RISK_FINDING_HASH_INVALID");
        }
    }

    private static IllegalArgumentException invalid(String code) {
        return new IllegalArgumentException(code);
    }
}
