package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;

public final class QaAssistantContracts {

    public static final String NO_HASH = "0".repeat(64);
    private static final Pattern SHA_256 = Pattern.compile("^[0-9a-f]{64}$");
    private static final Pattern TOKEN = Pattern.compile("^[\\p{L}\\p{N}._:/-]+$");

    private QaAssistantContracts() {
    }

    public enum QaIntent {
        J1_REQUIREMENTS_TO_TESTS,
        J2_CHANGE_TO_REGRESSION,
        J3_FAILURE_TO_DEFECT,
        J4_EXPLORATORY_UI,
        J5_API_ACCESS_SECURITY,
        J6_SAFE_TEST_DATA,
        J7_RELEASE_READINESS
    }

    public enum SessionState {
        PLANNING,
        AWAITING_CLARIFICATION,
        READY_TO_RUN,
        RUNNING,
        FINISHED
    }

    public enum JournalEventType {
        SESSION_CREATED,
        PLAN_SHOWN,
        CLARIFICATION_ANSWERED,
        RUN_STARTED,
        RUN_SYNCHRONIZED
    }

    public enum PlanStatus {
        NEEDS_CLARIFICATION,
        READY
    }

    public enum ActionRisk {
        READ_ONLY,
        CONTROLLED_CHANGE,
        DANGEROUS
    }

    public enum ContextKind {
        REQUIREMENT_SNAPSHOT,
        CHANGE_SET,
        TEST_RUN_RECEIPT,
        EXPLORATION_CHARTER,
        OPENAPI_SNAPSHOT,
        CODE_SNAPSHOT,
        ACCESS_POLICY,
        DATA_SCHEMA,
        PRIVACY_POLICY,
        RELEASE_CANDIDATE,
        QUALITY_EVIDENCE,
        ALLOWED_ENVIRONMENT
    }

    public enum StepEffect {
        READ_ONLY,
        CREATES_ARTIFACT,
        EXTERNAL_CHANGE,
        ATTACK_LIKE
    }

    public enum EvidenceIntegrity {
        VERIFIED,
        UNVERIFIED,
        UNKNOWN
    }

    public enum EvidenceKind {
        CONTEXT,
        APPROVAL,
        RUN_ACCEPTED,
        RUN_EVENT,
        RUN_RESULT
    }

    public enum RunStatus {
        RUNNING,
        FINISHED
    }

    public enum RunOutcome {
        PASSED,
        FAILED,
        NOT_EVALUATED
    }

    public enum ProgressStatus {
        STARTED,
        COMPLETED,
        FAILED,
        NOT_EVALUATED
    }

    public record AssistantScope(
        String tenantId,
        UUID projectId,
        UUID sessionId,
        UUID workspaceId
    ) {
        public AssistantScope {
            tenantId = token(tenantId, "tenantId", 120);
            projectId = uuid(projectId, "projectId");
            sessionId = uuid(sessionId, "sessionId");
            workspaceId = uuid(workspaceId, "workspaceId");
        }

        public String scopeHash() {
            return QaAssistantHashing.scopeHash(this);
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

    public record ContextClaim(
        ContextKind kind,
        String artifactRef,
        String evidenceReceiptRef,
        int schemaVersion
    ) {
        public ContextClaim {
            kind = Objects.requireNonNull(kind, "kind");
            artifactRef = text(artifactRef, "artifactRef", 1_024);
            evidenceReceiptRef = text(evidenceReceiptRef, "evidenceReceiptRef", 1_024);
            if (schemaVersion < 1) {
                throw new IllegalArgumentException("schemaVersion must be positive");
            }
        }

        public ContextClaim(
            ContextKind kind,
            String artifactRef,
            String evidenceReceiptRef
        ) {
            this(kind, artifactRef, evidenceReceiptRef, 1);
        }
    }

    public record VerifiedContext(
        ContextKind kind,
        String artifactRef,
        String artifactType,
        int schemaVersion,
        String artifactHash,
        EvidenceRef evidence
    ) {
        public VerifiedContext {
            kind = Objects.requireNonNull(kind, "kind");
            artifactRef = text(artifactRef, "artifactRef", 1_024);
            artifactType = token(artifactType, "artifactType", 160);
            if (schemaVersion < 1) {
                throw new IllegalArgumentException("schemaVersion must be positive");
            }
            artifactHash = hash(artifactHash, "artifactHash");
            evidence = Objects.requireNonNull(evidence, "evidence");
        }

        public VerifiedContext(
            ContextKind kind,
            String artifactRef,
            String artifactHash,
            EvidenceRef evidence
        ) {
            this(kind, artifactRef, "qa.context." + kind.name().toLowerCase(Locale.ROOT)
                .replace('_', '-'), 1, artifactHash, evidence);
        }
    }

    public record ClarificationQuestion(
        String questionId,
        ContextKind contextKind,
        String prompt,
        boolean blocksExecution
    ) {
        public ClarificationQuestion {
            questionId = token(questionId, "questionId", 200);
            contextKind = Objects.requireNonNull(contextKind, "contextKind");
            prompt = text(prompt, "prompt", 1_000);
            if (!blocksExecution) {
                throw new IllegalArgumentException("Уточнение J8 обязано блокировать запуск");
            }
        }
    }

    public record ClarificationAnswer(
        String questionId,
        String answer
    ) {
        public ClarificationAnswer {
            questionId = token(questionId, "questionId", 200);
            answer = text(answer, "answer", 4_000);
        }
    }

    public record AnswerDigest(
        String questionId,
        String answerHash
    ) {
        public AnswerDigest {
            questionId = token(questionId, "questionId", 200);
            answerHash = hash(answerHash, "answerHash");
        }
    }

    public record PlanStep(
        String stepCode,
        String title,
        String description,
        StepEffect effect,
        boolean requiresApproval,
        List<ContextKind> requiredContext,
        String stepHash
    ) {
        public PlanStep {
            stepCode = token(stepCode, "stepCode", 80);
            title = text(title, "title", 240);
            description = text(description, "description", 1_000);
            effect = Objects.requireNonNull(effect, "effect");
            requiredContext = uniqueList(
                requiredContext, 32, Function.identity(), "requiredContext"
            );
            stepHash = hash(stepHash, "stepHash");
            if ((effect == StepEffect.EXTERNAL_CHANGE || effect == StepEffect.ATTACK_LIKE)
                && !requiresApproval) {
                throw new IllegalArgumentException("Внешнее или опасное действие требует подтверждения");
            }
        }
    }

    public record AssistantPlan(
        UUID planId,
        String scopeHash,
        QaIntent intent,
        String intentTitle,
        String objective,
        String objectiveHash,
        PlanStatus status,
        ActionRisk risk,
        List<VerifiedContext> context,
        List<ClarificationQuestion> questions,
        List<AnswerDigest> answers,
        List<PlanStep> steps,
        Instant createdAt,
        String planHash
    ) {
        public AssistantPlan {
            planId = uuid(planId, "planId");
            scopeHash = hash(scopeHash, "scopeHash");
            intent = Objects.requireNonNull(intent, "intent");
            intentTitle = text(intentTitle, "intentTitle", 240);
            objective = text(objective, "objective", 4_000);
            objectiveHash = hash(objectiveHash, "objectiveHash");
            status = Objects.requireNonNull(status, "status");
            risk = Objects.requireNonNull(risk, "risk");
            context = uniqueList(context, 128, VerifiedContext::kind, "context");
            questions = uniqueList(
                questions, 32, ClarificationQuestion::questionId, "questions"
            );
            answers = uniqueList(answers, 64, AnswerDigest::questionId, "answers");
            steps = uniqueList(steps, 64, PlanStep::stepCode, "steps");
            createdAt = instant(createdAt, "createdAt");
            planHash = hash(planHash, "planHash");
            if (steps.isEmpty()) {
                throw new IllegalArgumentException("План J8 должен показывать шаги");
            }
            if ((status == PlanStatus.NEEDS_CLARIFICATION) != !questions.isEmpty()) {
                throw new IllegalArgumentException("Статус плана не соответствует уточнениям");
            }
        }
    }

    public record DangerousRunApprovalClaim(
        UUID approvalId,
        String serverReceiptRef
    ) {
        public DangerousRunApprovalClaim {
            approvalId = uuid(approvalId, "approvalId");
            serverReceiptRef = text(serverReceiptRef, "serverReceiptRef", 1_024);
        }
    }

    public record VerifiedRunApproval(
        UUID approvalId,
        String scopeHash,
        String planHash,
        String actorId,
        EvidenceRef evidence,
        Instant approvedAt,
        String approvalHash
    ) {
        public VerifiedRunApproval {
            approvalId = uuid(approvalId, "approvalId");
            scopeHash = hash(scopeHash, "scopeHash");
            planHash = hash(planHash, "planHash");
            actorId = token(actorId, "actorId", 160);
            evidence = Objects.requireNonNull(evidence, "evidence");
            approvedAt = instant(approvedAt, "approvedAt");
            approvalHash = hash(approvalHash, "approvalHash");
        }
    }

    public record RunBinding(
        String scopeHash,
        QaIntent intent,
        String planHash,
        String approvalHash,
        String stepSetHash,
        String bindingHash
    ) {
        public RunBinding {
            scopeHash = hash(scopeHash, "scopeHash");
            intent = Objects.requireNonNull(intent, "intent");
            planHash = hash(planHash, "planHash");
            approvalHash = hash(approvalHash, "approvalHash");
            stepSetHash = hash(stepSetHash, "stepSetHash");
            bindingHash = hash(bindingHash, "bindingHash");
        }
    }

    public record StartRunRequest(
        UUID runId,
        String idempotencyKey,
        AssistantScope scope,
        RunBinding binding,
        List<String> orderedStepCodes,
        List<VerifiedContext> verifiedContext,
        Instant requestedAt
    ) {
        public StartRunRequest {
            runId = uuid(runId, "runId");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 160);
            scope = Objects.requireNonNull(scope, "scope");
            binding = Objects.requireNonNull(binding, "binding");
            if (!scope.scopeHash().equals(binding.scopeHash())) {
                throw new IllegalArgumentException("Область запуска не совпадает с областью плана");
            }
            orderedStepCodes = tokens(orderedStepCodes, 64, "orderedStepCodes");
            if (orderedStepCodes.isEmpty()) {
                throw new IllegalArgumentException("Запуск J8 требует шаги");
            }
            verifiedContext = uniqueList(
                verifiedContext, 128, VerifiedContext::kind, "verifiedContext"
            );
            requestedAt = instant(requestedAt, "requestedAt").truncatedTo(ChronoUnit.MICROS);
        }

        public StartRunRequest(
            UUID runId,
            String idempotencyKey,
            AssistantScope scope,
            RunBinding binding,
            List<String> orderedStepCodes,
            Instant requestedAt
        ) {
            this(runId, idempotencyKey, scope, binding, orderedStepCodes, List.of(), requestedAt);
        }
    }

    public record OfficialRunHandle(
        String provider,
        String externalRunId,
        String bindingHash,
        EvidenceRef acceptedEvidence,
        Instant acceptedAt
    ) {
        public OfficialRunHandle {
            provider = token(provider, "provider", 120);
            externalRunId = token(externalRunId, "externalRunId", 240);
            bindingHash = hash(bindingHash, "bindingHash");
            acceptedEvidence = Objects.requireNonNull(acceptedEvidence, "acceptedEvidence");
            acceptedAt = instant(acceptedAt, "acceptedAt");
        }
    }

    public record ProgressEvent(
        long sequence,
        String stepCode,
        ProgressStatus status,
        String message,
        String eventArtifactHash,
        EvidenceRef evidence,
        Instant occurredAt,
        String eventHash
    ) {
        public ProgressEvent {
            if (sequence < 1) {
                throw new IllegalArgumentException("Номер события должен быть положительным");
            }
            stepCode = token(stepCode, "stepCode", 80);
            status = Objects.requireNonNull(status, "status");
            message = text(message, "message", 1_000);
            eventArtifactHash = hash(eventArtifactHash, "eventArtifactHash");
            evidence = Objects.requireNonNull(evidence, "evidence");
            occurredAt = instant(occurredAt, "occurredAt");
            eventHash = hash(eventHash, "eventHash");
        }
    }

    public record OfficialRunProgressClaim(
        OfficialRunHandle handle,
        RunBinding binding,
        List<ProgressEvent> events,
        RunStatus status,
        Optional<RunOutcome> outcome,
        String resultDigest,
        List<EvidenceRef> resultEvidence,
        Instant fetchedAt
    ) {
        public OfficialRunProgressClaim {
            handle = Objects.requireNonNull(handle, "handle");
            binding = Objects.requireNonNull(binding, "binding");
            events = uniqueList(events, 10_000, ProgressEvent::sequence, "events");
            status = Objects.requireNonNull(status, "status");
            outcome = safeOptional(outcome);
            resultDigest = hash(resultDigest, "resultDigest");
            resultEvidence = uniqueList(
                resultEvidence, 64, EvidenceRef::evidenceId, "resultEvidence"
            );
            fetchedAt = instant(fetchedAt, "fetchedAt");
            requireRunShape(status, outcome, resultDigest, resultEvidence);
        }
    }

    public record AssistantRun(
        UUID runId,
        RunBinding binding,
        OfficialRunHandle handle,
        Optional<VerifiedRunApproval> approval,
        List<ProgressEvent> events,
        RunStatus status,
        Optional<RunOutcome> outcome,
        String resultDigest,
        List<EvidenceRef> resultEvidence,
        Instant startedAt,
        Instant updatedAt,
        String runHash
    ) {
        public AssistantRun {
            runId = uuid(runId, "runId");
            binding = Objects.requireNonNull(binding, "binding");
            handle = Objects.requireNonNull(handle, "handle");
            approval = safeOptional(approval);
            events = uniqueList(events, 10_000, ProgressEvent::sequence, "events");
            status = Objects.requireNonNull(status, "status");
            outcome = safeOptional(outcome);
            resultDigest = hash(resultDigest, "resultDigest");
            resultEvidence = uniqueList(
                resultEvidence, 64, EvidenceRef::evidenceId, "resultEvidence"
            );
            startedAt = instant(startedAt, "startedAt");
            updatedAt = instant(updatedAt, "updatedAt");
            if (updatedAt.isBefore(startedAt)) {
                throw new IllegalArgumentException("Ход запуска не может быть старше запуска");
            }
            runHash = hash(runHash, "runHash");
            requireRunShape(status, outcome, resultDigest, resultEvidence);
        }
    }

    public record AssistantSessionSnapshot(
        AssistantScope scope,
        long sequence,
        QaIntent intent,
        SessionState state,
        JournalEventType eventType,
        String previousSnapshotHash,
        Optional<AssistantPlan> latestPlan,
        Optional<AssistantRun> activeRun,
        String lastIdempotencyKey,
        String lastCommandHash,
        Instant createdAt,
        String snapshotHash
    ) {
        public AssistantSessionSnapshot {
            scope = Objects.requireNonNull(scope, "scope");
            if (sequence < 1) {
                throw new IllegalArgumentException("sequence должен быть положительным");
            }
            intent = Objects.requireNonNull(intent, "intent");
            state = Objects.requireNonNull(state, "state");
            eventType = Objects.requireNonNull(eventType, "eventType");
            previousSnapshotHash = hash(previousSnapshotHash, "previousSnapshotHash");
            latestPlan = safeOptional(latestPlan);
            activeRun = safeOptional(activeRun);
            lastIdempotencyKey = token(lastIdempotencyKey, "lastIdempotencyKey", 160);
            lastCommandHash = hash(lastCommandHash, "lastCommandHash");
            createdAt = instant(createdAt, "createdAt");
            snapshotHash = hash(snapshotHash, "snapshotHash");
        }
    }

    public record IntentOption(
        QaIntent intent,
        String journeyCode,
        String title,
        String description,
        ActionRisk risk,
        List<ContextKind> requiredContext
    ) {
        public IntentOption {
            intent = Objects.requireNonNull(intent, "intent");
            journeyCode = token(journeyCode, "journeyCode", 16);
            title = text(title, "title", 240);
            description = text(description, "description", 1_000);
            risk = Objects.requireNonNull(risk, "risk");
            requiredContext = uniqueList(
                requiredContext, 32, Function.identity(), "requiredContext"
            );
        }
    }

    public record CreateSessionCommand(
        AssistantScope scope,
        QaIntent intent,
        String idempotencyKey,
        Instant requestedAt
    ) {
        public CreateSessionCommand {
            scope = Objects.requireNonNull(scope, "scope");
            intent = Objects.requireNonNull(intent, "intent");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 160);
            requestedAt = instant(requestedAt, "requestedAt");
        }
    }

    public record ShowPlanCommand(
        AssistantScope scope,
        UUID planId,
        QaIntent intent,
        String objective,
        List<ContextClaim> contextClaims,
        String idempotencyKey,
        Instant requestedAt
    ) {
        public ShowPlanCommand {
            scope = Objects.requireNonNull(scope, "scope");
            planId = uuid(planId, "planId");
            intent = Objects.requireNonNull(intent, "intent");
            objective = text(objective, "objective", 4_000);
            contextClaims = uniqueList(
                contextClaims, 128, ContextClaim::kind, "contextClaims"
            );
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 160);
            requestedAt = instant(requestedAt, "requestedAt");
        }
    }

    public record AnswerClarificationsCommand(
        AssistantScope scope,
        UUID planId,
        String currentPlanHash,
        List<ClarificationAnswer> answers,
        List<ContextClaim> additionalContextClaims,
        String idempotencyKey,
        Instant requestedAt
    ) {
        public AnswerClarificationsCommand {
            scope = Objects.requireNonNull(scope, "scope");
            planId = uuid(planId, "planId");
            currentPlanHash = hash(currentPlanHash, "currentPlanHash");
            answers = uniqueList(
                answers, 32, ClarificationAnswer::questionId, "answers"
            );
            additionalContextClaims = uniqueList(
                additionalContextClaims, 128, ContextClaim::kind,
                "additionalContextClaims"
            );
            if (answers.isEmpty() && additionalContextClaims.isEmpty()) {
                throw new IllegalArgumentException("Ответ на уточнение не может быть пустым");
            }
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 160);
            requestedAt = instant(requestedAt, "requestedAt");
        }
    }

    public record StartRunCommand(
        AssistantScope scope,
        UUID runId,
        String planHash,
        boolean executionConfirmed,
        Optional<DangerousRunApprovalClaim> dangerousApproval,
        String idempotencyKey,
        Instant requestedAt
    ) {
        public StartRunCommand {
            scope = Objects.requireNonNull(scope, "scope");
            runId = uuid(runId, "runId");
            planHash = hash(planHash, "planHash");
            dangerousApproval = safeOptional(dangerousApproval);
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 160);
            requestedAt = instant(requestedAt, "requestedAt");
        }
    }

    public record SynchronizeRunCommand(
        AssistantScope scope,
        UUID runId,
        String idempotencyKey,
        Instant requestedAt
    ) {
        public SynchronizeRunCommand {
            scope = Objects.requireNonNull(scope, "scope");
            runId = uuid(runId, "runId");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 160);
            requestedAt = instant(requestedAt, "requestedAt");
        }
    }

    private static void requireRunShape(
        RunStatus status,
        Optional<RunOutcome> outcome,
        String resultDigest,
        List<EvidenceRef> evidence
    ) {
        if (status == RunStatus.RUNNING
            && (outcome.isPresent() || !resultDigest.equals(NO_HASH) || !evidence.isEmpty())) {
            throw new IllegalArgumentException("Незавершённый запуск не имеет итогового результата");
        }
        if (status == RunStatus.FINISHED
            && (outcome.isEmpty() || resultDigest.equals(NO_HASH) || evidence.isEmpty())) {
            throw new IllegalArgumentException("Завершённый запуск требует официальный результат");
        }
    }

    static String hash(String value, String field) {
        String normalized = text(value, field, 64).toLowerCase(Locale.ROOT);
        if (!SHA_256.matcher(normalized).matches()) {
            throw new IllegalArgumentException(field + " должен быть SHA-256");
        }
        return normalized;
    }

    static String token(String value, String field, int maximum) {
        String normalized = text(value, field, maximum);
        if (!TOKEN.matcher(normalized).matches()) {
            throw new IllegalArgumentException(field + " содержит недопустимые знаки");
        }
        return normalized;
    }

    static String text(String value, String field, int maximum) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.isEmpty() || normalized.length() > maximum
            || normalized.chars().anyMatch(character -> character == 0)) {
            throw new IllegalArgumentException(field + " отсутствует или превышает предел " + maximum);
        }
        return normalized;
    }

    static UUID uuid(UUID value, String field) {
        return Objects.requireNonNull(value, field);
    }

    static Instant instant(Instant value, String field) {
        return Objects.requireNonNull(value, field);
    }

    static List<String> tokens(List<String> values, int maximum, String field) {
        List<String> source = List.copyOf(values == null ? List.of() : values);
        if (source.size() > maximum) {
            throw new IllegalArgumentException(field + " превышает предел " + maximum);
        }
        List<String> result = source.stream().map(item -> token(item, field, 200)).toList();
        if (new HashSet<>(result).size() != result.size()) {
            throw new IllegalArgumentException(field + " содержит повторы");
        }
        return result;
    }

    static <T, K> List<T> uniqueList(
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
        if (result.stream().map(key).anyMatch(item -> item == null || !keys.add(item))) {
            throw new IllegalArgumentException(field + " содержит повторы");
        }
        return result;
    }

    static <T> Optional<T> safeOptional(Optional<T> value) {
        return value == null ? Optional.empty() : value;
    }
}
