package com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement;

import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/** Strict contracts for the J1 requirement-to-tests journey. */
public final class RequirementJourneyContracts {

    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,159}");
    private static final Pattern STABLE_KEY = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,119}");
    private static final Pattern SHA_256 = Pattern.compile("[0-9a-f]{64}");

    private RequirementJourneyContracts() {
    }

    public record Scope(String tenantId, UUID projectId, UUID sessionId) {
        public Scope {
            tenantId = text(tenantId, "tenantId", 120);
            projectId = uuid(projectId, "projectId");
            sessionId = uuid(sessionId, "sessionId");
        }
    }

    public enum JourneyState {
        NEEDS_CLARIFICATION,
        DUPLICATE_REVIEW_REQUIRED,
        QUALITY_BLOCKED,
        READY_FOR_APPROVAL,
        APPROVED,
        PUBLISHING,
        PUBLISHED
    }

    public enum RiskCategory {
        FUNCTIONAL,
        BUSINESS,
        SECURITY,
        DATA,
        INTEGRATION,
        PERFORMANCE,
        USABILITY
    }

    public enum RiskLevel {
        LOW,
        MEDIUM,
        HIGH,
        CRITICAL
    }

    public enum CoverageTargetType {
        ACCEPTANCE_CRITERION,
        RISK
    }

    public enum CoverageDepth {
        SMOKE,
        NORMAL,
        DEEP
    }

    public enum TestPriority {
        LOW,
        MEDIUM,
        HIGH,
        CRITICAL
    }

    public enum TestKind {
        POSITIVE,
        NEGATIVE,
        BOUNDARY,
        SECURITY,
        INTEGRATION,
        ACCESSIBILITY
    }

    public enum DuplicateKind {
        EXACT,
        SEMANTIC,
        RELATED
    }

    public enum DuplicateDecision {
        SKIP_AS_DUPLICATE,
        MERGE_WITH_EXISTING,
        KEEP_SEPARATE,
        NEEDS_REVIEW
    }

    public enum QualityVerdict {
        PASSED,
        REWORK,
        REJECTED
    }

    public enum ChangeAction {
        CREATE,
        UPDATE,
        SKIP_DUPLICATE
    }

    public record AcceptanceCriterion(
            String criterionId,
            String statement,
            boolean verifiable
    ) {
        public AcceptanceCriterion {
            criterionId = stableKey(criterionId, "criterionId");
            statement = text(statement, "criterion statement", 4_000);
        }
    }

    public record Requirement(
            UUID requirementId,
            String title,
            String statement,
            List<AcceptanceCriterion> acceptanceCriteria,
            List<String> businessRules,
            List<String> openQuestions,
            List<String> sourceReferences
    ) {
        public Requirement {
            requirementId = uuid(requirementId, "requirementId");
            title = text(title, "requirement title", 500);
            statement = text(statement, "requirement statement", 20_000);
            acceptanceCriteria = boundedObjects(acceptanceCriteria, "acceptanceCriteria", 256);
            requireUnique(acceptanceCriteria.stream().map(AcceptanceCriterion::criterionId).toList(),
                    "acceptance criterion ids");
            businessRules = boundedText(businessRules, "businessRules", 256, 4_000);
            openQuestions = boundedText(openQuestions, "openQuestions", 128, 4_000);
            sourceReferences = boundedText(sourceReferences, "sourceReferences", 256, 1_000);
        }
    }

    public record Risk(
            UUID riskId,
            RiskCategory category,
            RiskLevel level,
            String description,
            List<String> affectedCriterionIds,
            String mitigation
    ) {
        public Risk {
            riskId = uuid(riskId, "riskId");
            category = Objects.requireNonNull(category, "category");
            level = Objects.requireNonNull(level, "level");
            description = text(description, "risk description", 4_000);
            affectedCriterionIds = boundedTokens(affectedCriterionIds, "affectedCriterionIds", 256, 120);
            mitigation = optionalText(mitigation, 4_000);
        }
    }

    public record CoverageTarget(
            CoverageTargetType type,
            String referenceId,
            CoverageDepth depth,
            String reason
    ) {
        public CoverageTarget {
            type = Objects.requireNonNull(type, "type");
            referenceId = stableKey(referenceId, "coverage referenceId");
            depth = Objects.requireNonNull(depth, "depth");
            reason = text(reason, "coverage reason", 2_000);
        }
    }

    public record TestPlan(
            UUID planId,
            UUID requirementId,
            List<CoverageTarget> coverageTargets,
            List<String> assumptions,
            List<String> exclusions,
            String strategy
    ) {
        public TestPlan {
            planId = uuid(planId, "planId");
            requirementId = uuid(requirementId, "plan requirementId");
            coverageTargets = boundedObjects(coverageTargets, "coverageTargets", 512);
            requireUnique(coverageTargets.stream()
                    .map(target -> target.type().name() + ":" + target.referenceId()).toList(),
                    "coverage targets");
            assumptions = boundedText(assumptions, "assumptions", 128, 2_000);
            exclusions = boundedText(exclusions, "exclusions", 128, 2_000);
            strategy = text(strategy, "test strategy", 8_000);
        }
    }

    public record TestStep(int order, String action, String expectedResult) {
        public TestStep {
            if (order < 1 || order > 1_000) {
                throw new IllegalArgumentException("test step order must be in 1..1000");
            }
            action = text(action, "test step action", 4_000);
            expectedResult = text(expectedResult, "test step expectedResult", 4_000);
        }
    }

    public record TestCase(
            UUID testCaseId,
            String stableKey,
            String title,
            TestPriority priority,
            TestKind kind,
            List<String> preconditions,
            List<TestStep> steps,
            List<String> criterionIds,
            List<UUID> riskIds,
            List<String> tags
    ) {
        public TestCase {
            testCaseId = uuid(testCaseId, "testCaseId");
            stableKey = RequirementJourneyContracts.stableKey(stableKey, "test stableKey");
            title = text(title, "test title", 500);
            priority = Objects.requireNonNull(priority, "priority");
            kind = Objects.requireNonNull(kind, "kind");
            preconditions = boundedText(preconditions, "preconditions", 128, 2_000);
            steps = boundedObjects(steps, "steps", 1_000);
            if (steps.isEmpty()) {
                throw new IllegalArgumentException("test case must contain at least one step");
            }
            for (int index = 0; index < steps.size(); index++) {
                if (steps.get(index).order() != index + 1) {
                    throw new IllegalArgumentException("test step order must be continuous from 1");
                }
            }
            criterionIds = boundedTokens(criterionIds, "criterionIds", 256, 120);
            riskIds = boundedUuids(riskIds, "riskIds", 256);
            tags = boundedTokens(tags, "tags", 128, 80).stream()
                    .map(value -> value.toLowerCase(Locale.ROOT)).toList();
        }
    }

    public record DuplicateFinding(
            UUID candidateCaseId,
            String existingTmsCaseId,
            DuplicateKind kind,
            int similarityBasisPoints,
            DuplicateDecision decision,
            String rationale,
            String evidenceHash
    ) {
        public DuplicateFinding {
            candidateCaseId = uuid(candidateCaseId, "duplicate candidateCaseId");
            existingTmsCaseId = text(existingTmsCaseId, "existingTmsCaseId", 200);
            kind = Objects.requireNonNull(kind, "duplicate kind");
            if (similarityBasisPoints < 0 || similarityBasisPoints > 10_000) {
                throw new IllegalArgumentException("duplicate similarity must be in 0..10000 basis points");
            }
            decision = Objects.requireNonNull(decision, "duplicate decision");
            rationale = text(rationale, "duplicate rationale", 4_000);
            evidenceHash = sha256(evidenceHash, "duplicate evidenceHash");
            if (kind == DuplicateKind.EXACT && similarityBasisPoints < 9_500) {
                throw new IllegalArgumentException("exact duplicate requires at least 9500 basis points");
            }
            if ((decision == DuplicateDecision.SKIP_AS_DUPLICATE
                    || decision == DuplicateDecision.MERGE_WITH_EXISTING)
                    && similarityBasisPoints < 7_500) {
                throw new IllegalArgumentException("skip or merge requires at least 7500 basis points");
            }
        }
    }

    public record DuplicateScan(
            UUID scanId,
            String detectorId,
            String detectorVersion,
            List<UUID> scannedCandidateIds,
            List<DuplicateFinding> findings,
            String evidenceHash,
            Instant completedAt
    ) {
        public DuplicateScan {
            scanId = uuid(scanId, "scanId");
            detectorId = token(detectorId, "detectorId", 160);
            detectorVersion = token(detectorVersion, "detectorVersion", 80);
            scannedCandidateIds = boundedUuids(scannedCandidateIds, "scannedCandidateIds", 1_000);
            findings = boundedObjects(findings, "duplicate findings", 1_000);
            requireUnique(findings.stream().map(DuplicateFinding::candidateCaseId).toList(),
                    "duplicate finding candidate ids");
            evidenceHash = sha256(evidenceHash, "duplicate scan evidenceHash");
            completedAt = Objects.requireNonNull(completedAt, "duplicate scan completedAt");
        }
    }

    public record QualityReview(
            UUID candidateCaseId,
            int clarity,
            int atomicity,
            int verifiability,
            int traceability,
            int dataCoverage,
            QualityVerdict verdict,
            List<String> issues,
            String reviewerId,
            String reviewerVersion,
            String evidenceHash
    ) {
        public QualityReview {
            candidateCaseId = uuid(candidateCaseId, "quality candidateCaseId");
            score(clarity, "clarity");
            score(atomicity, "atomicity");
            score(verifiability, "verifiability");
            score(traceability, "traceability");
            score(dataCoverage, "dataCoverage");
            verdict = Objects.requireNonNull(verdict, "quality verdict");
            issues = boundedText(issues, "quality issues", 128, 2_000);
            reviewerId = token(reviewerId, "reviewerId", 160);
            reviewerVersion = token(reviewerVersion, "reviewerVersion", 80);
            evidenceHash = sha256(evidenceHash, "quality evidenceHash");
        }

        public int averageScore() {
            return (clarity + atomicity + verifiability + traceability + dataCoverage) / 5;
        }

        public boolean passesGate() {
            return verdict == QualityVerdict.PASSED
                    && clarity >= 70
                    && atomicity >= 70
                    && verifiability >= 70
                    && traceability >= 70
                    && dataCoverage >= 70
                    && averageScore() >= 80;
        }
    }

    public record ChangeOperation(
            UUID candidateCaseId,
            ChangeAction action,
            String targetTmsCaseId,
            String reason
    ) {
        public ChangeOperation {
            candidateCaseId = uuid(candidateCaseId, "operation candidateCaseId");
            action = Objects.requireNonNull(action, "change action");
            targetTmsCaseId = optionalText(targetTmsCaseId, 200);
            reason = text(reason, "change reason", 4_000);
            if (action == ChangeAction.CREATE && !targetTmsCaseId.isEmpty()) {
                throw new IllegalArgumentException("CREATE must not have a target TMS case");
            }
            if (action != ChangeAction.CREATE && targetTmsCaseId.isEmpty()) {
                throw new IllegalArgumentException(action + " requires a target TMS case");
            }
        }
    }

    public record ChangeSet(
            UUID changeSetId,
            UUID requirementId,
            UUID planId,
            List<ChangeOperation> operations,
            String summary
    ) {
        public ChangeSet {
            changeSetId = uuid(changeSetId, "changeSetId");
            requirementId = uuid(requirementId, "changeSet requirementId");
            planId = uuid(planId, "changeSet planId");
            operations = boundedObjects(operations, "change operations", 1_000);
            if (operations.isEmpty()) {
                throw new IllegalArgumentException("change set must contain operations");
            }
            requireUnique(operations.stream().map(ChangeOperation::candidateCaseId).toList(),
                    "change operation candidate ids");
            summary = text(summary, "change set summary", 8_000);
        }

        public List<UUID> publishableCaseIds() {
            return operations.stream()
                    .filter(operation -> operation.action() != ChangeAction.SKIP_DUPLICATE)
                    .map(ChangeOperation::candidateCaseId)
                    .toList();
        }
    }

    public record PrepareCommand(
            UUID journeyId,
            UUID changeSetId,
            UUID workspaceId,
            String requestKey,
            Scope scope,
            Requirement requirement,
            List<Risk> risks,
            TestPlan plan,
            List<TestCase> candidates,
            DuplicateScan duplicateScan,
            List<QualityReview> qualityReviews,
            String createdBy
    ) {
        public PrepareCommand {
            journeyId = uuid(journeyId, "journeyId");
            changeSetId = uuid(changeSetId, "changeSetId");
            workspaceId = uuid(workspaceId, "workspaceId");
            requestKey = text(requestKey, "requestKey", 160);
            scope = Objects.requireNonNull(scope, "scope");
            requirement = Objects.requireNonNull(requirement, "requirement");
            risks = boundedObjects(risks, "risks", 512);
            requireUnique(risks.stream().map(Risk::riskId).toList(), "risk ids");
            plan = Objects.requireNonNull(plan, "plan");
            candidates = boundedObjects(candidates, "test candidates", 1_000);
            requireUnique(candidates.stream().map(TestCase::testCaseId).toList(), "test case ids");
            requireUnique(candidates.stream().map(TestCase::stableKey).toList(), "test stable keys");
            duplicateScan = Objects.requireNonNull(duplicateScan, "duplicateScan");
            qualityReviews = boundedObjects(qualityReviews, "qualityReviews", 1_000);
            requireUnique(qualityReviews.stream().map(QualityReview::candidateCaseId).toList(),
                    "quality review candidate ids");
            createdBy = text(createdBy, "createdBy", 160);
        }
    }

    public record PreparationDecision(
            JourneyState state,
            List<String> clarificationQuestions,
            List<String> blockers,
            ChangeSet changeSet
    ) {
        public PreparationDecision {
            state = Objects.requireNonNull(state, "state");
            if (!Set.of(
                    JourneyState.NEEDS_CLARIFICATION,
                    JourneyState.DUPLICATE_REVIEW_REQUIRED,
                    JourneyState.QUALITY_BLOCKED,
                    JourneyState.READY_FOR_APPROVAL).contains(state)) {
                throw new IllegalArgumentException("preparation decision has a post-publication state");
            }
            clarificationQuestions = boundedText(
                    clarificationQuestions, "clarificationQuestions", 256, 4_000);
            blockers = boundedText(blockers, "blockers", 256, 4_000);
            if (state == JourneyState.NEEDS_CLARIFICATION && clarificationQuestions.isEmpty()) {
                throw new IllegalArgumentException("NEEDS_CLARIFICATION requires explicit questions");
            }
            if (state == JourneyState.READY_FOR_APPROVAL && changeSet == null) {
                throw new IllegalArgumentException("READY_FOR_APPROVAL requires a change set");
            }
            if (state != JourneyState.READY_FOR_APPROVAL && changeSet != null) {
                throw new IllegalArgumentException("blocked preparation must not expose a publishable change set");
            }
        }
    }

    public record PrepareResult(
            UUID journeyId,
            JourneyState state,
            boolean createdNew,
            UUID changeSetId,
            String changeSetHash
    ) {
        public PrepareResult {
            journeyId = uuid(journeyId, "journeyId");
            state = Objects.requireNonNull(state, "state");
            changeSetHash = optionalHash(changeSetHash, "changeSetHash");
            if (state == JourneyState.READY_FOR_APPROVAL) {
                changeSetId = uuid(changeSetId, "changeSetId");
                if (changeSetHash.isEmpty()) {
                    throw new IllegalArgumentException("ready result requires changeSetHash");
                }
            } else if (changeSetId != null || !changeSetHash.isEmpty()) {
                throw new IllegalArgumentException("blocked result must not contain a change set");
            }
        }
    }

    /** Exact immutable read model used to continue J1 after a durable preparation step. */
    public record PreparedChangeSetSnapshot(
            UUID journeyId,
            UUID workspaceId,
            String requestKey,
            Scope scope,
            JourneyState state,
            String preparationHash,
            ChangeSet changeSet,
            String changeSetHash,
            List<TestCase> candidates,
            String candidatesHash
    ) {
        public PreparedChangeSetSnapshot {
            journeyId = uuid(journeyId, "prepared journeyId");
            workspaceId = uuid(workspaceId, "prepared workspaceId");
            requestKey = text(requestKey, "prepared requestKey", 160);
            scope = Objects.requireNonNull(scope, "prepared scope");
            state = Objects.requireNonNull(state, "prepared state");
            if (state != JourneyState.READY_FOR_APPROVAL
                    && state != JourneyState.APPROVED
                    && state != JourneyState.PUBLISHING
                    && state != JourneyState.PUBLISHED) {
                throw new IllegalArgumentException("prepared snapshot has no publishable change set");
            }
            preparationHash = sha256(preparationHash, "preparationHash");
            changeSet = Objects.requireNonNull(changeSet, "prepared changeSet");
            changeSetHash = sha256(changeSetHash, "prepared changeSetHash");
            candidates = boundedObjects(candidates, "prepared candidates", 1_000);
            requireUnique(candidates.stream().map(TestCase::testCaseId).toList(),
                    "prepared candidate ids");
            candidatesHash = sha256(candidatesHash, "prepared candidatesHash");
        }
    }

    public record ServerApprovalClaim(
            UUID approvalId,
            UUID workspaceId,
            UUID journeyId,
            UUID changeSetId,
            String changeSetHash,
            Scope scope,
            String authorityId,
            String approvedBy,
            String approvalTokenHash,
            Instant approvedAt,
            Instant expiresAt
    ) {
        public ServerApprovalClaim {
            approvalId = uuid(approvalId, "approvalId");
            workspaceId = uuid(workspaceId, "approval workspaceId");
            journeyId = uuid(journeyId, "approval journeyId");
            changeSetId = uuid(changeSetId, "approval changeSetId");
            changeSetHash = sha256(changeSetHash, "approval changeSetHash");
            scope = Objects.requireNonNull(scope, "approval scope");
            authorityId = token(authorityId, "authorityId", 160);
            approvedBy = text(approvedBy, "approvedBy", 160);
            approvalTokenHash = sha256(approvalTokenHash, "approvalTokenHash");
            approvedAt = Objects.requireNonNull(approvedAt, "approvedAt");
            expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
            if (!expiresAt.isAfter(approvedAt)) {
                throw new IllegalArgumentException("server approval expiry must be after approval time");
            }
        }
    }

    public record VerifiedServerApproval(
            ServerApprovalClaim claim,
            String verifierId,
            String verificationEvidenceHash,
            Instant verifiedAt
    ) {
        public VerifiedServerApproval {
            claim = Objects.requireNonNull(claim, "claim");
            verifierId = token(verifierId, "approval verifierId", 160);
            verificationEvidenceHash = sha256(
                    verificationEvidenceHash, "approval verificationEvidenceHash");
            verifiedAt = Objects.requireNonNull(verifiedAt, "verifiedAt");
        }
    }

    public record ApprovalResult(UUID approvalId, boolean acceptedNew, JourneyState state) {
        public ApprovalResult {
            approvalId = uuid(approvalId, "approvalId");
            state = Objects.requireNonNull(state, "state");
            if (state != JourneyState.APPROVED) {
                throw new IllegalArgumentException("approval result must be APPROVED");
            }
        }
    }

    public record PublicationCommand(
            UUID publicationId,
            UUID workspaceId,
            UUID journeyId,
            Scope scope,
            ChangeSet changeSet,
            String changeSetHash,
            List<TestCase> candidates,
            String idempotencyKey,
            String claimOwner,
            Duration claimTtl
    ) {
        public PublicationCommand {
            publicationId = uuid(publicationId, "publicationId");
            workspaceId = uuid(workspaceId, "publication workspaceId");
            journeyId = uuid(journeyId, "publication journeyId");
            scope = Objects.requireNonNull(scope, "publication scope");
            changeSet = Objects.requireNonNull(changeSet, "changeSet");
            changeSetHash = sha256(changeSetHash, "publication changeSetHash");
            candidates = boundedObjects(candidates, "publication candidates", 1_000);
            requireUnique(candidates.stream().map(TestCase::testCaseId).toList(),
                    "publication candidate ids");
            idempotencyKey = text(idempotencyKey, "publication idempotencyKey", 160);
            claimOwner = token(claimOwner, "claimOwner", 160);
            if (claimTtl == null || claimTtl.isNegative() || claimTtl.isZero()
                    || claimTtl.toSeconds() < 5 || claimTtl.toSeconds() > 3_600) {
                throw new IllegalArgumentException("publication claimTtl must be in 5..3600 seconds");
            }
        }
    }

    public record PublicationRequest(
            UUID publicationId,
            UUID workspaceId,
            UUID journeyId,
            UUID changeSetId,
            String changeSetHash,
            Scope scope,
            String idempotencyKey,
            String requestHash,
            List<ChangeOperation> operations,
            List<TestCase> testCases
    ) {
        public PublicationRequest {
            publicationId = uuid(publicationId, "request publicationId");
            workspaceId = uuid(workspaceId, "request workspaceId");
            journeyId = uuid(journeyId, "request journeyId");
            changeSetId = uuid(changeSetId, "request changeSetId");
            changeSetHash = sha256(changeSetHash, "request changeSetHash");
            scope = Objects.requireNonNull(scope, "request scope");
            idempotencyKey = text(idempotencyKey, "request idempotencyKey", 160);
            requestHash = sha256(requestHash, "requestHash");
            operations = boundedObjects(operations, "request operations", 1_000);
            testCases = boundedObjects(testCases, "request testCases", 1_000);
        }
    }

    public enum PublicationClaimStatus {
        CLAIMED,
        BUSY,
        CONFIRMED
    }

    public record PublicationClaim(
            UUID publicationId,
            PublicationClaimStatus status,
            UUID claimToken,
            PublicationReceipt confirmedReceipt
    ) {
        public PublicationClaim {
            publicationId = uuid(publicationId, "claim publicationId");
            status = Objects.requireNonNull(status, "claim status");
            if (status == PublicationClaimStatus.CLAIMED) {
                claimToken = uuid(claimToken, "claimToken");
                if (confirmedReceipt != null) {
                    throw new IllegalArgumentException("claimed publication cannot contain a receipt");
                }
            } else if (status == PublicationClaimStatus.CONFIRMED) {
                confirmedReceipt = Objects.requireNonNull(confirmedReceipt, "confirmedReceipt");
                if (claimToken != null) {
                    throw new IllegalArgumentException("confirmed publication cannot contain a claim token");
                }
            } else if (claimToken != null || confirmedReceipt != null) {
                throw new IllegalArgumentException("busy publication cannot contain claim data");
            }
        }
    }

    public record PublishedCaseConfirmation(
            UUID candidateCaseId,
            ChangeAction action,
            String remoteCaseId,
            String remoteRevision
    ) {
        public PublishedCaseConfirmation {
            candidateCaseId = uuid(candidateCaseId, "published candidateCaseId");
            action = Objects.requireNonNull(action, "published action");
            if (action == ChangeAction.SKIP_DUPLICATE) {
                throw new IllegalArgumentException("skipped duplicates cannot be reported as published");
            }
            remoteCaseId = text(remoteCaseId, "remoteCaseId", 200);
            remoteRevision = text(remoteRevision, "remoteRevision", 160);
        }
    }

    public record TmsServerConfirmation(
            UUID receiptId,
            UUID publicationId,
            UUID workspaceId,
            UUID journeyId,
            UUID changeSetId,
            String idempotencyKey,
            String requestHash,
            String serverId,
            String serverReceiptId,
            List<PublishedCaseConfirmation> publishedCases,
            Instant confirmedAt
    ) {
        public TmsServerConfirmation {
            receiptId = uuid(receiptId, "receiptId");
            publicationId = uuid(publicationId, "confirmation publicationId");
            workspaceId = uuid(workspaceId, "confirmation workspaceId");
            journeyId = uuid(journeyId, "confirmation journeyId");
            changeSetId = uuid(changeSetId, "confirmation changeSetId");
            idempotencyKey = text(idempotencyKey, "confirmation idempotencyKey", 160);
            requestHash = sha256(requestHash, "confirmation requestHash");
            serverId = token(serverId, "serverId", 160);
            serverReceiptId = text(serverReceiptId, "serverReceiptId", 200);
            publishedCases = boundedObjects(publishedCases, "publishedCases", 1_000);
            requireUnique(publishedCases.stream().map(PublishedCaseConfirmation::candidateCaseId).toList(),
                    "published candidate ids");
            requireUnique(publishedCases.stream().map(PublishedCaseConfirmation::remoteCaseId).toList(),
                    "remote case ids");
            confirmedAt = Objects.requireNonNull(confirmedAt, "confirmedAt");
        }
    }

    public record PublicationReceipt(
            UUID receiptId,
            UUID publicationId,
            UUID journeyId,
            UUID changeSetId,
            String idempotencyKey,
            String requestHash,
            String serverId,
            String serverReceiptId,
            List<PublishedCaseConfirmation> publishedCases,
            Instant confirmedAt
    ) {
        public PublicationReceipt {
            receiptId = uuid(receiptId, "receiptId");
            publicationId = uuid(publicationId, "publicationId");
            journeyId = uuid(journeyId, "journeyId");
            changeSetId = uuid(changeSetId, "changeSetId");
            idempotencyKey = text(idempotencyKey, "idempotencyKey", 160);
            requestHash = sha256(requestHash, "requestHash");
            serverId = token(serverId, "serverId", 160);
            serverReceiptId = text(serverReceiptId, "serverReceiptId", 200);
            publishedCases = boundedObjects(publishedCases, "publishedCases", 1_000);
            confirmedAt = Objects.requireNonNull(confirmedAt, "confirmedAt");
        }
    }

    private static void score(int value, String field) {
        if (value < 0 || value > 100) {
            throw new IllegalArgumentException(field + " must be in 0..100");
        }
    }

    private static UUID uuid(UUID value, String field) {
        UUID result = Objects.requireNonNull(value, field);
        if (result.equals(new UUID(0L, 0L))) {
            throw new IllegalArgumentException(field + " must not be the nil UUID");
        }
        return result;
    }

    private static String stableKey(String value, String field) {
        String result = text(value, field, 120);
        if (!STABLE_KEY.matcher(result).matches()) {
            throw new IllegalArgumentException(field + " contains unsupported characters");
        }
        return result;
    }

    private static String token(String value, String field, int maxLength) {
        String result = text(value, field, maxLength);
        if (!TOKEN.matcher(result).matches()) {
            throw new IllegalArgumentException(field + " contains unsupported characters");
        }
        return result;
    }

    private static String sha256(String value, String field) {
        String result = text(value, field, 64).toLowerCase(Locale.ROOT);
        if (!SHA_256.matcher(result).matches()) {
            throw new IllegalArgumentException(field + " must be a SHA-256 hash");
        }
        return result;
    }

    private static String optionalHash(String value, String field) {
        if (value == null || value.isBlank()) {
            return "";
        }
        return sha256(value, field);
    }

    private static String text(String value, String field, int maxLength) {
        String result = Objects.requireNonNull(value, field).trim();
        if (result.isEmpty() || result.length() > maxLength) {
            throw new IllegalArgumentException(field + " must contain 1.." + maxLength + " characters");
        }
        return result;
    }

    private static String optionalText(String value, int maxLength) {
        if (value == null || value.isBlank()) {
            return "";
        }
        String result = value.trim();
        if (result.length() > maxLength) {
            throw new IllegalArgumentException("optional text exceeds " + maxLength + " characters");
        }
        return result;
    }

    private static <T> List<T> boundedObjects(List<T> values, String field, int maxSize) {
        List<T> result = List.copyOf(values == null ? List.of() : values);
        if (result.size() > maxSize || result.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(field + " must contain at most " + maxSize + " non-null values");
        }
        return result;
    }

    private static List<String> boundedText(
            List<String> values,
            String field,
            int maxSize,
            int maxLength
    ) {
        List<String> result = boundedObjects(values, field, maxSize).stream()
                .map(value -> text(value, field + " item", maxLength))
                .toList();
        requireUnique(result, field);
        return result;
    }

    private static List<String> boundedTokens(
            List<String> values,
            String field,
            int maxSize,
            int maxLength
    ) {
        List<String> result = boundedObjects(values, field, maxSize).stream()
                .map(value -> token(value, field + " item", maxLength))
                .toList();
        requireUnique(result, field);
        return result;
    }

    private static List<UUID> boundedUuids(List<UUID> values, String field, int maxSize) {
        List<UUID> result = boundedObjects(values, field, maxSize).stream()
                .map(value -> uuid(value, field + " item"))
                .toList();
        requireUnique(result, field);
        return result;
    }

    private static void requireUnique(List<?> values, String field) {
        if (new HashSet<>(values).size() != values.size()) {
            throw new IllegalArgumentException(field + " must be unique");
        }
    }
}
