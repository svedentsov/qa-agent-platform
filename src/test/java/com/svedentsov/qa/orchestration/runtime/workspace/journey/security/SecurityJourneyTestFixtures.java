package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.*;

final class SecurityJourneyTestFixtures {

    static final Instant NOW = Instant.parse("2026-07-11T10:00:00Z");
    static final UUID JOURNEY_ID = UUID.fromString("41500000-0000-0000-0000-000000000001");
    static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();

    private SecurityJourneyTestFixtures() {
    }

    static DataScope scope() {
        return new DataScope(
            "tenant-a",
            "project-a",
            UUID.fromString("41500000-0000-0000-0000-000000000002")
        );
    }

    static String sha(String value) {
        return SecurityJourneyHashing.derivedHash("fixture", List.of(value));
    }

    static EvidenceRef evidence(
        EvidenceKind kind,
        String contentHash,
        EvidenceIntegrity integrity,
        Instant observedAt
    ) {
        return new EvidenceRef(
            UUID.nameUUIDFromBytes((kind + ":" + contentHash + ":" + observedAt).getBytes()),
            scope().scopeHash(), kind, contentHash, integrity, "fixture-authority",
            kind.name().toLowerCase(), observedAt
        );
    }

    static ApiEndpoint endpoint(
        String operationId,
        String path,
        HttpMethod method,
        EndpointSensitivity sensitivity,
        boolean requestSchema,
        List<String> identifiers
    ) {
        ApiEndpoint draft = new ApiEndpoint(
            operationId, path, method, sensitivity,
            requestSchema ? sha(operationId + ":request") : "",
            sha(operationId + ":response"), identifiers, identifiers, NO_HASH
        );
        return new ApiEndpoint(
            draft.operationId(), draft.pathTemplate(), draft.method(), draft.sensitivity(),
            draft.requestSchemaHash(), draft.responseSchemaHash(), draft.pathParameters(),
            draft.resourceIdentifierParameters(), SecurityJourneyHashing.endpointHash(draft)
        );
    }

    static AuthoritativeSourceBundle sources() {
        String documentHash = sha("openapi-document");
        OpenApiSnapshot openApiDraft = new OpenApiSnapshot(
            "orders-api", "2026.07.11", documentHash,
            List.of(
                endpoint("getOrder", "/orders/{orderId}", HttpMethod.GET,
                    EndpointSensitivity.SENSITIVE, false, List.of("orderId")),
                endpoint("createOrder", "/orders", HttpMethod.POST,
                    EndpointSensitivity.AUTHENTICATED, true, List.of())
            ),
            List.of(evidence(EvidenceKind.OPENAPI_SOURCE, documentHash,
                EvidenceIntegrity.VERIFIED, NOW)),
            NOW, NO_HASH
        );
        OpenApiSnapshot openApi = new OpenApiSnapshot(
            openApiDraft.specificationId(), openApiDraft.version(), openApiDraft.documentHash(),
            openApiDraft.endpoints(), openApiDraft.evidence(), openApiDraft.observedAt(),
            SecurityJourneyHashing.openApiSnapshotHash(openApiDraft)
        );

        String treeHash = sha("code-tree");
        CodeSnapshot codeDraft = new CodeSnapshot(
            "orders-repository", "a".repeat(40), treeHash,
            List.of(
                new CodeFile("src/main/java/example/OrderController.java", sha("controller")),
                new CodeFile("src/main/java/example/SecurityConfig.java", sha("security-config"))
            ),
            List.of(evidence(EvidenceKind.CODE_SOURCE, treeHash,
                EvidenceIntegrity.VERIFIED, NOW)),
            NOW, NO_HASH
        );
        CodeSnapshot code = new CodeSnapshot(
            codeDraft.repositoryId(), codeDraft.commitHash(), codeDraft.treeHash(),
            codeDraft.files(), codeDraft.evidence(), codeDraft.observedAt(),
            SecurityJourneyHashing.codeSnapshotHash(codeDraft)
        );
        AuthoritativeSourceBundle draft = new AuthoritativeSourceBundle(
            scope(), openApi, code, NOW.plusSeconds(1), NO_HASH
        );
        return new AuthoritativeSourceBundle(
            draft.scope(), draft.openApi(), draft.code(), draft.fetchedAt(),
            SecurityJourneyHashing.sourceBundleHash(draft)
        );
    }

    static SourceRequest sourceRequest() {
        AuthoritativeSourceBundle source = sources();
        return new SourceRequest(
            scope(), source.openApi().specificationId(), source.openApi().version(),
            source.openApi().documentHash(), source.code().repositoryId(),
            source.code().commitHash(), source.code().treeHash(), NOW
        );
    }

    static AccessRuleModel ruleModel(boolean includeHypothesis) {
        AuthoritativeSourceBundle source = sources();
        List<AccessRule> rules = new ArrayList<>();
        rules.add(rule(
            "orders-own-resource", "getOrder", RuleCertainty.CONFIRMED,
            Criticality.CRITICAL, ResourceBoundary.OWN_RESOURCE,
            evidence(EvidenceKind.CODE_RULE, source.code().files().get(1).contentHash(),
                EvidenceIntegrity.VERIFIED, NOW.plusSeconds(2))
        ));
        if (includeHypothesis) {
            rules.add(rule(
                "orders-create-role", "createOrder", RuleCertainty.HYPOTHESIS,
                Criticality.HIGH, ResourceBoundary.NONE,
                evidence(EvidenceKind.RULE_INFERENCE, sha("create-order-inference"),
                    EvidenceIntegrity.UNVERIFIED, NOW.plusSeconds(2))
            ));
        }
        AccessRuleModel draft = new AccessRuleModel(
            source.bundleHash(), ModelStatus.READY, "READY", rules, List.of(),
            NOW.plusSeconds(3), NO_HASH
        );
        return new AccessRuleModel(
            draft.sourceBundleHash(), draft.status(), draft.reasonCode(), draft.rules(),
            draft.unknownOperationIds(), draft.createdAt(),
            SecurityJourneyHashing.ruleModelHash(draft)
        );
    }

    static AccessRule rule(
        String ruleId,
        String operationId,
        RuleCertainty certainty,
        Criticality criticality,
        ResourceBoundary boundary,
        EvidenceRef evidence
    ) {
        AccessRule draft = new AccessRule(
            ruleId, operationId, RuleEffect.ALLOW, "ROLE_USER", boundary,
            certainty, criticality, List.of(evidence), NO_HASH
        );
        return new AccessRule(
            draft.ruleId(), draft.operationId(), draft.effect(), draft.principal(),
            draft.resourceBoundary(), draft.certainty(), draft.criticality(), draft.evidence(),
            SecurityJourneyHashing.ruleHash(draft)
        );
    }

    static SecurityTestPlan plan(boolean includeHypothesis) {
        return new SecurityScenarioGenerator(new SecurityJourneyProperties())
            .generate(sources(), ruleModel(includeHypothesis));
    }

    static SecurityEnvironment environment() {
        SecurityEnvironment draft = new SecurityEnvironment(
            scope().scopeHash(), "orders-security-sandbox", EnvironmentClass.SANDBOX,
            sha("https://orders.sandbox"), EnumSet.allOf(ScenarioKind.class),
            sha("sandbox-credentials"), NOW.plusSeconds(3_600), NO_HASH
        );
        return new SecurityEnvironment(
            draft.scopeHash(), draft.environmentId(), draft.environmentClass(),
            draft.baseUrlHash(), draft.allowedScenarioKinds(), draft.credentialProfileHash(),
            draft.expiresAt(), SecurityJourneyHashing.environmentHash(draft)
        );
    }

    static GeneratedTestBundle generated(SecurityTestPlan plan) {
        String codeHash = sha("generated-tests:" + plan.planHash());
        GeneratedTestBundle draft = new GeneratedTestBundle(
            scope().scopeHash(), sources().bundleHash(), plan.planHash(), "fixture-generator-1",
            codeHash, sha("change-set:" + plan.planHash()),
            plan.scenarios().stream().map(SecurityScenario::scenarioHash).sorted().toList(),
            List.of(evidence(EvidenceKind.GENERATED_TEST, codeHash,
                EvidenceIntegrity.VERIFIED, NOW.plusSeconds(4))),
            NOW.plusSeconds(4), NO_HASH
        );
        return new GeneratedTestBundle(
            draft.scopeHash(), draft.sourceBundleHash(), draft.planHash(), draft.generatorVersion(),
            draft.codeArtifactHash(), draft.changeSetHash(), draft.scenarioHashes(), draft.evidence(),
            draft.createdAt(), SecurityJourneyHashing.generatedTestBundleHash(draft)
        );
    }

    static PrepareCommand prepareCommand() {
        return new PrepareCommand(
            JOURNEY_ID, sourceRequest(), environment(), "j5-prepare-1", NOW.plusSeconds(1)
        );
    }

    static SecurityJourneySnapshot planned(boolean includeHypothesis) {
        AuthoritativeSourceBundle source = sources();
        AccessRuleModel model = ruleModel(includeHypothesis);
        SecurityTestPlan plan = new SecurityScenarioGenerator(new SecurityJourneyProperties())
            .generate(source, model);
        GeneratedTestBundle generated = generated(plan);
        PrepareCommand command = prepareCommand();
        SecurityJourneySnapshot draft = new SecurityJourneySnapshot(
            JOURNEY_ID, scope(), 1, JourneyStage.PLANNED, NO_HASH, source, model, plan,
            Optional.of(generated), environment(), Optional.empty(), Optional.empty(), Optional.empty(),
            command.idempotencyKey(), SecurityJourneyHashing.prepareCommandHash(command),
            generated.createdAt(), NO_HASH
        );
        return withHash(draft);
    }

    static EvidenceRef approvalEvidence(SecurityJourneySnapshot planned) {
        return evidence(
            EvidenceKind.APPROVAL, planned.plan().dangerousScenarioSetHash(),
            EvidenceIntegrity.VERIFIED, NOW.plusSeconds(5)
        );
    }

    static ApproveDangerousActionsCommand approvalCommand(SecurityJourneySnapshot planned) {
        return new ApproveDangerousActionsCommand(
            planned, UUID.fromString("41500000-0000-0000-0000-000000000003"),
            "security-reviewer", ApprovalDecision.APPROVED, approvalEvidence(planned),
            "j5-approve-1", NOW.plusSeconds(5)
        );
    }

    static SecurityJourneySnapshot approved(boolean includeHypothesis) {
        SecurityJourneySnapshot planned = planned(includeHypothesis);
        ApproveDangerousActionsCommand command = approvalCommand(planned);
        DangerousActionApproval approvalDraft = new DangerousActionApproval(
            command.approvalId(), scope().scopeHash(), JOURNEY_ID, planned.snapshotHash(),
            planned.plan().planHash(), planned.environment().environmentHash(),
            planned.plan().dangerousScenarioSetHash(), command.actorId(), command.decision(),
            command.approvalEvidence(), command.requestedAt(), NO_HASH
        );
        DangerousActionApproval approval = new DangerousActionApproval(
            approvalDraft.approvalId(), approvalDraft.scopeHash(), approvalDraft.journeyId(),
            approvalDraft.plannedSnapshotHash(), approvalDraft.planHash(),
            approvalDraft.environmentHash(), approvalDraft.dangerousScenarioSetHash(),
            approvalDraft.actorId(), approvalDraft.decision(), approvalDraft.evidence(),
            approvalDraft.decidedAt(), SecurityJourneyHashing.approvalHash(approvalDraft)
        );
        SecurityJourneySnapshot draft = new SecurityJourneySnapshot(
            JOURNEY_ID, scope(), 2, JourneyStage.DANGEROUS_ACTIONS_APPROVED,
            planned.snapshotHash(), planned.sources(), planned.ruleModel(), planned.plan(),
            planned.generatedTests(), planned.environment(), Optional.of(approval),
            Optional.empty(), Optional.empty(), command.idempotencyKey(),
            SecurityJourneyHashing.approveCommandHash(command), command.requestedAt(), NO_HASH
        );
        return withHash(draft);
    }

    static SecurityExecutionRequest executionRequest(SecurityJourneySnapshot snapshot) {
        return new SecurityExecutionReceiptVerifier().request(
            snapshot,
            UUID.fromString("41500000-0000-0000-0000-000000000004"),
            "j5-execute-1",
            NOW.plusSeconds(6)
        );
    }

    static SecurityExecutionHandle handle(SecurityExecutionRequest request) {
        return new SecurityExecutionHandle(
            "verified-sandbox", "orders", "run-415",
            request.binding().bindingHash(), NOW.plusSeconds(7)
        );
    }

    static AuthoritativeSecurityExecution authoritative(
        SecurityJourneySnapshot snapshot,
        SecurityExecutionRequest request,
        SecurityExecutionHandle handle,
        String failedScenarioId,
        boolean partial,
        List<SastFinding> sastFindings
    ) {
        List<SecurityScenario> selected = partial
            ? snapshot.plan().scenarios().subList(0, snapshot.plan().scenarios().size() - 1)
            : snapshot.plan().scenarios();
        List<String> executed = selected.stream().map(SecurityScenario::scenarioId).sorted().toList();
        List<ScenarioResult> results = selected.stream()
            .map(scenario -> scenarioResult(scenario, scenario.scenarioId().equals(failedScenarioId)))
            .toList();
        SastReport sast = sastReport(snapshot, sastFindings, !partial);
        String digest = sha("official-result:" + request.binding().bindingHash() + ":" + partial);
        return new AuthoritativeSecurityExecution(
            handle, request.binding(), executed, results, sast,
            partial ? ExecutionOutcome.PARTIAL : ExecutionOutcome.COMPLETE,
            digest,
            List.of(evidence(EvidenceKind.EXECUTION_RESULT, digest,
                EvidenceIntegrity.VERIFIED, NOW.plusSeconds(10))),
            NOW.plusSeconds(8), NOW.plusSeconds(10), NOW.plusSeconds(11)
        );
    }

    static ScenarioResult scenarioResult(SecurityScenario scenario, boolean failed) {
        ObservedOutcome observed = failed
            ? ObservedOutcome.ACCESS_GRANTED
            : switch (scenario.expectedOutcome()) {
                case ACCESS_DENIED -> ObservedOutcome.ACCESS_DENIED;
                case SCHEMA_REJECTED -> ObservedOutcome.SCHEMA_REJECTED;
                case SCHEMA_MATCH -> ObservedOutcome.SCHEMA_MATCH;
            };
        ScenarioStatus status = failed ? ScenarioStatus.FAILED : ScenarioStatus.PASSED;
        String response = sha("scenario-response:" + scenario.scenarioId() + ":" + observed);
        ScenarioResult draft = new ScenarioResult(
            scenario.scenarioId(), status, observed,
            observed == ObservedOutcome.ACCESS_DENIED ? 403 : 200,
            response,
            List.of(evidence(EvidenceKind.SCENARIO_RESULT, response,
                EvidenceIntegrity.VERIFIED, NOW.plusSeconds(9))),
            NO_HASH
        );
        return new ScenarioResult(
            draft.scenarioId(), draft.status(), draft.observedOutcome(), draft.httpStatus(),
            draft.responseDigest(), draft.evidence(), SecurityJourneyHashing.scenarioResultHash(draft)
        );
    }

    static SastFinding sastFinding(
        SecurityJourneySnapshot snapshot,
        Severity severity,
        int confidence
    ) {
        String artifact = sha("sast-finding-artifact:" + severity + ":" + confidence);
        SastFinding draft = new SastFinding(
            "sast-order-auth", "java-authz-001", severity, confidence,
            snapshot.sources().code().files().getFirst().contentHash(), artifact,
            List.of(evidence(EvidenceKind.SAST_FINDING, artifact,
                EvidenceIntegrity.VERIFIED, NOW.plusSeconds(9))),
            NO_HASH
        );
        return new SastFinding(
            draft.findingId(), draft.scannerRuleId(), draft.severity(),
            draft.confidenceBasisPoints(), draft.sourceFileHash(), draft.findingArtifactHash(),
            draft.evidence(), SecurityJourneyHashing.sastFindingHash(draft)
        );
    }

    static SastReport sastReport(
        SecurityJourneySnapshot snapshot,
        List<SastFinding> findings,
        boolean complete
    ) {
        String digest = sha("sast-report:" + complete + ":" + findings.size());
        List<String> files = snapshot.sources().code().files().stream()
            .map(CodeFile::contentHash).sorted().toList();
        if (!complete) {
            files = files.subList(0, files.size() - 1);
        }
        SastReport draft = new SastReport(
            snapshot.sources().code().snapshotHash(), "semgrep", "1.0",
            complete ? ScanStatus.COMPLETE : ScanStatus.NOT_EVALUATED,
            files, findings,
            List.of(evidence(EvidenceKind.SAST_REPORT, digest,
                EvidenceIntegrity.VERIFIED, NOW.plusSeconds(9))),
            digest, NO_HASH
        );
        return new SastReport(
            draft.codeSnapshotHash(), draft.scannerId(), draft.scannerVersion(), draft.status(),
            draft.analyzedFileHashes(), draft.findings(), draft.evidence(), draft.reportDigest(),
            SecurityJourneyHashing.sastReportHash(draft)
        );
    }

    static VerifiedSecurityExecutionReceipt receipt(
        SecurityJourneySnapshot snapshot,
        String failedScenarioId,
        boolean partial,
        List<SastFinding> sastFindings
    ) {
        SecurityExecutionReceiptVerifier verifier = new SecurityExecutionReceiptVerifier();
        SecurityExecutionRequest request = executionRequest(snapshot);
        SecurityExecutionHandle handle = handle(request);
        return verifier.verify(
            UUID.fromString("41500000-0000-0000-0000-000000000005"),
            snapshot, request, handle,
            authoritative(snapshot, request, handle, failedScenarioId, partial, sastFindings)
        );
    }

    static SecurityJourneySnapshot withHash(SecurityJourneySnapshot draft) {
        return new SecurityJourneySnapshot(
            draft.journeyId(), draft.scope(), draft.sequence(), draft.stage(),
            draft.previousSnapshotHash(), draft.sources(), draft.ruleModel(), draft.plan(),
            draft.generatedTests(), draft.environment(), draft.approval(), draft.executionReceipt(),
            draft.assessment(), draft.lastIdempotencyKey(), draft.lastCommandHash(), draft.createdAt(),
            SecurityJourneyHashing.snapshotHash(draft)
        );
    }

    static final class InMemoryRepository implements SecurityJourneyRepository {
        private final Map<String, SecurityJourneySnapshot> values = new LinkedHashMap<>();

        @Override
        public Mono<SecurityJourneySnapshot> append(SecurityJourneySnapshot snapshot) {
            SecurityJourneySnapshot existing = values.putIfAbsent(snapshot.lastIdempotencyKey(), snapshot);
            if (existing != null && !existing.equals(snapshot)) {
                return Mono.error(new IllegalStateException("J5_IDEMPOTENCY_CONFLICT"));
            }
            return Mono.just(existing == null ? snapshot : existing);
        }
    }
}
