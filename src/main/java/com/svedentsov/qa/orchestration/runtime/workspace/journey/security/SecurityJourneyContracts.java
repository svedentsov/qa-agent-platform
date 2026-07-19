package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;

/** Неизменяемые договоры J5 OpenAPI/RBAC/security. */
public final class SecurityJourneyContracts {

    private static final Pattern SHA_256 = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern COMMIT = Pattern.compile("([0-9a-f]{40}|[0-9a-f]{64})");
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:/-]{0,255}");
    private static final UUID NIL_UUID = new UUID(0L, 0L);
    public static final String NO_HASH = "0".repeat(64);

    private SecurityJourneyContracts() {
    }

    public enum JourneyStage {
        PLANNED, DANGEROUS_ACTIONS_APPROVED, DANGEROUS_ACTIONS_REJECTED, EXECUTED
    }

    public enum EvidenceIntegrity {
        VERIFIED, UNVERIFIED, UNKNOWN
    }

    public enum EvidenceKind {
        OPENAPI_SOURCE,
        CODE_SOURCE,
        CODE_RULE,
        POLICY_RULE,
        RULE_INFERENCE,
        GENERATED_TEST,
        APPROVAL,
        EXECUTION_RESULT,
        SCENARIO_RESULT,
        SAST_REPORT,
        SAST_FINDING
    }

    public enum HttpMethod {
        GET, POST, PUT, PATCH, DELETE, HEAD, OPTIONS
    }

    public enum EndpointSensitivity {
        PUBLIC, AUTHENTICATED, SENSITIVE
    }

    public enum RuleCertainty {
        CONFIRMED, HYPOTHESIS
    }

    public enum RuleEffect {
        ALLOW, DENY
    }

    public enum ResourceBoundary {
        NONE, OWN_RESOURCE, TENANT_RESOURCE, ANY_RESOURCE
    }

    public enum Criticality {
        LOW, MEDIUM, HIGH, CRITICAL
    }

    public enum ModelStatus {
        READY, NOT_EVALUATED
    }

    public enum ScenarioKind {
        CONTRACT_INVALID_REQUEST,
        CONTRACT_RESPONSE_SCHEMA,
        UNAUTHENTICATED_NEGATIVE,
        WRONG_ROLE_NEGATIVE,
        CROSS_OWNER_IDOR,
        CROSS_TENANT_IDOR
    }

    public enum ScenarioBasis {
        OPENAPI_CONTRACT, CONFIRMED_RULE, HYPOTHESIS_RULE
    }

    public enum ActionRisk {
        SAFE_READ, ATTACK_LIKE, MUTATING
    }

    public enum ExpectedOutcome {
        ACCESS_DENIED, SCHEMA_REJECTED, SCHEMA_MATCH
    }

    public enum ObservedOutcome {
        ACCESS_DENIED, ACCESS_GRANTED, SCHEMA_REJECTED, SCHEMA_MATCH, EXECUTION_ERROR, UNKNOWN
    }

    public enum PlanStatus {
        READY, NOT_EVALUATED
    }

    public enum EnvironmentClass {
        SANDBOX, NON_PRODUCTION, PRODUCTION
    }

    public enum ApprovalDecision {
        APPROVED, REJECTED
    }

    public enum ScanStatus {
        COMPLETE, FAILED, NOT_EVALUATED
    }

    public enum Severity {
        INFO, LOW, MEDIUM, HIGH, CRITICAL
    }

    public enum ScenarioStatus {
        PASSED, FAILED, NOT_EVALUATED
    }

    public enum ExecutionOutcome {
        COMPLETE, PARTIAL, FAILED
    }

    public enum FindingCertainty {
        CONFIRMED, HYPOTHESIS
    }

    public enum FindingSource {
        SCENARIO, SAST
    }

    public enum AssessmentStatus {
        PASSED, FAILED, NOT_EVALUATED
    }

    public record DataScope(String tenantId, String projectId, UUID workspaceId) {
        public DataScope {
            tenantId = token(tenantId, "tenantId", 160);
            projectId = token(projectId, "projectId", 160);
            workspaceId = uuid(workspaceId, "workspaceId");
        }

        public String scopeHash() {
            return SecurityJourneyHashing.scopeHash(this);
        }
    }

    public record EvidenceRef(
        UUID evidenceId,
        String scopeHash,
        EvidenceKind kind,
        String contentHash,
        EvidenceIntegrity integrity,
        String source,
        String subjectId,
        Instant observedAt
    ) {
        public EvidenceRef {
            evidenceId = uuid(evidenceId, "evidenceId");
            scopeHash = hash(scopeHash, "scopeHash");
            kind = Objects.requireNonNull(kind, "kind");
            contentHash = hash(contentHash, "contentHash");
            integrity = Objects.requireNonNull(integrity, "integrity");
            source = token(source, "source", 160);
            subjectId = text(subjectId, "subjectId", 512);
            observedAt = instant(observedAt, "observedAt");
        }

        public boolean verified() {
            return integrity == EvidenceIntegrity.VERIFIED;
        }
    }

    public record ApiEndpoint(
        String operationId,
        String pathTemplate,
        HttpMethod method,
        EndpointSensitivity sensitivity,
        String requestSchemaHash,
        String responseSchemaHash,
        List<String> pathParameters,
        List<String> resourceIdentifierParameters,
        String endpointHash
    ) {
        public ApiEndpoint {
            operationId = token(operationId, "operationId", 200);
            pathTemplate = apiPath(pathTemplate);
            method = Objects.requireNonNull(method, "method");
            sensitivity = Objects.requireNonNull(sensitivity, "sensitivity");
            requestSchemaHash = optionalHash(requestSchemaHash, "requestSchemaHash");
            responseSchemaHash = hash(responseSchemaHash, "responseSchemaHash");
            pathParameters = tokens(pathParameters, 128, "pathParameters");
            resourceIdentifierParameters = tokens(
                resourceIdentifierParameters, 128, "resourceIdentifierParameters"
            );
            if (!new HashSet<>(pathParameters).containsAll(resourceIdentifierParameters)) {
                throw new IllegalArgumentException("Идентификаторы ресурса должны быть параметрами пути");
            }
            endpointHash = hash(endpointHash, "endpointHash");
        }
    }

    public record OpenApiSnapshot(
        String specificationId,
        String version,
        String documentHash,
        List<ApiEndpoint> endpoints,
        List<EvidenceRef> evidence,
        Instant observedAt,
        String snapshotHash
    ) {
        public OpenApiSnapshot {
            specificationId = token(specificationId, "specificationId", 200);
            version = token(version, "version", 120);
            documentHash = hash(documentHash, "documentHash");
            endpoints = boundedUniqueList(endpoints, 20_000, ApiEndpoint::operationId, "endpoints");
            evidence = boundedUniqueList(evidence, 128, EvidenceRef::evidenceId, "OpenAPI evidence");
            observedAt = instant(observedAt, "observedAt");
            snapshotHash = hash(snapshotHash, "snapshotHash");
        }
    }

    public record CodeFile(String path, String contentHash) {
        public CodeFile {
            path = repositoryPath(path, "path");
            contentHash = hash(contentHash, "contentHash");
        }
    }

    public record CodeSnapshot(
        String repositoryId,
        String commitHash,
        String treeHash,
        List<CodeFile> files,
        List<EvidenceRef> evidence,
        Instant observedAt,
        String snapshotHash
    ) {
        public CodeSnapshot {
            repositoryId = token(repositoryId, "repositoryId", 256);
            commitHash = commit(commitHash, "commitHash");
            treeHash = hash(treeHash, "treeHash");
            files = boundedUniqueList(files, 50_000, CodeFile::path, "code files");
            evidence = boundedUniqueList(evidence, 128, EvidenceRef::evidenceId, "code evidence");
            observedAt = instant(observedAt, "observedAt");
            snapshotHash = hash(snapshotHash, "snapshotHash");
        }
    }

    /** Неизменяемый снимок, полученный из доверенных источников, но ещё проверяемый J5. */
    public record AuthoritativeSourceBundle(
        DataScope scope,
        OpenApiSnapshot openApi,
        CodeSnapshot code,
        Instant fetchedAt,
        String bundleHash
    ) {
        public AuthoritativeSourceBundle {
            scope = Objects.requireNonNull(scope, "scope");
            openApi = Objects.requireNonNull(openApi, "openApi");
            code = Objects.requireNonNull(code, "code");
            fetchedAt = instant(fetchedAt, "fetchedAt");
            bundleHash = hash(bundleHash, "bundleHash");
        }
    }

    public record AccessRule(
        String ruleId,
        String operationId,
        RuleEffect effect,
        String principal,
        ResourceBoundary resourceBoundary,
        RuleCertainty certainty,
        Criticality criticality,
        List<EvidenceRef> evidence,
        String ruleHash
    ) {
        public AccessRule {
            ruleId = token(ruleId, "ruleId", 200);
            operationId = token(operationId, "operationId", 200);
            effect = Objects.requireNonNull(effect, "effect");
            principal = token(principal, "principal", 160);
            resourceBoundary = Objects.requireNonNull(resourceBoundary, "resourceBoundary");
            certainty = Objects.requireNonNull(certainty, "certainty");
            criticality = Objects.requireNonNull(criticality, "criticality");
            evidence = boundedUniqueList(evidence, 128, EvidenceRef::evidenceId, "rule evidence");
            ruleHash = hash(ruleHash, "ruleHash");
        }
    }

    public record AccessRuleModel(
        String sourceBundleHash,
        ModelStatus status,
        String reasonCode,
        List<AccessRule> rules,
        List<String> unknownOperationIds,
        Instant createdAt,
        String modelHash
    ) {
        public AccessRuleModel {
            sourceBundleHash = hash(sourceBundleHash, "sourceBundleHash");
            status = Objects.requireNonNull(status, "status");
            reasonCode = token(reasonCode, "reasonCode", 120);
            rules = boundedUniqueList(rules, 50_000, AccessRule::ruleId, "access rules");
            unknownOperationIds = tokens(unknownOperationIds, 20_000, "unknownOperationIds");
            createdAt = instant(createdAt, "createdAt");
            modelHash = hash(modelHash, "modelHash");
            if (status == ModelStatus.READY && rules.isEmpty()) {
                throw new IllegalArgumentException("Готовая модель требует правила доступа");
            }
        }
    }

    public record SecurityScenario(
        String scenarioId,
        ScenarioKind kind,
        ScenarioBasis basis,
        String operationId,
        String ruleId,
        Criticality criticality,
        ActionRisk risk,
        ExpectedOutcome expectedOutcome,
        String personaArtifactHash,
        String targetResourceArtifactHash,
        String scenarioHash
    ) {
        public SecurityScenario {
            scenarioId = token(scenarioId, "scenarioId", 240);
            kind = Objects.requireNonNull(kind, "kind");
            basis = Objects.requireNonNull(basis, "basis");
            operationId = token(operationId, "operationId", 200);
            ruleId = optionalToken(ruleId, "ruleId", 200);
            criticality = Objects.requireNonNull(criticality, "criticality");
            risk = Objects.requireNonNull(risk, "risk");
            expectedOutcome = Objects.requireNonNull(expectedOutcome, "expectedOutcome");
            personaArtifactHash = optionalHash(personaArtifactHash, "personaArtifactHash");
            targetResourceArtifactHash = optionalHash(
                targetResourceArtifactHash, "targetResourceArtifactHash"
            );
            scenarioHash = hash(scenarioHash, "scenarioHash");
            if (basis == ScenarioBasis.OPENAPI_CONTRACT && !ruleId.isBlank()) {
                throw new IllegalArgumentException("Контрактный сценарий не привязан к правилу доступа");
            }
            if (basis != ScenarioBasis.OPENAPI_CONTRACT && ruleId.isBlank()) {
                throw new IllegalArgumentException("Сценарий авторизации требует правило");
            }
            if ((kind == ScenarioKind.CROSS_OWNER_IDOR || kind == ScenarioKind.CROSS_TENANT_IDOR)
                && (risk != ActionRisk.ATTACK_LIKE || targetResourceArtifactHash.isBlank())) {
                throw new IllegalArgumentException("IDOR-сценарий требует опасный режим и ресурс");
            }
        }
    }

    public record SecurityTestPlan(
        String sourceBundleHash,
        String ruleModelHash,
        PlanStatus status,
        String reasonCode,
        List<SecurityScenario> scenarios,
        List<String> confirmedRuleIds,
        List<String> hypothesisRuleIds,
        List<String> dangerousScenarioIds,
        String dangerousScenarioSetHash,
        Instant createdAt,
        String planHash
    ) {
        public SecurityTestPlan {
            sourceBundleHash = hash(sourceBundleHash, "sourceBundleHash");
            ruleModelHash = hash(ruleModelHash, "ruleModelHash");
            status = Objects.requireNonNull(status, "status");
            reasonCode = token(reasonCode, "reasonCode", 120);
            scenarios = boundedUniqueList(scenarios, 100_000, SecurityScenario::scenarioId, "scenarios");
            confirmedRuleIds = tokens(confirmedRuleIds, 50_000, "confirmedRuleIds");
            hypothesisRuleIds = tokens(hypothesisRuleIds, 50_000, "hypothesisRuleIds");
            dangerousScenarioIds = tokens(dangerousScenarioIds, 100_000, "dangerousScenarioIds");
            dangerousScenarioSetHash = hash(dangerousScenarioSetHash, "dangerousScenarioSetHash");
            createdAt = instant(createdAt, "createdAt");
            planHash = hash(planHash, "planHash");
            if (status == PlanStatus.READY && scenarios.isEmpty()) {
                throw new IllegalArgumentException("Готовый план требует сценарии");
            }
            if (status == PlanStatus.NOT_EVALUATED && !scenarios.isEmpty()) {
                throw new IllegalArgumentException("Неоценённый план не запускает сценарии");
            }
        }
    }

    public record GeneratedTestBundle(
        String scopeHash,
        String sourceBundleHash,
        String planHash,
        String generatorVersion,
        String codeArtifactHash,
        String changeSetHash,
        List<String> scenarioHashes,
        List<EvidenceRef> evidence,
        Instant createdAt,
        String bundleHash
    ) {
        public GeneratedTestBundle {
            scopeHash = hash(scopeHash, "scopeHash");
            sourceBundleHash = hash(sourceBundleHash, "sourceBundleHash");
            planHash = hash(planHash, "planHash");
            generatorVersion = token(generatorVersion, "generatorVersion", 120);
            codeArtifactHash = hash(codeArtifactHash, "codeArtifactHash");
            changeSetHash = hash(changeSetHash, "changeSetHash");
            scenarioHashes = hashes(scenarioHashes, 100_000, "scenarioHashes");
            evidence = boundedUniqueList(evidence, 128, EvidenceRef::evidenceId, "generated test evidence");
            createdAt = instant(createdAt, "createdAt");
            bundleHash = hash(bundleHash, "bundleHash");
        }
    }

    public record SecurityEnvironment(
        String scopeHash,
        String environmentId,
        EnvironmentClass environmentClass,
        String baseUrlHash,
        Set<ScenarioKind> allowedScenarioKinds,
        String credentialProfileHash,
        Instant expiresAt,
        String environmentHash
    ) {
        public SecurityEnvironment {
            scopeHash = hash(scopeHash, "scopeHash");
            environmentId = token(environmentId, "environmentId", 160);
            environmentClass = Objects.requireNonNull(environmentClass, "environmentClass");
            baseUrlHash = hash(baseUrlHash, "baseUrlHash");
            allowedScenarioKinds = immutableEnumSet(allowedScenarioKinds, "allowedScenarioKinds");
            credentialProfileHash = hash(credentialProfileHash, "credentialProfileHash");
            expiresAt = instant(expiresAt, "expiresAt");
            environmentHash = hash(environmentHash, "environmentHash");
        }
    }

    public record DangerousActionApproval(
        UUID approvalId,
        String scopeHash,
        UUID journeyId,
        String plannedSnapshotHash,
        String planHash,
        String environmentHash,
        String dangerousScenarioSetHash,
        String actorId,
        ApprovalDecision decision,
        EvidenceRef evidence,
        Instant decidedAt,
        String approvalHash
    ) {
        public DangerousActionApproval {
            approvalId = uuid(approvalId, "approvalId");
            scopeHash = hash(scopeHash, "scopeHash");
            journeyId = uuid(journeyId, "journeyId");
            plannedSnapshotHash = hash(plannedSnapshotHash, "plannedSnapshotHash");
            planHash = hash(planHash, "planHash");
            environmentHash = hash(environmentHash, "environmentHash");
            dangerousScenarioSetHash = hash(dangerousScenarioSetHash, "dangerousScenarioSetHash");
            actorId = token(actorId, "actorId", 160);
            decision = Objects.requireNonNull(decision, "decision");
            evidence = Objects.requireNonNull(evidence, "evidence");
            decidedAt = instant(decidedAt, "decidedAt");
            approvalHash = hash(approvalHash, "approvalHash");
        }
    }

    public record SastFinding(
        String findingId,
        String scannerRuleId,
        Severity severity,
        int confidenceBasisPoints,
        String sourceFileHash,
        String findingArtifactHash,
        List<EvidenceRef> evidence,
        String findingHash
    ) {
        public SastFinding {
            findingId = token(findingId, "findingId", 200);
            scannerRuleId = token(scannerRuleId, "scannerRuleId", 200);
            severity = Objects.requireNonNull(severity, "severity");
            confidenceBasisPoints = basisPoints(confidenceBasisPoints, "confidenceBasisPoints");
            sourceFileHash = hash(sourceFileHash, "sourceFileHash");
            findingArtifactHash = hash(findingArtifactHash, "findingArtifactHash");
            evidence = boundedUniqueList(evidence, 64, EvidenceRef::evidenceId, "SAST finding evidence");
            findingHash = hash(findingHash, "findingHash");
        }
    }

    public record SastReport(
        String codeSnapshotHash,
        String scannerId,
        String scannerVersion,
        ScanStatus status,
        List<String> analyzedFileHashes,
        List<SastFinding> findings,
        List<EvidenceRef> evidence,
        String reportDigest,
        String reportHash
    ) {
        public SastReport {
            codeSnapshotHash = hash(codeSnapshotHash, "codeSnapshotHash");
            scannerId = token(scannerId, "scannerId", 120);
            scannerVersion = token(scannerVersion, "scannerVersion", 120);
            status = Objects.requireNonNull(status, "status");
            analyzedFileHashes = hashes(analyzedFileHashes, 50_000, "analyzedFileHashes");
            findings = boundedUniqueList(findings, 20_000, SastFinding::findingId, "SAST findings");
            evidence = boundedUniqueList(evidence, 128, EvidenceRef::evidenceId, "SAST report evidence");
            reportDigest = hash(reportDigest, "reportDigest");
            reportHash = hash(reportHash, "reportHash");
        }
    }

    public record ScenarioResult(
        String scenarioId,
        ScenarioStatus status,
        ObservedOutcome observedOutcome,
        int httpStatus,
        String responseDigest,
        List<EvidenceRef> evidence,
        String resultHash
    ) {
        public ScenarioResult {
            scenarioId = token(scenarioId, "scenarioId", 240);
            status = Objects.requireNonNull(status, "status");
            observedOutcome = Objects.requireNonNull(observedOutcome, "observedOutcome");
            if (httpStatus < 0 || httpStatus > 599) {
                throw new IllegalArgumentException("httpStatus вне диапазона 0..599");
            }
            responseDigest = hash(responseDigest, "responseDigest");
            evidence = boundedUniqueList(evidence, 64, EvidenceRef::evidenceId, "scenario evidence");
            resultHash = hash(resultHash, "resultHash");
        }
    }

    public record ExecutionBinding(
        String scopeHash,
        String sourceBundleHash,
        String planHash,
        String generatedTestBundleHash,
        String environmentHash,
        String approvalHash,
        String scenarioSetHash,
        String bindingHash
    ) {
        public ExecutionBinding {
            scopeHash = hash(scopeHash, "scopeHash");
            sourceBundleHash = hash(sourceBundleHash, "sourceBundleHash");
            planHash = hash(planHash, "planHash");
            generatedTestBundleHash = hash(generatedTestBundleHash, "generatedTestBundleHash");
            environmentHash = hash(environmentHash, "environmentHash");
            approvalHash = hash(approvalHash, "approvalHash");
            scenarioSetHash = hash(scenarioSetHash, "scenarioSetHash");
            bindingHash = hash(bindingHash, "bindingHash");
        }
    }

    public record SecurityExecutionRequest(
        UUID requestId,
        String idempotencyKey,
        ExecutionBinding binding,
        List<String> orderedScenarioIds,
        Instant requestedAt
    ) {
        public SecurityExecutionRequest {
            requestId = uuid(requestId, "requestId");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 160);
            binding = Objects.requireNonNull(binding, "binding");
            orderedScenarioIds = tokens(orderedScenarioIds, 100_000, "orderedScenarioIds");
            if (orderedScenarioIds.isEmpty()) {
                throw new IllegalArgumentException("Запрос выполнения требует сценарии");
            }
            requestedAt = instant(requestedAt, "requestedAt");
        }
    }

    public record SecurityExecutionHandle(
        String provider,
        String project,
        String externalRunId,
        String requestBindingHash,
        Instant acceptedAt
    ) {
        public SecurityExecutionHandle {
            provider = token(provider, "provider", 80);
            project = token(project, "execution.project", 200);
            externalRunId = token(externalRunId, "externalRunId", 240);
            requestBindingHash = hash(requestBindingHash, "requestBindingHash");
            acceptedAt = instant(acceptedAt, "acceptedAt");
        }
    }

    /** Результат, повторно прочитанный из официального контура песочницы. */
    public record AuthoritativeSecurityExecution(
        SecurityExecutionHandle handle,
        ExecutionBinding binding,
        List<String> executedScenarioIds,
        List<ScenarioResult> scenarioResults,
        SastReport sastReport,
        ExecutionOutcome outcome,
        String resultDigest,
        List<EvidenceRef> evidence,
        Instant startedAt,
        Instant finishedAt,
        Instant fetchedAt
    ) {
        public AuthoritativeSecurityExecution {
            handle = Objects.requireNonNull(handle, "handle");
            binding = Objects.requireNonNull(binding, "binding");
            executedScenarioIds = tokens(executedScenarioIds, 100_000, "executedScenarioIds");
            scenarioResults = boundedUniqueList(
                scenarioResults, 100_000, ScenarioResult::scenarioId, "scenario results"
            );
            sastReport = Objects.requireNonNull(sastReport, "sastReport");
            outcome = Objects.requireNonNull(outcome, "outcome");
            resultDigest = hash(resultDigest, "resultDigest");
            evidence = boundedUniqueList(evidence, 128, EvidenceRef::evidenceId, "execution evidence");
            startedAt = instant(startedAt, "startedAt");
            finishedAt = instant(finishedAt, "finishedAt");
            fetchedAt = instant(fetchedAt, "fetchedAt");
            if (finishedAt.isBefore(startedAt) || fetchedAt.isBefore(finishedAt)) {
                throw new IllegalArgumentException("Нарушена временная последовательность выполнения");
            }
        }
    }

    public record VerifiedSecurityExecutionReceipt(
        UUID receiptId,
        SecurityExecutionHandle handle,
        ExecutionBinding binding,
        List<String> executedScenarioIds,
        List<ScenarioResult> scenarioResults,
        SastReport sastReport,
        ExecutionOutcome outcome,
        String resultDigest,
        List<EvidenceRef> evidence,
        Instant startedAt,
        Instant finishedAt,
        Instant verifiedAt,
        String receiptHash
    ) {
        public VerifiedSecurityExecutionReceipt {
            receiptId = uuid(receiptId, "receiptId");
            handle = Objects.requireNonNull(handle, "handle");
            binding = Objects.requireNonNull(binding, "binding");
            executedScenarioIds = tokens(executedScenarioIds, 100_000, "executedScenarioIds");
            scenarioResults = boundedUniqueList(
                scenarioResults, 100_000, ScenarioResult::scenarioId, "verified scenario results"
            );
            sastReport = Objects.requireNonNull(sastReport, "sastReport");
            outcome = Objects.requireNonNull(outcome, "outcome");
            resultDigest = hash(resultDigest, "resultDigest");
            evidence = boundedUniqueList(evidence, 128, EvidenceRef::evidenceId, "verified execution evidence");
            startedAt = instant(startedAt, "startedAt");
            finishedAt = instant(finishedAt, "finishedAt");
            verifiedAt = instant(verifiedAt, "verifiedAt");
            if (finishedAt.isBefore(startedAt) || verifiedAt.isBefore(finishedAt)) {
                throw new IllegalArgumentException("Нарушена временная последовательность квитанции");
            }
            receiptHash = hash(receiptHash, "receiptHash");
        }
    }

    public record RiskFinding(
        String findingId,
        FindingSource source,
        FindingCertainty certainty,
        Severity severity,
        String ruleId,
        String scenarioId,
        String sourceFindingHash,
        List<String> evidenceHashes,
        String findingHash
    ) {
        public RiskFinding {
            findingId = token(findingId, "findingId", 240);
            source = Objects.requireNonNull(source, "source");
            certainty = Objects.requireNonNull(certainty, "certainty");
            severity = Objects.requireNonNull(severity, "severity");
            ruleId = optionalToken(ruleId, "ruleId", 200);
            scenarioId = optionalToken(scenarioId, "scenarioId", 240);
            sourceFindingHash = hash(sourceFindingHash, "sourceFindingHash");
            evidenceHashes = hashes(evidenceHashes, 128, "evidenceHashes");
            findingHash = hash(findingHash, "findingHash");
        }
    }

    public record SecurityAssessment(
        String planHash,
        String executionReceiptHash,
        AssessmentStatus status,
        String reasonCode,
        int confirmedCriticalRuleCount,
        int coveredConfirmedCriticalRuleCount,
        int executedScenarioCount,
        int plannedScenarioCount,
        List<RiskFinding> findings,
        List<String> uncoveredRuleIds,
        Instant assessedAt,
        String assessmentHash
    ) {
        public SecurityAssessment {
            planHash = hash(planHash, "planHash");
            executionReceiptHash = hash(executionReceiptHash, "executionReceiptHash");
            status = Objects.requireNonNull(status, "status");
            reasonCode = token(reasonCode, "reasonCode", 120);
            if (confirmedCriticalRuleCount < 0 || coveredConfirmedCriticalRuleCount < 0
                || coveredConfirmedCriticalRuleCount > confirmedCriticalRuleCount
                || executedScenarioCount < 0 || plannedScenarioCount < 0
                || executedScenarioCount > plannedScenarioCount) {
                throw new IllegalArgumentException("Некорректные счётчики оценки безопасности");
            }
            findings = boundedUniqueList(findings, 50_000, RiskFinding::findingId, "risk findings");
            uncoveredRuleIds = tokens(uncoveredRuleIds, 50_000, "uncoveredRuleIds");
            assessedAt = instant(assessedAt, "assessedAt");
            assessmentHash = hash(assessmentHash, "assessmentHash");
        }
    }

    public record SecurityJourneySnapshot(
        UUID journeyId,
        DataScope scope,
        long sequence,
        JourneyStage stage,
        String previousSnapshotHash,
        AuthoritativeSourceBundle sources,
        AccessRuleModel ruleModel,
        SecurityTestPlan plan,
        Optional<GeneratedTestBundle> generatedTests,
        SecurityEnvironment environment,
        Optional<DangerousActionApproval> approval,
        Optional<VerifiedSecurityExecutionReceipt> executionReceipt,
        Optional<SecurityAssessment> assessment,
        String lastIdempotencyKey,
        String lastCommandHash,
        Instant createdAt,
        String snapshotHash
    ) {
        public SecurityJourneySnapshot {
            journeyId = uuid(journeyId, "journeyId");
            scope = Objects.requireNonNull(scope, "scope");
            if (sequence < 1) {
                throw new IllegalArgumentException("sequence должен быть положительным");
            }
            stage = Objects.requireNonNull(stage, "stage");
            previousSnapshotHash = hash(previousSnapshotHash, "previousSnapshotHash");
            sources = Objects.requireNonNull(sources, "sources");
            ruleModel = Objects.requireNonNull(ruleModel, "ruleModel");
            plan = Objects.requireNonNull(plan, "plan");
            generatedTests = safeOptional(generatedTests);
            environment = Objects.requireNonNull(environment, "environment");
            approval = safeOptional(approval);
            executionReceipt = safeOptional(executionReceipt);
            assessment = safeOptional(assessment);
            lastIdempotencyKey = token(lastIdempotencyKey, "lastIdempotencyKey", 160);
            lastCommandHash = hash(lastCommandHash, "lastCommandHash");
            createdAt = instant(createdAt, "createdAt");
            snapshotHash = hash(snapshotHash, "snapshotHash");
            if (plan.status() == PlanStatus.READY && generatedTests.isEmpty()) {
                throw new IllegalArgumentException("Готовый план требует материализованные тесты");
            }
            if (plan.status() == PlanStatus.NOT_EVALUATED && generatedTests.isPresent()) {
                throw new IllegalArgumentException("Неоценённый план не создаёт тестовый код");
            }
        }
    }

    public record SourceRequest(
        DataScope scope,
        String specificationId,
        String expectedSpecificationVersion,
        String expectedOpenApiDocumentHash,
        String repositoryId,
        String expectedCommitHash,
        String expectedTreeHash,
        Instant requestedAt
    ) {
        public SourceRequest {
            scope = Objects.requireNonNull(scope, "scope");
            specificationId = token(specificationId, "specificationId", 200);
            expectedSpecificationVersion = token(
                expectedSpecificationVersion, "expectedSpecificationVersion", 120
            );
            expectedOpenApiDocumentHash = hash(
                expectedOpenApiDocumentHash, "expectedOpenApiDocumentHash"
            );
            repositoryId = token(repositoryId, "repositoryId", 256);
            expectedCommitHash = commit(expectedCommitHash, "expectedCommitHash");
            expectedTreeHash = hash(expectedTreeHash, "expectedTreeHash");
            requestedAt = instant(requestedAt, "requestedAt");
        }
    }

    public record PrepareCommand(
        UUID journeyId,
        SourceRequest sourceRequest,
        SecurityEnvironment environment,
        String idempotencyKey,
        Instant requestedAt
    ) {
        public PrepareCommand {
            journeyId = uuid(journeyId, "journeyId");
            sourceRequest = Objects.requireNonNull(sourceRequest, "sourceRequest");
            environment = Objects.requireNonNull(environment, "environment");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 160);
            requestedAt = instant(requestedAt, "requestedAt");
        }
    }

    public record ApproveDangerousActionsCommand(
        SecurityJourneySnapshot snapshot,
        UUID approvalId,
        String actorId,
        ApprovalDecision decision,
        EvidenceRef approvalEvidence,
        String idempotencyKey,
        Instant requestedAt
    ) {
        public ApproveDangerousActionsCommand {
            snapshot = Objects.requireNonNull(snapshot, "snapshot");
            approvalId = uuid(approvalId, "approvalId");
            actorId = token(actorId, "actorId", 160);
            decision = Objects.requireNonNull(decision, "decision");
            approvalEvidence = Objects.requireNonNull(approvalEvidence, "approvalEvidence");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 160);
            requestedAt = instant(requestedAt, "requestedAt");
        }
    }

    public record ExecuteCommand(
        SecurityJourneySnapshot snapshot,
        UUID requestId,
        UUID receiptId,
        String idempotencyKey,
        Instant requestedAt
    ) {
        public ExecuteCommand {
            snapshot = Objects.requireNonNull(snapshot, "snapshot");
            requestId = uuid(requestId, "requestId");
            receiptId = uuid(receiptId, "receiptId");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 160);
            requestedAt = instant(requestedAt, "requestedAt");
        }
    }

    static String hash(String value, String field) {
        String normalized = text(value, field, 64).toLowerCase(Locale.ROOT);
        if (!SHA_256.matcher(normalized).matches()) {
            throw new IllegalArgumentException(field + " должен быть SHA-256");
        }
        return normalized;
    }

    static String optionalHash(String value, String field) {
        return value == null || value.isBlank() ? "" : hash(value, field);
    }

    static String commit(String value, String field) {
        String normalized = text(value, field, 64).toLowerCase(Locale.ROOT);
        if (!COMMIT.matcher(normalized).matches()) {
            throw new IllegalArgumentException(field + " должен быть SHA-1/SHA-256 коммита");
        }
        return normalized;
    }

    static String token(String value, String field, int maximum) {
        String normalized = text(value, field, maximum);
        if (!TOKEN.matcher(normalized).matches()) {
            throw new IllegalArgumentException(field + " содержит неподдерживаемые символы");
        }
        return normalized;
    }

    static String optionalToken(String value, String field, int maximum) {
        return value == null || value.isBlank() ? "" : token(value, field, maximum);
    }

    static String text(String value, String field, int maximum) {
        String normalized = Objects.requireNonNull(value, field).trim();
        if (normalized.isBlank() || normalized.length() > maximum || normalized.indexOf('\0') >= 0) {
            throw new IllegalArgumentException(field + " должен содержать 1.." + maximum + " символов");
        }
        return normalized;
    }

    static UUID uuid(UUID value, String field) {
        UUID result = Objects.requireNonNull(value, field);
        if (NIL_UUID.equals(result)) {
            throw new IllegalArgumentException(field + " не может быть нулевым UUID");
        }
        return result;
    }

    static Instant instant(Instant value, String field) {
        return Objects.requireNonNull(value, field);
    }

    static int basisPoints(int value, String field) {
        if (value < 0 || value > 10_000) {
            throw new IllegalArgumentException(field + " должен находиться в диапазоне 0..10000");
        }
        return value;
    }

    static String apiPath(String value) {
        String path = text(value, "pathTemplate", 1_024);
        if (!path.startsWith("/") || path.contains("..") || path.contains("://") || path.contains("//")) {
            throw new IllegalArgumentException("OpenAPI path должен быть безопасным относительным шаблоном");
        }
        return path;
    }

    static String repositoryPath(String value, String field) {
        String path = text(value, field, 1_024).replace('\\', '/');
        if (path.startsWith("/") || path.contains(":") || path.contains("//")) {
            throw new IllegalArgumentException(field + " должен быть относительным путём репозитория");
        }
        for (String segment : path.split("/")) {
            if (segment.isBlank() || segment.equals(".") || segment.equals("..")) {
                throw new IllegalArgumentException(field + " содержит небезопасный сегмент");
            }
        }
        return path;
    }

    static List<String> tokens(List<String> values, int maximum, String field) {
        List<String> source = List.copyOf(values == null ? List.of() : values);
        if (source.size() > maximum) {
            throw new IllegalArgumentException(field + " превышает предел " + maximum);
        }
        List<String> result = source.stream().map(value -> token(value, field, 256)).toList();
        requireUnique(result, field);
        return result;
    }

    static List<String> hashes(List<String> values, int maximum, String field) {
        List<String> source = List.copyOf(values == null ? List.of() : values);
        if (source.size() > maximum) {
            throw new IllegalArgumentException(field + " превышает предел " + maximum);
        }
        List<String> result = source.stream().map(value -> hash(value, field)).toList();
        requireUnique(result, field);
        return result;
    }

    static <E extends Enum<E>> Set<E> immutableEnumSet(Set<E> values, String field) {
        Set<E> result = Set.copyOf(values == null ? Set.of() : values);
        if (result.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(field + " содержит null");
        }
        return result;
    }

    static <T, K> List<T> boundedUniqueList(
        List<T> values,
        int maximum,
        Function<T, K> key,
        String field
    ) {
        List<T> result = List.copyOf(values == null ? List.of() : values);
        if (result.size() > maximum || result.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(field + " отсутствует или превышает предел " + maximum);
        }
        Set<K> keys = new HashSet<>();
        if (result.stream().map(key).anyMatch(value -> value == null || !keys.add(value))) {
            throw new IllegalArgumentException(field + " содержит дубликаты или пустые ключи");
        }
        return result;
    }

    static <T> Optional<T> safeOptional(Optional<T> value) {
        return value == null ? Optional.empty() : value;
    }

    private static <T> void requireUnique(List<T> values, String field) {
        if (new HashSet<>(values).size() != values.size()) {
            throw new IllegalArgumentException(field + " содержит дубликаты");
        }
    }
}
