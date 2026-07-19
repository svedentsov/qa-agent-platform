package com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata;

import com.fasterxml.jackson.databind.ObjectMapper;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.*;

/** Детерминированные внешние порты для модульных и PostgreSQL-проверок J6. */
final class TestDataJourneyFixture {
    static final String REQUESTER = "qa-user";
    static final String APPROVER = "privacy-officer";
    static final Instant BASE = Instant.parse("2026-07-11T10:00:00Z");

    final TestDataHashing hashing = new TestDataHashing(new ObjectMapper().findAndRegisterModules());
    final Scope scope;
    final Map<VerificationKind, VerificationVerdict> verdicts = new EnumMap<>(VerificationKind.class);
    CheckStatus schemaStatus = CheckStatus.PASSED;
    CheckStatus constraintsStatus = CheckStatus.PASSED;
    CheckStatus qualityStatus = CheckStatus.PASSED;
    CheckStatus privacyStatus = CheckStatus.PASSED;
    CheckStatus identifierStatus = CheckStatus.PASSED;
    CleanupStatus cleanupStatus = CleanupStatus.DELETED;
    CheckStatus residualStatus = CheckStatus.PASSED;

    private final TestDataJourneyRepository repository;

    TestDataJourneyFixture(Scope scope, TestDataJourneyRepository repository) {
        this.scope = scope;
        this.repository = repository;
    }

    TestDataJourneyFixture() {
        this(new Scope(
            UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "tenant-a",
            UUID.randomUUID(), UUID.randomUUID()), new InMemoryRepository());
    }

    TestDataJourneyService service() {
        TestDataEvidenceVerifier evidence = request -> Mono.just(verification(request));
        TestDataMaterializer materializer = request -> Mono.just(materialization(request));
        TestDataValidator validator = request -> Mono.just(validation(request));
        TestDataBinder binder = request -> Mono.just(binding(request));
        TestDataStorage storage = new TestDataStorage() {
            @Override
            public Mono<StorageClaim> store(StoreRequest request) {
                return Mono.just(storage(request));
            }

            @Override
            public Mono<IssuanceClaim> issue(IssuanceRequest request) {
                return Mono.just(issuance(request));
            }

            @Override
            public Mono<CleanupClaim> cleanup(CleanupRequest request) {
                return Mono.just(cleanupClaim(request));
            }
        };
        return new TestDataJourneyService(
            evidence, materializer, validator, storage, binder, repository, hashing);
    }

    PreparePlanCommand planCommand(
        TestDataStrategy strategy,
        DataSourceClass sourceClass,
        DataSensitivity sensitivity,
        String idempotencyKey
    ) {
        return planCommand(UUID.randomUUID(), scope, strategy, sourceClass, sensitivity, idempotencyKey);
    }

    PreparePlanCommand planCommand(
        UUID planId,
        Scope commandScope,
        TestDataStrategy strategy,
        DataSourceClass sourceClass,
        DataSensitivity sensitivity,
        String idempotencyKey
    ) {
        String maskingHash = strategy == TestDataStrategy.MASKED ? hash("mask-policy") : "";
        PrivacyPolicyClaim policy = new PrivacyPolicyClaim(
            "privacy.j6", 1, hash("privacy-policy"), List.of(TestDataStrategy.values()),
            List.of(DataSourceClass.NONE, DataSourceClass.GENERATED, DataSourceClass.NON_PRODUCTION_REAL,
                DataSourceClass.PRODUCTION_REAL),
            List.of(DataSensitivity.PUBLIC, DataSensitivity.INTERNAL, DataSensitivity.CONFIDENTIAL,
                DataSensitivity.PERSONAL, DataSensitivity.SPECIAL_CATEGORY, DataSensitivity.SECRET),
            List.of(StorageClass.EPHEMERAL_TEST, StorageClass.ENCRYPTED_TEST, StorageClass.QUARANTINE),
            10_000, 86_400, 0.80, true, false, true, maskingHash,
            BASE.minusSeconds(60), BASE.plusSeconds(86_400), hash("policy-receipt"));
        return new PreparePlanCommand(
            planId, UUID.randomUUID(), UUID.randomUUID(), commandScope, "Данные для проверки оплаты",
            strategy, sourceClass, sensitivity,
            sourceClass.realData() ? hash("source-snapshot") : ZERO_SHA256,
            hash("schema"), hash("constraints"), 100, "seed-416", StorageClass.ENCRYPTED_TEST,
            MutationMode.READ_ONLY, 3_600, policy, REQUESTER, idempotencyKey, BASE);
    }

    ProvisionCommand provisionCommand(
        TestDataPlan plan,
        UUID datasetId,
        Optional<ApprovalClaim> approval,
        String idempotencyKey
    ) {
        return new ProvisionCommand(
            UUID.randomUUID(), datasetId, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
            UUID.randomUUID(), plan, approval, REQUESTER, idempotencyKey, BASE.plusSeconds(10));
    }

    IssueCommand issueCommand(TestDataPlan plan, ProvisionedDataset provision, String idempotencyKey) {
        return new IssueCommand(
            UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), plan, provision,
            List.of(
                new BindingSpec("TC-101", "staging", "payment-data", plan.schemaHash()),
                new BindingSpec("TC-102", "staging", "refund-data", plan.schemaHash())),
            REQUESTER, idempotencyKey, BASE.plusSeconds(20));
    }

    CleanupCommand cleanupCommand(
        TestDataPlan plan,
        ProvisionedDataset provision,
        IssuedDataset issued,
        String idempotencyKey
    ) {
        String actionHash = hashing.cleanupActionHash(issued);
        ApprovalClaim approval = approval(
            plan, ApprovalOperation.CLEANUP_DATASET, actionHash, REQUESTER, BASE.plusSeconds(30));
        return new CleanupCommand(
            UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), plan, provision, issued, approval,
            provision.storage().retentionJobId(), REQUESTER, idempotencyKey, BASE.plusSeconds(30));
    }

    ApprovalClaim provisionApproval(TestDataPlan plan, UUID datasetId, Instant at) {
        return approval(
            plan,
            plan.mutationMode().dangerous()
                ? ApprovalOperation.MUTATE_SOURCE : ApprovalOperation.MATERIALIZE_REAL_DATA,
            hashing.provisionActionHash(plan, datasetId), REQUESTER, at);
    }

    ApprovalClaim approval(
        TestDataPlan plan,
        ApprovalOperation operation,
        String actionHash,
        String requester,
        Instant at
    ) {
        return new ApprovalClaim(
            UUID.randomUUID(), operation, actionHash, hashing.scopeHash(plan.envelope().scope()),
            plan.policyClaim().policyHash(), requester, APPROVER, hash("authority"),
            at.minusSeconds(1), at.plusSeconds(600), hash("approval-" + actionHash));
    }

    Lifecycle fullSyntheticLifecycle() {
        TestDataJourneyService service = service();
        TestDataPlan plan = service.prepare(planCommand(
            TestDataStrategy.SYNTHETIC, DataSourceClass.NONE, DataSensitivity.INTERNAL, "plan-1")).block();
        ProvisionedDataset provision = service.provision(provisionCommand(
            plan, UUID.randomUUID(), Optional.empty(), "provision-1")).block();
        IssuedDataset issued = service.issue(issueCommand(plan, provision, "issue-1")).block();
        CleanupRecord cleanup = service.cleanup(cleanupCommand(plan, provision, issued, "cleanup-1")).block();
        return new Lifecycle(service, plan, provision, issued, cleanup);
    }

    private ReceiptVerification verification(ReceiptVerificationRequest request) {
        VerificationVerdict verdict = verdicts.getOrDefault(request.kind(), VerificationVerdict.VERIFIED);
        Instant verifiedAt = request.requestedAt().plusMillis(1);
        ReceiptVerification draft = new ReceiptVerification(
            request.requestId(), request.kind(), request.actionHash(), request.claimHash(),
            request.externalReceiptDigest(), verdict, "j6-evidence-verifier-v1", hash("verification-evidence"),
            verifiedAt, verifiedAt.plusSeconds(86_400), ZERO_SHA256);
        return new ReceiptVerification(
            draft.requestId(), draft.kind(), draft.actionHash(), draft.claimHash(), draft.externalReceiptDigest(),
            draft.verdict(), draft.verifierId(), draft.verificationEvidenceHash(), draft.verifiedAt(),
            draft.expiresAt(), hashing.verificationHash(draft));
    }

    private MaterializationClaim materialization(MaterializationRequest request) {
        String manifestHash = hashing.hashCanonical(Map.of(
            "datasetId", request.datasetId(),
            "planHash", request.planHash(),
            "strategy", request.strategy(),
            "source", request.sourceSnapshotHash(),
            "schema", request.schemaHash(),
            "constraints", request.constraintsHash(),
            "rows", request.requestedRows(),
            "seed", request.deterministicSeed()));
        return new MaterializationClaim(
            request.datasetId(), request.planId(), request.scope(), request.strategy(),
            request.sourceSnapshotHash(), request.schemaHash(), request.constraintsHash(), hash("content"),
            manifestHash, request.requestedRows(), request.deterministicSeed(), request.maskingPolicyHash(),
            hash("quarantine-handle"), "j6-materializer-v1", request.requestedAt().plusSeconds(1),
            hash("materialization-receipt"));
    }

    private ValidationClaim validation(ValidationRequest request) {
        CheckStatus masking = request.strategy() == TestDataStrategy.MASKED
            ? CheckStatus.PASSED : CheckStatus.NOT_EVALUATED;
        return new ValidationClaim(
            request.datasetId(), request.manifestHash(), request.schemaHash(), request.constraintsHash(),
            request.expectedRows(), schemaStatus, constraintsStatus, qualityStatus, privacyStatus,
            identifierStatus, masking, constraintsStatus == CheckStatus.PASSED ? 0 : 1, 0,
            request.strategy() == TestDataStrategy.MASKED ? 3 : 0, 0.95,
            "j6-validator-v1", hash("validation-evidence"), request.requestedAt().plusSeconds(2),
            hash("validation-receipt"));
    }

    private StorageClaim storage(StoreRequest request) {
        return new StorageClaim(
            request.datasetId(), request.manifestHash(), request.contentHash(), request.storageClass(),
            hash("storage-handle"), CheckStatus.PASSED, CheckStatus.PASSED, "retention-job-416",
            request.retentionExpiresAt(), request.requestedAt().plusSeconds(3), hash("storage-receipt"));
    }

    private BindingClaim binding(BindingRequest request) {
        return new BindingClaim(
            UUID.randomUUID(), request.datasetId(), request.manifestHash(), request.bindingsHash(),
            request.bindings().size(), CheckStatus.PASSED, "j6-binder-v1",
            request.requestedAt().plusSeconds(1), hash("binding-receipt"));
    }

    private IssuanceClaim issuance(IssuanceRequest request) {
        return new IssuanceClaim(
            UUID.randomUUID(), request.datasetId(), request.bindingReceiptId(), request.storageHandleHash(),
            request.audienceHash(), hash("access-grant"), CheckStatus.PASSED,
            request.requestedAt().plusSeconds(2), request.retentionExpiresAt(), hash("issuance-receipt"));
    }

    private CleanupClaim cleanupClaim(CleanupRequest request) {
        return new CleanupClaim(
            UUID.randomUUID(), request.datasetId(), request.manifestHash(), request.contentHash(),
            request.storageHandleHash(), cleanupStatus, residualStatus,
            cleanupStatus == CleanupStatus.DELETED ? 1 : 0, "j6-cleaner-v1",
            request.requestedAt().plusSeconds(1), hash("cleanup-receipt"));
    }

    String hash(String value) {
        return hashing.sha256(value);
    }

    record Lifecycle(
        TestDataJourneyService service,
        TestDataPlan plan,
        ProvisionedDataset provision,
        IssuedDataset issued,
        CleanupRecord cleanup
    ) {
    }

    static final class InMemoryRepository implements TestDataJourneyRepository {
        private final Map<String, LifecycleDocument> documents = new LinkedHashMap<>();
        private final Map<UUID, LifecycleDocument> documentsById = new LinkedHashMap<>();

        @Override
        public synchronized <T extends LifecycleDocument> Mono<T> append(T document) {
            String key = document.envelope().scope().workspaceId() + ":"
                + document.envelope().kind() + ":" + document.envelope().idempotencyKey();
            LifecycleDocument existing = documents.get(key);
            if (existing != null && !existing.equals(document)) {
                return Mono.error(new TestDataJourneyException(
                    TestDataFailureCode.IDEMPOTENCY_CONFLICT, "Ключ повтора занят другим документом"));
            }
            documents.putIfAbsent(key, document);
            documentsById.putIfAbsent(document.envelope().documentId(), document);
            return Mono.just(document);
        }

        @Override
        public synchronized Mono<Void> requireStored(LifecycleDocument document) {
            LifecycleDocument existing = documentsById.get(document.envelope().documentId());
            return existing != null && existing.equals(document)
                ? Mono.empty()
                : Mono.error(new TestDataJourneyException(
                    TestDataFailureCode.DOCUMENT_INTEGRITY_FAILED,
                    "Документ отсутствует в тестовом неизменяемом хранилище"));
        }

        int size() {
            return documents.size();
        }
    }
}
