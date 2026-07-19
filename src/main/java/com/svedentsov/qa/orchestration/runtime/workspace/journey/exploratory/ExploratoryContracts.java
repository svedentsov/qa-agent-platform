package com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory;

import java.net.IDN;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;

/** Строгие данные самостоятельного среза J4 «план исследования → браузер → находки». */
public final class ExploratoryContracts {

    public static final String EMPTY_SHA256 =
        "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";
    public static final String ZERO_SHA256 = "0".repeat(64);

    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:/-]*");
    private static final Pattern HOST = Pattern.compile("[a-z0-9](?:[a-z0-9.-]*[a-z0-9])?");

    private ExploratoryContracts() {
    }

    public enum JourneyState {
        PLANNED,
        POLICY_STOPPED,
        PRIVACY_STOPPED,
        EVIDENCE_INCOMPLETE,
        COMPLETED,
        REVIEW_REQUIRED,
        REVIEWED
    }

    public enum EnvironmentKind {
        LOCAL,
        TEST,
        STAGING,
        PRODUCTION_READ_ONLY
    }

    public enum BrowserScheme {
        HTTP,
        HTTPS
    }

    public enum BrowserActionKind {
        NAVIGATE(false),
        READ_PAGE(false),
        CLICK(false),
        TYPE(false),
        SELECT(false),
        SCROLL(false),
        TAKE_SCREENSHOT(false),
        CAPTURE_HAR(false),
        READ_CONSOLE(false),
        ACCESSIBILITY_SCAN(false),
        SUBMIT_FORM(true),
        UPLOAD_FILE(true),
        DOWNLOAD_FILE(true),
        DELETE_RESOURCE(true),
        PURCHASE(true),
        SEND_MESSAGE(true),
        CHANGE_PERMISSION(true),
        CUSTOM(false);

        private final boolean destructive;

        BrowserActionKind(boolean destructive) {
            this.destructive = destructive;
        }

        public boolean destructive() {
            return destructive;
        }
    }

    public enum ActionEffect {
        READ_ONLY,
        EPHEMERAL_UI,
        REMOTE_MUTATION,
        UNKNOWN
    }

    public enum InputDataClass {
        NONE,
        SYNTHETIC,
        MASKED,
        PUBLIC,
        PERSONAL,
        SECRET,
        PRODUCTION,
        UNKNOWN;

        public boolean safeForInput() {
            return this == NONE || this == SYNTHETIC || this == MASKED || this == PUBLIC;
        }
    }

    public enum PolicyDecisionType {
        ALLOW,
        BLOCK,
        UNKNOWN
    }

    public enum EvidenceKind {
        SCREENSHOT,
        HAR,
        CONSOLE,
        ACCESSIBILITY
    }

    public enum SanitizationStatus {
        CLEAN,
        REDACTED,
        BLOCKED,
        UNKNOWN;

        public boolean safeToPersist() {
            return this == CLEAN || this == REDACTED;
        }
    }

    public enum StopCode {
        UNKNOWN_POLICY,
        DOMAIN_NOT_ALLOWED,
        ACTION_NOT_ALLOWED,
        DESTRUCTIVE_ACTION,
        PERSONAL_DATA_INPUT,
        SECRET_INPUT,
        UNKNOWN_INPUT_CLASS,
        REMOTE_MUTATION,
        BROWSER_POLICY_INTERVENTION,
        UNSAFE_BROWSER_EVIDENCE,
        REQUIRED_EVIDENCE_MISSING
    }

    public enum FindingSeverity {
        LOW,
        MEDIUM,
        HIGH,
        CRITICAL
    }

    public enum HumanVerdict {
        CONFIRMED,
        REJECTED,
        NEEDS_MORE_EVIDENCE
    }

    public record Scope(UUID workspaceId, UUID taskBoardId, UUID taskId) {
        public Scope {
            workspaceId = id(workspaceId, "workspaceId");
            taskBoardId = id(taskBoardId, "taskBoardId");
            taskId = id(taskId, "taskId");
        }
    }

    /** Текст уже прошёл очистку; произвольный браузерный вывод этим типом не является. */
    public record SanitizedText(String value, SanitizationStatus status, String scannerReceiptHash) {
        public SanitizedText {
            value = text(value, "value", 4_000);
            status = Objects.requireNonNull(status, "status");
            if (!status.safeToPersist()) {
                throw new IllegalArgumentException("Текст с неизвестной безопасностью сохранять нельзя");
            }
            scannerReceiptHash = proofHash(scannerReceiptHash, "scannerReceiptHash");
        }
    }

    /** Разрешение задаётся точным источником: схема, узел и порт. */
    public record AllowedOrigin(BrowserScheme scheme, String host, int port, boolean includeSubdomains) {
        public AllowedOrigin {
            scheme = Objects.requireNonNull(scheme, "scheme");
            host = normalizeHost(host);
            if (port < 1 || port > 65_535) {
                throw new IllegalArgumentException("port должен быть от 1 до 65535");
            }
        }

        public boolean matches(String target) {
            try {
                URI uri = URI.create(target);
                if (uri.getUserInfo() != null || uri.getHost() == null || uri.getScheme() == null) {
                    return false;
                }
                BrowserScheme actualScheme = BrowserScheme.valueOf(uri.getScheme().toUpperCase(Locale.ROOT));
                int actualPort = uri.getPort() > 0
                    ? uri.getPort()
                    : actualScheme == BrowserScheme.HTTPS ? 443 : 80;
                String actualHost = normalizeHost(uri.getHost());
                boolean hostMatches = actualHost.equals(host)
                    || (includeSubdomains && actualHost.endsWith("." + host));
                return scheme == actualScheme && port == actualPort && hostMatches;
            } catch (RuntimeException ignored) {
                return false;
            }
        }
    }

    public record PrepareCommand(
        UUID journeyId,
        UUID planId,
        Scope scope,
        SanitizedText mission,
        EnvironmentKind environment,
        String startUri,
        List<AllowedOrigin> allowedOrigins,
        List<BrowserActionKind> allowedActions,
        List<InputDataClass> allowedInputData,
        List<SanitizedText> objectives,
        List<SanitizedText> stopConditions,
        Duration timebox,
        String policyVersion,
        Instant requestedAt
    ) {
        public PrepareCommand {
            journeyId = id(journeyId, "journeyId");
            planId = id(planId, "planId");
            scope = Objects.requireNonNull(scope, "scope");
            mission = Objects.requireNonNull(mission, "mission");
            environment = Objects.requireNonNull(environment, "environment");
            startUri = absoluteUri(startUri, "startUri");
            allowedOrigins = sortedUnique(allowedOrigins, 32,
                value -> value.scheme() + "://" + value.host() + ":" + value.port(), "allowedOrigins");
            allowedActions = sortedUnique(allowedActions, 32, Enum::name, "allowedActions");
            allowedInputData = sortedUnique(allowedInputData, 16, Enum::name, "allowedInputData");
            objectives = uniqueList(objectives, 64, SanitizedText::value, "objectives");
            stopConditions = uniqueList(stopConditions, 32, SanitizedText::value, "stopConditions");
            timebox = duration(timebox, "timebox", 60, 14_400);
            policyVersion = token(policyVersion, "policyVersion", 80);
            requestedAt = Objects.requireNonNull(requestedAt, "requestedAt");
            requirePlanPermissions(allowedOrigins, allowedActions, allowedInputData, objectives, stopConditions);
        }
    }

    public record ExplorationPlan(
        UUID journeyId,
        UUID planId,
        Scope scope,
        SanitizedText mission,
        EnvironmentKind environment,
        String startUri,
        List<AllowedOrigin> allowedOrigins,
        List<BrowserActionKind> allowedActions,
        List<InputDataClass> allowedInputData,
        List<SanitizedText> objectives,
        List<SanitizedText> stopConditions,
        Duration timebox,
        String policyVersion,
        Instant createdAt,
        String planHash,
        String idempotencyKey
    ) {
        public ExplorationPlan {
            journeyId = id(journeyId, "journeyId");
            planId = id(planId, "planId");
            scope = Objects.requireNonNull(scope, "scope");
            mission = Objects.requireNonNull(mission, "mission");
            environment = Objects.requireNonNull(environment, "environment");
            startUri = absoluteUri(startUri, "startUri");
            allowedOrigins = sortedUnique(allowedOrigins, 32,
                value -> value.scheme() + "://" + value.host() + ":" + value.port(), "allowedOrigins");
            allowedActions = sortedUnique(allowedActions, 32, Enum::name, "allowedActions");
            allowedInputData = sortedUnique(allowedInputData, 16, Enum::name, "allowedInputData");
            objectives = uniqueList(objectives, 64, SanitizedText::value, "objectives");
            stopConditions = uniqueList(stopConditions, 32, SanitizedText::value, "stopConditions");
            timebox = duration(timebox, "timebox", 60, 14_400);
            policyVersion = token(policyVersion, "policyVersion", 80);
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
            planHash = sha256(planHash, "planHash");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 200);
            requirePlanPermissions(allowedOrigins, allowedActions, allowedInputData, objectives, stopConditions);
        }
    }

    /** Введённое значение отсутствует: остаются только класс, длина и контрольная сумма. */
    public record InputDescriptor(InputDataClass dataClass, int byteLength, String contentHash) {
        public InputDescriptor {
            dataClass = Objects.requireNonNull(dataClass, "dataClass");
            if (byteLength < 0 || byteLength > 1_000_000) {
                throw new IllegalArgumentException("byteLength вне допустимого диапазона");
            }
            contentHash = sha256(contentHash, "contentHash");
            if (dataClass == InputDataClass.NONE && (byteLength != 0 || !EMPTY_SHA256.equals(contentHash))) {
                throw new IllegalArgumentException("NONE не может описывать введённые данные");
            }
        }
    }

    public record ActionIntent(
        UUID actionId,
        int sequence,
        BrowserActionKind kind,
        ActionEffect effect,
        String targetUri,
        String selectorHash,
        InputDescriptor input,
        Instant requestedAt
    ) {
        public ActionIntent {
            actionId = id(actionId, "actionId");
            if (sequence < 1 || sequence > 10_000) {
                throw new IllegalArgumentException("sequence вне допустимого диапазона");
            }
            kind = Objects.requireNonNull(kind, "kind");
            effect = Objects.requireNonNull(effect, "effect");
            targetUri = text(targetUri, "targetUri", 4_096);
            selectorHash = sha256(selectorHash, "selectorHash");
            input = Objects.requireNonNull(input, "input");
            requestedAt = Objects.requireNonNull(requestedAt, "requestedAt");
        }
    }

    public record PolicyDecision(
        PolicyDecisionType decision,
        StopCode reason,
        String policyVersion,
        String planHash,
        UUID actionId,
        String explanation,
        String decisionHash
    ) {
        public PolicyDecision {
            decision = Objects.requireNonNull(decision, "decision");
            if ((decision == PolicyDecisionType.ALLOW) != (reason == null)) {
                throw new IllegalArgumentException("Разрешение не имеет причины остановки, запрет обязан её иметь");
            }
            policyVersion = token(policyVersion, "policyVersion", 80);
            planHash = sha256(planHash, "planHash");
            actionId = id(actionId, "actionId");
            explanation = text(explanation, "explanation", 1_000);
            decisionHash = sha256(decisionHash, "decisionHash");
        }
    }

    public record OpenSessionRequest(
        Scope scope,
        UUID journeyId,
        UUID planId,
        UUID runId,
        String planHash,
        String actionPlanHash,
        String startUri,
        Duration timebox,
        Instant expiresAt,
        List<AllowedOrigin> allowedOrigins,
        List<BrowserActionKind> allowedActions,
        boolean freshProfileRequired,
        boolean isolatedStorageRequired,
        boolean networkMutationsBlocked,
        boolean downloadsBlocked,
        String idempotencyKey,
        Instant requestedAt,
        String requestHash
    ) {
        public OpenSessionRequest {
            scope = Objects.requireNonNull(scope, "scope");
            journeyId = id(journeyId, "journeyId");
            planId = id(planId, "planId");
            runId = id(runId, "runId");
            planHash = sha256(planHash, "planHash");
            actionPlanHash = sha256(actionPlanHash, "actionPlanHash");
            startUri = absoluteUri(startUri, "startUri");
            timebox = duration(timebox, "timebox", 60, 14_400);
            expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
            allowedOrigins = sortedUnique(allowedOrigins, 32,
                value -> value.scheme() + "://" + value.host() + ":" + value.port(), "allowedOrigins");
            allowedActions = sortedUnique(allowedActions, 32, Enum::name, "allowedActions");
            if (!freshProfileRequired || !isolatedStorageRequired || !networkMutationsBlocked || !downloadsBlocked) {
                throw new IllegalArgumentException("Браузерная сессия обязана быть изолированной и без внешних изменений");
            }
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 240);
            requestedAt = Objects.requireNonNull(requestedAt, "requestedAt");
            if (!expiresAt.equals(requestedAt.plus(timebox))) {
                throw new IllegalArgumentException("expiresAt обязан точно соответствовать timebox");
            }
            requestHash = sha256(requestHash, "requestHash");
        }
    }

    public record BrowserSessionClaim(
        UUID sessionId,
        UUID isolationId,
        String requestHash,
        String planHash,
        String provider,
        boolean freshProfile,
        boolean isolatedStorage,
        boolean networkMutationsBlocked,
        boolean downloadsBlocked,
        Instant openedAt,
        Instant expiresAt,
        String serverReceiptId,
        String serverReceiptHash
    ) {
        public BrowserSessionClaim {
            sessionId = id(sessionId, "sessionId");
            isolationId = id(isolationId, "isolationId");
            requestHash = sha256(requestHash, "requestHash");
            planHash = sha256(planHash, "planHash");
            provider = token(provider, "provider", 120);
            openedAt = Objects.requireNonNull(openedAt, "openedAt");
            expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
            if (!expiresAt.isAfter(openedAt)) {
                throw new IllegalArgumentException("Срок сессии должен быть позже её открытия");
            }
            serverReceiptId = token(serverReceiptId, "serverReceiptId", 200);
            serverReceiptHash = proofHash(serverReceiptHash, "serverReceiptHash");
        }
    }

    public record VerifiedSessionReceipt(
        BrowserSessionClaim claim,
        String verifierId,
        Instant verifiedAt,
        String receiptHash
    ) {
        public VerifiedSessionReceipt {
            claim = Objects.requireNonNull(claim, "claim");
            verifierId = token(verifierId, "verifierId", 160);
            verifiedAt = Objects.requireNonNull(verifiedAt, "verifiedAt");
            if (verifiedAt.isBefore(claim.openedAt())) {
                throw new IllegalArgumentException("verifiedAt раньше открытия сессии");
            }
            receiptHash = sha256(receiptHash, "receiptHash");
        }
    }

    public record PerformActionRequest(
        Scope scope,
        UUID journeyId,
        UUID runId,
        UUID sessionId,
        String planHash,
        String actionPlanHash,
        ActionIntent intent,
        String policyDecisionHash,
        String previousEntryHash,
        String idempotencyKey,
        String requestHash
    ) {
        public PerformActionRequest {
            scope = Objects.requireNonNull(scope, "scope");
            journeyId = id(journeyId, "journeyId");
            runId = id(runId, "runId");
            sessionId = id(sessionId, "sessionId");
            planHash = sha256(planHash, "planHash");
            actionPlanHash = sha256(actionPlanHash, "actionPlanHash");
            intent = Objects.requireNonNull(intent, "intent");
            policyDecisionHash = sha256(policyDecisionHash, "policyDecisionHash");
            previousEntryHash = sha256(previousEntryHash, "previousEntryHash");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 240);
            requestHash = sha256(requestHash, "requestHash");
        }
    }

    /** Ссылка ведёт только на очищенное хранилище; содержимое в журнал не попадает. */
    public record BrowserArtifactClaim(
        UUID artifactId,
        EvidenceKind kind,
        String safeStorageRef,
        String sourceHash,
        String safeContentHash,
        long byteSize,
        SanitizationStatus sanitizationStatus,
        String scannerReceiptHash,
        Instant capturedAt
    ) {
        public BrowserArtifactClaim {
            artifactId = id(artifactId, "artifactId");
            kind = Objects.requireNonNull(kind, "kind");
            sourceHash = sha256(sourceHash, "sourceHash");
            safeContentHash = sha256(safeContentHash, "safeContentHash");
            if (byteSize < 0 || byteSize > 1_000_000_000L) {
                throw new IllegalArgumentException("byteSize вне допустимого диапазона");
            }
            sanitizationStatus = Objects.requireNonNull(sanitizationStatus, "sanitizationStatus");
            scannerReceiptHash = proofHash(scannerReceiptHash, "scannerReceiptHash");
            capturedAt = Objects.requireNonNull(capturedAt, "capturedAt");
            if (sanitizationStatus.safeToPersist()) {
                safeStorageRef = artifactRef(safeStorageRef);
                if (sanitizationStatus == SanitizationStatus.CLEAN && !sourceHash.equals(safeContentHash)) {
                    throw new IllegalArgumentException("CLEAN-материал не должен менять контрольную сумму");
                }
            } else if (safeStorageRef != null) {
                throw new IllegalArgumentException("Небезопасный материал не может иметь ссылку на хранение");
            }
        }
    }

    public record BrowserActionClaim(
        UUID sessionId,
        UUID actionId,
        int sequence,
        String requestHash,
        String policyDecisionHash,
        String resultingUri,
        ActionEffect observedEffect,
        boolean externalNavigationAttempted,
        boolean externalNavigationBlocked,
        boolean networkMutationAttempted,
        boolean networkMutationBlocked,
        List<BrowserArtifactClaim> artifacts,
        Instant startedAt,
        Instant finishedAt,
        String serverReceiptId,
        String serverReceiptHash
    ) {
        public BrowserActionClaim {
            sessionId = id(sessionId, "sessionId");
            actionId = id(actionId, "actionId");
            if (sequence < 1 || sequence > 10_000) {
                throw new IllegalArgumentException("sequence вне допустимого диапазона");
            }
            requestHash = sha256(requestHash, "requestHash");
            policyDecisionHash = sha256(policyDecisionHash, "policyDecisionHash");
            resultingUri = text(resultingUri, "resultingUri", 4_096);
            observedEffect = Objects.requireNonNull(observedEffect, "observedEffect");
            if (!externalNavigationAttempted && externalNavigationBlocked) {
                throw new IllegalArgumentException("Нельзя заблокировать отсутствующий переход");
            }
            if (!networkMutationAttempted && networkMutationBlocked) {
                throw new IllegalArgumentException("Нельзя заблокировать отсутствующее изменение");
            }
            artifacts = uniqueList(artifacts, 64, BrowserArtifactClaim::artifactId, "artifacts");
            startedAt = Objects.requireNonNull(startedAt, "startedAt");
            finishedAt = Objects.requireNonNull(finishedAt, "finishedAt");
            if (finishedAt.isBefore(startedAt)) {
                throw new IllegalArgumentException("finishedAt раньше startedAt");
            }
            serverReceiptId = token(serverReceiptId, "serverReceiptId", 200);
            serverReceiptHash = proofHash(serverReceiptHash, "serverReceiptHash");
        }
    }

    public record VerifiedActionReceipt(
        BrowserActionClaim claim,
        String verifierId,
        Instant verifiedAt,
        String receiptHash
    ) {
        public VerifiedActionReceipt {
            claim = Objects.requireNonNull(claim, "claim");
            verifierId = token(verifierId, "verifierId", 160);
            verifiedAt = Objects.requireNonNull(verifiedAt, "verifiedAt");
            if (verifiedAt.isBefore(claim.finishedAt())) {
                throw new IllegalArgumentException("verifiedAt раньше завершения действия");
            }
            receiptHash = sha256(receiptHash, "receiptHash");
        }
    }

    public record CloseSessionRequest(
        Scope scope,
        UUID journeyId,
        UUID runId,
        UUID sessionId,
        String planHash,
        String actionPlanHash,
        int recordedActions,
        String finalEntryHash,
        String traceHash,
        String idempotencyKey,
        Instant requestedAt,
        String requestHash
    ) {
        public CloseSessionRequest {
            scope = Objects.requireNonNull(scope, "scope");
            journeyId = id(journeyId, "journeyId");
            runId = id(runId, "runId");
            sessionId = id(sessionId, "sessionId");
            planHash = sha256(planHash, "planHash");
            actionPlanHash = sha256(actionPlanHash, "actionPlanHash");
            if (recordedActions < 0 || recordedActions > 10_000) {
                throw new IllegalArgumentException("recordedActions вне допустимого диапазона");
            }
            finalEntryHash = sha256(finalEntryHash, "finalEntryHash");
            traceHash = sha256(traceHash, "traceHash");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 240);
            requestedAt = Objects.requireNonNull(requestedAt, "requestedAt");
            requestHash = sha256(requestHash, "requestHash");
        }
    }

    public record BrowserSessionClosedClaim(
        UUID sessionId,
        String requestHash,
        String traceHash,
        int recordedActions,
        boolean profileDestroyed,
        boolean storageDestroyed,
        Instant closedAt,
        String serverReceiptId,
        String serverReceiptHash
    ) {
        public BrowserSessionClosedClaim {
            sessionId = id(sessionId, "sessionId");
            requestHash = sha256(requestHash, "requestHash");
            traceHash = sha256(traceHash, "traceHash");
            if (recordedActions < 0 || recordedActions > 10_000) {
                throw new IllegalArgumentException("recordedActions вне допустимого диапазона");
            }
            closedAt = Objects.requireNonNull(closedAt, "closedAt");
            serverReceiptId = token(serverReceiptId, "serverReceiptId", 200);
            serverReceiptHash = proofHash(serverReceiptHash, "serverReceiptHash");
        }
    }

    public record VerifiedSessionClosedReceipt(
        BrowserSessionClosedClaim claim,
        String verifierId,
        Instant verifiedAt,
        String receiptHash
    ) {
        public VerifiedSessionClosedReceipt {
            claim = Objects.requireNonNull(claim, "claim");
            verifierId = token(verifierId, "verifierId", 160);
            verifiedAt = Objects.requireNonNull(verifiedAt, "verifiedAt");
            if (verifiedAt.isBefore(claim.closedAt())) {
                throw new IllegalArgumentException("verifiedAt раньше закрытия сессии");
            }
            receiptHash = sha256(receiptHash, "receiptHash");
        }
    }

    public record ActionTraceEntry(
        int sequence,
        ActionIntent intent,
        PolicyDecision policyDecision,
        VerifiedActionReceipt receipt,
        String previousEntryHash,
        String entryHash
    ) {
        public ActionTraceEntry {
            if (sequence < 1 || sequence > 10_000) {
                throw new IllegalArgumentException("sequence вне допустимого диапазона");
            }
            intent = Objects.requireNonNull(intent, "intent");
            policyDecision = Objects.requireNonNull(policyDecision, "policyDecision");
            receipt = Objects.requireNonNull(receipt, "receipt");
            if (intent.sequence() != sequence || receipt.claim().sequence() != sequence
                || !intent.actionId().equals(receipt.claim().actionId())
                || !intent.actionId().equals(policyDecision.actionId())
                || policyDecision.decision() != PolicyDecisionType.ALLOW) {
                throw new IllegalArgumentException("Запись трассы имеет несовместимые координаты");
            }
            previousEntryHash = sha256(previousEntryHash, "previousEntryHash");
            entryHash = sha256(entryHash, "entryHash");
        }
    }

    public record StopRecord(
        StopCode code,
        UUID actionId,
        int actionSequence,
        String safeExplanation,
        Instant stoppedAt
    ) {
        public StopRecord {
            code = Objects.requireNonNull(code, "code");
            if (actionId != null) {
                actionId = id(actionId, "actionId");
            }
            if (actionSequence < 0 || actionSequence > 10_000) {
                throw new IllegalArgumentException("actionSequence вне допустимого диапазона");
            }
            if ((actionId == null) != (actionSequence == 0)) {
                throw new IllegalArgumentException("Идентификатор и номер действия должны присутствовать вместе");
            }
            safeExplanation = text(safeExplanation, "safeExplanation", 1_000);
            stoppedAt = Objects.requireNonNull(stoppedAt, "stoppedAt");
        }
    }

    public record RunCommand(
        UUID runId,
        ExplorationPlan plan,
        List<ActionIntent> actions,
        Instant requestedAt
    ) {
        public RunCommand {
            runId = id(runId, "runId");
            plan = Objects.requireNonNull(plan, "plan");
            actions = uniqueList(actions, 10_000, ActionIntent::actionId, "actions");
            if (actions.isEmpty()) {
                throw new IllegalArgumentException("Исследование обязано содержать хотя бы одно действие");
            }
            requestedAt = Objects.requireNonNull(requestedAt, "requestedAt");
            requireSequence(actions);
            Instant runStart = requestedAt;
            Instant runDeadline = requestedAt.plus(plan.timebox());
            boolean actionOutsideTimebox = false;
            for (ActionIntent action : actions) {
                actionOutsideTimebox = actionOutsideTimebox
                    || action.requestedAt().isBefore(runStart)
                    || action.requestedAt().isAfter(runDeadline);
            }
            if (requestedAt.isBefore(plan.createdAt()) || actionOutsideTimebox) {
                throw new IllegalArgumentException("Действия должны попадать в согласованное время исследования");
            }
        }
    }

    public record ExplorationRun(
        UUID runId,
        UUID journeyId,
        Scope scope,
        UUID planId,
        String planHash,
        String actionPlanHash,
        JourneyState state,
        VerifiedSessionReceipt openedSession,
        List<ActionTraceEntry> trace,
        String traceHash,
        VerifiedSessionClosedReceipt closedSession,
        StopRecord stop,
        Instant startedAt,
        Instant finishedAt,
        String runHash,
        String idempotencyKey
    ) {
        public ExplorationRun {
            runId = id(runId, "runId");
            journeyId = id(journeyId, "journeyId");
            scope = Objects.requireNonNull(scope, "scope");
            planId = id(planId, "planId");
            planHash = sha256(planHash, "planHash");
            actionPlanHash = sha256(actionPlanHash, "actionPlanHash");
            state = Objects.requireNonNull(state, "state");
            trace = uniqueList(trace, 10_000, ActionTraceEntry::sequence, "trace");
            requireSequence(trace);
            traceHash = sha256(traceHash, "traceHash");
            startedAt = Objects.requireNonNull(startedAt, "startedAt");
            finishedAt = Objects.requireNonNull(finishedAt, "finishedAt");
            if (finishedAt.isBefore(startedAt)) {
                throw new IllegalArgumentException("finishedAt раньше startedAt");
            }
            runHash = sha256(runHash, "runHash");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 200);
            requireRunShape(state, openedSession, trace, closedSession, stop);
        }
    }

    public record Finding(
        UUID findingId,
        FindingSeverity severity,
        SanitizedText title,
        SanitizedText observed,
        SanitizedText expected,
        List<UUID> reproductionActionIds,
        List<UUID> evidenceArtifactIds
    ) {
        public Finding {
            findingId = id(findingId, "findingId");
            severity = Objects.requireNonNull(severity, "severity");
            title = Objects.requireNonNull(title, "title");
            observed = Objects.requireNonNull(observed, "observed");
            expected = Objects.requireNonNull(expected, "expected");
            reproductionActionIds = sortedUnique(reproductionActionIds, 256, UUID::toString,
                "reproductionActionIds");
            evidenceArtifactIds = sortedUnique(evidenceArtifactIds, 256, UUID::toString,
                "evidenceArtifactIds");
            if (reproductionActionIds.isEmpty() || evidenceArtifactIds.isEmpty()) {
                throw new IllegalArgumentException("Находка обязана иметь воспроизведение и безопасное доказательство");
            }
        }
    }

    public record FindingCommand(
        UUID packageId,
        ExplorationRun run,
        List<Finding> findings,
        Instant createdAt
    ) {
        public FindingCommand {
            packageId = id(packageId, "packageId");
            run = Objects.requireNonNull(run, "run");
            findings = uniqueList(findings, 256, Finding::findingId, "findings");
            if (findings.isEmpty()) {
                throw new IllegalArgumentException("Пустой пакет находок не сохраняется");
            }
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
        }
    }

    public record FindingPackage(
        UUID packageId,
        UUID journeyId,
        UUID runId,
        Scope scope,
        String runHash,
        String traceHash,
        JourneyState state,
        List<Finding> findings,
        Instant createdAt,
        String packageHash,
        String idempotencyKey
    ) {
        public FindingPackage {
            packageId = id(packageId, "packageId");
            journeyId = id(journeyId, "journeyId");
            runId = id(runId, "runId");
            scope = Objects.requireNonNull(scope, "scope");
            runHash = sha256(runHash, "runHash");
            traceHash = sha256(traceHash, "traceHash");
            if (state != JourneyState.REVIEW_REQUIRED) {
                throw new IllegalArgumentException("Новый пакет находок ожидает проверку человеком");
            }
            findings = uniqueList(findings, 256, Finding::findingId, "findings");
            if (findings.isEmpty()) {
                throw new IllegalArgumentException("Пустой пакет находок не сохраняется");
            }
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
            packageHash = sha256(packageHash, "packageHash");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 200);
        }
    }

    public record FindingReviewItem(
        UUID findingId,
        HumanVerdict verdict,
        boolean reproducedByHuman,
        SanitizedText note
    ) {
        public FindingReviewItem {
            findingId = id(findingId, "findingId");
            verdict = Objects.requireNonNull(verdict, "verdict");
            note = Objects.requireNonNull(note, "note");
            if (verdict == HumanVerdict.CONFIRMED && !reproducedByHuman) {
                throw new IllegalArgumentException("Подтверждённая находка должна быть воспроизведена человеком");
            }
        }
    }

    public record HumanReviewClaim(
        UUID reviewId,
        UUID packageId,
        UUID journeyId,
        UUID runId,
        Scope scope,
        String packageHash,
        String runHash,
        String reviewerSubject,
        List<FindingReviewItem> items,
        Instant reviewedAt,
        String serverReceiptId,
        String serverReceiptHash
    ) {
        public HumanReviewClaim {
            reviewId = id(reviewId, "reviewId");
            packageId = id(packageId, "packageId");
            journeyId = id(journeyId, "journeyId");
            runId = id(runId, "runId");
            scope = Objects.requireNonNull(scope, "scope");
            packageHash = sha256(packageHash, "packageHash");
            runHash = sha256(runHash, "runHash");
            reviewerSubject = token(reviewerSubject, "reviewerSubject", 160);
            items = uniqueList(items, 256, FindingReviewItem::findingId, "items");
            if (items.isEmpty()) {
                throw new IllegalArgumentException("Проверка человека не может быть пустой");
            }
            reviewedAt = Objects.requireNonNull(reviewedAt, "reviewedAt");
            serverReceiptId = token(serverReceiptId, "serverReceiptId", 200);
            serverReceiptHash = proofHash(serverReceiptHash, "serverReceiptHash");
        }
    }

    public record VerifiedHumanReview(
        HumanReviewClaim claim,
        String verifierId,
        Instant verifiedAt,
        String reviewHash,
        String idempotencyKey
    ) {
        public VerifiedHumanReview {
            claim = Objects.requireNonNull(claim, "claim");
            verifierId = token(verifierId, "verifierId", 160);
            verifiedAt = Objects.requireNonNull(verifiedAt, "verifiedAt");
            if (verifiedAt.isBefore(claim.reviewedAt())) {
                throw new IllegalArgumentException("verifiedAt раньше проверки человеком");
            }
            reviewHash = sha256(reviewHash, "reviewHash");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 200);
        }
    }

    private static void requirePlanPermissions(
        List<AllowedOrigin> origins,
        List<BrowserActionKind> actions,
        List<InputDataClass> data,
        List<SanitizedText> objectives,
        List<SanitizedText> stopConditions
    ) {
        if (origins.isEmpty() || actions.isEmpty() || objectives.isEmpty() || stopConditions.isEmpty()) {
            throw new IllegalArgumentException("План обязан задать домены, действия, цели и условия остановки");
        }
        if (actions.stream().anyMatch(value -> value.destructive() || value == BrowserActionKind.CUSTOM)) {
            throw new IllegalArgumentException("Опасное или неизвестное действие нельзя разрешить планом");
        }
        if (data.isEmpty() || data.stream().anyMatch(value -> !value.safeForInput())) {
            throw new IllegalArgumentException("План может разрешать только безопасные классы входных данных");
        }
    }

    private static void requireRunShape(
        JourneyState state,
        VerifiedSessionReceipt opened,
        List<ActionTraceEntry> trace,
        VerifiedSessionClosedReceipt closed,
        StopRecord stop
    ) {
        if (state == JourneyState.COMPLETED) {
            if (opened == null || closed == null || stop != null) {
                throw new IllegalArgumentException("Завершённый запуск обязан иметь две квитанции и не иметь остановки");
            }
            return;
        }
        if (state != JourneyState.POLICY_STOPPED
            && state != JourneyState.PRIVACY_STOPPED
            && state != JourneyState.EVIDENCE_INCOMPLETE) {
            throw new IllegalArgumentException("Недопустимое конечное состояние браузерного запуска");
        }
        if (stop == null) {
            throw new IllegalArgumentException("Остановленный запуск обязан объяснить причину");
        }
        if (opened == null) {
            if (closed != null || !trace.isEmpty()) {
                throw new IllegalArgumentException("До открытия сессии трасса и квитанция закрытия невозможны");
            }
        } else if (closed == null) {
            throw new IllegalArgumentException("Открытая сессия обязана иметь подтверждённое закрытие");
        }
    }

    private static <T> void requireSequence(List<T> values) {
        for (int index = 0; index < values.size(); index++) {
            int actual;
            T value = values.get(index);
            if (value instanceof ActionIntent action) {
                actual = action.sequence();
            } else if (value instanceof ActionTraceEntry entry) {
                actual = entry.sequence();
            } else {
                throw new IllegalArgumentException("Неизвестный тип последовательности");
            }
            if (actual != index + 1) {
                throw new IllegalArgumentException("Последовательность действий должна начинаться с 1 без пропусков");
            }
        }
    }

    static UUID id(UUID value, String field) {
        if (value == null || value.getMostSignificantBits() == 0L && value.getLeastSignificantBits() == 0L) {
            throw new IllegalArgumentException(field + " отсутствует");
        }
        return value;
    }

    static String text(String value, String field, int maximum) {
        String result = value == null ? "" : value.strip();
        if (result.isEmpty() || result.length() > maximum || result.indexOf('\0') >= 0) {
            throw new IllegalArgumentException(field + " отсутствует или превышает предел " + maximum);
        }
        return result;
    }

    static String token(String value, String field, int maximum) {
        String result = text(value, field, maximum);
        if (!TOKEN.matcher(result).matches()) {
            throw new IllegalArgumentException(field + " содержит запрещённые знаки");
        }
        return result;
    }

    static String sha256(String value, String field) {
        String result = value == null ? "" : value.strip().toLowerCase(Locale.ROOT);
        if (!SHA256.matcher(result).matches()) {
            throw new IllegalArgumentException(field + " не является SHA-256");
        }
        return result;
    }

    static String proofHash(String value, String field) {
        String result = sha256(value, field);
        if (ZERO_SHA256.equals(result) || EMPTY_SHA256.equals(result)) {
            throw new IllegalArgumentException(field + " не доказывает внешнюю проверку");
        }
        return result;
    }

    static String absoluteUri(String value, String field) {
        String result = text(value, field, 4_096);
        try {
            URI uri = URI.create(result);
            if (!uri.isAbsolute() || uri.getHost() == null || uri.getUserInfo() != null
                || !("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))) {
                throw new IllegalArgumentException(field + " должен быть безопасным абсолютным HTTP(S)-адресом");
            }
            return uri.toASCIIString();
        } catch (RuntimeException error) {
            throw new IllegalArgumentException(field + " должен быть безопасным абсолютным HTTP(S)-адресом", error);
        }
    }

    private static String normalizeHost(String value) {
        String host = text(value, "host", 253).toLowerCase(Locale.ROOT);
        try {
            host = IDN.toASCII(host, IDN.USE_STD3_ASCII_RULES).toLowerCase(Locale.ROOT);
        } catch (RuntimeException error) {
            throw new IllegalArgumentException("host имеет неверный формат", error);
        }
        if (!HOST.matcher(host).matches() || host.contains("..") || host.startsWith(".") || host.endsWith(".")) {
            throw new IllegalArgumentException("host имеет неверный формат");
        }
        return host;
    }

    private static String artifactRef(String value) {
        String result = token(value, "safeStorageRef", 500);
        if (!result.startsWith("artifact://sanitized/") || result.contains("..") || result.contains("@")) {
            throw new IllegalArgumentException("Разрешена только непрозрачная ссылка очищенного хранилища");
        }
        return result;
    }

    private static Duration duration(Duration value, String field, long minimumSeconds, long maximumSeconds) {
        if (value == null || value.toSeconds() < minimumSeconds || value.toSeconds() > maximumSeconds
            || value.getNano() != 0) {
            throw new IllegalArgumentException(field + " вне допустимого диапазона");
        }
        return value;
    }

    private static <T, K extends Comparable<? super K>> List<T> sortedUnique(
        List<T> values,
        int maximum,
        Function<T, K> key,
        String field
    ) {
        List<T> result = uniqueList(values, maximum, key, field);
        List<T> sorted = new ArrayList<>(result);
        sorted.sort(Comparator.comparing(key));
        return List.copyOf(sorted);
    }

    private static <T, K> List<T> uniqueList(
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
}
