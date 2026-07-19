package com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/** Строгие данные J6: от плана набора до подтверждённой очистки. */
public final class TestDataContracts {

    public static final String ZERO_SHA256 = "0".repeat(64);

    private static final UUID ZERO_UUID = new UUID(0L, 0L);
    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:/-]{0,199}");

    private TestDataContracts() {
    }

    public enum DocumentKind {
        PLAN,
        PROVISION,
        ISSUANCE,
        CLEANUP,
        DECISION
    }

    public enum LifecycleState {
        PLANNED,
        APPROVAL_REQUIRED,
        AVAILABLE,
        ISSUED,
        CLEANED,
        SUCCEEDED,
        BLOCKED,
        UNKNOWN
    }

    public enum TestDataStrategy {
        SYNTHETIC,
        MASKED,
        SUBSET
    }

    public enum DataSourceClass {
        NONE(false),
        GENERATED(false),
        NON_PRODUCTION_REAL(true),
        PRODUCTION_REAL(true),
        UNKNOWN(false);

        private final boolean realData;

        DataSourceClass(boolean realData) {
            this.realData = realData;
        }

        public boolean realData() {
            return realData;
        }
    }

    public enum DataSensitivity {
        PUBLIC(false),
        INTERNAL(false),
        CONFIDENTIAL(true),
        PERSONAL(true),
        SPECIAL_CATEGORY(true),
        SECRET(true),
        UNKNOWN(true);

        private final boolean sensitive;

        DataSensitivity(boolean sensitive) {
            this.sensitive = sensitive;
        }

        public boolean sensitive() {
            return sensitive;
        }
    }

    public enum StorageClass {
        EPHEMERAL_TEST,
        ENCRYPTED_TEST,
        QUARANTINE,
        UNKNOWN
    }

    public enum MutationMode {
        READ_ONLY(false),
        CREATE_ISOLATED(false),
        UPDATE_SOURCE(true),
        DELETE_SOURCE(true),
        UNKNOWN(true);

        private final boolean dangerous;

        MutationMode(boolean dangerous) {
            this.dangerous = dangerous;
        }

        public boolean dangerous() {
            return dangerous;
        }
    }

    public enum CheckStatus {
        PASSED,
        FAILED,
        UNKNOWN,
        NOT_EVALUATED;

        public boolean passed() {
            return this == PASSED;
        }
    }

    public enum CleanupStatus {
        DELETED,
        PARTIAL,
        NOT_FOUND,
        FAILED,
        UNKNOWN,
        NOT_APPLICABLE
    }

    public enum VerificationKind {
        PRIVACY_POLICY,
        APPROVAL,
        MATERIALIZATION,
        VALIDATION,
        STORAGE,
        BINDING,
        ISSUANCE,
        CLEANUP
    }

    public enum VerificationVerdict {
        VERIFIED,
        REJECTED,
        UNKNOWN
    }

    public enum ApprovalOperation {
        MATERIALIZE_REAL_DATA,
        MUTATE_SOURCE,
        CLEANUP_DATASET
    }

    public enum DecisionStatus {
        SUCCEEDED,
        BLOCKED,
        UNKNOWN
    }

    public enum DecisionReason {
        POLICY_CONFIRMATION_MISSING,
        APPROVAL_CONFIRMATION_MISSING,
        MATERIALIZATION_CONFIRMATION_MISSING,
        VALIDATION_CONFIRMATION_MISSING,
        STORAGE_CONFIRMATION_MISSING,
        BINDING_CONFIRMATION_MISSING,
        ISSUANCE_CONFIRMATION_MISSING,
        CLEANUP_CONFIRMATION_MISSING,
        RETENTION_BREACH,
        PRIVACY_FAILED,
        CONSTRAINTS_FAILED,
        QUALITY_FAILED,
        CLEANUP_FAILED
    }

    public record Scope(
        UUID workspaceId,
        UUID taskBoardId,
        UUID taskId,
        String tenantId,
        UUID projectId,
        UUID sessionId
    ) {
        public Scope {
            workspaceId = id(workspaceId, "workspaceId");
            taskBoardId = id(taskBoardId, "taskBoardId");
            taskId = id(taskId, "taskId");
            tenantId = text(tenantId, "tenantId", 120);
            projectId = id(projectId, "projectId");
            sessionId = id(sessionId, "sessionId");
        }
    }

    /** Заявленная политика ещё не доверенная; доверие появляется только после внешней проверки квитанции. */
    public record PrivacyPolicyClaim(
        String policyId,
        int policyVersion,
        String policyHash,
        List<TestDataStrategy> allowedStrategies,
        List<DataSourceClass> allowedSources,
        List<DataSensitivity> allowedSensitivities,
        List<StorageClass> allowedStorageClasses,
        long maxRows,
        long maxRetentionSeconds,
        double minimumQualityScore,
        boolean allowProductionRead,
        boolean allowSourceMutation,
        boolean requireApprovalForRealData,
        String maskingPolicyHash,
        Instant validFrom,
        Instant expiresAt,
        String receiptDigest
    ) {
        public PrivacyPolicyClaim {
            policyId = token(policyId, "policyId");
            policyVersion = positive(policyVersion, "policyVersion");
            policyHash = sha256(policyHash, "policyHash");
            allowedStrategies = enumList(allowedStrategies, "allowedStrategies", TestDataStrategy.class);
            allowedSources = enumList(allowedSources, "allowedSources", DataSourceClass.class);
            allowedSensitivities = enumList(
                allowedSensitivities, "allowedSensitivities", DataSensitivity.class);
            allowedStorageClasses = enumList(allowedStorageClasses, "allowedStorageClasses", StorageClass.class);
            maxRows = positive(maxRows, "maxRows");
            maxRetentionSeconds = boundedPositive(maxRetentionSeconds, "maxRetentionSeconds", 31_536_000L);
            if (!Double.isFinite(minimumQualityScore)
                || minimumQualityScore < 0.0 || minimumQualityScore > 1.0) {
                throw new IllegalArgumentException("minimumQualityScore должен быть в диапазоне 0..1");
            }
            maskingPolicyHash = optionalSha256(maskingPolicyHash, "maskingPolicyHash");
            validFrom = instant(validFrom, "validFrom");
            expiresAt = instant(expiresAt, "expiresAt");
            if (!expiresAt.isAfter(validFrom)) {
                throw new IllegalArgumentException("Срок политики должен завершаться после начала действия");
            }
            receiptDigest = sha256(receiptDigest, "receiptDigest");
        }
    }

    /** Разрешение привязано к точному действию, области, политике и сроку. */
    public record ApprovalClaim(
        UUID approvalId,
        ApprovalOperation operation,
        String actionHash,
        String scopeHash,
        String policyHash,
        String requestedBy,
        String approvedBy,
        String authoritySnapshotHash,
        Instant approvedAt,
        Instant expiresAt,
        String receiptDigest
    ) {
        public ApprovalClaim {
            approvalId = id(approvalId, "approvalId");
            operation = Objects.requireNonNull(operation, "operation");
            actionHash = sha256(actionHash, "actionHash");
            scopeHash = sha256(scopeHash, "scopeHash");
            policyHash = sha256(policyHash, "policyHash");
            requestedBy = text(requestedBy, "requestedBy", 160);
            approvedBy = text(approvedBy, "approvedBy", 160);
            authoritySnapshotHash = sha256(authoritySnapshotHash, "authoritySnapshotHash");
            approvedAt = instant(approvedAt, "approvedAt");
            expiresAt = instant(expiresAt, "expiresAt");
            if (!expiresAt.isAfter(approvedAt)) {
                throw new IllegalArgumentException("Разрешение должно иметь положительный срок действия");
            }
            receiptDigest = sha256(receiptDigest, "receiptDigest");
        }
    }

    public record ReceiptVerificationRequest(
        UUID requestId,
        VerificationKind kind,
        Scope scope,
        String actionHash,
        String claimHash,
        String externalReceiptDigest,
        Instant requestedAt
    ) {
        public ReceiptVerificationRequest {
            requestId = id(requestId, "requestId");
            kind = Objects.requireNonNull(kind, "kind");
            scope = Objects.requireNonNull(scope, "scope");
            actionHash = sha256(actionHash, "actionHash");
            claimHash = sha256(claimHash, "claimHash");
            externalReceiptDigest = sha256(externalReceiptDigest, "externalReceiptDigest");
            requestedAt = instant(requestedAt, "requestedAt");
        }
    }

    /** Результат доверенного проверяющего; UNKNOWN и REJECTED никогда не дают успех. */
    public record ReceiptVerification(
        UUID requestId,
        VerificationKind kind,
        String actionHash,
        String claimHash,
        String externalReceiptDigest,
        VerificationVerdict verdict,
        String verifierId,
        String verificationEvidenceHash,
        Instant verifiedAt,
        Instant expiresAt,
        String receiptHash
    ) {
        public ReceiptVerification {
            requestId = id(requestId, "requestId");
            kind = Objects.requireNonNull(kind, "kind");
            actionHash = sha256(actionHash, "actionHash");
            claimHash = sha256(claimHash, "claimHash");
            externalReceiptDigest = sha256(externalReceiptDigest, "externalReceiptDigest");
            verdict = Objects.requireNonNull(verdict, "verdict");
            verifierId = text(verifierId, "verifierId", 160);
            verificationEvidenceHash = sha256(verificationEvidenceHash, "verificationEvidenceHash");
            verifiedAt = instant(verifiedAt, "verifiedAt");
            expiresAt = instant(expiresAt, "expiresAt");
            if (!expiresAt.isAfter(verifiedAt)) {
                throw new IllegalArgumentException("Проверенная квитанция должна иметь положительный срок");
            }
            receiptHash = sha256(receiptHash, "receiptHash");
        }
    }

    /** Общая оболочка каждого неизменяемого документа жизненного цикла. */
    public record DocumentEnvelope(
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
        public DocumentEnvelope {
            documentId = id(documentId, "documentId");
            planId = id(planId, "planId");
            parentDocumentId = optionalId(parentDocumentId);
            scope = Objects.requireNonNull(scope, "scope");
            kind = Objects.requireNonNull(kind, "kind");
            state = Objects.requireNonNull(state, "state");
            strategy = Objects.requireNonNull(strategy, "strategy");
            sourceClass = Objects.requireNonNull(sourceClass, "sourceClass");
            sensitivity = Objects.requireNonNull(sensitivity, "sensitivity");
            lifecycleHash = sha256(lifecycleHash, "lifecycleHash");
            previousHash = sha256(previousHash, "previousHash");
            evidenceReceiptHash = sha256(evidenceReceiptHash, "evidenceReceiptHash");
            approvalReceiptHash = optionalHash(approvalReceiptHash, "approvalReceiptHash");
            retentionExpiresAt = instant(retentionExpiresAt, "retentionExpiresAt");
            privacyStatus = Objects.requireNonNull(privacyStatus, "privacyStatus");
            constraintsStatus = Objects.requireNonNull(constraintsStatus, "constraintsStatus");
            qualityStatus = Objects.requireNonNull(qualityStatus, "qualityStatus");
            cleanupStatus = Objects.requireNonNull(cleanupStatus, "cleanupStatus");
            idempotencyKey = text(idempotencyKey, "idempotencyKey", 200);
            createdAt = instant(createdAt, "createdAt");
        }
    }

    public sealed interface LifecycleDocument
        permits TestDataPlan, ProvisionedDataset, IssuedDataset, CleanupRecord, LifecycleDecision {

        DocumentEnvelope envelope();
    }

    public record PreparePlanCommand(
        UUID planId,
        UUID journeyId,
        UUID policyVerificationRequestId,
        Scope scope,
        String purpose,
        TestDataStrategy strategy,
        DataSourceClass sourceClass,
        DataSensitivity sensitivity,
        String sourceSnapshotHash,
        String schemaHash,
        String constraintsHash,
        long requestedRows,
        String deterministicSeed,
        StorageClass storageClass,
        MutationMode mutationMode,
        long retentionSeconds,
        PrivacyPolicyClaim policyClaim,
        String requestedBy,
        String idempotencyKey,
        Instant requestedAt
    ) {
        public PreparePlanCommand {
            planId = id(planId, "planId");
            journeyId = id(journeyId, "journeyId");
            policyVerificationRequestId = id(policyVerificationRequestId, "policyVerificationRequestId");
            scope = Objects.requireNonNull(scope, "scope");
            purpose = text(purpose, "purpose", 2_000);
            strategy = Objects.requireNonNull(strategy, "strategy");
            sourceClass = Objects.requireNonNull(sourceClass, "sourceClass");
            sensitivity = Objects.requireNonNull(sensitivity, "sensitivity");
            sourceSnapshotHash = sha256(sourceSnapshotHash, "sourceSnapshotHash");
            schemaHash = sha256(schemaHash, "schemaHash");
            constraintsHash = sha256(constraintsHash, "constraintsHash");
            requestedRows = positive(requestedRows, "requestedRows");
            deterministicSeed = text(deterministicSeed, "deterministicSeed", 200);
            storageClass = Objects.requireNonNull(storageClass, "storageClass");
            mutationMode = Objects.requireNonNull(mutationMode, "mutationMode");
            retentionSeconds = boundedPositive(retentionSeconds, "retentionSeconds", 31_536_000L);
            policyClaim = Objects.requireNonNull(policyClaim, "policyClaim");
            requestedBy = text(requestedBy, "requestedBy", 160);
            idempotencyKey = text(idempotencyKey, "idempotencyKey", 200);
            requestedAt = instant(requestedAt, "requestedAt");
        }
    }

    public record TestDataPlan(
        DocumentEnvelope envelope,
        UUID journeyId,
        String purpose,
        String sourceSnapshotHash,
        String schemaHash,
        String constraintsHash,
        long requestedRows,
        String deterministicSeed,
        StorageClass storageClass,
        MutationMode mutationMode,
        long retentionSeconds,
        PrivacyPolicyClaim policyClaim,
        ReceiptVerification policyVerification,
        String requestedBy
    ) implements LifecycleDocument {
        public TestDataPlan {
            envelope = Objects.requireNonNull(envelope, "envelope");
            journeyId = id(journeyId, "journeyId");
            purpose = text(purpose, "purpose", 2_000);
            sourceSnapshotHash = sha256(sourceSnapshotHash, "sourceSnapshotHash");
            schemaHash = sha256(schemaHash, "schemaHash");
            constraintsHash = sha256(constraintsHash, "constraintsHash");
            requestedRows = positive(requestedRows, "requestedRows");
            deterministicSeed = text(deterministicSeed, "deterministicSeed", 200);
            storageClass = Objects.requireNonNull(storageClass, "storageClass");
            mutationMode = Objects.requireNonNull(mutationMode, "mutationMode");
            retentionSeconds = boundedPositive(retentionSeconds, "retentionSeconds", 31_536_000L);
            policyClaim = Objects.requireNonNull(policyClaim, "policyClaim");
            policyVerification = Objects.requireNonNull(policyVerification, "policyVerification");
            requestedBy = text(requestedBy, "requestedBy", 160);
        }
    }

    public record MaterializationRequest(
        UUID requestId,
        UUID datasetId,
        UUID planId,
        Scope scope,
        String planHash,
        TestDataStrategy strategy,
        DataSourceClass sourceClass,
        String sourceSnapshotHash,
        String schemaHash,
        String constraintsHash,
        long requestedRows,
        String deterministicSeed,
        String maskingPolicyHash,
        MutationMode mutationMode,
        String actionHash,
        Instant requestedAt
    ) {
        public MaterializationRequest {
            requestId = id(requestId, "requestId");
            datasetId = id(datasetId, "datasetId");
            planId = id(planId, "planId");
            scope = Objects.requireNonNull(scope, "scope");
            planHash = sha256(planHash, "planHash");
            strategy = Objects.requireNonNull(strategy, "strategy");
            sourceClass = Objects.requireNonNull(sourceClass, "sourceClass");
            sourceSnapshotHash = sha256(sourceSnapshotHash, "sourceSnapshotHash");
            schemaHash = sha256(schemaHash, "schemaHash");
            constraintsHash = sha256(constraintsHash, "constraintsHash");
            requestedRows = positive(requestedRows, "requestedRows");
            deterministicSeed = text(deterministicSeed, "deterministicSeed", 200);
            maskingPolicyHash = optionalSha256(maskingPolicyHash, "maskingPolicyHash");
            mutationMode = Objects.requireNonNull(mutationMode, "mutationMode");
            actionHash = sha256(actionHash, "actionHash");
            requestedAt = instant(requestedAt, "requestedAt");
        }
    }

    /** Не содержит самих строк: только манифест карантинного результата и квитанцию производителя. */
    public record MaterializationClaim(
        UUID datasetId,
        UUID planId,
        Scope scope,
        TestDataStrategy strategy,
        String sourceSnapshotHash,
        String schemaHash,
        String constraintsHash,
        String contentHash,
        String manifestHash,
        long rowCount,
        String deterministicSeed,
        String maskingPolicyHash,
        String quarantineHandleHash,
        String producerId,
        Instant producedAt,
        String receiptDigest
    ) {
        public MaterializationClaim {
            datasetId = id(datasetId, "datasetId");
            planId = id(planId, "planId");
            scope = Objects.requireNonNull(scope, "scope");
            strategy = Objects.requireNonNull(strategy, "strategy");
            sourceSnapshotHash = sha256(sourceSnapshotHash, "sourceSnapshotHash");
            schemaHash = sha256(schemaHash, "schemaHash");
            constraintsHash = sha256(constraintsHash, "constraintsHash");
            contentHash = sha256(contentHash, "contentHash");
            manifestHash = sha256(manifestHash, "manifestHash");
            rowCount = positive(rowCount, "rowCount");
            deterministicSeed = text(deterministicSeed, "deterministicSeed", 200);
            maskingPolicyHash = optionalSha256(maskingPolicyHash, "maskingPolicyHash");
            quarantineHandleHash = sha256(quarantineHandleHash, "quarantineHandleHash");
            producerId = text(producerId, "producerId", 160);
            producedAt = instant(producedAt, "producedAt");
            receiptDigest = sha256(receiptDigest, "receiptDigest");
        }
    }

    public record ValidationRequest(
        UUID requestId,
        UUID planId,
        UUID datasetId,
        Scope scope,
        String planHash,
        String materializationClaimHash,
        String manifestHash,
        String schemaHash,
        String constraintsHash,
        String policyHash,
        TestDataStrategy strategy,
        long expectedRows,
        double minimumQualityScore,
        Instant requestedAt
    ) {
        public ValidationRequest {
            requestId = id(requestId, "requestId");
            planId = id(planId, "planId");
            datasetId = id(datasetId, "datasetId");
            scope = Objects.requireNonNull(scope, "scope");
            planHash = sha256(planHash, "planHash");
            materializationClaimHash = sha256(materializationClaimHash, "materializationClaimHash");
            manifestHash = sha256(manifestHash, "manifestHash");
            schemaHash = sha256(schemaHash, "schemaHash");
            constraintsHash = sha256(constraintsHash, "constraintsHash");
            policyHash = sha256(policyHash, "policyHash");
            strategy = Objects.requireNonNull(strategy, "strategy");
            expectedRows = positive(expectedRows, "expectedRows");
            if (!Double.isFinite(minimumQualityScore)
                || minimumQualityScore < 0.0 || minimumQualityScore > 1.0) {
                throw new IllegalArgumentException("minimumQualityScore должен быть в диапазоне 0..1");
            }
            requestedAt = instant(requestedAt, "requestedAt");
        }
    }

    public record ValidationClaim(
        UUID datasetId,
        String manifestHash,
        String schemaHash,
        String constraintsHash,
        long actualRows,
        CheckStatus schemaStatus,
        CheckStatus constraintsStatus,
        CheckStatus qualityStatus,
        CheckStatus privacyStatus,
        CheckStatus directIdentifierStatus,
        CheckStatus maskingStatus,
        long constraintViolations,
        long directIdentifierCount,
        long maskedFieldCount,
        double qualityScore,
        String validatorVersion,
        String evidenceHash,
        Instant validatedAt,
        String receiptDigest
    ) {
        public ValidationClaim {
            datasetId = id(datasetId, "datasetId");
            manifestHash = sha256(manifestHash, "manifestHash");
            schemaHash = sha256(schemaHash, "schemaHash");
            constraintsHash = sha256(constraintsHash, "constraintsHash");
            actualRows = positive(actualRows, "actualRows");
            schemaStatus = Objects.requireNonNull(schemaStatus, "schemaStatus");
            constraintsStatus = Objects.requireNonNull(constraintsStatus, "constraintsStatus");
            qualityStatus = Objects.requireNonNull(qualityStatus, "qualityStatus");
            privacyStatus = Objects.requireNonNull(privacyStatus, "privacyStatus");
            directIdentifierStatus = Objects.requireNonNull(directIdentifierStatus, "directIdentifierStatus");
            maskingStatus = Objects.requireNonNull(maskingStatus, "maskingStatus");
            constraintViolations = nonNegative(constraintViolations, "constraintViolations");
            directIdentifierCount = nonNegative(directIdentifierCount, "directIdentifierCount");
            maskedFieldCount = nonNegative(maskedFieldCount, "maskedFieldCount");
            if (!Double.isFinite(qualityScore) || qualityScore < 0.0 || qualityScore > 1.0) {
                throw new IllegalArgumentException("qualityScore должен быть в диапазоне 0..1");
            }
            validatorVersion = token(validatorVersion, "validatorVersion");
            evidenceHash = sha256(evidenceHash, "evidenceHash");
            validatedAt = instant(validatedAt, "validatedAt");
            receiptDigest = sha256(receiptDigest, "receiptDigest");
        }
    }

    public record StoreRequest(
        UUID requestId,
        UUID datasetId,
        UUID planId,
        Scope scope,
        String planHash,
        String manifestHash,
        String contentHash,
        String validationReceiptHash,
        StorageClass storageClass,
        Instant retentionExpiresAt,
        Instant requestedAt
    ) {
        public StoreRequest {
            requestId = id(requestId, "requestId");
            datasetId = id(datasetId, "datasetId");
            planId = id(planId, "planId");
            scope = Objects.requireNonNull(scope, "scope");
            planHash = sha256(planHash, "planHash");
            manifestHash = sha256(manifestHash, "manifestHash");
            contentHash = sha256(contentHash, "contentHash");
            validationReceiptHash = sha256(validationReceiptHash, "validationReceiptHash");
            storageClass = Objects.requireNonNull(storageClass, "storageClass");
            retentionExpiresAt = instant(retentionExpiresAt, "retentionExpiresAt");
            requestedAt = instant(requestedAt, "requestedAt");
            if (!retentionExpiresAt.isAfter(requestedAt)) {
                throw new IllegalArgumentException("Срок хранения должен быть в будущем");
            }
        }
    }

    public record StorageClaim(
        UUID datasetId,
        String manifestHash,
        String contentHash,
        StorageClass storageClass,
        String storageHandleHash,
        CheckStatus encryptionStatus,
        CheckStatus accessPolicyStatus,
        String retentionJobId,
        Instant retentionExpiresAt,
        Instant storedAt,
        String receiptDigest
    ) {
        public StorageClaim {
            datasetId = id(datasetId, "datasetId");
            manifestHash = sha256(manifestHash, "manifestHash");
            contentHash = sha256(contentHash, "contentHash");
            storageClass = Objects.requireNonNull(storageClass, "storageClass");
            storageHandleHash = sha256(storageHandleHash, "storageHandleHash");
            encryptionStatus = Objects.requireNonNull(encryptionStatus, "encryptionStatus");
            accessPolicyStatus = Objects.requireNonNull(accessPolicyStatus, "accessPolicyStatus");
            retentionJobId = token(retentionJobId, "retentionJobId");
            retentionExpiresAt = instant(retentionExpiresAt, "retentionExpiresAt");
            storedAt = instant(storedAt, "storedAt");
            if (!retentionExpiresAt.isAfter(storedAt)) {
                throw new IllegalArgumentException("Хранилище вернуло истёкший срок");
            }
            receiptDigest = sha256(receiptDigest, "receiptDigest");
        }
    }

    public record ApprovalProof(ApprovalClaim claim, ReceiptVerification verification) {
        public ApprovalProof {
            claim = Objects.requireNonNull(claim, "claim");
            verification = Objects.requireNonNull(verification, "verification");
        }
    }

    public record ProvisionCommand(
        UUID documentId,
        UUID datasetId,
        UUID materializationVerificationRequestId,
        UUID validationVerificationRequestId,
        UUID storageVerificationRequestId,
        UUID approvalVerificationRequestId,
        TestDataPlan plan,
        Optional<ApprovalClaim> approvalClaim,
        String requestedBy,
        String idempotencyKey,
        Instant requestedAt
    ) {
        public ProvisionCommand {
            documentId = id(documentId, "documentId");
            datasetId = id(datasetId, "datasetId");
            materializationVerificationRequestId = id(
                materializationVerificationRequestId, "materializationVerificationRequestId");
            validationVerificationRequestId = id(validationVerificationRequestId, "validationVerificationRequestId");
            storageVerificationRequestId = id(storageVerificationRequestId, "storageVerificationRequestId");
            approvalVerificationRequestId = id(approvalVerificationRequestId, "approvalVerificationRequestId");
            plan = Objects.requireNonNull(plan, "plan");
            approvalClaim = approvalClaim == null ? Optional.empty() : approvalClaim;
            requestedBy = text(requestedBy, "requestedBy", 160);
            idempotencyKey = text(idempotencyKey, "idempotencyKey", 200);
            requestedAt = instant(requestedAt, "requestedAt");
        }
    }

    public record ProvisionedDataset(
        DocumentEnvelope envelope,
        UUID datasetId,
        String planHash,
        String schemaHash,
        String constraintsHash,
        String policyHash,
        Optional<ApprovalProof> approval,
        MaterializationClaim materialization,
        ReceiptVerification materializationVerification,
        ValidationClaim validation,
        ReceiptVerification validationVerification,
        StorageClaim storage,
        ReceiptVerification storageVerification,
        String requestedBy
    ) implements LifecycleDocument {
        public ProvisionedDataset {
            envelope = Objects.requireNonNull(envelope, "envelope");
            datasetId = id(datasetId, "datasetId");
            planHash = sha256(planHash, "planHash");
            schemaHash = sha256(schemaHash, "schemaHash");
            constraintsHash = sha256(constraintsHash, "constraintsHash");
            policyHash = sha256(policyHash, "policyHash");
            approval = approval == null ? Optional.empty() : approval;
            materialization = Objects.requireNonNull(materialization, "materialization");
            materializationVerification = Objects.requireNonNull(
                materializationVerification, "materializationVerification");
            validation = Objects.requireNonNull(validation, "validation");
            validationVerification = Objects.requireNonNull(validationVerification, "validationVerification");
            storage = Objects.requireNonNull(storage, "storage");
            storageVerification = Objects.requireNonNull(storageVerification, "storageVerification");
            requestedBy = text(requestedBy, "requestedBy", 160);
        }
    }

    public record BindingSpec(
        String testId,
        String environmentId,
        String dataAlias,
        String requiredSchemaHash
    ) {
        public BindingSpec {
            testId = token(testId, "testId");
            environmentId = token(environmentId, "environmentId");
            dataAlias = token(dataAlias, "dataAlias");
            requiredSchemaHash = sha256(requiredSchemaHash, "requiredSchemaHash");
        }

        public String stableKey() {
            return testId + "\u0000" + environmentId + "\u0000" + dataAlias;
        }
    }

    public record BindingRequest(
        UUID requestId,
        UUID datasetId,
        UUID planId,
        Scope scope,
        String provisionHash,
        String manifestHash,
        String storageHandleHash,
        String bindingsHash,
        List<BindingSpec> bindings,
        Instant requestedAt
    ) {
        public BindingRequest {
            requestId = id(requestId, "requestId");
            datasetId = id(datasetId, "datasetId");
            planId = id(planId, "planId");
            scope = Objects.requireNonNull(scope, "scope");
            provisionHash = sha256(provisionHash, "provisionHash");
            manifestHash = sha256(manifestHash, "manifestHash");
            storageHandleHash = sha256(storageHandleHash, "storageHandleHash");
            bindingsHash = sha256(bindingsHash, "bindingsHash");
            bindings = TestDataContracts.bindings(bindings);
            requestedAt = instant(requestedAt, "requestedAt");
        }
    }

    public record BindingClaim(
        UUID bindingReceiptId,
        UUID datasetId,
        String manifestHash,
        String bindingsHash,
        long bindingCount,
        CheckStatus status,
        String binderVersion,
        Instant boundAt,
        String receiptDigest
    ) {
        public BindingClaim {
            bindingReceiptId = id(bindingReceiptId, "bindingReceiptId");
            datasetId = id(datasetId, "datasetId");
            manifestHash = sha256(manifestHash, "manifestHash");
            bindingsHash = sha256(bindingsHash, "bindingsHash");
            bindingCount = positive(bindingCount, "bindingCount");
            status = Objects.requireNonNull(status, "status");
            binderVersion = token(binderVersion, "binderVersion");
            boundAt = instant(boundAt, "boundAt");
            receiptDigest = sha256(receiptDigest, "receiptDigest");
        }
    }

    public record IssuanceRequest(
        UUID requestId,
        UUID datasetId,
        UUID planId,
        Scope scope,
        String provisionHash,
        UUID bindingReceiptId,
        String bindingClaimHash,
        String storageHandleHash,
        String audienceHash,
        Instant retentionExpiresAt,
        Instant requestedAt
    ) {
        public IssuanceRequest {
            requestId = id(requestId, "requestId");
            datasetId = id(datasetId, "datasetId");
            planId = id(planId, "planId");
            scope = Objects.requireNonNull(scope, "scope");
            provisionHash = sha256(provisionHash, "provisionHash");
            bindingReceiptId = id(bindingReceiptId, "bindingReceiptId");
            bindingClaimHash = sha256(bindingClaimHash, "bindingClaimHash");
            storageHandleHash = sha256(storageHandleHash, "storageHandleHash");
            audienceHash = sha256(audienceHash, "audienceHash");
            retentionExpiresAt = instant(retentionExpiresAt, "retentionExpiresAt");
            requestedAt = instant(requestedAt, "requestedAt");
        }
    }

    public record IssuanceClaim(
        UUID issuanceReceiptId,
        UUID datasetId,
        UUID bindingReceiptId,
        String storageHandleHash,
        String audienceHash,
        String accessGrantHash,
        CheckStatus status,
        Instant issuedAt,
        Instant expiresAt,
        String receiptDigest
    ) {
        public IssuanceClaim {
            issuanceReceiptId = id(issuanceReceiptId, "issuanceReceiptId");
            datasetId = id(datasetId, "datasetId");
            bindingReceiptId = id(bindingReceiptId, "bindingReceiptId");
            storageHandleHash = sha256(storageHandleHash, "storageHandleHash");
            audienceHash = sha256(audienceHash, "audienceHash");
            accessGrantHash = sha256(accessGrantHash, "accessGrantHash");
            status = Objects.requireNonNull(status, "status");
            issuedAt = instant(issuedAt, "issuedAt");
            expiresAt = instant(expiresAt, "expiresAt");
            if (!expiresAt.isAfter(issuedAt)) {
                throw new IllegalArgumentException("Выдача должна иметь положительный срок");
            }
            receiptDigest = sha256(receiptDigest, "receiptDigest");
        }
    }

    public record IssueCommand(
        UUID documentId,
        UUID bindingVerificationRequestId,
        UUID issuanceVerificationRequestId,
        TestDataPlan plan,
        ProvisionedDataset provision,
        List<BindingSpec> bindings,
        String requestedBy,
        String idempotencyKey,
        Instant requestedAt
    ) {
        public IssueCommand {
            documentId = id(documentId, "documentId");
            bindingVerificationRequestId = id(bindingVerificationRequestId, "bindingVerificationRequestId");
            issuanceVerificationRequestId = id(issuanceVerificationRequestId, "issuanceVerificationRequestId");
            plan = Objects.requireNonNull(plan, "plan");
            provision = Objects.requireNonNull(provision, "provision");
            bindings = TestDataContracts.bindings(bindings);
            requestedBy = text(requestedBy, "requestedBy", 160);
            idempotencyKey = text(idempotencyKey, "idempotencyKey", 200);
            requestedAt = instant(requestedAt, "requestedAt");
        }
    }

    public record IssuedDataset(
        DocumentEnvelope envelope,
        UUID datasetId,
        UUID provisionDocumentId,
        String provisionHash,
        String manifestHash,
        String contentHash,
        String storageHandleHash,
        List<BindingSpec> bindings,
        BindingClaim binding,
        ReceiptVerification bindingVerification,
        IssuanceClaim issuance,
        ReceiptVerification issuanceVerification,
        String requestedBy
    ) implements LifecycleDocument {
        public IssuedDataset {
            envelope = Objects.requireNonNull(envelope, "envelope");
            datasetId = id(datasetId, "datasetId");
            provisionDocumentId = id(provisionDocumentId, "provisionDocumentId");
            provisionHash = sha256(provisionHash, "provisionHash");
            manifestHash = sha256(manifestHash, "manifestHash");
            contentHash = sha256(contentHash, "contentHash");
            storageHandleHash = sha256(storageHandleHash, "storageHandleHash");
            bindings = TestDataContracts.bindings(bindings);
            binding = Objects.requireNonNull(binding, "binding");
            bindingVerification = Objects.requireNonNull(bindingVerification, "bindingVerification");
            issuance = Objects.requireNonNull(issuance, "issuance");
            issuanceVerification = Objects.requireNonNull(issuanceVerification, "issuanceVerification");
            requestedBy = text(requestedBy, "requestedBy", 160);
        }
    }

    public record CleanupRequest(
        UUID requestId,
        UUID datasetId,
        UUID planId,
        Scope scope,
        String issuanceHash,
        String manifestHash,
        String contentHash,
        String storageHandleHash,
        String retentionJobId,
        String actionHash,
        Instant requestedAt
    ) {
        public CleanupRequest {
            requestId = id(requestId, "requestId");
            datasetId = id(datasetId, "datasetId");
            planId = id(planId, "planId");
            scope = Objects.requireNonNull(scope, "scope");
            issuanceHash = sha256(issuanceHash, "issuanceHash");
            manifestHash = sha256(manifestHash, "manifestHash");
            contentHash = sha256(contentHash, "contentHash");
            storageHandleHash = sha256(storageHandleHash, "storageHandleHash");
            retentionJobId = token(retentionJobId, "retentionJobId");
            actionHash = sha256(actionHash, "actionHash");
            requestedAt = instant(requestedAt, "requestedAt");
        }
    }

    public record CleanupClaim(
        UUID cleanupReceiptId,
        UUID datasetId,
        String manifestHash,
        String contentHash,
        String storageHandleHash,
        CleanupStatus status,
        CheckStatus residualScanStatus,
        long deletedObjectCount,
        String cleanupEngineVersion,
        Instant cleanedAt,
        String receiptDigest
    ) {
        public CleanupClaim {
            cleanupReceiptId = id(cleanupReceiptId, "cleanupReceiptId");
            datasetId = id(datasetId, "datasetId");
            manifestHash = sha256(manifestHash, "manifestHash");
            contentHash = sha256(contentHash, "contentHash");
            storageHandleHash = sha256(storageHandleHash, "storageHandleHash");
            status = Objects.requireNonNull(status, "status");
            residualScanStatus = Objects.requireNonNull(residualScanStatus, "residualScanStatus");
            deletedObjectCount = nonNegative(deletedObjectCount, "deletedObjectCount");
            cleanupEngineVersion = token(cleanupEngineVersion, "cleanupEngineVersion");
            cleanedAt = instant(cleanedAt, "cleanedAt");
            receiptDigest = sha256(receiptDigest, "receiptDigest");
        }
    }

    public record CleanupCommand(
        UUID documentId,
        UUID approvalVerificationRequestId,
        UUID cleanupVerificationRequestId,
        TestDataPlan plan,
        ProvisionedDataset provision,
        IssuedDataset issued,
        ApprovalClaim approvalClaim,
        String retentionJobId,
        String requestedBy,
        String idempotencyKey,
        Instant requestedAt
    ) {
        public CleanupCommand {
            documentId = id(documentId, "documentId");
            approvalVerificationRequestId = id(approvalVerificationRequestId, "approvalVerificationRequestId");
            cleanupVerificationRequestId = id(cleanupVerificationRequestId, "cleanupVerificationRequestId");
            plan = Objects.requireNonNull(plan, "plan");
            provision = Objects.requireNonNull(provision, "provision");
            issued = Objects.requireNonNull(issued, "issued");
            approvalClaim = Objects.requireNonNull(approvalClaim, "approvalClaim");
            retentionJobId = token(retentionJobId, "retentionJobId");
            requestedBy = text(requestedBy, "requestedBy", 160);
            idempotencyKey = text(idempotencyKey, "idempotencyKey", 200);
            requestedAt = instant(requestedAt, "requestedAt");
        }
    }

    public record CleanupRecord(
        DocumentEnvelope envelope,
        UUID datasetId,
        UUID issuanceDocumentId,
        String issuanceHash,
        String manifestHash,
        String contentHash,
        String storageHandleHash,
        ApprovalProof approval,
        CleanupClaim cleanup,
        ReceiptVerification cleanupVerification,
        String requestedBy
    ) implements LifecycleDocument {
        public CleanupRecord {
            envelope = Objects.requireNonNull(envelope, "envelope");
            datasetId = id(datasetId, "datasetId");
            issuanceDocumentId = id(issuanceDocumentId, "issuanceDocumentId");
            issuanceHash = sha256(issuanceHash, "issuanceHash");
            manifestHash = sha256(manifestHash, "manifestHash");
            contentHash = sha256(contentHash, "contentHash");
            storageHandleHash = sha256(storageHandleHash, "storageHandleHash");
            approval = Objects.requireNonNull(approval, "approval");
            cleanup = Objects.requireNonNull(cleanup, "cleanup");
            cleanupVerification = Objects.requireNonNull(cleanupVerification, "cleanupVerification");
            requestedBy = text(requestedBy, "requestedBy", 160);
        }
    }

    public record AssessCommand(
        UUID documentId,
        TestDataPlan plan,
        Optional<ProvisionedDataset> provision,
        Optional<IssuedDataset> issuance,
        Optional<CleanupRecord> cleanup,
        String requestedBy,
        String idempotencyKey,
        Instant evaluatedAt
    ) {
        public AssessCommand {
            documentId = id(documentId, "documentId");
            plan = Objects.requireNonNull(plan, "plan");
            provision = provision == null ? Optional.empty() : provision;
            issuance = issuance == null ? Optional.empty() : issuance;
            cleanup = cleanup == null ? Optional.empty() : cleanup;
            requestedBy = text(requestedBy, "requestedBy", 160);
            idempotencyKey = text(idempotencyKey, "idempotencyKey", 200);
            evaluatedAt = instant(evaluatedAt, "evaluatedAt");
        }
    }

    public record LifecycleDecision(
        DocumentEnvelope envelope,
        DecisionStatus status,
        List<DecisionReason> reasons,
        UUID latestDocumentId,
        String latestDocumentHash,
        Instant evaluatedAt,
        String requestedBy
    ) implements LifecycleDocument {
        public LifecycleDecision {
            envelope = Objects.requireNonNull(envelope, "envelope");
            status = Objects.requireNonNull(status, "status");
            reasons = reasonList(reasons);
            latestDocumentId = id(latestDocumentId, "latestDocumentId");
            latestDocumentHash = sha256(latestDocumentHash, "latestDocumentHash");
            evaluatedAt = instant(evaluatedAt, "evaluatedAt");
            requestedBy = text(requestedBy, "requestedBy", 160);
            if ((status == DecisionStatus.SUCCEEDED) != reasons.isEmpty()) {
                throw new IllegalArgumentException("Успешное решение не имеет причин блокировки, остальные обязаны их иметь");
            }
        }
    }

    static UUID id(UUID value, String name) {
        if (value == null || ZERO_UUID.equals(value)) {
            throw new IllegalArgumentException("Не указан " + name);
        }
        return value;
    }

    static String text(String value, String name, int maxLength) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Не указан " + name);
        }
        String result = value.trim();
        if (result.length() > maxLength) {
            throw new IllegalArgumentException(name + " превышает " + maxLength + " символов");
        }
        return result;
    }

    static String token(String value, String name) {
        String result = text(value, name, 200);
        if (!TOKEN.matcher(result).matches()) {
            throw new IllegalArgumentException(name + " имеет недопустимый формат");
        }
        return result;
    }

    static String sha256(String value, String name) {
        String result = text(value, name, 64).toLowerCase(Locale.ROOT);
        if (!SHA256.matcher(result).matches()) {
            throw new IllegalArgumentException(name + " должен быть SHA-256");
        }
        return result;
    }

    static String optionalSha256(String value, String name) {
        return value == null || value.isBlank() ? "" : sha256(value, name);
    }

    static int positive(int value, String name) {
        if (value < 1) {
            throw new IllegalArgumentException(name + " должен быть положительным");
        }
        return value;
    }

    static long positive(long value, String name) {
        if (value < 1) {
            throw new IllegalArgumentException(name + " должен быть положительным");
        }
        return value;
    }

    static long boundedPositive(long value, String name, long maximum) {
        positive(value, name);
        if (value > maximum) {
            throw new IllegalArgumentException(name + " превышает безопасный предел " + maximum);
        }
        return value;
    }

    static long nonNegative(long value, String name) {
        if (value < 0) {
            throw new IllegalArgumentException(name + " не может быть отрицательным");
        }
        return value;
    }

    static Instant instant(Instant value, String name) {
        return Objects.requireNonNull(value, name);
    }

    private static Optional<UUID> optionalId(Optional<UUID> value) {
        Optional<UUID> result = value == null ? Optional.empty() : value;
        result.ifPresent(item -> id(item, "parentDocumentId"));
        return result;
    }

    private static Optional<String> optionalHash(Optional<String> value, String name) {
        Optional<String> result = value == null ? Optional.empty() : value;
        return result.map(item -> sha256(item, name));
    }

    private static <E extends Enum<E>> List<E> enumList(List<E> values, String name, Class<E> type) {
        if (values == null || values.isEmpty() || values.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(name + " не может быть пустым");
        }
        if (new HashSet<>(values).size() != values.size()) {
            throw new IllegalArgumentException(name + " содержит повторы");
        }
        List<E> result = new ArrayList<>(values);
        result.sort(Comparator.comparingInt(Enum::ordinal));
        for (E value : result) {
            if (!type.isInstance(value)) {
                throw new IllegalArgumentException(name + " содержит значение другого типа");
            }
        }
        return List.copyOf(result);
    }

    private static List<BindingSpec> bindings(List<BindingSpec> values) {
        if (values == null || values.isEmpty() || values.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("Нужна хотя бы одна привязка набора к тесту");
        }
        if (new HashSet<>(values.stream().map(BindingSpec::stableKey).toList()).size() != values.size()) {
            throw new IllegalArgumentException("Привязки набора содержат повторы");
        }
        return values.stream().sorted(Comparator.comparing(BindingSpec::stableKey)).toList();
    }

    private static List<DecisionReason> reasonList(List<DecisionReason> values) {
        if (values == null || values.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("reasons не может быть null");
        }
        if (new HashSet<>(values).size() != values.size()) {
            throw new IllegalArgumentException("reasons содержит повторы");
        }
        return values.stream().sorted(Comparator.comparingInt(Enum::ordinal)).toList();
    }
}
