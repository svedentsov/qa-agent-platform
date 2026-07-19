package com.svedentsov.qa.orchestration.runtime.improvement.canary;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationTimeSource;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

import static com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.*;
import static com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryOperationalRecords.*;

/** Сквозной управляемый пробный запуск: оценка, люди, группа, наблюдение и откат. */
public final class CanaryService {

    public static final String ROUTE_CONTEXT_KEY = "agentLearningCanaryRoute";

    private final LearningEvaluationResultPort evaluationPort;
    private final HumanApprovalVerifier approvalVerifier;
    private final CanaryObservationPort observationPort;
    private final CanaryRollbackPort rollbackPort;
    private final EmergencyStopVerifier emergencyStopVerifier;
    private final CanaryRepository repository;
    private final CanaryHashing hashing;
    private final CanaryPolicy policy;
    private final CanaryIntegrity integrity;
    private final CanaryAuthorityReceiptStore authorityReceiptStore;
    private final CanaryRouteOutcomeStore routeOutcomeStore;
    private final OrchestrationTimeSource timeSource;
    private final OrchestrationIdSource idSource;
    private final CanaryMetrics metrics;

    public CanaryService(
        LearningEvaluationResultPort evaluationPort,
        HumanApprovalVerifier approvalVerifier,
        CanaryObservationPort observationPort,
        CanaryRollbackPort rollbackPort,
        EmergencyStopVerifier emergencyStopVerifier,
        CanaryRepository repository,
        CanaryHashing hashing
    ) {
        this(evaluationPort, approvalVerifier, observationPort, rollbackPort,
            emergencyStopVerifier, repository, hashing,
            unavailableAuthorityStore(), unavailableOutcomeStore(),
            new SystemOrchestrationTimeSource(), new SystemOrchestrationIdSource(),
            CanaryMetrics.noop());
    }

    CanaryService(
        LearningEvaluationResultPort evaluationPort,
        HumanApprovalVerifier approvalVerifier,
        CanaryObservationPort observationPort,
        CanaryRollbackPort rollbackPort,
        EmergencyStopVerifier emergencyStopVerifier,
        CanaryRepository repository,
        CanaryHashing hashing,
        CanaryAuthorityReceiptStore authorityReceiptStore,
        CanaryRouteOutcomeStore routeOutcomeStore
    ) {
        this(
            evaluationPort, approvalVerifier, observationPort, rollbackPort,
            emergencyStopVerifier, repository, hashing, authorityReceiptStore,
            routeOutcomeStore, new SystemOrchestrationTimeSource(),
            new SystemOrchestrationIdSource(), CanaryMetrics.noop());
    }

    CanaryService(
        LearningEvaluationResultPort evaluationPort,
        HumanApprovalVerifier approvalVerifier,
        CanaryObservationPort observationPort,
        CanaryRollbackPort rollbackPort,
        EmergencyStopVerifier emergencyStopVerifier,
        CanaryRepository repository,
        CanaryHashing hashing,
        CanaryAuthorityReceiptStore authorityReceiptStore,
        CanaryRouteOutcomeStore routeOutcomeStore,
        OrchestrationTimeSource timeSource,
        OrchestrationIdSource idSource
    ) {
        this(
            evaluationPort, approvalVerifier, observationPort, rollbackPort,
            emergencyStopVerifier, repository, hashing, authorityReceiptStore,
            routeOutcomeStore, timeSource, idSource, CanaryMetrics.noop());
    }

    CanaryService(
        LearningEvaluationResultPort evaluationPort,
        HumanApprovalVerifier approvalVerifier,
        CanaryObservationPort observationPort,
        CanaryRollbackPort rollbackPort,
        EmergencyStopVerifier emergencyStopVerifier,
        CanaryRepository repository,
        CanaryHashing hashing,
        CanaryAuthorityReceiptStore authorityReceiptStore,
        CanaryRouteOutcomeStore routeOutcomeStore,
        OrchestrationTimeSource timeSource,
        OrchestrationIdSource idSource,
        CanaryMetrics metrics
    ) {
        this.evaluationPort = Objects.requireNonNull(evaluationPort, "evaluationPort");
        this.approvalVerifier = Objects.requireNonNull(approvalVerifier, "approvalVerifier");
        this.observationPort = Objects.requireNonNull(observationPort, "observationPort");
        this.rollbackPort = Objects.requireNonNull(rollbackPort, "rollbackPort");
        this.emergencyStopVerifier = Objects.requireNonNull(emergencyStopVerifier, "emergencyStopVerifier");
        this.repository = Objects.requireNonNull(repository, "repository");
        this.hashing = Objects.requireNonNull(hashing, "hashing");
        this.policy = new CanaryPolicy(hashing);
        this.integrity = new CanaryIntegrity(hashing);
        this.authorityReceiptStore = Objects.requireNonNull(authorityReceiptStore, "authorityReceiptStore");
        this.routeOutcomeStore = Objects.requireNonNull(routeOutcomeStore, "routeOutcomeStore");
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
        this.idSource = Objects.requireNonNull(idSource, "idSource");
        this.metrics = Objects.requireNonNull(metrics, "metrics");
    }

    public Mono<CanaryPlan> plan(UUID planId) {
        return findPlan(planId);
    }

    public Mono<CanaryPlan> start(StartCanaryCommand command) {
        StartCanaryCommand value = Objects.requireNonNull(command, "command");
        EvaluationQuery draft = new EvaluationQuery(
            value.scope(), value.candidate(), value.asOf(), ZERO_SHA256);
        EvaluationQuery query = new EvaluationQuery(
            draft.scope(), draft.candidate(), draft.asOf(), hashing.evaluationQueryHash(draft));
        return metrics.observe(CanaryMetrics.Operation.START, readEvaluation(query)
            .map(read -> policy.requireUsableEvaluation(value, query, read))
            .flatMap(evaluation -> verifyApproval(value.approvalClaim())
                .map(approval -> {
                    Instant effectiveAt = approval.verifiedAt().isAfter(value.asOf())
                        ? approval.verifiedAt()
                        : value.asOf();
                    StartCanaryCommand effective = new StartCanaryCommand(
                        value.planId(), value.scope(), value.candidate(), value.cohort(),
                        value.rollbackPolicy(), value.approvalClaim(), effectiveAt);
                    return policy.plan(effective, evaluation, approval);
                }))
            .flatMap(plan -> repository.isEmergencyStopped(plan.scope(), plan.candidate().candidateId())
                .switchIfEmpty(storageFailure("Не удалось проверить аварийное отключение"))
                .flatMap(stopped -> stopped
                    ? Mono.error(new CanaryException(
                        CanaryFailureCode.EMERGENCY_STOP_ACTIVE,
                        "Пробный запуск запрещён действующим аварийным отключением"))
                    : appendPlan(plan))));
    }

    public Mono<ExposureReceipt> admit(ExposureCommand command) {
        ExposureCommand value = Objects.requireNonNull(command, "command");
        return metrics.observe(CanaryMetrics.Operation.ADMIT, findPlan(value.planId())
            .flatMap(plan -> {
                ExposureReceipt routed = policy.exposure(plan, value);
                if (routed.decision() != ExposureDecision.ADMITTED) {
                    return Mono.just(routed);
                }
                return repository.isEmergencyStopped(plan.scope(), plan.candidate().candidateId())
                    .switchIfEmpty(storageFailure("Не удалось проверить аварийное отключение"))
                    .flatMap(stopped -> stopped
                        ? Mono.just(policy.stoppedExposure(plan, value))
                        : repository.isPlanActive(plan.planId())
                            .switchIfEmpty(storageFailure("Не удалось проверить аварийное отключение"))
                            .flatMap(active -> !active
                                ? Mono.just(policy.inactiveExposure(plan, value))
                                : repository.appendExposure(plan, routed)
                            .switchIfEmpty(storageFailure("Использование пробной версии не записано"))
                                    .map(stored -> requireSameExposure(plan, routed, stored))));
            }));
    }

    /** Executes exactly one branch and records the completed call before exposing its result. */
    public <T> Mono<T> execute(
        ExposureCommand command,
        Mono<T> baselineOperation,
        Mono<T> candidateOperation,
        ToIntFunction<T> qualityBasisPoints,
        Predicate<T> criticalIncident
    ) {
        return execute(
            command, baselineOperation, candidateOperation, null, null,
            qualityBasisPoints, criticalIncident);
    }

    /** Same boundary with exact executor-owned artifact references for persisted route evidence. */
    public <T> Mono<T> execute(
        ExposureCommand command,
        Mono<T> baselineOperation,
        Mono<T> candidateOperation,
        String baselineArtifactRef,
        String candidateArtifactRef,
        ToIntFunction<T> qualityBasisPoints,
        Predicate<T> criticalIncident
    ) {
        ExposureCommand value = Objects.requireNonNull(command, "command");
        Mono<T> baseline = Objects.requireNonNull(baselineOperation, "baselineOperation");
        Mono<T> candidate = Objects.requireNonNull(candidateOperation, "candidateOperation");
        ToIntFunction<T> quality = Objects.requireNonNull(qualityBasisPoints, "qualityBasisPoints");
        Predicate<T> critical = Objects.requireNonNull(criticalIncident, "criticalIncident");
        return metrics.observe(CanaryMetrics.Operation.EXECUTE, findPlan(value.planId())
            .flatMap(plan -> admit(value).flatMap(receipt -> Mono.defer(() -> {
                boolean useCandidate = receipt.decision() == ExposureDecision.ADMITTED;
                RouteArm arm = useCandidate ? RouteArm.CANARY : RouteArm.CONTROL;
                String baselineRef = baselineArtifactRef == null
                    ? plan.evaluation().baselineVersionRef()
                    : CanaryContracts.immutableRef(baselineArtifactRef, "baselineArtifactRef");
                String candidateRef = candidateArtifactRef == null
                    ? plan.candidate().versionRef()
                    : CanaryContracts.immutableRef(candidateArtifactRef, "candidateArtifactRef");
                if (baselineRef.equals(candidateRef)) {
                    return Mono.error(new CanaryException(
                        CanaryFailureCode.INTEGRITY_MISMATCH,
                        "Контрольная и пробная ветви указывают на один артефакт"));
                }
                String versionRef = useCandidate ? candidateRef : baselineRef;
                Instant startedAt = timeSource.now();
                Mono<T> selected = useCandidate ? candidate : baseline;
                Map<String, String> context = Map.of(
                    "planId", plan.planId().toString(),
                    "exposureId", receipt.exposureId().toString(),
                    "arm", arm.name(),
                    "selectedVersionRef", versionRef,
                    "admissionDecision", receipt.decision().name());
                return selected
                    .flatMap(result -> appendOutcome(
                            plan, receipt, arm, versionRef, true,
                            safeQuality(quality, result), safeCritical(critical, result), startedAt)
                        .thenReturn(result))
                    .onErrorResume(error -> appendOutcome(
                            plan, receipt, arm, versionRef, false, 0,
                            useCandidate, startedAt)
                        .then(Mono.error(error)))
                    .contextWrite(reactorContext -> reactorContext.put(ROUTE_CONTEXT_KEY, context));
            }))));
    }

    /** Issues one server-owned human signature. The role comes only from trusted authorities. */
    public Mono<ApprovalSignature> issueApprovalSignature(
        PromotionApprovalClaim claim,
        String trustedSubject,
        List<String> trustedAuthorities,
        Instant now
    ) {
        PromotionApprovalClaim value = Objects.requireNonNull(claim, "claim");
        String subject = CanaryContracts.token(trustedSubject, "trustedSubject", 160);
        Instant issuedAt = Objects.requireNonNull(now, "now");
        ApprovalRole role = trustedApprovalRole(trustedAuthorities);
        if (issuedAt.isBefore(value.issuedAt()) || !issuedAt.isBefore(value.expiresAt())
            || !hashing.approvalPayloadHash(value).equals(value.payloadHash())
            || !serverSanitizedText(value.reason().value()).equals(value.reason())) {
            return Mono.error(new CanaryException(
                CanaryFailureCode.APPROVAL_REJECTED,
                "Сервер не может подписать повреждённое или просроченное согласование"));
        }
        boolean subjectDeclared = value.signatures().stream()
            .anyMatch(signature -> signature.role() == role && signature.subject().equals(subject));
        if (!subjectDeclared) {
            return Mono.error(new CanaryException(
                CanaryFailureCode.APPROVAL_REJECTED,
                "Подписант и его серверная роль не совпадают с согласованием"));
        }
        return authorityReceiptStore.find(
                AuthorityReceiptKind.HUMAN_APPROVAL, value.approvalId(), role.name(), subject)
            .switchIfEmpty(Mono.defer(() -> {
                String receiptId = idSource.next("canary-rollback-receipt").toString();
                String receiptHash = authorityReceiptHash(
                    AuthorityReceiptKind.HUMAN_APPROVAL, receiptId, value.approvalId(),
                    value.candidateId(), null, null, role.name(), subject,
                    value.payloadHash(), issuedAt, value.expiresAt());
                return authorityReceiptStore.append(new AuthorityReceipt(
                    receiptId, AuthorityReceiptKind.HUMAN_APPROVAL, value.approvalId(),
                    value.candidateId(), null, null, role.name(), subject,
                    value.payloadHash(), issuedAt, value.expiresAt(), receiptHash));
            }))
            .flatMap(receipt -> receipt.payloadHash().equals(value.payloadHash())
                && value.expiresAt().equals(receipt.expiresAt())
                ? Mono.just(new ApprovalSignature(
                    role, subject, value.payloadHash(), receipt.issuedAt(),
                    receipt.receiptId(), receipt.receiptHash()))
                : Mono.error(new CanaryException(
                    CanaryFailureCode.IDEMPOTENCY_CONFLICT,
                    "Повтор согласования относится к другому содержимому")));
    }

    /** Rebuilds an emergency claim from trusted server identity and persists its authority first. */
    public Mono<EmergencyStopResult> issueEmergencyStop(
        EmergencyStopClaim requested,
        String trustedSubject,
        List<String> trustedAuthorities,
        Instant now
    ) {
        EmergencyStopClaim request = Objects.requireNonNull(requested, "requested");
        String subject = CanaryContracts.token(trustedSubject, "trustedSubject", 160);
        requireEmergencyAuthority(trustedAuthorities);
        Instant requestedAt = Objects.requireNonNull(now, "now");
        SanitizedText reason = serverSanitizedText(request.reason().value());
        String role = EmergencyAuthorityRole.ORCHESTRATION_ADMIN.name();
        return authorityReceiptStore.find(
                AuthorityReceiptKind.EMERGENCY_STOP, request.stopId(), role, subject)
            .flatMap(receipt -> emergencyClaim(request, subject, reason, receipt)
                .flatMap(claim -> emergencyStop(claim)))
            .switchIfEmpty(Mono.defer(() -> {
                String receiptId = idSource.next("canary-emergency-stop-receipt").toString();
                String contentHash = emergencyContentHash(
                    request.stopId(), request.target(), subject, reason, requestedAt);
                String receiptHash = authorityReceiptHash(
                    AuthorityReceiptKind.EMERGENCY_STOP, receiptId, request.stopId(),
                    request.target().candidateId(), request.target().tenantId(),
                    request.target().projectId(), role, subject, contentHash, requestedAt, null);
                EmergencyStopClaim draft = new EmergencyStopClaim(
                    request.stopId(), request.target(), EmergencyAuthorityRole.ORCHESTRATION_ADMIN,
                    subject, reason, requestedAt, receiptId, receiptHash, ZERO_SHA256);
                String payloadHash = hashing.emergencyPayloadHash(draft);
                AuthorityReceipt receipt = new AuthorityReceipt(
                    receiptId, AuthorityReceiptKind.EMERGENCY_STOP, request.stopId(),
                    request.target().candidateId(), request.target().tenantId(),
                    request.target().projectId(), role, subject, payloadHash,
                    requestedAt, null, receiptHash);
                return authorityReceiptStore.append(receipt)
                    .flatMap(stored -> emergencyClaim(request, subject, reason, stored))
                    .flatMap(this::emergencyStop);
            }));
    }

    public Mono<MonitoringResult> monitor(MonitorCommand command) {
        MonitorCommand value = Objects.requireNonNull(command, "command");
        return metrics.observe(CanaryMetrics.Operation.MONITOR, findPlan(value.planId())
            .flatMap(plan -> {
                ObservationQuery draft = new ObservationQuery(
                    plan.planId(), plan.planHash(), value.asOf(), ZERO_SHA256);
                ObservationQuery query = new ObservationQuery(
                    draft.planId(), draft.planHash(), draft.asOf(), hashing.observationQueryHash(draft));
                return readObservation(query)
                    .map(read -> policy.monitoring(plan, value, read))
                    .flatMap(record -> repository.appendMonitoring(plan, record)
                        .switchIfEmpty(storageFailure("Результат наблюдения не записан"))
                        .map(stored -> requireSameMonitoring(plan, record, stored)))
                    .flatMap(record -> {
                        if (record.decision() != MonitoringDecision.ROLLBACK_REQUIRED) {
                            return Mono.just(new MonitoringResult(record, null));
                        }
                        UUID rollbackId = CanaryPolicy.automaticRollbackId(
                            record.monitoringId(), plan.planId());
                        RollbackCommand rollback = policy.rollbackCommand(
                            plan, rollbackId, record.reason(), record.recordHash(), value.asOf());
                        return executeRollback(plan, rollback)
                            .map(receipt -> new MonitoringResult(record, receipt));
                    });
            }));
    }

    public Mono<EmergencyStopResult> emergencyStop(EmergencyStopClaim claim) {
        EmergencyStopClaim value = Objects.requireNonNull(claim, "claim");
        return metrics.observe(CanaryMetrics.Operation.EMERGENCY_STOP, verifyEmergencyStop(value)
            .map(verified -> policy.emergencyStop(value, verified))
            .flatMap(expected -> repository.appendEmergencyStop(expected)
                .switchIfEmpty(storageFailure("Аварийное отключение не записано"))
                .map(stored -> {
                    integrity.requireEmergencyStop(stored);
                    if (!stored.equals(expected)) {
                        throw new CanaryException(CanaryFailureCode.STORAGE_REJECTED,
                            "Хранилище вернуло другое аварийное отключение");
                    }
                    return stored;
                }))
            .flatMap(stop -> repository.findActivePlans(stop.verified().claim().target())
                .concatMap(plan -> {
                    integrity.requirePlan(plan);
                    UUID rollbackId = CanaryPolicy.automaticRollbackId(
                        stop.verified().claim().stopId(), plan.planId());
                    RollbackCommand rollback = policy.rollbackCommand(
                        plan, rollbackId, MonitoringReason.EMERGENCY_STOP,
                        stop.recordHash(), stop.effectiveAt());
                    return attemptRollback(plan, rollback)
                        .onErrorResume(error -> Mono.just(RollbackAttempt.unrecorded(error)));
                })
                .collectList()
                .flatMap(attempts -> {
                    if (attempts.stream().anyMatch(attempt -> !attempt.failureRecorded())) {
                        return Mono.error(new CanaryException(
                            CanaryFailureCode.STORAGE_REJECTED,
                            "Не удалось сохранить часть результатов аварийного отката"));
                    }
                    List<RollbackReceipt> receipts = attempts.stream()
                        .map(RollbackAttempt::receipt)
                        .filter(Objects::nonNull)
                        .toList();
                    List<RollbackFailureRecord> failures = attempts.stream()
                        .map(RollbackAttempt::failure)
                        .filter(Objects::nonNull)
                        .toList();
                    return Mono.just(new EmergencyStopResult(stop, receipts, failures));
                })));
    }

    private Mono<CanaryPlan> appendPlan(CanaryPlan plan) {
        integrity.requirePlan(plan);
        return repository.appendPlan(plan)
            .switchIfEmpty(storageFailure("План пробного запуска не записан"))
            .map(stored -> {
                integrity.requirePlan(stored);
                if (!stored.equals(plan)) {
                    throw new CanaryException(CanaryFailureCode.STORAGE_REJECTED,
                        "Хранилище вернуло другой план пробного запуска");
                }
                return stored;
            });
    }

    private Mono<CanaryPlan> findPlan(UUID planId) {
        return repository.findPlan(planId)
            .switchIfEmpty(Mono.error(new CanaryException(
                CanaryFailureCode.PLAN_NOT_FOUND, "План пробного запуска не найден")))
            .map(plan -> {
                integrity.requirePlan(plan);
                return plan;
            });
    }

    private Mono<RollbackReceipt> executeRollback(CanaryPlan plan, RollbackCommand command) {
        return metrics.observe(CanaryMetrics.Operation.ROLLBACK, attemptRollback(plan, command)
            .flatMap(attempt -> attempt.receipt() == null
                ? Mono.error(attempt.error())
                : Mono.just(attempt.receipt())));
    }

    Mono<RollbackReceipt> recoverRollback(RollbackCommand command) {
        RollbackCommand value = Objects.requireNonNull(command, "command");
        return findPlan(value.planId())
            .flatMap(plan -> {
                integrity.requireRollbackCommand(plan, value);
                return executeRollback(plan, value);
            });
    }

    private Mono<RollbackAttempt> attemptRollback(CanaryPlan plan, RollbackCommand command) {
        try {
            integrity.requireRollbackCommand(plan, command);
        } catch (RuntimeException error) {
            return Mono.error(error);
        }
        Mono<RollbackReceipt> operation = repository.reserveRollback(plan, command)
            .switchIfEmpty(storageFailure("Команда автоматического отката не записана"))
            .flatMap(reservation -> {
                return invokeRollback(command)
                    .flatMap(receipt -> {
                        try {
                            integrity.requireRollback(plan, command, receipt);
                            return Mono.just(receipt);
                        } catch (RuntimeException error) {
                            return Mono.error(error);
                        }
                    })
                    .flatMap(receipt -> {
                    integrity.requireRollback(plan, command, receipt);
                    return repository.appendRollbackReceipt(plan, reservation, receipt)
                        .switchIfEmpty(storageFailure("Квитанция автоматического отката не записана"))
                        .map(stored -> {
                            integrity.requireRollback(plan, command, stored);
                            if (!stored.equals(receipt)) {
                                throw new CanaryException(CanaryFailureCode.STORAGE_REJECTED,
                                    "Хранилище вернуло другую квитанцию отката");
                            }
                            return stored;
                        });
                });
            });
        return operation
            .map(RollbackAttempt::completed)
            .onErrorResume(error -> appendRollbackFailure(plan, command, error)
                .map(failure -> RollbackAttempt.failed(failure, error)));
    }

    private Mono<RollbackFailureRecord> appendRollbackFailure(
        CanaryPlan plan,
        RollbackCommand command,
        Throwable error
    ) {
        RollbackFailureRecord failure = policy.rollbackFailure(
            command, error, command.requestedAt());
        return repository.appendRollbackFailure(plan, failure)
            .switchIfEmpty(storageFailure("Сбой автоматического отката не записан"));
    }

    private Mono<EvaluationReadResult> readEvaluation(EvaluationQuery query) {
        return Mono.defer(() -> {
            Mono<EvaluationReadResult> read = evaluationPort.read(query);
            return read == null ? Mono.just(EvaluationReadResult.unavailable(query.asOf())) : read;
        }).switchIfEmpty(Mono.just(EvaluationReadResult.missing(query.asOf())))
            .onErrorReturn(EvaluationReadResult.unavailable(query.asOf()));
    }

    private Mono<ObservationReadResult> readObservation(ObservationQuery query) {
        return Mono.defer(() -> {
            Mono<ObservationReadResult> read = observationPort.read(query);
            return read == null ? Mono.just(ObservationReadResult.unavailable(query.asOf())) : read;
        }).switchIfEmpty(Mono.just(ObservationReadResult.missing(query.asOf())))
            .onErrorReturn(ObservationReadResult.unavailable(query.asOf()));
    }

    private Mono<VerifiedHumanApproval> verifyApproval(PromotionApprovalClaim claim) {
        return Mono.defer(() -> {
            Mono<VerifiedHumanApproval> verified = approvalVerifier.verify(claim);
            return verified == null ? Mono.empty() : verified;
        }).switchIfEmpty(Mono.error(new CanaryException(
            CanaryFailureCode.APPROVAL_REJECTED, "Сервер не подтвердил подписи людей")))
            .onErrorMap(error -> error instanceof CanaryException ? error : new CanaryException(
                CanaryFailureCode.APPROVAL_REJECTED, "Не удалось проверить подписи людей", error));
    }

    private Mono<VerifiedEmergencyStop> verifyEmergencyStop(EmergencyStopClaim claim) {
        return Mono.defer(() -> {
            Mono<VerifiedEmergencyStop> verified = emergencyStopVerifier.verify(claim);
            return verified == null ? Mono.empty() : verified;
        }).switchIfEmpty(Mono.error(new CanaryException(
            CanaryFailureCode.APPROVAL_REJECTED,
            "Сервер не подтвердил право аварийного отключения")))
            .onErrorMap(error -> error instanceof CanaryException ? error : new CanaryException(
                CanaryFailureCode.APPROVAL_REJECTED,
                "Не удалось проверить право аварийного отключения", error));
    }

    private Mono<RollbackReceipt> invokeRollback(RollbackCommand command) {
        return Mono.defer(() -> {
            Mono<RollbackReceipt> receipt = rollbackPort.rollback(command);
            return receipt == null ? Mono.empty() : receipt;
        }).switchIfEmpty(Mono.error(new CanaryException(
            CanaryFailureCode.ROLLBACK_REJECTED,
            "Исполнитель отката не вернул квитанцию")));
    }

    private Mono<Void> appendOutcome(
        CanaryPlan plan,
        ExposureReceipt exposure,
        RouteArm arm,
        String versionRef,
        boolean successful,
        int qualityBasisPoints,
        boolean criticalIncident,
        Instant startedAt
    ) {
        Instant completedAt = timeSource.now();
        long latencyMillis = Math.max(0L, Math.min(86_400_000L,
            Duration.between(startedAt, completedAt).toMillis()));
        UUID outcomeId = UUID.nameUUIDFromBytes(
            ("canary-route-outcome:" + exposure.exposureId()).getBytes(StandardCharsets.UTF_8));
        RouteOutcome draft = new RouteOutcome(
            outcomeId, exposure.exposureId(), plan.planId(), plan.planHash(), arm,
            exposure.decision(), versionRef, successful, latencyMillis,
            qualityBasisPoints, criticalIncident, startedAt, completedAt, completedAt,
            ZERO_SHA256);
        RouteOutcome outcome = new RouteOutcome(
            draft.outcomeId(), draft.exposureId(), draft.planId(), draft.planHash(), draft.arm(),
            draft.admissionDecision(), draft.selectedVersionRef(), draft.successful(),
            draft.latencyMillis(), draft.qualityBasisPoints(), draft.criticalIncident(),
            draft.startedAt(), draft.completedAt(), draft.recordedAt(), routeOutcomeHash(draft));
        return routeOutcomeStore.append(outcome)
            .switchIfEmpty(storageFailure("Результат пробного вызова не записан"))
            .flatMap(stored -> stored.equals(outcome)
                ? Mono.empty()
                : storageFailure("Хранилище вернуло другой результат пробного вызова"));
    }

    private String routeOutcomeHash(RouteOutcome value) {
        Map<String, Object> proof = new LinkedHashMap<>();
        proof.put("outcomeId", value.outcomeId());
        proof.put("exposureId", value.exposureId());
        proof.put("planId", value.planId());
        proof.put("planHash", value.planHash());
        proof.put("arm", value.arm());
        proof.put("admissionDecision", value.admissionDecision());
        proof.put("selectedVersionRef", value.selectedVersionRef());
        proof.put("successful", value.successful());
        proof.put("latencyMillis", value.latencyMillis());
        proof.put("qualityBasisPoints", value.qualityBasisPoints());
        proof.put("criticalIncident", value.criticalIncident());
        proof.put("startedAt", value.startedAt());
        proof.put("completedAt", value.completedAt());
        proof.put("recordedAt", value.recordedAt());
        return hashing.encode(proof).documentHash();
    }

    private <T> int safeQuality(ToIntFunction<T> scorer, T result) {
        try {
            return Math.max(0, Math.min(10_000, scorer.applyAsInt(result)));
        } catch (RuntimeException ignored) {
            return 0;
        }
    }

    private <T> boolean safeCritical(Predicate<T> predicate, T result) {
        try {
            return predicate.test(result);
        } catch (RuntimeException ignored) {
            return true;
        }
    }

    private ApprovalRole trustedApprovalRole(List<String> authorities) {
        Set<String> normalized = normalizeAuthorities(authorities);
        boolean owner = normalized.contains("ORCHESTRATION_IMPROVEMENT_OWNER");
        boolean reviewer = normalized.contains("ORCHESTRATION_QA_REVIEWER");
        if (owner == reviewer) {
            throw new CanaryException(
                CanaryFailureCode.APPROVAL_REJECTED,
                "Серверная личность должна иметь ровно одну роль согласования");
        }
        return owner ? ApprovalRole.IMPROVEMENT_OWNER : ApprovalRole.INDEPENDENT_QA_REVIEWER;
    }

    private void requireEmergencyAuthority(List<String> authorities) {
        Set<String> normalized = normalizeAuthorities(authorities);
        if (normalized.stream().noneMatch(Set.of(
            "ORCHESTRATION_ADMIN", "ROLE_ADMIN", "ROLE_DEV",
            "AGENTOPS_ADMIN", "ROLE_AGENTOPS_ADMIN")::contains)) {
            throw new CanaryException(
                CanaryFailureCode.APPROVAL_REJECTED,
                "Аварийное отключение доступно только доверенному администратору");
        }
    }

    private Set<String> normalizeAuthorities(List<String> authorities) {
        return (authorities == null ? List.<String>of() : authorities).stream()
            .filter(Objects::nonNull)
            .map(value -> value.trim().toUpperCase(Locale.ROOT))
            .filter(value -> !value.isBlank())
            .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    private SanitizedText serverSanitizedText(String value) {
        String safe = AgentRuntimeRedactor.redactText(value == null ? "" : value).trim();
        Map<String, Object> proof = Map.of(
            "sanitizerVersion", "canary-safe-text-v1",
            "value", safe);
        return new SanitizedText(safe, hashing.encode(proof).documentHash());
    }

    private String authorityReceiptHash(
        AuthorityReceiptKind kind,
        String receiptId,
        UUID operationId,
        UUID candidateId,
        String tenantId,
        UUID projectId,
        String authorityRole,
        String subject,
        String boundHash,
        Instant issuedAt,
        Instant expiresAt
    ) {
        Map<String, Object> proof = new LinkedHashMap<>();
        proof.put("receiptId", receiptId);
        proof.put("kind", kind.name());
        proof.put("operationId", operationId);
        proof.put("candidateId", candidateId);
        proof.put("tenantId", tenantId);
        proof.put("projectId", projectId);
        proof.put("authorityRole", authorityRole);
        proof.put("subject", subject);
        proof.put("boundHash", boundHash);
        proof.put("issuedAt", issuedAt);
        proof.put("expiresAt", expiresAt);
        return hashing.encode(proof).documentHash();
    }

    private String emergencyContentHash(
        UUID stopId,
        EmergencyTarget target,
        String subject,
        SanitizedText reason,
        Instant requestedAt
    ) {
        Map<String, Object> proof = new LinkedHashMap<>();
        proof.put("stopId", stopId);
        proof.put("target", target);
        proof.put("subject", subject);
        proof.put("reason", reason);
        proof.put("requestedAt", requestedAt);
        return hashing.encode(proof).documentHash();
    }

    private Mono<EmergencyStopClaim> emergencyClaim(
        EmergencyStopClaim requested,
        String subject,
        SanitizedText reason,
        AuthorityReceipt receipt
    ) {
        String expectedReceiptHash = authorityReceiptHash(
            AuthorityReceiptKind.EMERGENCY_STOP, receipt.receiptId(), requested.stopId(),
            requested.target().candidateId(), requested.target().tenantId(),
            requested.target().projectId(), EmergencyAuthorityRole.ORCHESTRATION_ADMIN.name(),
            subject, emergencyContentHash(
                requested.stopId(), requested.target(), subject, reason, receipt.issuedAt()),
            receipt.issuedAt(), null);
        EmergencyStopClaim draft = new EmergencyStopClaim(
            requested.stopId(), requested.target(), EmergencyAuthorityRole.ORCHESTRATION_ADMIN,
            subject, reason, receipt.issuedAt(), receipt.receiptId(),
            receipt.receiptHash(), ZERO_SHA256);
        String payloadHash = hashing.emergencyPayloadHash(draft);
        if (!expectedReceiptHash.equals(receipt.receiptHash())
            || !payloadHash.equals(receipt.payloadHash())) {
            return Mono.error(new CanaryException(
                CanaryFailureCode.IDEMPOTENCY_CONFLICT,
                "Повтор аварийного отключения относится к другому содержимому"));
        }
        return Mono.just(new EmergencyStopClaim(
            draft.stopId(), draft.target(), draft.authorityRole(), draft.adminSubject(),
            draft.reason(), draft.requestedAt(), draft.serverReceiptId(),
            draft.serverReceiptHash(), payloadHash));
    }

    private static CanaryAuthorityReceiptStore unavailableAuthorityStore() {
        return new CanaryAuthorityReceiptStore() {
            @Override
            public Mono<AuthorityReceipt> append(AuthorityReceipt receipt) {
                return Mono.error(new IllegalStateException("Authority receipt store is unavailable"));
            }

            @Override
            public Mono<AuthorityReceipt> find(String receiptId) {
                return Mono.empty();
            }

            @Override
            public Mono<AuthorityReceipt> find(
                AuthorityReceiptKind kind, UUID operationId, String authorityRole, String subject
            ) {
                return Mono.empty();
            }
        };
    }

    private static CanaryRouteOutcomeStore unavailableOutcomeStore() {
        return new CanaryRouteOutcomeStore() {
            @Override
            public Mono<RouteOutcome> append(RouteOutcome outcome) {
                return Mono.error(new IllegalStateException("Route outcome store is unavailable"));
            }

            @Override
            public Flux<RouteOutcome> findWindow(UUID planId, Instant recordedUntil) {
                return Flux.empty();
            }
        };
    }

    private ExposureReceipt requireSameExposure(
        CanaryPlan plan,
        ExposureReceipt expected,
        ExposureReceipt stored
    ) {
        integrity.requireExposure(plan, stored);
        if (!expected.equals(stored)) {
            throw new CanaryException(CanaryFailureCode.STORAGE_REJECTED,
                "Хранилище вернуло другую квитанцию использования");
        }
        return stored;
    }

    private MonitoringRecord requireSameMonitoring(
        CanaryPlan plan,
        MonitoringRecord expected,
        MonitoringRecord stored
    ) {
        integrity.requireMonitoring(plan, stored);
        if (!expected.equals(stored)) {
            throw new CanaryException(CanaryFailureCode.STORAGE_REJECTED,
                "Хранилище вернуло другое решение наблюдения");
        }
        return stored;
    }

    private <T> Mono<T> storageFailure(String message) {
        return Mono.error(new CanaryException(CanaryFailureCode.STORAGE_REJECTED, message));
    }

    private record RollbackAttempt(
        RollbackReceipt receipt,
        RollbackFailureRecord failure,
        Throwable error,
        boolean failureRecorded
    ) {
        static RollbackAttempt completed(RollbackReceipt receipt) {
            return new RollbackAttempt(receipt, null, null, true);
        }

        static RollbackAttempt failed(RollbackFailureRecord failure, Throwable error) {
            return new RollbackAttempt(null, failure, error, true);
        }

        static RollbackAttempt unrecorded(Throwable error) {
            return new RollbackAttempt(null, null, error, false);
        }
    }
}
