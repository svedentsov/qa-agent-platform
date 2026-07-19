package com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata;

import reactor.core.publisher.Mono;

import java.time.DateTimeException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.*;

/** Полный J6: план → безопасное получение → проверка → привязка/выдача → доказанная очистка. */
public final class TestDataJourneyService {
    private final TestDataEvidenceVerifier evidenceVerifier;
    private final TestDataMaterializer materializer;
    private final TestDataValidator validator;
    private final TestDataStorage storage;
    private final TestDataBinder binder;
    private final TestDataJourneyRepository repository;
    private final TestDataHashing hashing;
    private final TestDataIntegrity integrity;
    private final TestDataSafetyPolicy safety;

    public TestDataJourneyService(
        TestDataEvidenceVerifier evidenceVerifier,
        TestDataMaterializer materializer,
        TestDataValidator validator,
        TestDataStorage storage,
        TestDataBinder binder,
        TestDataJourneyRepository repository,
        TestDataHashing hashing
    ) {
        this.evidenceVerifier = Objects.requireNonNull(evidenceVerifier, "evidenceVerifier");
        this.materializer = Objects.requireNonNull(materializer, "materializer");
        this.validator = Objects.requireNonNull(validator, "validator");
        this.storage = Objects.requireNonNull(storage, "storage");
        this.binder = Objects.requireNonNull(binder, "binder");
        this.repository = Objects.requireNonNull(repository, "repository");
        this.hashing = Objects.requireNonNull(hashing, "hashing");
        this.integrity = new TestDataIntegrity(hashing);
        this.safety = new TestDataSafetyPolicy();
    }

    public Mono<TestDataPlan> prepare(PreparePlanCommand command) {
        PreparePlanCommand value = Objects.requireNonNull(command, "command");
        String actionHash = hashing.policyActionHash(value);
        ReceiptVerificationRequest request = verificationRequest(
            value.policyVerificationRequestId(), VerificationKind.PRIVACY_POLICY, value.scope(), actionHash,
            value.policyClaim(), value.policyClaim().receiptDigest(), value.requestedAt());
        return verify(request, TestDataFailureCode.POLICY_UNKNOWN, TestDataFailureCode.POLICY_REJECTED)
            .map(verification -> buildPlan(value, verification))
            .flatMap(this::append);
    }

    public Mono<ProvisionedDataset> provision(ProvisionCommand command) {
        ProvisionCommand value = Objects.requireNonNull(command, "command");
        TestDataPlan plan = integrity.requirePlan(value.plan());
        requirePolicyCurrent(plan, value.requestedAt());
        String actionHash = hashing.provisionActionHash(plan, value.datasetId());
        return requireStored(plan).then(approvalForProvision(value, plan, actionHash))
            .flatMap(approval -> materialize(value, plan, actionHash)
                .flatMap(materialized -> validateAndStore(value, plan, approval, materialized)))
            .flatMap(this::append);
    }

    public Mono<IssuedDataset> issue(IssueCommand command) {
        IssueCommand value = Objects.requireNonNull(command, "command");
        TestDataPlan plan = integrity.requirePlan(value.plan());
        ProvisionedDataset provision = integrity.requireProvision(value.provision(), plan);
        if (!value.requestedAt().isBefore(plan.envelope().retentionExpiresAt())) {
            return Mono.error(failure(TestDataFailureCode.ISSUANCE_MISMATCH,
                "Нельзя выдать набор после окончания срока хранения"));
        }
        String bindingsHash = hashing.bindingsHash(value.bindings());
        BindingRequest bindingRequest = new BindingRequest(
            value.bindingVerificationRequestId(), provision.datasetId(), plan.envelope().planId(),
            plan.envelope().scope(), provision.envelope().lifecycleHash(),
            provision.materialization().manifestHash(), provision.storage().storageHandleHash(),
            bindingsHash, value.bindings(), value.requestedAt());
        return requireStored(plan, provision).then(binder.bind(bindingRequest))
            .switchIfEmpty(Mono.error(failure(TestDataFailureCode.BINDING_MISSING,
                "Средство привязки не вернуло квитанцию")))
            .flatMap(claim -> verifyClaim(
                value.bindingVerificationRequestId(), VerificationKind.BINDING, plan.envelope().scope(),
                hashing.hashCanonical(bindingRequest), claim, claim.receiptDigest(), value.requestedAt(),
                TestDataFailureCode.BINDING_UNKNOWN, TestDataFailureCode.BINDING_MISMATCH)
                .map(verification -> new VerifiedBinding(claim, verification)))
            .doOnNext(binding -> safety.requireBinding(bindingRequest, binding.claim()))
            .flatMap(binding -> issueStorage(value, plan, provision, binding))
            .map(issued -> buildIssued(value, plan, provision, issued))
            .flatMap(this::append);
    }

    public Mono<CleanupRecord> cleanup(CleanupCommand command) {
        CleanupCommand value = Objects.requireNonNull(command, "command");
        TestDataPlan plan = integrity.requirePlan(value.plan());
        ProvisionedDataset provision = integrity.requireProvision(value.provision(), plan);
        IssuedDataset issued = integrity.requireIssuance(value.issued(), provision);
        if (!value.retentionJobId().equals(provision.storage().retentionJobId())) {
            return Mono.error(failure(TestDataFailureCode.CLEANUP_FAILED,
                "Очистка относится к другой задаче хранения"));
        }
        String actionHash = hashing.cleanupActionHash(issued);
        ApprovalClaim approvalClaim = value.approvalClaim();
        ReceiptVerificationRequest approvalRequest = verificationRequest(
            value.approvalVerificationRequestId(), VerificationKind.APPROVAL, plan.envelope().scope(),
            actionHash, approvalClaim, approvalClaim.receiptDigest(), value.requestedAt());
        return requireStored(plan, provision, issued)
            .then(verify(approvalRequest, TestDataFailureCode.APPROVAL_UNKNOWN,
                TestDataFailureCode.APPROVAL_REJECTED))
            .map(verification -> {
                safety.requireApproval(
                    plan, approvalClaim, verification, actionHash, value.requestedBy(), value.requestedAt(),
                    ApprovalOperation.CLEANUP_DATASET, hashing);
                return new ApprovalProof(approvalClaim, verification);
            })
            .flatMap(approval -> cleanupStorage(value, plan, issued, actionHash)
                .map(cleanup -> buildCleanup(value, plan, issued, approval, cleanup)))
            .flatMap(this::append);
    }

    /** Положительный итог возможен только при наличии всей цепочки и фактической очистки. */
    public Mono<LifecycleDecision> assess(AssessCommand command) {
        AssessCommand value = Objects.requireNonNull(command, "command");
        TestDataPlan plan = integrity.requirePlan(value.plan());
        Optional<ProvisionedDataset> provision = value.provision()
            .map(item -> integrity.requireProvision(item, plan));
        Optional<IssuedDataset> issuance = value.issuance().map(item -> {
            ProvisionedDataset parent = provision.orElseThrow(() -> corrupt(
                "Выдача передана без документа подготовки набора"));
            return integrity.requireIssuance(item, parent);
        });
        Optional<CleanupRecord> cleanup = value.cleanup().map(item -> {
            IssuedDataset parent = issuance.orElseThrow(() -> corrupt(
                "Очистка передана без документа выдачи"));
            return integrity.requireCleanup(item, parent);
        });

        List<DecisionReason> unknown = new ArrayList<>();
        List<DecisionReason> blocked = new ArrayList<>();
        if (provision.isEmpty()) {
            if (plan.envelope().approvalRequired()) {
                unknown.add(DecisionReason.APPROVAL_CONFIRMATION_MISSING);
            }
            unknown.add(DecisionReason.MATERIALIZATION_CONFIRMATION_MISSING);
            unknown.add(DecisionReason.VALIDATION_CONFIRMATION_MISSING);
            unknown.add(DecisionReason.STORAGE_CONFIRMATION_MISSING);
        }
        if (issuance.isEmpty()) {
            unknown.add(DecisionReason.BINDING_CONFIRMATION_MISSING);
            unknown.add(DecisionReason.ISSUANCE_CONFIRMATION_MISSING);
        }
        if (cleanup.isEmpty()) {
            unknown.add(DecisionReason.CLEANUP_CONFIRMATION_MISSING);
            if (!value.evaluatedAt().isBefore(plan.envelope().retentionExpiresAt())) {
                blocked.add(DecisionReason.RETENTION_BREACH);
            }
        } else if (cleanup.orElseThrow().cleanup().cleanedAt()
            .isAfter(plan.envelope().retentionExpiresAt())) {
            blocked.add(DecisionReason.RETENTION_BREACH);
        }
        DecisionStatus status = !unknown.isEmpty()
            ? DecisionStatus.UNKNOWN
            : !blocked.isEmpty() ? DecisionStatus.BLOCKED : DecisionStatus.SUCCEEDED;
        List<DecisionReason> reasons = new ArrayList<>(unknown);
        reasons.addAll(blocked);
        LifecycleDocument latest = cleanup.<LifecycleDocument>map(item -> item)
            .orElseGet(() -> issuance.<LifecycleDocument>map(item -> item)
                .orElseGet(() -> provision.<LifecycleDocument>map(item -> item).orElse(plan)));
        LifecycleDecision decision = buildDecision(value, plan, latest, status, reasons);
        integrity.requireDecision(decision);
        List<LifecycleDocument> stored = new ArrayList<>();
        stored.add(plan);
        provision.ifPresent(stored::add);
        issuance.ifPresent(stored::add);
        cleanup.ifPresent(stored::add);
        return requireStored(stored.toArray(LifecycleDocument[]::new)).then(append(decision));
    }

    private TestDataPlan buildPlan(PreparePlanCommand command, ReceiptVerification verification) {
        safety.requireAllowed(command, verification);
        boolean approvalRequired = safety.requiresApproval(command);
        Instant retentionExpiresAt;
        try {
            retentionExpiresAt = command.requestedAt().plusSeconds(command.retentionSeconds());
        } catch (DateTimeException | ArithmeticException error) {
            throw failure(TestDataFailureCode.INVALID_PLAN, "Срок хранения выходит за допустимые границы", error);
        }
        DocumentEnvelope envelope = envelope(
            command.planId(), command.planId(), Optional.empty(), command.scope(), DocumentKind.PLAN,
            approvalRequired ? LifecycleState.APPROVAL_REQUIRED : LifecycleState.PLANNED,
            command.strategy(), command.sourceClass(), command.sensitivity(), approvalRequired,
            ZERO_SHA256, ZERO_SHA256, verification.receiptHash(), Optional.empty(), retentionExpiresAt,
            CheckStatus.NOT_EVALUATED, CheckStatus.NOT_EVALUATED, CheckStatus.NOT_EVALUATED,
            CleanupStatus.NOT_APPLICABLE, command.idempotencyKey(), command.requestedAt());
        TestDataPlan draft = new TestDataPlan(
            envelope, command.journeyId(), command.purpose(), command.sourceSnapshotHash(), command.schemaHash(),
            command.constraintsHash(), command.requestedRows(), command.deterministicSeed(), command.storageClass(),
            command.mutationMode(), command.retentionSeconds(), command.policyClaim(), verification,
            command.requestedBy());
        TestDataPlan plan = withEnvelope(draft, withHash(envelope, hashing.lifecycleHash(draft)));
        integrity.requirePlan(plan);
        return plan;
    }

    private Mono<Optional<ApprovalProof>> approvalForProvision(
        ProvisionCommand command,
        TestDataPlan plan,
        String actionHash
    ) {
        if (!plan.envelope().approvalRequired()) {
            if (command.approvalClaim().isPresent()) {
                return Mono.error(failure(TestDataFailureCode.APPROVAL_SCOPE_MISMATCH,
                    "Безопасный синтетический путь не принимает лишнее разрешение"));
            }
            return Mono.just(Optional.empty());
        }
        ApprovalClaim claim = command.approvalClaim().orElseThrow(() -> failure(
            TestDataFailureCode.APPROVAL_REQUIRED,
            "Реальные данные, маскирование, подмножество или опасное действие требуют разрешения"));
        ReceiptVerificationRequest request = verificationRequest(
            command.approvalVerificationRequestId(), VerificationKind.APPROVAL, plan.envelope().scope(),
            actionHash, claim, claim.receiptDigest(), command.requestedAt());
        return verify(request, TestDataFailureCode.APPROVAL_UNKNOWN, TestDataFailureCode.APPROVAL_REJECTED)
            .map(verification -> {
                safety.requireApproval(
                    plan, claim, verification, actionHash, command.requestedBy(), command.requestedAt(),
                    safety.provisionOperation(plan), hashing);
                return Optional.of(new ApprovalProof(claim, verification));
            });
    }

    private Mono<VerifiedMaterialization> materialize(
        ProvisionCommand command,
        TestDataPlan plan,
        String actionHash
    ) {
        MaterializationRequest request = new MaterializationRequest(
            command.documentId(), command.datasetId(), plan.envelope().planId(), plan.envelope().scope(),
            plan.envelope().lifecycleHash(), plan.envelope().strategy(), plan.envelope().sourceClass(),
            plan.sourceSnapshotHash(), plan.schemaHash(), plan.constraintsHash(), plan.requestedRows(),
            plan.deterministicSeed(), plan.policyClaim().maskingPolicyHash(), plan.mutationMode(),
            actionHash, command.requestedAt());
        return materializer.materialize(request)
            .switchIfEmpty(Mono.error(failure(TestDataFailureCode.MATERIALIZATION_MISSING,
                "Средство подготовки данных не вернуло манифест")))
            .flatMap(claim -> {
                if (claim.producedAt().isBefore(command.requestedAt())) {
                    return Mono.error(failure(TestDataFailureCode.MATERIALIZATION_MISMATCH,
                        "Манифест создан раньше запроса"));
                }
                safety.requireMaterialization(request, plan, claim);
                return verifyClaim(
                    command.materializationVerificationRequestId(), VerificationKind.MATERIALIZATION,
                    plan.envelope().scope(), hashing.hashCanonical(request), claim, claim.receiptDigest(),
                    command.requestedAt(), TestDataFailureCode.MATERIALIZATION_UNKNOWN,
                    TestDataFailureCode.MATERIALIZATION_MISMATCH)
                    .map(verification -> new VerifiedMaterialization(claim, verification));
            });
    }

    private Mono<ProvisionedDataset> validateAndStore(
        ProvisionCommand command,
        TestDataPlan plan,
        Optional<ApprovalProof> approval,
        VerifiedMaterialization materialized
    ) {
        MaterializationClaim claim = materialized.claim();
        String materializationClaimHash = hashing.claimHash(claim);
        ValidationRequest request = new ValidationRequest(
            command.validationVerificationRequestId(), plan.envelope().planId(), claim.datasetId(),
            plan.envelope().scope(), plan.envelope().lifecycleHash(), materializationClaimHash,
            claim.manifestHash(), plan.schemaHash(), plan.constraintsHash(), plan.policyClaim().policyHash(),
            plan.envelope().strategy(), claim.rowCount(), plan.policyClaim().minimumQualityScore(),
            command.requestedAt());
        return validator.validate(request)
            .switchIfEmpty(Mono.error(failure(TestDataFailureCode.VALIDATION_MISSING,
                "Средство проверки не вернуло квитанцию")))
            .flatMap(validation -> verifyClaim(
                command.validationVerificationRequestId(), VerificationKind.VALIDATION,
                plan.envelope().scope(), hashing.hashCanonical(request), validation, validation.receiptDigest(),
                command.requestedAt(), TestDataFailureCode.VALIDATION_UNKNOWN,
                TestDataFailureCode.VALIDATION_FAILED)
                .map(verification -> new VerifiedValidation(validation, verification)))
            .doOnNext(validation -> safety.requireValidation(plan, claim, validation.claim()))
            .flatMap(validation -> store(command, plan, materialized, validation)
                .map(stored -> buildProvision(command, plan, approval, materialized, validation, stored)));
    }

    private Mono<VerifiedStorage> store(
        ProvisionCommand command,
        TestDataPlan plan,
        VerifiedMaterialization materialized,
        VerifiedValidation validation
    ) {
        MaterializationClaim material = materialized.claim();
        StoreRequest request = new StoreRequest(
            command.storageVerificationRequestId(), material.datasetId(), plan.envelope().planId(),
            plan.envelope().scope(), plan.envelope().lifecycleHash(), material.manifestHash(),
            material.contentHash(), validation.verification().receiptHash(), plan.storageClass(),
            plan.envelope().retentionExpiresAt(), command.requestedAt());
        return storage.store(request)
            .switchIfEmpty(Mono.error(failure(TestDataFailureCode.STORAGE_MISSING,
                "Хранилище не вернуло квитанцию")))
            .flatMap(claim -> verifyClaim(
                command.storageVerificationRequestId(), VerificationKind.STORAGE, plan.envelope().scope(),
                hashing.hashCanonical(request), claim, claim.receiptDigest(), command.requestedAt(),
                TestDataFailureCode.STORAGE_UNKNOWN, TestDataFailureCode.STORAGE_MISMATCH)
                .map(verification -> new VerifiedStorage(claim, verification)))
            .doOnNext(stored -> safety.requireStorage(plan, material, validation.claim(), stored.claim()));
    }

    private ProvisionedDataset buildProvision(
        ProvisionCommand command,
        TestDataPlan plan,
        Optional<ApprovalProof> approval,
        VerifiedMaterialization materialized,
        VerifiedValidation validation,
        VerifiedStorage stored
    ) {
        String evidence = hashing.evidenceChainHash(
            materialized.verification().receiptHash(), validation.verification().receiptHash(),
            stored.verification().receiptHash());
        Optional<String> approvalHash = approval.map(item -> item.verification().receiptHash());
        DocumentEnvelope envelope = envelope(
            command.documentId(), plan.envelope().planId(), Optional.of(plan.envelope().documentId()),
            plan.envelope().scope(), DocumentKind.PROVISION, LifecycleState.AVAILABLE,
            plan.envelope().strategy(), plan.envelope().sourceClass(), plan.envelope().sensitivity(),
            plan.envelope().approvalRequired(), ZERO_SHA256, plan.envelope().lifecycleHash(), evidence,
            approvalHash, plan.envelope().retentionExpiresAt(), CheckStatus.PASSED, CheckStatus.PASSED,
            CheckStatus.PASSED, CleanupStatus.NOT_APPLICABLE, command.idempotencyKey(), stored.claim().storedAt());
        ProvisionedDataset draft = new ProvisionedDataset(
            envelope, command.datasetId(), plan.envelope().lifecycleHash(), plan.schemaHash(),
            plan.constraintsHash(), plan.policyClaim().policyHash(), approval, materialized.claim(),
            materialized.verification(), validation.claim(), validation.verification(), stored.claim(),
            stored.verification(), command.requestedBy());
        ProvisionedDataset result = withEnvelope(draft, withHash(envelope, hashing.lifecycleHash(draft)));
        integrity.requireProvision(result, plan);
        return result;
    }

    private Mono<VerifiedIssuance> issueStorage(
        IssueCommand command,
        TestDataPlan plan,
        ProvisionedDataset provision,
        VerifiedBinding binding
    ) {
        String audienceHash = hashing.audienceHash(command.bindings());
        IssuanceRequest request = new IssuanceRequest(
            command.issuanceVerificationRequestId(), provision.datasetId(), plan.envelope().planId(),
            plan.envelope().scope(), provision.envelope().lifecycleHash(), binding.claim().bindingReceiptId(),
            hashing.claimHash(binding.claim()),
            provision.storage().storageHandleHash(), audienceHash, plan.envelope().retentionExpiresAt(),
            command.requestedAt());
        return storage.issue(request)
            .switchIfEmpty(Mono.error(failure(TestDataFailureCode.ISSUANCE_MISSING,
                "Хранилище не вернуло квитанцию выдачи")))
            .flatMap(claim -> verifyClaim(
                command.issuanceVerificationRequestId(), VerificationKind.ISSUANCE,
                plan.envelope().scope(), hashing.hashCanonical(request), claim, claim.receiptDigest(),
                command.requestedAt(), TestDataFailureCode.ISSUANCE_UNKNOWN,
                TestDataFailureCode.ISSUANCE_MISMATCH)
                .map(verification -> new VerifiedIssuance(binding, claim, verification)))
            .doOnNext(issued -> safety.requireIssuance(request, binding.claim(), issued.claim()));
    }

    private IssuedDataset buildIssued(
        IssueCommand command,
        TestDataPlan plan,
        ProvisionedDataset provision,
        VerifiedIssuance issued
    ) {
        String evidence = hashing.evidenceChainHash(
            issued.binding().verification().receiptHash(), issued.verification().receiptHash());
        DocumentEnvelope parent = provision.envelope();
        DocumentEnvelope envelope = envelope(
            command.documentId(), parent.planId(), Optional.of(parent.documentId()), parent.scope(),
            DocumentKind.ISSUANCE, LifecycleState.ISSUED, parent.strategy(), parent.sourceClass(),
            parent.sensitivity(), parent.approvalRequired(), ZERO_SHA256, parent.lifecycleHash(), evidence,
            parent.approvalReceiptHash(), parent.retentionExpiresAt(), CheckStatus.PASSED, CheckStatus.PASSED,
            CheckStatus.PASSED, CleanupStatus.NOT_APPLICABLE, command.idempotencyKey(), issued.claim().issuedAt());
        IssuedDataset draft = new IssuedDataset(
            envelope, provision.datasetId(), parent.documentId(), parent.lifecycleHash(),
            provision.materialization().manifestHash(), provision.materialization().contentHash(),
            provision.storage().storageHandleHash(), command.bindings(), issued.binding().claim(),
            issued.binding().verification(), issued.claim(), issued.verification(), command.requestedBy());
        IssuedDataset result = withEnvelope(draft, withHash(envelope, hashing.lifecycleHash(draft)));
        integrity.requireIssuance(result, provision);
        return result;
    }

    private Mono<VerifiedCleanup> cleanupStorage(
        CleanupCommand command,
        TestDataPlan plan,
        IssuedDataset issued,
        String actionHash
    ) {
        CleanupRequest request = new CleanupRequest(
            command.cleanupVerificationRequestId(), issued.datasetId(), plan.envelope().planId(),
            plan.envelope().scope(), issued.envelope().lifecycleHash(), issued.manifestHash(),
            issued.contentHash(), issued.storageHandleHash(), command.retentionJobId(), actionHash,
            command.requestedAt());
        return storage.cleanup(request)
            .switchIfEmpty(Mono.error(failure(TestDataFailureCode.CLEANUP_MISSING,
                "Хранилище не вернуло квитанцию фактической очистки")))
            .flatMap(claim -> verifyClaim(
                command.cleanupVerificationRequestId(), VerificationKind.CLEANUP, plan.envelope().scope(),
                hashing.hashCanonical(request), claim, claim.receiptDigest(), command.requestedAt(),
                TestDataFailureCode.CLEANUP_UNKNOWN, TestDataFailureCode.CLEANUP_FAILED)
                .map(verification -> new VerifiedCleanup(claim, verification)))
            .doOnNext(cleanup -> safety.requireCleanup(request, cleanup.claim()));
    }

    private CleanupRecord buildCleanup(
        CleanupCommand command,
        TestDataPlan plan,
        IssuedDataset issued,
        ApprovalProof approval,
        VerifiedCleanup cleanup
    ) {
        DocumentEnvelope parent = issued.envelope();
        DocumentEnvelope envelope = envelope(
            command.documentId(), parent.planId(), Optional.of(parent.documentId()), parent.scope(),
            DocumentKind.CLEANUP, LifecycleState.CLEANED, parent.strategy(), parent.sourceClass(),
            parent.sensitivity(), true, ZERO_SHA256, parent.lifecycleHash(), cleanup.verification().receiptHash(),
            Optional.of(approval.verification().receiptHash()), parent.retentionExpiresAt(),
            CheckStatus.PASSED, CheckStatus.PASSED, CheckStatus.PASSED, CleanupStatus.DELETED,
            command.idempotencyKey(), cleanup.claim().cleanedAt());
        CleanupRecord draft = new CleanupRecord(
            envelope, issued.datasetId(), issued.envelope().documentId(), issued.envelope().lifecycleHash(),
            issued.manifestHash(), issued.contentHash(), issued.storageHandleHash(), approval,
            cleanup.claim(), cleanup.verification(), command.requestedBy());
        CleanupRecord result = withEnvelope(draft, withHash(envelope, hashing.lifecycleHash(draft)));
        integrity.requireCleanup(result, issued);
        return result;
    }

    private LifecycleDecision buildDecision(
        AssessCommand command,
        TestDataPlan plan,
        LifecycleDocument latest,
        DecisionStatus status,
        List<DecisionReason> reasons
    ) {
        DocumentEnvelope parent = latest.envelope();
        LifecycleState state = switch (status) {
            case SUCCEEDED -> LifecycleState.SUCCEEDED;
            case BLOCKED -> LifecycleState.BLOCKED;
            case UNKNOWN -> LifecycleState.UNKNOWN;
        };
        DocumentEnvelope envelope = envelope(
            command.documentId(), plan.envelope().planId(), Optional.of(parent.documentId()),
            plan.envelope().scope(), DocumentKind.DECISION, state, plan.envelope().strategy(),
            plan.envelope().sourceClass(), plan.envelope().sensitivity(), parent.approvalRequired(),
            ZERO_SHA256, parent.lifecycleHash(), parent.lifecycleHash(), parent.approvalReceiptHash(),
            plan.envelope().retentionExpiresAt(), parent.privacyStatus(), parent.constraintsStatus(),
            parent.qualityStatus(), parent.cleanupStatus(), command.idempotencyKey(), command.evaluatedAt());
        LifecycleDecision draft = new LifecycleDecision(
            envelope, status, reasons, parent.documentId(), parent.lifecycleHash(), command.evaluatedAt(),
            command.requestedBy());
        return withEnvelope(draft, withHash(envelope, hashing.lifecycleHash(draft)));
    }

    private ReceiptVerificationRequest verificationRequest(
        UUID requestId,
        VerificationKind kind,
        Scope scope,
        String actionHash,
        Object claim,
        String receiptDigest,
        Instant requestedAt
    ) {
        return new ReceiptVerificationRequest(
            requestId, kind, scope, actionHash, hashing.claimHash(claim), receiptDigest, requestedAt);
    }

    private Mono<ReceiptVerification> verifyClaim(
        UUID requestId,
        VerificationKind kind,
        Scope scope,
        String actionHash,
        Object claim,
        String receiptDigest,
        Instant requestedAt,
        TestDataFailureCode missingCode,
        TestDataFailureCode rejectedCode
    ) {
        return verify(verificationRequest(
            requestId, kind, scope, actionHash, claim, receiptDigest, requestedAt), missingCode, rejectedCode);
    }

    private Mono<ReceiptVerification> verify(
        ReceiptVerificationRequest request,
        TestDataFailureCode missingCode,
        TestDataFailureCode rejectedCode
    ) {
        return evidenceVerifier.verify(request)
            .switchIfEmpty(Mono.error(failure(missingCode, "Проверяющий не вернул обязательную квитанцию")))
            .map(value -> integrity.requireVerification(
                request, value, request.requestedAt(), missingCode, rejectedCode));
    }

    private void requirePolicyCurrent(TestDataPlan plan, Instant at) {
        if (at.isBefore(plan.policyClaim().validFrom())
            || !at.isBefore(plan.policyClaim().expiresAt())
            || !at.isBefore(plan.policyVerification().expiresAt())) {
            throw failure(TestDataFailureCode.POLICY_UNKNOWN,
                "К моменту получения данных политика или её квитанция истекла");
        }
    }

    private <T extends LifecycleDocument> Mono<T> append(T document) {
        return repository.append(document)
            .switchIfEmpty(Mono.error(failure(TestDataFailureCode.STORAGE_UNAVAILABLE,
                "Хранилище J6 не подтвердило запись")))
            .map(stored -> {
                if (!stored.equals(document)) {
                    throw failure(TestDataFailureCode.IDEMPOTENCY_CONFLICT,
                        "Хранилище вернуло другой документ для ключа повтора");
                }
                return stored;
            });
    }

    private Mono<Void> requireStored(LifecycleDocument... documents) {
        Mono<Void> result = Mono.empty();
        for (LifecycleDocument document : documents) {
            result = result.then(repository.requireStored(Objects.requireNonNull(document, "document")));
        }
        return result;
    }

    private DocumentEnvelope envelope(
        UUID documentId,
        UUID planId,
        Optional<UUID> parentDocumentId,
        Scope scope,
        DocumentKind kind,
        LifecycleState state,
        TestDataStrategy strategy,
        DataSourceClass sourceClass,
        DataSensitivity sensitivity,
        boolean approvalRequired,
        String lifecycleHash,
        String previousHash,
        String evidenceReceiptHash,
        Optional<String> approvalReceiptHash,
        Instant retentionExpiresAt,
        CheckStatus privacyStatus,
        CheckStatus constraintsStatus,
        CheckStatus qualityStatus,
        CleanupStatus cleanupStatus,
        String idempotencyKey,
        Instant createdAt
    ) {
        return new DocumentEnvelope(
            documentId, planId, parentDocumentId, scope, kind, state, strategy, sourceClass, sensitivity,
            approvalRequired, lifecycleHash, previousHash, evidenceReceiptHash, approvalReceiptHash,
            retentionExpiresAt, privacyStatus, constraintsStatus, qualityStatus, cleanupStatus,
            idempotencyKey, createdAt);
    }

    private DocumentEnvelope withHash(DocumentEnvelope value, String lifecycleHash) {
        return envelope(
            value.documentId(), value.planId(), value.parentDocumentId(), value.scope(), value.kind(),
            value.state(), value.strategy(), value.sourceClass(), value.sensitivity(), value.approvalRequired(),
            lifecycleHash, value.previousHash(), value.evidenceReceiptHash(), value.approvalReceiptHash(),
            value.retentionExpiresAt(), value.privacyStatus(), value.constraintsStatus(), value.qualityStatus(),
            value.cleanupStatus(), value.idempotencyKey(), value.createdAt());
    }

    private TestDataPlan withEnvelope(TestDataPlan value, DocumentEnvelope envelope) {
        return new TestDataPlan(
            envelope, value.journeyId(), value.purpose(), value.sourceSnapshotHash(), value.schemaHash(),
            value.constraintsHash(), value.requestedRows(), value.deterministicSeed(), value.storageClass(),
            value.mutationMode(), value.retentionSeconds(), value.policyClaim(), value.policyVerification(),
            value.requestedBy());
    }

    private ProvisionedDataset withEnvelope(ProvisionedDataset value, DocumentEnvelope envelope) {
        return new ProvisionedDataset(
            envelope, value.datasetId(), value.planHash(), value.schemaHash(), value.constraintsHash(),
            value.policyHash(), value.approval(), value.materialization(), value.materializationVerification(),
            value.validation(), value.validationVerification(), value.storage(), value.storageVerification(),
            value.requestedBy());
    }

    private IssuedDataset withEnvelope(IssuedDataset value, DocumentEnvelope envelope) {
        return new IssuedDataset(
            envelope, value.datasetId(), value.provisionDocumentId(), value.provisionHash(), value.manifestHash(),
            value.contentHash(), value.storageHandleHash(), value.bindings(), value.binding(),
            value.bindingVerification(), value.issuance(), value.issuanceVerification(), value.requestedBy());
    }

    private CleanupRecord withEnvelope(CleanupRecord value, DocumentEnvelope envelope) {
        return new CleanupRecord(
            envelope, value.datasetId(), value.issuanceDocumentId(), value.issuanceHash(), value.manifestHash(),
            value.contentHash(), value.storageHandleHash(), value.approval(), value.cleanup(),
            value.cleanupVerification(), value.requestedBy());
    }

    private LifecycleDecision withEnvelope(LifecycleDecision value, DocumentEnvelope envelope) {
        return new LifecycleDecision(
            envelope, value.status(), value.reasons(), value.latestDocumentId(), value.latestDocumentHash(),
            value.evaluatedAt(), value.requestedBy());
    }

    private TestDataJourneyException corrupt(String message) {
        return failure(TestDataFailureCode.DOCUMENT_INTEGRITY_FAILED, message);
    }

    private TestDataJourneyException failure(TestDataFailureCode code, String message) {
        return new TestDataJourneyException(code, message);
    }

    private TestDataJourneyException failure(TestDataFailureCode code, String message, Throwable cause) {
        return new TestDataJourneyException(code, message, cause);
    }

    private record VerifiedMaterialization(MaterializationClaim claim, ReceiptVerification verification) {
    }

    private record VerifiedValidation(ValidationClaim claim, ReceiptVerification verification) {
    }

    private record VerifiedStorage(StorageClaim claim, ReceiptVerification verification) {
    }

    private record VerifiedBinding(BindingClaim claim, ReceiptVerification verification) {
    }

    private record VerifiedIssuance(
        VerifiedBinding binding,
        IssuanceClaim claim,
        ReceiptVerification verification
    ) {
    }

    private record VerifiedCleanup(CleanupClaim claim, ReceiptVerification verification) {
    }
}
