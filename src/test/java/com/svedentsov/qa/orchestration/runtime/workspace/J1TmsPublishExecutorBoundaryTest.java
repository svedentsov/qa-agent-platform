package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionArtifactStore;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Command;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ParentArtifactSet;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.ApproveRequirementChangeSetUseCase;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.PrepareRequirementJourneyUseCase;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.PublishRequirementChangeSetUseCase;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementPublishPauseCoordinator;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class J1TmsPublishExecutorBoundaryTest {
    private static final String H1 = "1".repeat(64);
    private static final String H2 = "2".repeat(64);
    private static final Instant NOW = Instant.parse("2026-07-14T10:00:00Z");
    private static final UUID WORKSPACE = uuid(1);
    private static final UUID PROJECT = uuid(2);
    private static final UUID SESSION = uuid(3);
    private static final UUID RUN = uuid(4);
    private static final UUID STEP = uuid(5);

    private final J1WorkspaceArtifactSupport support = new J1WorkspaceArtifactSupport(
        mock(WorkspaceJourneyContextArtifactReader.class),
        mock(WorkspaceExecutionArtifactStore.class),
        new ObjectMapper().findAndRegisterModules());
    private final J1TmsPublishExecutor executor = new J1TmsPublishExecutor(
        support,
        mock(PrepareRequirementJourneyUseCase.class),
        mock(ApproveRequirementChangeSetUseCase.class),
        mock(PublishRequirementChangeSetUseCase.class),
        mock(RequirementPublishPauseCoordinator.class));

    @Test
    void constructorRequiresEveryUseCase() {
        assertThatThrownBy(() -> new J1TmsPublishExecutor(
            support, null, mock(ApproveRequirementChangeSetUseCase.class),
            mock(PublishRequirementChangeSetUseCase.class), mock(RequirementPublishPauseCoordinator.class)))
            .isInstanceOf(NullPointerException.class).hasMessage("prepare");
        assertThatThrownBy(() -> new J1TmsPublishExecutor(
            support, mock(PrepareRequirementJourneyUseCase.class), null,
            mock(PublishRequirementChangeSetUseCase.class), mock(RequirementPublishPauseCoordinator.class)))
            .isInstanceOf(NullPointerException.class).hasMessage("approve");
        assertThatThrownBy(() -> new J1TmsPublishExecutor(
            support, mock(PrepareRequirementJourneyUseCase.class),
            mock(ApproveRequirementChangeSetUseCase.class), null,
            mock(RequirementPublishPauseCoordinator.class)))
            .isInstanceOf(NullPointerException.class).hasMessage("publish");
        assertThatThrownBy(() -> new J1TmsPublishExecutor(
            support, mock(PrepareRequirementJourneyUseCase.class),
            mock(ApproveRequirementChangeSetUseCase.class),
            mock(PublishRequirementChangeSetUseCase.class), null))
            .isInstanceOf(NullPointerException.class).hasMessage("pauses");
    }

    @Test
    void validatesExactReviewAndPreparedChangeSetBinding() {
        PreparedChangeSetSnapshot snapshot = snapshot(support.hash(List.of()));
        ReviewData data = data(snapshot);
        invokeValidateReview(data.review(), snapshot);

        ReviewData wrongSchema = data(snapshot);
        wrongSchema.schemaVersion = "v1";
        assertInvalidReview(wrongSchema.review(), snapshot);

        ReviewArtifact badEvidence = data.review();
        badEvidence = copy(badEvidence, badEvidence.schemaVersion(), badEvidence.requirementId(),
            badEvidence.coverageEvidenceHash(), badEvidence.coverageCandidateCaseIds(),
            uuid(999), badEvidence.candidatesHash(), badEvidence.changeOperations(),
            badEvidence.skippedDuplicateBindings(), H2);
        assertInvalidReview(badEvidence, snapshot);

        ReviewData wrongChangeSet = data(snapshot);
        wrongChangeSet.changeSetId = uuid(100);
        assertInvalidReview(wrongChangeSet.review(), snapshot);
        ReviewData wrongRequirement = data(snapshot);
        wrongRequirement.requirementId = uuid(101);
        assertInvalidReview(wrongRequirement.review(), snapshot);
        ReviewData wrongChangeHash = data(snapshot);
        wrongChangeHash.changeSetHash = H2;
        assertInvalidReview(wrongChangeHash.review(), snapshot);
        ReviewData wrongCandidateHash = data(snapshot);
        wrongCandidateHash.candidatesHash = H2;
        assertInvalidReview(wrongCandidateHash.review(), snapshot);

        PreparedChangeSetSnapshot internallyWrongCandidates = snapshot(H2);
        ReviewData matchingWrongCandidates = data(internallyWrongCandidates);
        assertInvalidReview(matchingWrongCandidates.review(), internallyWrongCandidates);

        ReviewData wrongOperations = data(snapshot);
        wrongOperations.operations = List.of(new ChangeOperation(
            wrongOperations.candidateId, ChangeAction.CREATE, "", "different"));
        assertInvalidReview(wrongOperations.review(), snapshot);
        ReviewData missingCoverage = data(snapshot);
        missingCoverage.coverageIds = List.of(uuid(102));
        assertInvalidReview(missingCoverage.review(), snapshot);
        ReviewData duplicateCoverage = data(snapshot);
        duplicateCoverage.coverageIds = List.of(duplicateCoverage.candidateId, duplicateCoverage.candidateId);
        assertInvalidReview(duplicateCoverage.review(), snapshot);
        ReviewData invalidCoverageHash = data(snapshot);
        invalidCoverageHash.coverageEvidenceHash = "not-a-hash";
        assertInvalidReview(invalidCoverageHash.review(), snapshot);
    }

    @Test
    void validatesEverySkippedDuplicateBindingCoordinate() {
        PreparedChangeSetSnapshot snapshot = snapshot(support.hash(List.of()));
        UUID candidate = snapshot.changeSet().operations().getFirst().candidateCaseId();
        UUID existing = uuid(200);
        ChangeOperation skip = new ChangeOperation(
            candidate, ChangeAction.SKIP_DUPLICATE, existing.toString(), "duplicate");
        SkippedDuplicateBinding valid = new SkippedDuplicateBinding(candidate, existing, PROJECT, H1, H2);

        invokeValidateSkipped(data(snapshot, List.of(skip), List.of(valid), List.of(candidate)).review());
        assertInvalidSkipped(data(snapshot, List.of(skip), List.of(valid, valid), List.of(candidate)).review());
        assertInvalidSkipped(data(snapshot, List.of(skip), List.of(new SkippedDuplicateBinding(
            candidate, existing, uuid(201), H1, H2)), List.of(candidate)).review());
        assertInvalidSkipped(data(snapshot, List.of(skip), List.of(new SkippedDuplicateBinding(
            candidate, existing, PROJECT, "bad", H2)), List.of(candidate)).review());
        assertInvalidSkipped(data(snapshot, List.of(skip), List.of(new SkippedDuplicateBinding(
            candidate, existing, PROJECT, H1, "bad")), List.of(candidate)).review());
        assertInvalidSkipped(data(snapshot, List.of(skip), List.of(new SkippedDuplicateBinding(
            uuid(202), existing, PROJECT, H1, H2)), List.of(candidate)).review());
        assertInvalidSkipped(data(snapshot, List.of(skip), List.of(new SkippedDuplicateBinding(
            candidate, uuid(203), PROJECT, H1, H2)), List.of(candidate)).review());
        assertInvalidSkipped(data(snapshot, List.of(skip), List.of(), List.of(candidate)).review());
    }

    @Test
    void publishesOnlyTheExactAccountedCaseSet() {
        PreparedChangeSetSnapshot snapshot = snapshot(support.hash(List.of()));
        ReviewArtifact review = data(snapshot).review();
        UUID candidate = review.coverageCandidateCaseIds().getFirst();
        PublicationReceipt valid = receipt(review, List.of(
            new PublishedCaseConfirmation(candidate, ChangeAction.CREATE, "TMS-1", "1")));

        PublishReceiptArtifact artifact = publishArtifact(review, valid);
        assertThat(artifact.receipt()).isEqualTo(valid);
        assertThat(artifact.coverageCandidateCaseIds()).containsExactly(candidate);

        assertInvalidReceipt(review, receipt(uuid(300), review.journeyId(), review.changeSetId(), valid.publishedCases()));
        assertInvalidReceipt(review, receipt(review.publicationId(), uuid(301), review.changeSetId(), valid.publishedCases()));
        assertInvalidReceipt(review, receipt(review.publicationId(), review.journeyId(), uuid(302), valid.publishedCases()));

        ReviewData duplicateOperations = data(snapshot);
        duplicateOperations.operations = List.of(
            new ChangeOperation(candidate, ChangeAction.CREATE, "", "one"),
            new ChangeOperation(candidate, ChangeAction.UPDATE, "TMS-1", "two"));
        assertInvalidReceipt(duplicateOperations.review(), valid);

        PublicationReceipt duplicateReceipt = receipt(review, List.of(
            new PublishedCaseConfirmation(candidate, ChangeAction.CREATE, "TMS-1", "1"),
            new PublishedCaseConfirmation(candidate, ChangeAction.UPDATE, "TMS-2", "2")));
        assertInvalidReceipt(review, duplicateReceipt);

        assertInvalidReceipt(review, receipt(review, List.of(
            new PublishedCaseConfirmation(candidate, ChangeAction.UPDATE, "TMS-1", "1"))));
        assertInvalidReceipt(review, receipt(review, List.of()));

        UUID existing = uuid(400);
        ChangeOperation skip = new ChangeOperation(candidate, ChangeAction.SKIP_DUPLICATE,
            existing.toString(), "duplicate");
        ReviewArtifact skipped = data(snapshot, List.of(skip), List.of(
            new SkippedDuplicateBinding(candidate, existing, PROJECT, H1, H2)), List.of(candidate)).review();
        assertThat(publishArtifact(skipped, receipt(skipped, List.of())).receipt()).isNotNull();
        assertInvalidReceipt(skipped, receipt(skipped, List.of(
            new PublishedCaseConfirmation(candidate, ChangeAction.CREATE, "TMS-1", "1"))));
    }

    private PreparedChangeSetSnapshot snapshot(String candidatesHash) {
        UUID candidate = uuid(10);
        ChangeSet changeSet = new ChangeSet(
            uuid(11), uuid(12), uuid(13),
            List.of(new ChangeOperation(candidate, ChangeAction.CREATE, "", "create")),
            "change set");
        return new PreparedChangeSetSnapshot(
            uuid(14), WORKSPACE, "request-key",
            new Scope("tenant", PROJECT, SESSION), JourneyState.APPROVED, H1,
            changeSet, H1, List.of(), candidatesHash);
    }

    private ReviewData data(PreparedChangeSetSnapshot snapshot) {
        return data(snapshot, snapshot.changeSet().operations(), List.of(),
            List.of(snapshot.changeSet().operations().getFirst().candidateCaseId()));
    }

    private ReviewData data(
        PreparedChangeSetSnapshot snapshot,
        List<ChangeOperation> operations,
        List<SkippedDuplicateBinding> skipped,
        List<UUID> coverageIds
    ) {
        ReviewData data = new ReviewData();
        data.schemaVersion = "j1-review-and-dedup-v2";
        data.requirementId = snapshot.changeSet().requirementId();
        data.coverageEvidenceHash = H1;
        data.coverageIds = coverageIds;
        data.journeyId = snapshot.journeyId();
        data.changeSetId = snapshot.changeSet().changeSetId();
        data.changeSetHash = snapshot.changeSetHash();
        data.candidatesHash = snapshot.candidatesHash();
        data.operations = operations;
        data.skipped = skipped;
        data.candidateId = snapshot.changeSet().operations().getFirst().candidateCaseId();
        return data;
    }

    private Command command() {
        return new Command(
            WORKSPACE, RUN, STEP, "publish", executor.binding(),
            new com.svedentsov.qa.orchestration.runtime.workspace.journey
                .WorkspaceJourneyCapabilityContracts.Scope("tenant", PROJECT, SESSION),
            Optional.empty(), ParentArtifactSet.exact(List.of()), H1, Map.of(),
            List.of("j1.tms-publish-receipt"), List.of("schema"));
    }

    private PublicationReceipt receipt(ReviewArtifact review, List<PublishedCaseConfirmation> cases) {
        return receipt(review.publicationId(), review.journeyId(), review.changeSetId(), cases);
    }

    private PublicationReceipt receipt(
        UUID publicationId,
        UUID journeyId,
        UUID changeSetId,
        List<PublishedCaseConfirmation> cases
    ) {
        return new PublicationReceipt(
            uuid(500), publicationId, journeyId, changeSetId,
            "publish-key", H1, "local-tms", "receipt-1", cases, NOW);
    }

    private PublishReceiptArtifact publishArtifact(ReviewArtifact review, PublicationReceipt receipt) {
        return (PublishReceiptArtifact) invoke(
            "publishArtifact",
            new Class<?>[]{Command.class, ReviewArtifact.class, PublicationReceipt.class},
            command(), review, receipt);
    }

    private void invokeValidateReview(ReviewArtifact review, PreparedChangeSetSnapshot snapshot) {
        invoke("validateReviewBinding",
            new Class<?>[]{Command.class, ReviewArtifact.class, PreparedChangeSetSnapshot.class},
            command(), review, snapshot);
    }

    private void invokeValidateSkipped(ReviewArtifact review) {
        invoke("validateSkippedDuplicateBindings",
            new Class<?>[]{Command.class, ReviewArtifact.class}, command(), review);
    }

    private void assertInvalidReview(ReviewArtifact review, PreparedChangeSetSnapshot snapshot) {
        assertThatThrownBy(() -> invokeValidateReview(review, snapshot))
            .isInstanceOf(WorkspaceJourneyCapabilityUnavailableException.class);
    }

    private void assertInvalidSkipped(ReviewArtifact review) {
        assertThatThrownBy(() -> invokeValidateSkipped(review))
            .isInstanceOf(WorkspaceJourneyCapabilityUnavailableException.class);
    }

    private void assertInvalidReceipt(ReviewArtifact review, PublicationReceipt receipt) {
        assertThatThrownBy(() -> publishArtifact(review, receipt))
            .isInstanceOf(WorkspaceJourneyCapabilityUnavailableException.class);
    }

    private ReviewArtifact copy(
        ReviewArtifact source,
        String schemaVersion,
        UUID requirementId,
        String coverageHash,
        List<UUID> coverageIds,
        UUID changeSetId,
        String candidatesHash,
        List<ChangeOperation> operations,
        List<SkippedDuplicateBinding> skipped,
        String evidenceHash
    ) {
        return new ReviewArtifact(
            schemaVersion, requirementId, coverageHash, coverageIds,
            source.journeyId(), changeSetId, source.changeSetHash(), candidatesHash,
            operations, skipped, source.pauseId(), source.publicationId(), source.publishStepId(),
            source.publishTaskId(), source.initialApprovalId(), source.initialApprovalExpiresAt(),
            source.duplicateScan(), source.qualityReviews(), source.projectCaseCount(), evidenceHash);
    }

    private Object invoke(String name, Class<?>[] parameterTypes, Object... arguments) {
        try {
            Method method = J1TmsPublishExecutor.class.getDeclaredMethod(name, parameterTypes);
            method.setAccessible(true);
            return method.invoke(executor, arguments);
        } catch (InvocationTargetException error) {
            Throwable cause = error.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new AssertionError(cause);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private static UUID uuid(long value) {
        return new UUID(0, value);
    }

    private final class ReviewData {
        String schemaVersion;
        UUID requirementId;
        String coverageEvidenceHash;
        List<UUID> coverageIds;
        UUID journeyId;
        UUID changeSetId;
        String changeSetHash;
        String candidatesHash;
        List<ChangeOperation> operations;
        List<SkippedDuplicateBinding> skipped;
        UUID candidateId;

        ReviewArtifact review() {
            ReviewArtifact draft = new ReviewArtifact(
                schemaVersion, requirementId, coverageEvidenceHash, coverageIds,
                journeyId, changeSetId, changeSetHash, candidatesHash, operations, skipped,
                uuid(600), uuid(601), STEP, uuid(602), uuid(603), NOW.plusSeconds(600),
                null, List.of(), 0, J1WorkspaceArtifactSupport.ZERO_HASH);
            return draft.withEvidenceHash(support.hashWithoutField(draft, "evidenceHash"));
        }
    }
}
