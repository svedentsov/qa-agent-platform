package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.*;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SecurityJourneyIntegrityBoundaryTest {

    private static final String OTHER_HASH = "f".repeat(64);

    @Test
    void sourceBundleRejectsEveryIndependentTrustAndTimeMutation() {
        DataScope scope = SecurityJourneyTestFixtures.scope();
        AuthoritativeSourceBundle source = SecurityJourneyTestFixtures.sources();
        assertThatCode(() -> SecurityJourneyIntegrity.requireSourceBundle(scope, source))
                .doesNotThrowAnyException();
        DataScope otherScope = new DataScope("tenant-b", "project-b", UUID.randomUUID());
        rejected("SECURITY_SOURCE_INTEGRITY_INVALID",
                () -> SecurityJourneyIntegrity.requireSourceBundle(otherScope, source));

        ApiEndpoint endpoint = source.openApi().endpoints().getFirst();
        ApiEndpoint forgedEndpoint = new ApiEndpoint(
                endpoint.operationId(), endpoint.pathTemplate(), endpoint.method(), endpoint.sensitivity(),
                endpoint.requestSchemaHash(), endpoint.responseSchemaHash(), endpoint.pathParameters(),
                endpoint.resourceIdentifierParameters(), OTHER_HASH);
        rejectedSource(source(source.scope(), openApi(source.openApi(), List.of(
                forgedEndpoint, source.openApi().endpoints().get(1)), source.openApi().evidence(),
                source.openApi().observedAt(), true), source.code(), source.fetchedAt(), true));

        EvidenceRef openEvidence = source.openApi().evidence().getFirst();
        rejectedSource(source(source.scope(), openApi(source.openApi(), source.openApi().endpoints(),
                List.of(evidence(openEvidence, OTHER_HASH, openEvidence.kind(),
                        openEvidence.contentHash(), openEvidence.integrity(), openEvidence.observedAt())),
                source.openApi().observedAt(), true), source.code(), source.fetchedAt(), true));
        rejectedSource(source(source.scope(), openApi(source.openApi(), source.openApi().endpoints(),
                List.of(evidence(openEvidence, openEvidence.scopeHash(), openEvidence.kind(),
                        openEvidence.contentHash(), EvidenceIntegrity.UNVERIFIED, openEvidence.observedAt())),
                source.openApi().observedAt(), true), source.code(), source.fetchedAt(), true));
        rejectedSource(source(source.scope(), openApi(source.openApi(), source.openApi().endpoints(),
                List.of(evidence(openEvidence, openEvidence.scopeHash(), EvidenceKind.CODE_SOURCE,
                        openEvidence.contentHash(), openEvidence.integrity(), openEvidence.observedAt())),
                source.openApi().observedAt(), true), source.code(), source.fetchedAt(), true));
        rejectedSource(source(source.scope(), openApi(source.openApi(), source.openApi().endpoints(),
                List.of(evidence(openEvidence, openEvidence.scopeHash(), openEvidence.kind(),
                        OTHER_HASH, openEvidence.integrity(), openEvidence.observedAt())),
                source.openApi().observedAt(), true), source.code(), source.fetchedAt(), true));

        EvidenceRef codeEvidence = source.code().evidence().getFirst();
        rejectedSource(source(source.scope(), source.openApi(), code(source.code(),
                List.of(evidence(codeEvidence, OTHER_HASH, codeEvidence.kind(),
                        codeEvidence.contentHash(), codeEvidence.integrity(), codeEvidence.observedAt())),
                source.code().observedAt(), true), source.fetchedAt(), true));
        rejectedSource(source(source.scope(), source.openApi(), code(source.code(),
                List.of(evidence(codeEvidence, codeEvidence.scopeHash(), EvidenceKind.OPENAPI_SOURCE,
                        codeEvidence.contentHash(), codeEvidence.integrity(), codeEvidence.observedAt())),
                source.code().observedAt(), true), source.fetchedAt(), true));
        rejectedSource(source(source.scope(), source.openApi(), code(source.code(),
                List.of(evidence(codeEvidence, codeEvidence.scopeHash(), codeEvidence.kind(),
                        OTHER_HASH, codeEvidence.integrity(), codeEvidence.observedAt())),
                source.code().observedAt(), true), source.fetchedAt(), true));

        rejectedSource(source(source.scope(), source.openApi(), source.code(),
                source.openApi().observedAt().minusSeconds(1), true));
        OpenApiSnapshot futureOpen = openApi(source.openApi(), source.openApi().endpoints(),
                source.openApi().evidence(), source.fetchedAt().plusSeconds(1), true);
        rejectedSource(source(source.scope(), futureOpen, source.code(), source.fetchedAt(), true));
        CodeSnapshot futureCode = code(source.code(), source.code().evidence(),
                source.fetchedAt().plusSeconds(1), true);
        rejectedSource(source(source.scope(), source.openApi(), futureCode, source.fetchedAt(), true));
        rejectedSource(source(source.scope(), openApi(source.openApi(), source.openApi().endpoints(),
                List.of(evidence(openEvidence, openEvidence.scopeHash(), openEvidence.kind(),
                        openEvidence.contentHash(), openEvidence.integrity(), source.fetchedAt().plusSeconds(1))),
                source.openApi().observedAt(), true), source.code(), source.fetchedAt(), true));

        rejectedSource(source(source.scope(), openApi(source.openApi(), source.openApi().endpoints(),
                source.openApi().evidence(), source.openApi().observedAt(), false),
                source.code(), source.fetchedAt(), true));
        rejectedSource(source(source.scope(), source.openApi(), code(source.code(),
                source.code().evidence(), source.code().observedAt(), false),
                source.fetchedAt(), true));
        rejectedSource(source(source.scope(), source.openApi(), source.code(), source.fetchedAt(), false));
    }

    @Test
    void ruleModelRejectsEveryBindingEvidenceAndCertaintyMutation() {
        DataScope scope = SecurityJourneyTestFixtures.scope();
        AuthoritativeSourceBundle source = SecurityJourneyTestFixtures.sources();
        AccessRuleModel model = SecurityJourneyTestFixtures.ruleModel(true);
        assertThatCode(() -> SecurityJourneyIntegrity.requireRuleModel(scope, source, model))
                .doesNotThrowAnyException();

        rejectedModel(scope, source, model(model, OTHER_HASH, model.rules(),
                model.unknownOperationIds(), model.createdAt(), true));
        rejectedModel(scope, source, model(model, model.sourceBundleHash(), model.rules(),
                model.unknownOperationIds(), model.createdAt(), false));
        rejectedModel(scope, source, model(model, model.sourceBundleHash(), model.rules(),
                List.of("missingOperation"), model.createdAt(), true));
        rejectedModel(scope, source, model(model, model.sourceBundleHash(), model.rules(),
                List.of(model.rules().getFirst().operationId()), model.createdAt(), true));
        rejectedModel(scope, source, model(model, model.sourceBundleHash(), model.rules(),
                model.unknownOperationIds(), source.fetchedAt().minusSeconds(1), true));

        AccessRule confirmed = model.rules().getFirst();
        rejectedRule(scope, source, model, rule(confirmed, "missingOperation", confirmed.certainty(),
                confirmed.evidence(), true));
        rejectedRule(scope, source, model, rule(confirmed, confirmed.operationId(), confirmed.certainty(),
                confirmed.evidence(), false));
        EvidenceRef ruleEvidence = confirmed.evidence().getFirst();
        rejectedRule(scope, source, model, rule(confirmed, confirmed.operationId(), confirmed.certainty(),
                List.of(evidence(ruleEvidence, OTHER_HASH, ruleEvidence.kind(),
                        ruleEvidence.contentHash(), ruleEvidence.integrity(), ruleEvidence.observedAt())), true));
        rejectedRule(scope, source, model, rule(confirmed, confirmed.operationId(), confirmed.certainty(),
                List.of(evidence(ruleEvidence, ruleEvidence.scopeHash(), ruleEvidence.kind(),
                        ruleEvidence.contentHash(), ruleEvidence.integrity(), model.createdAt().plusSeconds(1))), true));
        EvidenceRef inference = evidence(ruleEvidence, ruleEvidence.scopeHash(), EvidenceKind.RULE_INFERENCE,
                ruleEvidence.contentHash(), EvidenceIntegrity.UNVERIFIED, ruleEvidence.observedAt());
        rejectedRule(scope, source, model, rule(confirmed, confirmed.operationId(),
                RuleCertainty.CONFIRMED, List.of(inference), true));

        AccessRule hypothesis = model.rules().get(1);
        EvidenceRef hypothesisEvidence = hypothesis.evidence().getFirst();
        EvidenceRef codeRule = evidence(hypothesisEvidence, hypothesisEvidence.scopeHash(),
                EvidenceKind.CODE_RULE, hypothesisEvidence.contentHash(), EvidenceIntegrity.VERIFIED,
                hypothesisEvidence.observedAt());
        rejectedRule(scope, source, model, rule(hypothesis, hypothesis.operationId(),
                RuleCertainty.HYPOTHESIS, List.of(codeRule), true));

        EvidenceRef policyRule = evidence(ruleEvidence, ruleEvidence.scopeHash(), EvidenceKind.POLICY_RULE,
                ruleEvidence.contentHash(), EvidenceIntegrity.VERIFIED, ruleEvidence.observedAt());
        AccessRule policyConfirmed = rule(confirmed, confirmed.operationId(),
                RuleCertainty.CONFIRMED, List.of(policyRule), true);
        AccessRuleModel policyModel = model(model, model.sourceBundleHash(),
                List.of(policyConfirmed, hypothesis), List.of(), model.createdAt(), true);
        assertThatCode(() -> SecurityJourneyIntegrity.requireRuleModel(scope, source, policyModel))
                .doesNotThrowAnyException();
    }

    @Test
    void generatedBundleRejectsEveryCoordinateEvidenceAndTemporalMutation() {
        DataScope scope = SecurityJourneyTestFixtures.scope();
        AuthoritativeSourceBundle source = SecurityJourneyTestFixtures.sources();
        SecurityTestPlan plan = SecurityJourneyTestFixtures.plan(true);
        GeneratedTestBundle generated = SecurityJourneyTestFixtures.generated(plan);
        assertThatCode(() -> SecurityJourneyIntegrity.requireGeneratedTests(scope, source, plan, generated))
                .doesNotThrowAnyException();

        rejectedGenerated(scope, source, plan, generated(generated, OTHER_HASH,
                generated.sourceBundleHash(), generated.planHash(), generated.scenarioHashes(),
                generated.evidence(), generated.createdAt(), true));
        rejectedGenerated(scope, source, plan, generated(generated, generated.scopeHash(),
                OTHER_HASH, generated.planHash(), generated.scenarioHashes(), generated.evidence(),
                generated.createdAt(), true));
        rejectedGenerated(scope, source, plan, generated(generated, generated.scopeHash(),
                generated.sourceBundleHash(), OTHER_HASH, generated.scenarioHashes(), generated.evidence(),
                generated.createdAt(), true));
        rejectedGenerated(scope, source, plan, generated(generated, generated.scopeHash(),
                generated.sourceBundleHash(), generated.planHash(), List.of(), generated.evidence(),
                generated.createdAt(), true));

        EvidenceRef evidence = generated.evidence().getFirst();
        rejectedGenerated(scope, source, plan, generated(generated, generated.scopeHash(),
                generated.sourceBundleHash(), generated.planHash(), generated.scenarioHashes(),
                List.of(evidence(evidence, OTHER_HASH, evidence.kind(), evidence.contentHash(),
                        evidence.integrity(), evidence.observedAt())), generated.createdAt(), true));
        rejectedGenerated(scope, source, plan, generated(generated, generated.scopeHash(),
                generated.sourceBundleHash(), generated.planHash(), generated.scenarioHashes(),
                List.of(evidence(evidence, evidence.scopeHash(), evidence.kind(), evidence.contentHash(),
                        evidence.integrity(), generated.createdAt().plusSeconds(1))), generated.createdAt(), true));
        rejectedGenerated(scope, source, plan, generated(generated, generated.scopeHash(),
                generated.sourceBundleHash(), generated.planHash(), generated.scenarioHashes(),
                List.of(evidence(evidence, evidence.scopeHash(), evidence.kind(), evidence.contentHash(),
                        EvidenceIntegrity.UNVERIFIED, evidence.observedAt())), generated.createdAt(), true));
        rejectedGenerated(scope, source, plan, generated(generated, generated.scopeHash(),
                generated.sourceBundleHash(), generated.planHash(), generated.scenarioHashes(),
                List.of(evidence(evidence, evidence.scopeHash(), EvidenceKind.CODE_RULE,
                        evidence.contentHash(), evidence.integrity(), evidence.observedAt())),
                generated.createdAt(), true));
        rejectedGenerated(scope, source, plan, generated(generated, generated.scopeHash(),
                generated.sourceBundleHash(), generated.planHash(), generated.scenarioHashes(),
                List.of(evidence(evidence, evidence.scopeHash(), evidence.kind(), OTHER_HASH,
                        evidence.integrity(), evidence.observedAt())), generated.createdAt(), true));
        rejectedGenerated(scope, source, plan, generated(generated, generated.scopeHash(),
                generated.sourceBundleHash(), generated.planHash(), generated.scenarioHashes(),
                generated.evidence(), plan.createdAt().minusSeconds(1), true));
        rejectedGenerated(scope, source, plan, generated(generated, generated.scopeHash(),
                generated.sourceBundleHash(), generated.planHash(), generated.scenarioHashes(),
                generated.evidence(), generated.createdAt(), false));
    }

    @Test
    void planRejectsEveryBindingDenominatorCoverageAndScenarioSemanticMutation() {
        AuthoritativeSourceBundle source = SecurityJourneyTestFixtures.sources();
        AccessRuleModel model = SecurityJourneyTestFixtures.ruleModel(true);
        SecurityTestPlan plan = SecurityJourneyTestFixtures.plan(true);
        assertThatCode(() -> requirePlan(plan, model, source)).doesNotThrowAnyException();

        rejectedPlan(plan(plan, OTHER_HASH, plan.ruleModelHash(), plan.scenarios(),
                plan.confirmedRuleIds(), plan.hypothesisRuleIds(), plan.dangerousScenarioIds(),
                plan.dangerousScenarioSetHash(), true), model, source, "SECURITY_PLAN_BINDING_INVALID");
        rejectedPlan(plan(plan, plan.sourceBundleHash(), OTHER_HASH, plan.scenarios(),
                plan.confirmedRuleIds(), plan.hypothesisRuleIds(), plan.dangerousScenarioIds(),
                plan.dangerousScenarioSetHash(), true), model, source, "SECURITY_PLAN_BINDING_INVALID");
        rejectedPlan(plan(plan, plan.sourceBundleHash(), plan.ruleModelHash(), plan.scenarios(),
                plan.confirmedRuleIds(), plan.hypothesisRuleIds(), plan.dangerousScenarioIds(),
                plan.dangerousScenarioSetHash(), false), model, source, "SECURITY_PLAN_BINDING_INVALID");

        SecurityScenario first = plan.scenarios().getFirst();
        rejectedScenario(plan, model, source, scenario(first, first.scenarioId(),
                "missingOperation", first.ruleId(), first.kind(), first.basis(), first.criticality(),
                first.risk(), first.expectedOutcome(), first.personaArtifactHash(),
                first.targetResourceArtifactHash(), true), "SECURITY_SCENARIO_BINDING_INVALID");
        rejectedScenario(plan, model, source, scenario(first, first.scenarioId(),
                first.operationId(), first.ruleId(), first.kind(), first.basis(), first.criticality(),
                first.risk(), first.expectedOutcome(), first.personaArtifactHash(),
                first.targetResourceArtifactHash(), false), "SECURITY_SCENARIO_BINDING_INVALID");

        for (SecurityScenario candidate : plan.scenarios()) {
            rejectedScenario(plan, model, source, scenario(candidate, candidate.scenarioId(),
                    candidate.operationId(), candidate.ruleId(), candidate.kind(), candidate.basis(),
                    candidate.criticality(), candidate.risk(), candidate.expectedOutcome(), "",
                    candidate.targetResourceArtifactHash(), true), "SECURITY_SCENARIO_SEMANTICS_INVALID");
            if (candidate.kind() != ScenarioKind.CROSS_OWNER_IDOR
                    && candidate.kind() != ScenarioKind.CROSS_TENANT_IDOR) {
                rejectedScenario(plan, model, source, scenario(candidate, candidate.scenarioId(),
                        candidate.operationId(), candidate.ruleId(), candidate.kind(), candidate.basis(),
                        candidate.criticality(), candidate.risk(), candidate.expectedOutcome(),
                        candidate.personaArtifactHash(), OTHER_HASH, true),
                        "SECURITY_SCENARIO_SEMANTICS_INVALID");
                rejectedScenario(plan, model, source, scenario(candidate, candidate.scenarioId(),
                        candidate.operationId(), candidate.ruleId(), candidate.kind(), candidate.basis(),
                        candidate.criticality(), candidate.risk() == ActionRisk.SAFE_READ
                                ? ActionRisk.MUTATING : ActionRisk.SAFE_READ,
                        candidate.expectedOutcome(), candidate.personaArtifactHash(),
                        candidate.targetResourceArtifactHash(), true),
                        "SECURITY_SCENARIO_SEMANTICS_INVALID");
            }
            rejectedScenario(plan, model, source, scenario(candidate, candidate.scenarioId(),
                    candidate.operationId(), candidate.ruleId(), candidate.kind(), candidate.basis(),
                    candidate.criticality() == Criticality.LOW
                            ? Criticality.CRITICAL : Criticality.LOW,
                    candidate.risk(), candidate.expectedOutcome(), candidate.personaArtifactHash(),
                    candidate.targetResourceArtifactHash(), true),
                    "SECURITY_SCENARIO_SEMANTICS_INVALID");
        }

        rejectedPlan(plan(plan, plan.sourceBundleHash(), plan.ruleModelHash(), plan.scenarios(),
                List.of(), plan.hypothesisRuleIds(), plan.dangerousScenarioIds(),
                plan.dangerousScenarioSetHash(), true), model, source,
                "SECURITY_PLAN_DENOMINATOR_OR_DANGER_SET_INVALID");
        rejectedPlan(plan(plan, plan.sourceBundleHash(), plan.ruleModelHash(), plan.scenarios(),
                plan.confirmedRuleIds(), List.of(), plan.dangerousScenarioIds(),
                plan.dangerousScenarioSetHash(), true), model, source,
                "SECURITY_PLAN_DENOMINATOR_OR_DANGER_SET_INVALID");
        rejectedPlan(plan(plan, plan.sourceBundleHash(), plan.ruleModelHash(), plan.scenarios(),
                plan.confirmedRuleIds(), plan.hypothesisRuleIds(), List.of(),
                plan.dangerousScenarioSetHash(), true), model, source,
                "SECURITY_PLAN_DENOMINATOR_OR_DANGER_SET_INVALID");
        rejectedPlan(plan(plan, plan.sourceBundleHash(), plan.ruleModelHash(), plan.scenarios(),
                plan.confirmedRuleIds(), plan.hypothesisRuleIds(), plan.dangerousScenarioIds(),
                OTHER_HASH, true), model, source,
                "SECURITY_PLAN_DENOMINATOR_OR_DANGER_SET_INVALID");

        SecurityScenario duplicate = scenario(first, first.scenarioId() + "-duplicate",
                first.operationId(), first.ruleId(), first.kind(), first.basis(), first.criticality(),
                first.risk(), first.expectedOutcome(), first.personaArtifactHash(),
                first.targetResourceArtifactHash(), true);
        List<SecurityScenario> duplicated = new java.util.ArrayList<>(plan.scenarios());
        duplicated.add(duplicate);
        rejectedPlan(plan(plan, plan.sourceBundleHash(), plan.ruleModelHash(), duplicated,
                plan.confirmedRuleIds(), plan.hypothesisRuleIds(), dangerous(duplicated),
                SecurityJourneyHashing.scenarioSetHash(dangerous(duplicated)), true),
                model, source, "SECURITY_PLAN_SCENARIO_COVERAGE_INVALID");

        List<SecurityScenario> incomplete = plan.scenarios().subList(1, plan.scenarios().size());
        rejectedPlan(plan(plan, plan.sourceBundleHash(), plan.ruleModelHash(), incomplete,
                plan.confirmedRuleIds(), plan.hypothesisRuleIds(), dangerous(incomplete),
                SecurityJourneyHashing.scenarioSetHash(dangerous(incomplete)), true),
                model, source, "SECURITY_PLAN_SCENARIO_COVERAGE_INVALID");
    }

    @Test
    void approvalRejectsEveryScopePlanEnvironmentEvidenceTimeAndDecisionMutation() {
        SecurityJourneySnapshot approved = SecurityJourneyTestFixtures.approved(true);
        DangerousActionApproval approval = approved.approval().orElseThrow();
        assertThatCode(() -> requireApproval(approved, approval)).doesNotThrowAnyException();

        rejectedApproval(approved, approval(approval, OTHER_HASH, approval.journeyId(),
                approval.plannedSnapshotHash(), approval.planHash(), approval.environmentHash(),
                approval.dangerousScenarioSetHash(), approval.decision(), approval.evidence(),
                approval.decidedAt(), true), "DANGEROUS_ACTION_APPROVAL_INTEGRITY_INVALID");
        rejectedApproval(approved, approval(approval, approval.scopeHash(), UUID.randomUUID(),
                approval.plannedSnapshotHash(), approval.planHash(), approval.environmentHash(),
                approval.dangerousScenarioSetHash(), approval.decision(), approval.evidence(),
                approval.decidedAt(), true), "DANGEROUS_ACTION_APPROVAL_INTEGRITY_INVALID");
        rejectedApproval(approved, approval(approval, approval.scopeHash(), approval.journeyId(),
                approval.plannedSnapshotHash(), OTHER_HASH, approval.environmentHash(),
                approval.dangerousScenarioSetHash(), approval.decision(), approval.evidence(),
                approval.decidedAt(), true), "DANGEROUS_ACTION_APPROVAL_INTEGRITY_INVALID");
        rejectedApproval(approved, approval(approval, approval.scopeHash(), approval.journeyId(),
                approval.plannedSnapshotHash(), approval.planHash(), OTHER_HASH,
                approval.dangerousScenarioSetHash(), approval.decision(), approval.evidence(),
                approval.decidedAt(), true), "DANGEROUS_ACTION_APPROVAL_INTEGRITY_INVALID");
        rejectedApproval(approved, approval(approval, approval.scopeHash(), approval.journeyId(),
                approval.plannedSnapshotHash(), approval.planHash(), approval.environmentHash(),
                OTHER_HASH, approval.decision(), approval.evidence(), approval.decidedAt(), true),
                "DANGEROUS_ACTION_APPROVAL_INTEGRITY_INVALID");
        rejectedApproval(approved, approval(approval, approval.scopeHash(), approval.journeyId(),
                approval.plannedSnapshotHash(), approval.planHash(), approval.environmentHash(),
                approval.dangerousScenarioSetHash(), approval.decision(), approval.evidence(),
                approval.decidedAt(), false), "DANGEROUS_ACTION_APPROVAL_INTEGRITY_INVALID");

        EvidenceRef evidence = approval.evidence();
        for (EvidenceRef changed : List.of(
                evidence(evidence, evidence.scopeHash(), evidence.kind(), evidence.contentHash(),
                        EvidenceIntegrity.UNVERIFIED, evidence.observedAt()),
                evidence(evidence, evidence.scopeHash(), EvidenceKind.CODE_RULE, evidence.contentHash(),
                        evidence.integrity(), evidence.observedAt()),
                evidence(evidence, OTHER_HASH, evidence.kind(), evidence.contentHash(),
                        evidence.integrity(), evidence.observedAt()),
                evidence(evidence, evidence.scopeHash(), evidence.kind(), OTHER_HASH,
                        evidence.integrity(), evidence.observedAt()),
                evidence(evidence, evidence.scopeHash(), evidence.kind(), evidence.contentHash(),
                        evidence.integrity(), approval.decidedAt().plusSeconds(1)))) {
            rejectedApproval(approved, approval(approval, approval.scopeHash(), approval.journeyId(),
                    approval.plannedSnapshotHash(), approval.planHash(), approval.environmentHash(),
                    approval.dangerousScenarioSetHash(), approval.decision(), changed,
                    approval.decidedAt(), true), "DANGEROUS_ACTION_APPROVAL_INTEGRITY_INVALID");
        }
        rejectedApproval(approved, approval(approval, approval.scopeHash(), approval.journeyId(),
                OTHER_HASH, approval.planHash(), approval.environmentHash(),
                approval.dangerousScenarioSetHash(), approval.decision(), approval.evidence(),
                approval.decidedAt(), true), "DANGEROUS_ACTION_APPROVAL_INTEGRITY_INVALID");
        rejectedApproval(approved, approval(approval, approval.scopeHash(), approval.journeyId(),
                approval.plannedSnapshotHash(), approval.planHash(), approval.environmentHash(),
                approval.dangerousScenarioSetHash(), approval.decision(), approval.evidence(),
                approved.createdAt().plusSeconds(1), true),
                "DANGEROUS_ACTION_APPROVAL_INTEGRITY_INVALID");
        rejectedApproval(approved, approval(approval, approval.scopeHash(), approval.journeyId(),
                approval.plannedSnapshotHash(), approval.planHash(), approval.environmentHash(),
                approval.dangerousScenarioSetHash(), ApprovalDecision.REJECTED, approval.evidence(),
                approval.decidedAt(), true), "DANGEROUS_ACTION_APPROVAL_DECISION_INVALID");

        SecurityJourneySnapshot rejectedStage = snapshot(approved, approved.sequence(),
                JourneyStage.DANGEROUS_ACTIONS_REJECTED, approved.previousSnapshotHash(),
                approved.generatedTests(), approved.environment(), approved.approval(),
                Optional.empty(), Optional.empty(), true);
        rejectedApproval(rejectedStage, approval,
                "DANGEROUS_ACTION_APPROVAL_DECISION_INVALID");
    }

    @Test
    void receiptRejectsEveryBindingResultSastAndEvidenceMutation() {
        SecurityJourneySnapshot approved = SecurityJourneyTestFixtures.approved(true);
        VerifiedSecurityExecutionReceipt receipt = SecurityJourneyTestFixtures.receipt(
                approved, "", false, List.of());
        assertThatCode(() -> requireReceipt(approved, receipt)).doesNotThrowAnyException();

        ExecutionBinding binding = receipt.binding();
        for (ExecutionBinding changed : List.of(
                binding(binding, OTHER_HASH, binding.sourceBundleHash(), binding.planHash(),
                        binding.generatedTestBundleHash(), binding.environmentHash(),
                        binding.approvalHash(), binding.scenarioSetHash(), true),
                binding(binding, binding.scopeHash(), OTHER_HASH, binding.planHash(),
                        binding.generatedTestBundleHash(), binding.environmentHash(),
                        binding.approvalHash(), binding.scenarioSetHash(), true),
                binding(binding, binding.scopeHash(), binding.sourceBundleHash(), OTHER_HASH,
                        binding.generatedTestBundleHash(), binding.environmentHash(),
                        binding.approvalHash(), binding.scenarioSetHash(), true),
                binding(binding, binding.scopeHash(), binding.sourceBundleHash(), binding.planHash(),
                        OTHER_HASH, binding.environmentHash(), binding.approvalHash(),
                        binding.scenarioSetHash(), true),
                binding(binding, binding.scopeHash(), binding.sourceBundleHash(), binding.planHash(),
                        binding.generatedTestBundleHash(), OTHER_HASH, binding.approvalHash(),
                        binding.scenarioSetHash(), true),
                binding(binding, binding.scopeHash(), binding.sourceBundleHash(), binding.planHash(),
                        binding.generatedTestBundleHash(), binding.environmentHash(), OTHER_HASH,
                        binding.scenarioSetHash(), true),
                binding(binding, binding.scopeHash(), binding.sourceBundleHash(), binding.planHash(),
                        binding.generatedTestBundleHash(), binding.environmentHash(),
                        binding.approvalHash(), OTHER_HASH, true),
                binding(binding, binding.scopeHash(), binding.sourceBundleHash(), binding.planHash(),
                        binding.generatedTestBundleHash(), binding.environmentHash(),
                        binding.approvalHash(), binding.scenarioSetHash(), false))) {
            rejectedReceipt(approved, receipt(receipt, changed, receipt.executedScenarioIds(),
                    receipt.scenarioResults(), receipt.sastReport(), receipt.evidence(),
                    receipt.startedAt(), receipt.verifiedAt(), true),
                    "SECURITY_EXECUTION_RECEIPT_INTEGRITY_INVALID");
        }

        List<String> missingExecution = receipt.executedScenarioIds().subList(
                1, receipt.executedScenarioIds().size());
        rejectedReceipt(approved, receipt(receipt, receipt.binding(), missingExecution,
                receipt.scenarioResults(), receipt.sastReport(), receipt.evidence(),
                receipt.startedAt(), receipt.verifiedAt(), true),
                "SECURITY_EXECUTION_RECEIPT_INTEGRITY_INVALID");
        rejectedReceipt(approved, receipt(receipt, receipt.binding(), receipt.executedScenarioIds(),
                receipt.scenarioResults(), receipt.sastReport(), receipt.evidence(),
                receipt.handle().acceptedAt().minusSeconds(1), receipt.verifiedAt(), true),
                "SECURITY_EXECUTION_RECEIPT_INTEGRITY_INVALID");
        rejectedReceipt(approved, receipt(receipt, receipt.binding(), receipt.executedScenarioIds(),
                receipt.scenarioResults(), receipt.sastReport(), receipt.evidence(),
                receipt.startedAt(), receipt.verifiedAt(), false),
                "SECURITY_EXECUTION_RECEIPT_INTEGRITY_INVALID");

        ScenarioResult result = receipt.scenarioResults().getFirst();
        for (ScenarioResult changed : List.of(
                scenarioResult(result, result.scenarioId(), result.status(), result.observedOutcome(),
                        result.responseDigest(), result.evidence(), false),
                scenarioResult(result, result.scenarioId(), ScenarioStatus.FAILED,
                        result.observedOutcome(), result.responseDigest(), result.evidence(), true),
                scenarioResult(result, result.scenarioId(), result.status(), result.observedOutcome(),
                        result.responseDigest(), List.of(evidence(result.evidence().getFirst(),
                                OTHER_HASH, EvidenceKind.SCENARIO_RESULT, result.responseDigest(),
                                EvidenceIntegrity.VERIFIED, result.evidence().getFirst().observedAt())),
                        true),
                scenarioResult(result, result.scenarioId(), result.status(), result.observedOutcome(),
                        result.responseDigest(), List.of(evidence(result.evidence().getFirst(),
                                result.evidence().getFirst().scopeHash(), EvidenceKind.CODE_RULE,
                                result.responseDigest(), EvidenceIntegrity.VERIFIED,
                                result.evidence().getFirst().observedAt())), true),
                scenarioResult(result, result.scenarioId(), result.status(), result.observedOutcome(),
                        result.responseDigest(), List.of(evidence(result.evidence().getFirst(),
                                result.evidence().getFirst().scopeHash(), EvidenceKind.SCENARIO_RESULT,
                                OTHER_HASH, EvidenceIntegrity.VERIFIED,
                                result.evidence().getFirst().observedAt())), true))) {
            List<ScenarioResult> results = new java.util.ArrayList<>(receipt.scenarioResults());
            results.set(0, changed);
            rejectedReceipt(approved, receipt(receipt, receipt.binding(), receipt.executedScenarioIds(),
                    results, receipt.sastReport(), receipt.evidence(), receipt.startedAt(),
                    receipt.verifiedAt(), true), "SECURITY_SCENARIO_RESULT_INTEGRITY_INVALID");
        }

        SastReport report = receipt.sastReport();
        for (SastReport changed : List.of(
                sastReport(report, OTHER_HASH, report.analyzedFileHashes(), report.findings(),
                        report.evidence(), report.reportDigest(), true),
                sastReport(report, report.codeSnapshotHash(), List.of(OTHER_HASH), report.findings(),
                        report.evidence(), report.reportDigest(), true),
                sastReport(report, report.codeSnapshotHash(), report.analyzedFileHashes(),
                        report.findings(), report.evidence(), report.reportDigest(), false),
                sastReport(report, report.codeSnapshotHash(), report.analyzedFileHashes(),
                        report.findings(), List.of(evidence(report.evidence().getFirst(),
                                report.evidence().getFirst().scopeHash(), EvidenceKind.CODE_RULE,
                                report.reportDigest(), EvidenceIntegrity.VERIFIED,
                                report.evidence().getFirst().observedAt())), report.reportDigest(), true))) {
            rejectedReceipt(approved, receipt(receipt, receipt.binding(), receipt.executedScenarioIds(),
                    receipt.scenarioResults(), changed, receipt.evidence(), receipt.startedAt(),
                    receipt.verifiedAt(), true), "SAST_REPORT_INTEGRITY_INVALID");
        }

        rejectedReceipt(approved, receipt(receipt, receipt.binding(), receipt.executedScenarioIds(),
                receipt.scenarioResults(), receipt.sastReport(), List.of(evidence(
                        receipt.evidence().getFirst(), receipt.evidence().getFirst().scopeHash(),
                        EvidenceKind.CODE_RULE, receipt.resultDigest(), EvidenceIntegrity.VERIFIED,
                        receipt.evidence().getFirst().observedAt())), receipt.startedAt(),
                receipt.verifiedAt(), true), "SECURITY_EXECUTION_EVIDENCE_INTEGRITY_INVALID");
    }

    @Test
    void snapshotRejectsEnvironmentHashStageShapeSnapshotHashAndInitialChainMutation() {
        SecurityJourneySnapshot planned = SecurityJourneyTestFixtures.planned(true);
        SecurityJourneySnapshot approved = SecurityJourneyTestFixtures.approved(true);
        SecurityJourneySnapshot executed = executed(approved);
        assertThatCode(() -> SecurityJourneyIntegrity.requireSnapshot(planned)).doesNotThrowAnyException();
        assertThatCode(() -> SecurityJourneyIntegrity.requireSnapshot(approved)).doesNotThrowAnyException();
        assertThatCode(() -> SecurityJourneyIntegrity.requireSnapshot(executed)).doesNotThrowAnyException();
        rejected("snapshot", () -> SecurityJourneyIntegrity.requireSnapshot(null));

        SecurityEnvironment environment = planned.environment();
        SecurityEnvironment wrongScopeEnvironment = new SecurityEnvironment(
                OTHER_HASH, environment.environmentId(), environment.environmentClass(),
                environment.baseUrlHash(), environment.allowedScenarioKinds(),
                environment.credentialProfileHash(), environment.expiresAt(), environment.environmentHash());
        rejectedSnapshot(snapshot(planned, planned.sequence(), planned.stage(), planned.previousSnapshotHash(),
                planned.generatedTests(), wrongScopeEnvironment, planned.approval(), planned.executionReceipt(),
                planned.assessment(), true), "SECURITY_ENVIRONMENT_INTEGRITY_INVALID");
        SecurityEnvironment wrongHashEnvironment = new SecurityEnvironment(
                environment.scopeHash(), environment.environmentId(), environment.environmentClass(),
                environment.baseUrlHash(), environment.allowedScenarioKinds(),
                environment.credentialProfileHash(), environment.expiresAt(), OTHER_HASH);
        rejectedSnapshot(snapshot(planned, planned.sequence(), planned.stage(), planned.previousSnapshotHash(),
                planned.generatedTests(), wrongHashEnvironment, planned.approval(), planned.executionReceipt(),
                planned.assessment(), true), "SECURITY_ENVIRONMENT_INTEGRITY_INVALID");

        rejectedSnapshot(snapshot(planned, planned.sequence(), planned.stage(), planned.previousSnapshotHash(),
                planned.generatedTests(), planned.environment(), Optional.of(approved.approval().orElseThrow()),
                Optional.empty(), Optional.empty(), true), "SECURITY_STAGE_ARTIFACT_SHAPE_INVALID");
        rejectedSnapshot(snapshot(approved, approved.sequence(), approved.stage(), approved.previousSnapshotHash(),
                approved.generatedTests(), approved.environment(), Optional.empty(), Optional.empty(),
                Optional.empty(), true), "SECURITY_STAGE_ARTIFACT_SHAPE_INVALID");
        rejectedSnapshot(snapshot(executed, executed.sequence(), executed.stage(), executed.previousSnapshotHash(),
                executed.generatedTests(), executed.environment(), executed.approval(), Optional.empty(),
                executed.assessment(), true), "SECURITY_STAGE_ARTIFACT_SHAPE_INVALID");

        rejectedSnapshot(snapshot(planned, planned.sequence(), planned.stage(), planned.previousSnapshotHash(),
                planned.generatedTests(), planned.environment(), planned.approval(), planned.executionReceipt(),
                planned.assessment(), false), "SECURITY_SNAPSHOT_HASH_INVALID");
        rejectedSnapshot(snapshot(planned, 1, planned.stage(), OTHER_HASH,
                planned.generatedTests(), planned.environment(), planned.approval(), planned.executionReceipt(),
                planned.assessment(), true), "SECURITY_INITIAL_PREVIOUS_HASH_INVALID");
    }

    @Test
    void scenarioSemanticsEvaluateEveryKindAndIndependentPredicate() {
        SecurityJourneySnapshot planned = SecurityJourneyTestFixtures.planned(true);
        for (SecurityScenario base : planned.plan().scenarios()) {
            ApiEndpoint endpoint = planned.sources().openApi().endpoints().stream()
                    .filter(item -> item.operationId().equals(base.operationId()))
                    .findFirst().orElseThrow();
            AccessRule rule = base.ruleId().isBlank() ? null : planned.ruleModel().rules().stream()
                    .filter(item -> item.ruleId().equals(base.ruleId()))
                    .findFirst().orElseThrow();
            assertThatCode(() -> requireScenarioSemantics(endpoint, rule, base)).doesNotThrowAnyException();

            if (base.kind() == ScenarioKind.CONTRACT_RESPONSE_SCHEMA
                    || base.kind() == ScenarioKind.CONTRACT_INVALID_REQUEST) {
                SecurityScenario wrongBasis = scenarioView(base);
                when(wrongBasis.basis()).thenReturn(ScenarioBasis.CONFIRMED_RULE);
                rejectedSemantics(endpoint, rule, wrongBasis);
            }
            SecurityScenario wrongOutcome = scenarioView(base);
            when(wrongOutcome.expectedOutcome()).thenReturn(base.expectedOutcome() == ExpectedOutcome.ACCESS_DENIED
                    ? ExpectedOutcome.SCHEMA_MATCH : ExpectedOutcome.ACCESS_DENIED);
            rejectedSemantics(endpoint, rule, wrongOutcome);
            SecurityScenario wrongRisk = scenarioView(base);
            when(wrongRisk.risk()).thenReturn(base.risk() == ActionRisk.SAFE_READ
                    ? ActionRisk.MUTATING : ActionRisk.SAFE_READ);
            rejectedSemantics(endpoint, rule, wrongRisk);
            SecurityScenario wrongCriticality = scenarioView(base);
            when(wrongCriticality.criticality()).thenReturn(base.criticality() == Criticality.LOW
                    ? Criticality.CRITICAL : Criticality.LOW);
            rejectedSemantics(endpoint, rule, wrongCriticality);

            switch (base.kind()) {
                case CONTRACT_RESPONSE_SCHEMA -> rejectedSemantics(endpoint,
                        planned.ruleModel().rules().getFirst(), base);
                case CONTRACT_INVALID_REQUEST -> {
                    rejectedSemantics(endpoint, planned.ruleModel().rules().getFirst(), base);
                    ApiEndpoint noRequestSchema = endpointView(endpoint);
                    when(noRequestSchema.requestSchemaHash()).thenReturn("");
                    rejectedSemantics(noRequestSchema, null, base);
                }
                case UNAUTHENTICATED_NEGATIVE, WRONG_ROLE_NEGATIVE -> {
                    rejectedSemantics(endpoint, null, base);
                    ApiEndpoint publicEndpoint = endpointView(endpoint);
                    when(publicEndpoint.sensitivity()).thenReturn(EndpointSensitivity.PUBLIC);
                    rejectedSemantics(publicEndpoint, rule, base);
                    AccessRule publicRule = ruleView(rule);
                    when(publicRule.principal()).thenReturn("PUBLIC");
                    rejectedSemantics(endpoint, publicRule, base);
                }
                case CROSS_OWNER_IDOR, CROSS_TENANT_IDOR -> {
                    rejectedSemantics(endpoint, null, base);
                    AccessRule denied = ruleView(rule);
                    when(denied.effect()).thenReturn(RuleEffect.DENY);
                    rejectedSemantics(endpoint, denied, base);
                    AccessRule wrongBoundary = ruleView(rule);
                    when(wrongBoundary.resourceBoundary()).thenReturn(ResourceBoundary.ANY_RESOURCE);
                    rejectedSemantics(endpoint, wrongBoundary, base);
                    ApiEndpoint noResourceId = endpointView(endpoint);
                    when(noResourceId.resourceIdentifierParameters()).thenReturn(List.of());
                    rejectedSemantics(noResourceId, rule, base);
                }
            }
        }
    }

    @Test
    void assessmentIntegrityCoversEveryOutcomeAndIndependentGuard() {
        SecurityJourneySnapshot passed = executed(SecurityJourneyTestFixtures.approved(false));
        SecurityJourneySnapshot hypothesis = executed(SecurityJourneyTestFixtures.approved(true));

        SecurityJourneySnapshot failedBase = SecurityJourneyTestFixtures.approved(false);
        String failedScenario = failedBase.plan().scenarios().stream()
                .filter(item -> item.basis() == ScenarioBasis.CONFIRMED_RULE)
                .filter(item -> item.criticality() == Criticality.CRITICAL)
                .findFirst().orElseThrow().scenarioId();
        SecurityJourneySnapshot failed = executed(failedBase,
                SecurityJourneyTestFixtures.receipt(failedBase, failedScenario, false, List.of()));
        SecurityJourneySnapshot partialBase = SecurityJourneyTestFixtures.approved(false);
        SecurityJourneySnapshot partial = executed(partialBase,
                SecurityJourneyTestFixtures.receipt(partialBase, "", true, List.of()));
        SecurityJourneySnapshot sastBase = SecurityJourneyTestFixtures.approved(false);
        SastFinding highFinding = SecurityJourneyTestFixtures.sastFinding(sastBase, Severity.HIGH, 9_000);
        SecurityJourneySnapshot sastFailed = executed(sastBase,
                SecurityJourneyTestFixtures.receipt(sastBase, "", false, List.of(highFinding)));

        for (SecurityJourneySnapshot snapshot : List.of(passed, hypothesis, failed, partial, sastFailed)) {
            assertThatCode(() -> requireAssessment(snapshot, snapshot.assessment().orElseThrow()))
                    .doesNotThrowAnyException();
        }

        SecurityAssessment valid = passed.assessment().orElseThrow();
        VerifiedSecurityExecutionReceipt receipt = passed.executionReceipt().orElseThrow();
        rejectedAssessment(passed, assessment(valid, OTHER_HASH, valid.executionReceiptHash(), valid.status(),
                valid.confirmedCriticalRuleCount(), valid.coveredConfirmedCriticalRuleCount(),
                valid.executedScenarioCount(), valid.plannedScenarioCount(), valid.findings(),
                valid.uncoveredRuleIds(), valid.assessedAt(), true), "SECURITY_ASSESSMENT_INTEGRITY_INVALID");
        rejectedAssessment(SecurityJourneyTestFixtures.planned(true), valid,
                "SECURITY_ASSESSMENT_INTEGRITY_INVALID");
        rejectedAssessment(passed, assessment(valid, valid.planHash(), OTHER_HASH, valid.status(),
                valid.confirmedCriticalRuleCount(), valid.coveredConfirmedCriticalRuleCount(),
                valid.executedScenarioCount(), valid.plannedScenarioCount(), valid.findings(),
                valid.uncoveredRuleIds(), valid.assessedAt(), true), "SECURITY_ASSESSMENT_INTEGRITY_INVALID");
        rejectedAssessment(passed, assessment(valid, valid.planHash(), valid.executionReceiptHash(), valid.status(),
                valid.confirmedCriticalRuleCount(), valid.coveredConfirmedCriticalRuleCount(),
                valid.executedScenarioCount(), valid.plannedScenarioCount(), valid.findings(),
                valid.uncoveredRuleIds(), receipt.verifiedAt().minusSeconds(1), true),
                "SECURITY_ASSESSMENT_INTEGRITY_INVALID");
        rejectedAssessment(passed, assessment(valid, valid.planHash(), valid.executionReceiptHash(), valid.status(),
                valid.confirmedCriticalRuleCount(), valid.coveredConfirmedCriticalRuleCount(),
                valid.executedScenarioCount(), valid.plannedScenarioCount(), valid.findings(),
                valid.uncoveredRuleIds(), passed.createdAt().plusSeconds(1), true),
                "SECURITY_ASSESSMENT_INTEGRITY_INVALID");
        rejectedAssessment(passed, assessment(valid, valid.planHash(), valid.executionReceiptHash(), valid.status(),
                valid.confirmedCriticalRuleCount(), valid.coveredConfirmedCriticalRuleCount(),
                valid.executedScenarioCount(), valid.plannedScenarioCount(), valid.findings(),
                valid.uncoveredRuleIds(), valid.assessedAt(), false), "SECURITY_ASSESSMENT_INTEGRITY_INVALID");

        rejectedAssessment(passed, assessment(valid, valid.planHash(), valid.executionReceiptHash(), valid.status(),
                valid.confirmedCriticalRuleCount() + 1, valid.coveredConfirmedCriticalRuleCount(),
                valid.executedScenarioCount(), valid.plannedScenarioCount(), valid.findings(),
                valid.uncoveredRuleIds(), valid.assessedAt(), true), "SECURITY_ASSESSMENT_FALSE_STATUS");
        rejectedAssessment(passed, assessment(valid, valid.planHash(), valid.executionReceiptHash(), valid.status(),
                valid.confirmedCriticalRuleCount(), 0, valid.executedScenarioCount(), valid.plannedScenarioCount(),
                valid.findings(), valid.uncoveredRuleIds(), valid.assessedAt(), true),
                "SECURITY_ASSESSMENT_FALSE_STATUS");
        rejectedAssessment(passed, assessment(valid, valid.planHash(), valid.executionReceiptHash(), valid.status(),
                valid.confirmedCriticalRuleCount(), valid.coveredConfirmedCriticalRuleCount(),
                valid.executedScenarioCount() - 1, valid.plannedScenarioCount(), valid.findings(),
                valid.uncoveredRuleIds(), valid.assessedAt(), true), "SECURITY_ASSESSMENT_FALSE_STATUS");
        rejectedAssessment(passed, assessment(valid, valid.planHash(), valid.executionReceiptHash(), valid.status(),
                valid.confirmedCriticalRuleCount(), valid.coveredConfirmedCriticalRuleCount(),
                valid.executedScenarioCount(), valid.plannedScenarioCount() + 1, valid.findings(),
                valid.uncoveredRuleIds(), valid.assessedAt(), true), "SECURITY_ASSESSMENT_FALSE_STATUS");
        rejectedAssessment(passed, assessment(valid, valid.planHash(), valid.executionReceiptHash(), valid.status(),
                valid.confirmedCriticalRuleCount(), valid.coveredConfirmedCriticalRuleCount(),
                valid.executedScenarioCount(), valid.plannedScenarioCount(), valid.findings(),
                List.of(passed.ruleModel().rules().getFirst().ruleId()), valid.assessedAt(), true),
                "SECURITY_ASSESSMENT_FALSE_STATUS");

        SecurityAssessment partialAssessment = partial.assessment().orElseThrow();
        rejectedAssessment(partial, assessment(partialAssessment, partialAssessment.planHash(),
                partialAssessment.executionReceiptHash(), AssessmentStatus.PASSED,
                partialAssessment.confirmedCriticalRuleCount(), partialAssessment.coveredConfirmedCriticalRuleCount(),
                partialAssessment.executedScenarioCount(), partialAssessment.plannedScenarioCount(),
                partialAssessment.findings(), partialAssessment.uncoveredRuleIds(), partialAssessment.assessedAt(), true),
                "SECURITY_ASSESSMENT_FALSE_STATUS");
        rejectedAssessment(passed, assessment(valid, valid.planHash(), valid.executionReceiptHash(),
                AssessmentStatus.FAILED, valid.confirmedCriticalRuleCount(),
                valid.coveredConfirmedCriticalRuleCount(), valid.executedScenarioCount(),
                valid.plannedScenarioCount(), valid.findings(), valid.uncoveredRuleIds(), valid.assessedAt(), true),
                "SECURITY_ASSESSMENT_FALSE_STATUS");

        SecurityAssessment failedAssessment = failed.assessment().orElseThrow();
        RiskFinding finding = failedAssessment.findings().getFirst();
        RiskFinding forged = new RiskFinding(
                finding.findingId(), finding.source(), finding.certainty(), finding.severity(), finding.ruleId(),
                finding.scenarioId(), finding.sourceFindingHash(), finding.evidenceHashes(), OTHER_HASH);
        rejectedAssessment(failed, assessment(failedAssessment, failedAssessment.planHash(),
                failedAssessment.executionReceiptHash(), failedAssessment.status(),
                failedAssessment.confirmedCriticalRuleCount(), failedAssessment.coveredConfirmedCriticalRuleCount(),
                failedAssessment.executedScenarioCount(), failedAssessment.plannedScenarioCount(), List.of(forged),
                failedAssessment.uncoveredRuleIds(), failedAssessment.assessedAt(), true),
                "SECURITY_RISK_FINDING_HASH_INVALID");
    }

    @Test
    void sastFindingsRejectForeignSourceInvalidHashAndUntrustedEvidence() {
        SecurityJourneySnapshot snapshot = SecurityJourneyTestFixtures.approved(false);
        SastFinding finding = SecurityJourneyTestFixtures.sastFinding(snapshot, Severity.MEDIUM, 8_000);
        VerifiedSecurityExecutionReceipt valid = SecurityJourneyTestFixtures.receipt(
                snapshot, "", false, List.of(finding));
        assertThatCode(() -> requireReceipt(snapshot, valid)).doesNotThrowAnyException();

        rejectedSastFinding(snapshot, valid,
                finding(finding, OTHER_HASH, finding.evidence(), true));
        rejectedSastFinding(snapshot, valid,
                finding(finding, finding.sourceFileHash(), finding.evidence(), false));
        EvidenceRef evidence = finding.evidence().getFirst();
        rejectedSastFinding(snapshot, valid, finding(finding, finding.sourceFileHash(),
                List.of(evidence(evidence, OTHER_HASH, evidence.kind(), evidence.contentHash(),
                        evidence.integrity(), evidence.observedAt())), true));
    }

    private void rejectedSource(AuthoritativeSourceBundle source) {
        rejected("SECURITY_SOURCE_INTEGRITY_INVALID", () ->
                SecurityJourneyIntegrity.requireSourceBundle(SecurityJourneyTestFixtures.scope(), source));
    }

    private void requireScenarioSemantics(ApiEndpoint endpoint, AccessRule rule, SecurityScenario scenario) {
        invokeIntegrity("requireScenarioSemantics",
                new Class<?>[]{ApiEndpoint.class, AccessRule.class, SecurityScenario.class},
                endpoint, rule, scenario);
    }

    private void rejectedSemantics(ApiEndpoint endpoint, AccessRule rule, SecurityScenario scenario) {
        rejected("SECURITY_SCENARIO_SEMANTICS_INVALID",
                () -> requireScenarioSemantics(endpoint, rule, scenario));
    }

    private ApiEndpoint endpointView(ApiEndpoint base) {
        ApiEndpoint view = mock(ApiEndpoint.class);
        when(view.method()).thenReturn(base.method());
        when(view.sensitivity()).thenReturn(base.sensitivity());
        when(view.requestSchemaHash()).thenReturn(base.requestSchemaHash());
        when(view.resourceIdentifierParameters()).thenReturn(base.resourceIdentifierParameters());
        return view;
    }

    private AccessRule ruleView(AccessRule base) {
        AccessRule view = mock(AccessRule.class);
        when(view.effect()).thenReturn(base.effect());
        when(view.principal()).thenReturn(base.principal());
        when(view.resourceBoundary()).thenReturn(base.resourceBoundary());
        when(view.criticality()).thenReturn(base.criticality());
        return view;
    }

    private SecurityScenario scenarioView(SecurityScenario base) {
        SecurityScenario view = mock(SecurityScenario.class);
        when(view.kind()).thenReturn(base.kind());
        when(view.basis()).thenReturn(base.basis());
        when(view.criticality()).thenReturn(base.criticality());
        when(view.risk()).thenReturn(base.risk());
        when(view.expectedOutcome()).thenReturn(base.expectedOutcome());
        when(view.personaArtifactHash()).thenReturn(base.personaArtifactHash());
        when(view.targetResourceArtifactHash()).thenReturn(base.targetResourceArtifactHash());
        return view;
    }

    @Test
    void stageShapeExhaustivelyChecksEveryArtifactCombination() {
        for (JourneyStage stage : JourneyStage.values()) {
            for (boolean dangerous : List.of(false, true)) {
                for (int mask = 0; mask < 8; mask++) {
                    boolean hasApproval = (mask & 1) != 0;
                    boolean hasReceipt = (mask & 2) != 0;
                    boolean hasAssessment = (mask & 4) != 0;
                    SecurityJourneySnapshot snapshot = mock(SecurityJourneySnapshot.class);
                    SecurityTestPlan plan = mock(SecurityTestPlan.class);
                    when(snapshot.stage()).thenReturn(stage);
                    when(snapshot.plan()).thenReturn(plan);
                    when(plan.dangerousScenarioIds()).thenReturn(dangerous ? List.of("danger") : List.of());
                    when(snapshot.approval()).thenReturn(hasApproval
                            ? Optional.of(mock(DangerousActionApproval.class)) : Optional.empty());
                    when(snapshot.executionReceipt()).thenReturn(hasReceipt
                            ? Optional.of(mock(VerifiedSecurityExecutionReceipt.class)) : Optional.empty());
                    when(snapshot.assessment()).thenReturn(hasAssessment
                            ? Optional.of(mock(SecurityAssessment.class)) : Optional.empty());

                    boolean valid = switch (stage) {
                        case PLANNED -> !hasApproval && !hasReceipt && !hasAssessment;
                        case DANGEROUS_ACTIONS_APPROVED, DANGEROUS_ACTIONS_REJECTED ->
                                hasApproval && !hasReceipt && !hasAssessment;
                        case EXECUTED -> hasReceipt && hasAssessment && (!dangerous || hasApproval);
                    };
                    if (valid) {
                        assertThatCode(() -> invokeIntegrity("requireStageShape",
                                new Class<?>[]{SecurityJourneySnapshot.class}, snapshot))
                                .doesNotThrowAnyException();
                    } else {
                        rejected("SECURITY_STAGE_ARTIFACT_SHAPE_INVALID", () -> invokeIntegrity(
                                "requireStageShape",
                                new Class<?>[]{SecurityJourneySnapshot.class}, snapshot));
                    }
                }
            }
        }
    }

    @Test
    void statusAndFreshEvidenceHelpersExhaustEveryIndependentOutcome() {
        for (ExpectedOutcome expected : ExpectedOutcome.values()) {
            for (ObservedOutcome observed : ObservedOutcome.values()) {
                ScenarioStatus actual = invokeValue("expectedStatus",
                        new Class<?>[]{ExpectedOutcome.class, ObservedOutcome.class}, expected, observed);
                ScenarioStatus wanted;
                if (observed == ObservedOutcome.EXECUTION_ERROR || observed == ObservedOutcome.UNKNOWN) {
                    wanted = ScenarioStatus.NOT_EVALUATED;
                } else {
                    boolean matches = switch (expected) {
                        case ACCESS_DENIED -> observed == ObservedOutcome.ACCESS_DENIED;
                        case SCHEMA_REJECTED -> observed == ObservedOutcome.SCHEMA_REJECTED;
                        case SCHEMA_MATCH -> observed == ObservedOutcome.SCHEMA_MATCH;
                    };
                    wanted = matches ? ScenarioStatus.PASSED : ScenarioStatus.FAILED;
                }
                org.assertj.core.api.Assertions.assertThat(actual).isEqualTo(wanted);
            }
        }

        Instant start = SecurityJourneyTestFixtures.NOW;
        Instant end = start.plusSeconds(10);
        String scope = SecurityJourneyTestFixtures.scope().scopeHash();
        String content = SecurityJourneyTestFixtures.sha("fresh-content");
        EvidenceRef valid = SecurityJourneyTestFixtures.evidence(
                EvidenceKind.SCENARIO_RESULT, content, EvidenceIntegrity.VERIFIED, start.plusSeconds(1));
        org.assertj.core.api.Assertions.assertThat(fresh(List.of(valid), scope,
                EvidenceKind.SCENARIO_RESULT, content, start, end)).isTrue();
        org.assertj.core.api.Assertions.assertThat(fresh(List.of(), scope,
                EvidenceKind.SCENARIO_RESULT, content, start, end)).isFalse();
        org.assertj.core.api.Assertions.assertThat(fresh(List.of(evidence(valid, OTHER_HASH,
                        valid.kind(), valid.contentHash(), valid.integrity(), valid.observedAt())), scope,
                valid.kind(), content, start, end)).isFalse();
        org.assertj.core.api.Assertions.assertThat(fresh(List.of(evidence(valid, scope,
                        valid.kind(), valid.contentHash(), EvidenceIntegrity.UNVERIFIED, valid.observedAt())), scope,
                valid.kind(), content, start, end)).isFalse();
        org.assertj.core.api.Assertions.assertThat(fresh(List.of(evidence(valid, scope,
                        EvidenceKind.SAST_REPORT, valid.contentHash(), valid.integrity(), valid.observedAt())), scope,
                valid.kind(), content, start, end)).isFalse();
        org.assertj.core.api.Assertions.assertThat(fresh(List.of(evidence(valid, scope,
                        valid.kind(), OTHER_HASH, valid.integrity(), valid.observedAt())), scope,
                valid.kind(), content, start, end)).isFalse();
        org.assertj.core.api.Assertions.assertThat(fresh(List.of(evidence(valid, scope,
                        valid.kind(), valid.contentHash(), valid.integrity(), start.minusSeconds(1))), scope,
                valid.kind(), content, start, end)).isFalse();
        org.assertj.core.api.Assertions.assertThat(fresh(List.of(evidence(valid, scope,
                        valid.kind(), valid.contentHash(), valid.integrity(), end.plusSeconds(1))), scope,
                valid.kind(), content, start, end)).isFalse();
    }

    @Test
    void crossTenantScenarioSemanticsRejectEveryIndependentMismatch() {
        ApiEndpoint endpoint = crossTenantEndpoint();
        AccessRule rule = crossTenantRule();
        SecurityScenario scenario = crossTenantScenario();
        assertThatCode(() -> requireScenarioSemantics(endpoint, rule, scenario)).doesNotThrowAnyException();

        rejectedSemantics(endpoint, null, crossTenantScenario());
        rejectedSemantics(endpoint, ruleWith(rule, changed -> when(changed.effect()).thenReturn(RuleEffect.DENY)),
                crossTenantScenario());
        rejectedSemantics(endpoint, ruleWith(rule, changed ->
                when(changed.resourceBoundary()).thenReturn(ResourceBoundary.OWN_RESOURCE)), crossTenantScenario());
        ApiEndpoint noIdentifiers = mock(ApiEndpoint.class);
        HttpMethod method = endpoint.method();
        EndpointSensitivity sensitivity = endpoint.sensitivity();
        when(noIdentifiers.method()).thenReturn(method);
        when(noIdentifiers.sensitivity()).thenReturn(sensitivity);
        when(noIdentifiers.resourceIdentifierParameters()).thenReturn(List.of());
        rejectedSemantics(noIdentifiers, rule, crossTenantScenario());
        rejectedSemantics(endpoint, rule, scenarioWith(changed ->
                when(changed.expectedOutcome()).thenReturn(ExpectedOutcome.SCHEMA_MATCH)));
        rejectedSemantics(endpoint, rule, scenarioWith(changed ->
                when(changed.risk()).thenReturn(ActionRisk.SAFE_READ)));
        rejectedSemantics(endpoint, rule, scenarioWith(changed ->
                when(changed.criticality()).thenReturn(Criticality.LOW)));
    }

    private boolean fresh(List<EvidenceRef> evidence, String scopeHash, EvidenceKind kind,
                          String contentHash, Instant notBefore, Instant notAfter) {
        return invokeValue("hasFreshEvidence",
                new Class<?>[]{List.class, String.class, EvidenceKind.class, String.class,
                        Instant.class, Instant.class},
                evidence, scopeHash, kind, contentHash, notBefore, notAfter);
    }

    private ApiEndpoint crossTenantEndpoint() {
        ApiEndpoint endpoint = mock(ApiEndpoint.class);
        when(endpoint.method()).thenReturn(HttpMethod.POST);
        when(endpoint.sensitivity()).thenReturn(EndpointSensitivity.SENSITIVE);
        when(endpoint.resourceIdentifierParameters()).thenReturn(List.of("tenantId"));
        return endpoint;
    }

    private AccessRule crossTenantRule() {
        AccessRule rule = mock(AccessRule.class);
        when(rule.effect()).thenReturn(RuleEffect.ALLOW);
        when(rule.resourceBoundary()).thenReturn(ResourceBoundary.TENANT_RESOURCE);
        when(rule.criticality()).thenReturn(Criticality.CRITICAL);
        return rule;
    }

    private SecurityScenario crossTenantScenario() {
        SecurityScenario scenario = mock(SecurityScenario.class);
        when(scenario.kind()).thenReturn(ScenarioKind.CROSS_TENANT_IDOR);
        when(scenario.personaArtifactHash()).thenReturn("1".repeat(64));
        when(scenario.targetResourceArtifactHash()).thenReturn("2".repeat(64));
        when(scenario.expectedOutcome()).thenReturn(ExpectedOutcome.ACCESS_DENIED);
        when(scenario.risk()).thenReturn(ActionRisk.ATTACK_LIKE);
        when(scenario.criticality()).thenReturn(Criticality.CRITICAL);
        return scenario;
    }

    private AccessRule ruleWith(AccessRule base, java.util.function.Consumer<AccessRule> mutation) {
        RuleEffect effect = base.effect();
        ResourceBoundary boundary = base.resourceBoundary();
        Criticality criticality = base.criticality();
        AccessRule changed = mock(AccessRule.class);
        when(changed.effect()).thenReturn(effect);
        when(changed.resourceBoundary()).thenReturn(boundary);
        when(changed.criticality()).thenReturn(criticality);
        mutation.accept(changed);
        return changed;
    }

    private SecurityScenario scenarioWith(java.util.function.Consumer<SecurityScenario> mutation) {
        SecurityScenario changed = crossTenantScenario();
        mutation.accept(changed);
        return changed;
    }

    private void requireAssessment(SecurityJourneySnapshot snapshot, SecurityAssessment assessment) {
        invokeIntegrity("requireAssessment",
                new Class<?>[]{SecurityJourneySnapshot.class, SecurityAssessment.class}, snapshot, assessment);
    }

    private void rejectedAssessment(SecurityJourneySnapshot snapshot, SecurityAssessment assessment, String code) {
        rejected(code, () -> requireAssessment(snapshot, assessment));
    }

    private SecurityAssessment assessment(
            SecurityAssessment base,
            String planHash,
            String receiptHash,
            AssessmentStatus status,
            int confirmedCount,
            int coveredCount,
            int executedCount,
            int plannedCount,
            List<RiskFinding> findings,
            List<String> uncovered,
            Instant assessedAt,
            boolean validHash
    ) {
        SecurityAssessment draft = new SecurityAssessment(
                planHash, receiptHash, status, base.reasonCode(), confirmedCount, coveredCount,
                executedCount, plannedCount, findings, uncovered, assessedAt, NO_HASH);
        return new SecurityAssessment(
                planHash, receiptHash, status, base.reasonCode(), confirmedCount, coveredCount,
                executedCount, plannedCount, findings, uncovered, assessedAt,
                validHash ? SecurityJourneyHashing.assessmentHash(draft) : OTHER_HASH);
    }

    private void rejectedModel(DataScope scope, AuthoritativeSourceBundle source, AccessRuleModel model) {
        rejected("SECURITY_RULE_MODEL_BINDING_INVALID", () ->
                SecurityJourneyIntegrity.requireRuleModel(scope, source, model));
    }

    private void rejectedRule(DataScope scope, AuthoritativeSourceBundle source,
                              AccessRuleModel base, AccessRule rule) {
        List<AccessRule> rules = base.rules().stream()
                .map(existing -> existing.ruleId().equals(rule.ruleId()) ? rule : existing)
                .toList();
        AccessRuleModel changed = model(base, base.sourceBundleHash(),
                rules, List.of(), base.createdAt(), true);
        assertThatThrownBy(() -> SecurityJourneyIntegrity.requireRuleModel(scope, source, changed))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("SECURITY_RULE_");
    }

    private void rejectedGenerated(DataScope scope, AuthoritativeSourceBundle source,
                                   SecurityTestPlan plan, GeneratedTestBundle generated) {
        rejected("GENERATED_SECURITY_TEST_BUNDLE_INVALID", () ->
                SecurityJourneyIntegrity.requireGeneratedTests(scope, source, plan, generated));
    }

    private void requirePlan(SecurityTestPlan plan, AccessRuleModel model,
                             AuthoritativeSourceBundle source) {
        invokeIntegrity("requirePlan",
                new Class<?>[]{SecurityTestPlan.class, AccessRuleModel.class,
                        AuthoritativeSourceBundle.class},
                plan, model, source);
    }

    private void rejectedPlan(SecurityTestPlan plan, AccessRuleModel model,
                              AuthoritativeSourceBundle source, String code) {
        rejected(code, () -> requirePlan(plan, model, source));
    }

    private void rejectedScenario(SecurityTestPlan base, AccessRuleModel model,
                                  AuthoritativeSourceBundle source, SecurityScenario changed,
                                  String code) {
        List<SecurityScenario> scenarios = base.scenarios().stream()
                .map(existing -> existing.scenarioId().equals(changed.scenarioId())
                        ? changed : existing)
                .toList();
        rejectedPlan(plan(base, base.sourceBundleHash(), base.ruleModelHash(), scenarios,
                base.confirmedRuleIds(), base.hypothesisRuleIds(), dangerous(scenarios),
                SecurityJourneyHashing.scenarioSetHash(dangerous(scenarios)), true),
                model, source, code);
    }

    private SecurityTestPlan plan(SecurityTestPlan base, String sourceHash, String modelHash,
                                  List<SecurityScenario> scenarios, List<String> confirmed,
                                  List<String> hypotheses, List<String> dangerous,
                                  String dangerousHash, boolean validHash) {
        SecurityTestPlan draft = new SecurityTestPlan(sourceHash, modelHash, base.status(),
                base.reasonCode(), scenarios, confirmed, hypotheses, dangerous, dangerousHash,
                base.createdAt(), NO_HASH);
        return new SecurityTestPlan(sourceHash, modelHash, base.status(), base.reasonCode(),
                scenarios, confirmed, hypotheses, dangerous, dangerousHash, base.createdAt(),
                validHash ? SecurityJourneyHashing.planHash(draft) : OTHER_HASH);
    }

    private SecurityScenario scenario(SecurityScenario base, String scenarioId,
                                      String operationId, String ruleId, ScenarioKind kind,
                                      ScenarioBasis basis, Criticality criticality, ActionRisk risk,
                                      ExpectedOutcome outcome, String personaHash, String targetHash,
                                      boolean validHash) {
        SecurityScenario draft = new SecurityScenario(scenarioId, kind, basis, operationId,
                ruleId, criticality, risk, outcome, personaHash, targetHash, NO_HASH);
        return new SecurityScenario(scenarioId, kind, basis, operationId, ruleId, criticality,
                risk, outcome, personaHash, targetHash,
                validHash ? SecurityJourneyHashing.scenarioHash(draft) : OTHER_HASH);
    }

    private List<String> dangerous(List<SecurityScenario> scenarios) {
        return scenarios.stream().filter(item -> item.risk() != ActionRisk.SAFE_READ)
                .map(SecurityScenario::scenarioId).toList();
    }

    private void requireApproval(SecurityJourneySnapshot snapshot,
                                 DangerousActionApproval approval) {
        invokeIntegrity("requireApproval",
                new Class<?>[]{SecurityJourneySnapshot.class, DangerousActionApproval.class},
                snapshot, approval);
    }

    private void rejectedApproval(SecurityJourneySnapshot snapshot,
                                  DangerousActionApproval approval, String code) {
        rejected(code, () -> requireApproval(snapshot, approval));
    }

    private void requireReceipt(SecurityJourneySnapshot snapshot,
                                VerifiedSecurityExecutionReceipt receipt) {
        invokeIntegrity("requireReceipt",
                new Class<?>[]{SecurityJourneySnapshot.class,
                        VerifiedSecurityExecutionReceipt.class}, snapshot, receipt);
    }

    private void rejectedReceipt(SecurityJourneySnapshot snapshot,
                                 VerifiedSecurityExecutionReceipt receipt, String code) {
        rejected(code, () -> requireReceipt(snapshot, receipt));
    }

    private DangerousActionApproval approval(DangerousActionApproval base, String scopeHash,
                                              UUID journeyId, String plannedHash, String planHash,
                                              String environmentHash, String dangerousHash,
                                              ApprovalDecision decision, EvidenceRef evidence,
                                              Instant decidedAt, boolean validHash) {
        DangerousActionApproval draft = new DangerousActionApproval(base.approvalId(), scopeHash,
                journeyId, plannedHash, planHash, environmentHash, dangerousHash, base.actorId(),
                decision, evidence, decidedAt, NO_HASH);
        return new DangerousActionApproval(base.approvalId(), scopeHash, journeyId, plannedHash,
                planHash, environmentHash, dangerousHash, base.actorId(), decision, evidence,
                decidedAt, validHash ? SecurityJourneyHashing.approvalHash(draft) : OTHER_HASH);
    }

    private ExecutionBinding binding(ExecutionBinding base, String scopeHash, String sourceHash,
                                     String planHash, String generatedHash, String environmentHash,
                                     String approvalHash, String scenarioHash, boolean validHash) {
        ExecutionBinding draft = new ExecutionBinding(scopeHash, sourceHash, planHash,
                generatedHash, environmentHash, approvalHash, scenarioHash, NO_HASH);
        return new ExecutionBinding(scopeHash, sourceHash, planHash, generatedHash,
                environmentHash, approvalHash, scenarioHash,
                validHash ? SecurityJourneyHashing.executionBindingHash(draft) : OTHER_HASH);
    }

    private VerifiedSecurityExecutionReceipt receipt(VerifiedSecurityExecutionReceipt base,
                                                      ExecutionBinding binding,
                                                      List<String> executed,
                                                      List<ScenarioResult> results,
                                                      SastReport sast,
                                                      List<EvidenceRef> evidence,
                                                      Instant startedAt,
                                                      Instant verifiedAt,
                                                      boolean validHash) {
        VerifiedSecurityExecutionReceipt draft = new VerifiedSecurityExecutionReceipt(
                base.receiptId(), base.handle(), binding, executed, results, sast, base.outcome(),
                base.resultDigest(), evidence, startedAt, base.finishedAt(), verifiedAt, NO_HASH);
        return new VerifiedSecurityExecutionReceipt(base.receiptId(), base.handle(), binding,
                executed, results, sast, base.outcome(), base.resultDigest(), evidence, startedAt,
                base.finishedAt(), verifiedAt,
                validHash ? SecurityJourneyHashing.executionReceiptHash(draft) : OTHER_HASH);
    }

    private ScenarioResult scenarioResult(ScenarioResult base, String scenarioId,
                                          ScenarioStatus status, ObservedOutcome outcome,
                                          String responseDigest, List<EvidenceRef> evidence,
                                          boolean validHash) {
        ScenarioResult draft = new ScenarioResult(scenarioId, status, outcome, base.httpStatus(),
                responseDigest, evidence, NO_HASH);
        return new ScenarioResult(scenarioId, status, outcome, base.httpStatus(), responseDigest,
                evidence, validHash ? SecurityJourneyHashing.scenarioResultHash(draft) : OTHER_HASH);
    }

    private SastReport sastReport(SastReport base, String codeSnapshotHash,
                                  List<String> analyzedFiles, List<SastFinding> findings,
                                  List<EvidenceRef> evidence, String digest, boolean validHash) {
        SastReport draft = new SastReport(codeSnapshotHash, base.scannerId(), base.scannerVersion(),
                base.status(), analyzedFiles, findings, evidence, digest, NO_HASH);
        return new SastReport(codeSnapshotHash, base.scannerId(), base.scannerVersion(),
                base.status(), analyzedFiles, findings, evidence, digest,
                validHash ? SecurityJourneyHashing.sastReportHash(draft) : OTHER_HASH);
    }

    private SastFinding finding(SastFinding base, String sourceFileHash,
                                List<EvidenceRef> evidence, boolean validHash) {
        SastFinding draft = new SastFinding(
                base.findingId(), base.scannerRuleId(), base.severity(), base.confidenceBasisPoints(),
                sourceFileHash, base.findingArtifactHash(), evidence, NO_HASH);
        return new SastFinding(
                draft.findingId(), draft.scannerRuleId(), draft.severity(), draft.confidenceBasisPoints(),
                draft.sourceFileHash(), draft.findingArtifactHash(), draft.evidence(),
                validHash ? SecurityJourneyHashing.sastFindingHash(draft) : OTHER_HASH);
    }

    private void rejectedSastFinding(SecurityJourneySnapshot snapshot,
                                     VerifiedSecurityExecutionReceipt base,
                                     SastFinding finding) {
        SastReport source = base.sastReport();
        SastReport changedReport = sastReport(source, source.codeSnapshotHash(),
                source.analyzedFileHashes(), List.of(finding), source.evidence(),
                source.reportDigest(), true);
        VerifiedSecurityExecutionReceipt changed = receipt(base, base.binding(),
                base.executedScenarioIds(), base.scenarioResults(), changedReport, base.evidence(),
                base.startedAt(), base.verifiedAt(), true);
        rejectedReceipt(snapshot, changed, "SAST_FINDING_INTEGRITY_INVALID");
    }

    private void invokeIntegrity(String name, Class<?>[] parameterTypes, Object... arguments) {
        invokeValue(name, parameterTypes, arguments);
    }

    @SuppressWarnings("unchecked")
    private <T> T invokeValue(String name, Class<?>[] parameterTypes, Object... arguments) {
        try {
            Method method = SecurityJourneyIntegrity.class.getDeclaredMethod(name, parameterTypes);
            method.setAccessible(true);
            return (T) method.invoke(null, arguments);
        } catch (InvocationTargetException exception) {
            Throwable cause = exception.getCause();
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new AssertionError(cause);
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }

    private void rejectedSnapshot(SecurityJourneySnapshot snapshot, String code) {
        rejected(code, () -> SecurityJourneyIntegrity.requireSnapshot(snapshot));
    }

    private void rejected(String code, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOf(RuntimeException.class)
                .hasMessageContaining(code);
    }

    private AuthoritativeSourceBundle source(DataScope scope, OpenApiSnapshot openApi,
                                              CodeSnapshot code, Instant fetchedAt, boolean validHash) {
        AuthoritativeSourceBundle draft = new AuthoritativeSourceBundle(
                scope, openApi, code, fetchedAt, NO_HASH);
        return new AuthoritativeSourceBundle(scope, openApi, code, fetchedAt,
                validHash ? SecurityJourneyHashing.sourceBundleHash(draft) : OTHER_HASH);
    }

    private OpenApiSnapshot openApi(OpenApiSnapshot base, List<ApiEndpoint> endpoints,
                                    List<EvidenceRef> evidence, Instant observedAt, boolean validHash) {
        OpenApiSnapshot draft = new OpenApiSnapshot(base.specificationId(), base.version(),
                base.documentHash(), endpoints, evidence, observedAt, NO_HASH);
        return new OpenApiSnapshot(base.specificationId(), base.version(), base.documentHash(),
                endpoints, evidence, observedAt,
                validHash ? SecurityJourneyHashing.openApiSnapshotHash(draft) : OTHER_HASH);
    }

    private CodeSnapshot code(CodeSnapshot base, List<EvidenceRef> evidence,
                              Instant observedAt, boolean validHash) {
        CodeSnapshot draft = new CodeSnapshot(base.repositoryId(), base.commitHash(), base.treeHash(),
                base.files(), evidence, observedAt, NO_HASH);
        return new CodeSnapshot(base.repositoryId(), base.commitHash(), base.treeHash(), base.files(),
                evidence, observedAt,
                validHash ? SecurityJourneyHashing.codeSnapshotHash(draft) : OTHER_HASH);
    }

    private EvidenceRef evidence(EvidenceRef base, String scopeHash, EvidenceKind kind,
                                 String contentHash, EvidenceIntegrity integrity, Instant observedAt) {
        return new EvidenceRef(UUID.randomUUID(), scopeHash, kind, contentHash, integrity,
                base.source(), base.subjectId(), observedAt);
    }

    private AccessRuleModel model(AccessRuleModel base, String sourceHash, List<AccessRule> rules,
                                  List<String> unknown, Instant createdAt, boolean validHash) {
        AccessRuleModel draft = new AccessRuleModel(sourceHash, base.status(), base.reasonCode(),
                rules, unknown, createdAt, NO_HASH);
        return new AccessRuleModel(sourceHash, base.status(), base.reasonCode(), rules, unknown,
                createdAt, validHash ? SecurityJourneyHashing.ruleModelHash(draft) : OTHER_HASH);
    }

    private AccessRule rule(AccessRule base, String operationId, RuleCertainty certainty,
                            List<EvidenceRef> evidence, boolean validHash) {
        AccessRule draft = new AccessRule(base.ruleId(), operationId, base.effect(), base.principal(),
                base.resourceBoundary(), certainty, base.criticality(), evidence, NO_HASH);
        return new AccessRule(base.ruleId(), operationId, base.effect(), base.principal(),
                base.resourceBoundary(), certainty, base.criticality(), evidence,
                validHash ? SecurityJourneyHashing.ruleHash(draft) : OTHER_HASH);
    }

    private GeneratedTestBundle generated(GeneratedTestBundle base, String scopeHash,
                                          String sourceHash, String planHash,
                                          List<String> scenarios, List<EvidenceRef> evidence,
                                          Instant createdAt, boolean validHash) {
        GeneratedTestBundle draft = new GeneratedTestBundle(scopeHash, sourceHash, planHash,
                base.generatorVersion(), base.codeArtifactHash(), base.changeSetHash(), scenarios,
                evidence, createdAt, NO_HASH);
        return new GeneratedTestBundle(scopeHash, sourceHash, planHash, base.generatorVersion(),
                base.codeArtifactHash(), base.changeSetHash(), scenarios, evidence, createdAt,
                validHash ? SecurityJourneyHashing.generatedTestBundleHash(draft) : OTHER_HASH);
    }

    private SecurityJourneySnapshot snapshot(
            SecurityJourneySnapshot base, long sequence, JourneyStage stage, String previousHash,
            Optional<GeneratedTestBundle> generated, SecurityEnvironment environment,
            Optional<DangerousActionApproval> approval,
            Optional<VerifiedSecurityExecutionReceipt> receipt,
            Optional<SecurityAssessment> assessment,
            boolean validHash
    ) {
        SecurityJourneySnapshot draft = new SecurityJourneySnapshot(
                base.journeyId(), base.scope(), sequence, stage, previousHash, base.sources(),
                base.ruleModel(), base.plan(), generated, environment, approval, receipt, assessment,
                base.lastIdempotencyKey(), base.lastCommandHash(), base.createdAt(), NO_HASH);
        return new SecurityJourneySnapshot(
                base.journeyId(), base.scope(), sequence, stage, previousHash, base.sources(),
                base.ruleModel(), base.plan(), generated, environment, approval, receipt, assessment,
                base.lastIdempotencyKey(), base.lastCommandHash(), base.createdAt(),
                validHash ? SecurityJourneyHashing.snapshotHash(draft) : OTHER_HASH);
    }

    private SecurityJourneySnapshot executed(SecurityJourneySnapshot approved) {
        VerifiedSecurityExecutionReceipt receipt = SecurityJourneyTestFixtures.receipt(
                approved, "", false, List.of());
        return executed(approved, receipt);
    }

    private SecurityJourneySnapshot executed(
            SecurityJourneySnapshot approved,
            VerifiedSecurityExecutionReceipt receipt
    ) {
        SecurityAssessment assessment = new SecurityAssessmentEvaluator(
                new SecurityJourneyProperties()).evaluate(approved, receipt);
        ExecuteCommand command = new ExecuteCommand(
                approved, UUID.randomUUID(), receipt.receiptId(), "j5-execute-boundary",
                SecurityJourneyTestFixtures.NOW.plusSeconds(6));
        SecurityJourneySnapshot draft = new SecurityJourneySnapshot(
                approved.journeyId(), approved.scope(), 3, JourneyStage.EXECUTED,
                approved.snapshotHash(), approved.sources(), approved.ruleModel(), approved.plan(),
                approved.generatedTests(), approved.environment(), approved.approval(),
                Optional.of(receipt), Optional.of(assessment), command.idempotencyKey(),
                SecurityJourneyHashing.executeCommandHash(command), receipt.verifiedAt(), NO_HASH);
        return SecurityJourneyTestFixtures.withHash(draft);
    }
}
