package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import java.util.*;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.*;

/**
 * Повторная смысловая проверка перед любым действием и перед записью.
 */
final class DefectJourneyIntegrity {

    private DefectJourneyIntegrity() {
    }

    static void requireSnapshot(JourneySnapshot snapshot) {
        JourneySnapshot value = Objects.requireNonNull(snapshot, "snapshot");
        String scopeHash = value.scope().scopeHash();
        requireRunReceipt(value.scope(), value.originalRun());
        if (value.originalRun().binding().purpose() != RunPurpose.ORIGINAL) {
            throw invalid("ORIGINAL_RUN_PURPOSE_INVALID");
        }
        requireAnalysis(value.scope(), value.originalRun(), value.analysis());
        if (!value.analysis().originalRunReceiptHash().equals(value.originalRun().receiptHash())
            || !DefectJourneyHashing.snapshotHash(value).equals(value.snapshotHash())) {
            throw invalid("J3_SNAPSHOT_HASH_OR_ANALYSIS_BINDING_INVALID");
        }
        if (value.sequence() == 1 && !value.previousSnapshotHash().equals(NO_HASH)) {
            throw invalid("J3_INITIAL_PREVIOUS_HASH_INVALID");
        }
        if (value.sequence() > 1 && value.previousSnapshotHash().equals(NO_HASH)) {
            throw invalid("J3_PREVIOUS_HASH_MISSING");
        }

        requireStageShape(value);
        value.reproduction().ifPresent(receipt -> requireReproduction(value, receipt));
        value.defectDraft().ifPresent(draft -> {
            if (!DefectJourneyHashing.defectDraftHash(draft).equals(draft.draftHash())
                || !draft.scopeHash().equals(scopeHash)
                || value.reproduction().isEmpty()
                || !draft.reproductionReceiptHash().equals(value.reproduction().orElseThrow().receiptHash())) {
                throw invalid("DEFECT_DRAFT_BINDING_INVALID");
            }
        });
        value.approval().ifPresent(approval -> requireApproval(value, approval));
        value.defectReceipt().ifPresent(receipt -> requireDefectReceipt(value, receipt));
        value.retestReceipt().ifPresent(receipt -> requireRetest(value, receipt));
    }

    static void requireRunReceipt(DataScope scope, VerifiedRunReceipt receipt) {
        String scopeHash = scope.scopeHash();
        if (!receipt.binding().scopeHash().equals(scopeHash)
            || !DefectJourneyHashing.runBindingHash(receipt.binding()).equals(receipt.binding().bindingHash())
            || !DefectJourneyHashing.runReceiptHash(receipt).equals(receipt.receiptHash())
            || !DefectJourneyHashing.selectedTestSetHash(receipt.executedTestIds())
            .equals(receipt.binding().selectedTestSetHash())) {
            throw invalid("RUN_RECEIPT_HASH_OR_SCOPE_INVALID");
        }
        if (receipt.evidence().stream().anyMatch(item -> !item.scopeHash().equals(scopeHash))
            || receipt.observations().stream().flatMap(item -> item.evidence().stream())
            .anyMatch(item -> !item.scopeHash().equals(scopeHash))) {
            throw invalid("RUN_RECEIPT_SCOPE_LEAK");
        }
        boolean official = receipt.evidence().stream().anyMatch(item -> item.verified()
            && item.kind() == EvidenceKind.RUN_RESULT
            && item.contentHash().equals(receipt.resultDigest())
            && !item.observedAt().isBefore(receipt.finishedAt()));
        if (!official) {
            throw invalid("RUN_RECEIPT_OFFICIAL_EVIDENCE_MISSING");
        }
        Set<String> executed = new HashSet<>(receipt.executedTestIds());
        Set<String> observed = new HashSet<>();
        for (TestObservation observation : receipt.observations()) {
            if (!executed.contains(observation.testId())) {
                throw invalid("RUN_OBSERVATION_OUTSIDE_SCOPE");
            }
            observed.add(observation.testId());
            if (observation.outcome() == TestOutcome.FAILED
                && observation.evidence().stream().noneMatch(item -> item.verified()
                && item.kind() == EvidenceKind.FAILURE_LOG)) {
                throw invalid("RUN_FAILURE_EVIDENCE_MISSING");
            }
        }
        if (!observed.containsAll(executed)) {
            throw invalid("RUN_OBSERVATIONS_INCOMPLETE");
        }
        boolean hasFailure = receipt.observations().stream()
            .anyMatch(item -> item.outcome() == TestOutcome.FAILED);
        boolean everyPassed = executed.stream().allMatch(testId -> receipt.observations().stream()
            .anyMatch(item -> item.testId().equals(testId) && item.outcome() == TestOutcome.PASSED));
        if ((receipt.outcome() == RunOutcome.PASSED && (hasFailure || !everyPassed))
            || (receipt.outcome() == RunOutcome.FAILED && !hasFailure)) {
            throw invalid("RUN_RECEIPT_OUTCOME_INVALID");
        }
    }

    static void requireAnalysis(
        DataScope scope,
        VerifiedRunReceipt originalRun,
        AnalysisBundle analysis
    ) {
        String scopeHash = scope.scopeHash();
        if (!DefectJourneyHashing.analysisHash(analysis).equals(analysis.analysisHash())
            || !analysis.originalRunReceiptHash().equals(originalRun.receiptHash())) {
            throw invalid("ANALYSIS_HASH_INVALID");
        }
        Set<String> executed = new HashSet<>(originalRun.executedTestIds());
        for (FlakinessProfile profile : analysis.history()) {
            if (!profile.scopeHash().equals(scopeHash)
                || !executed.contains(profile.testId())
                || !DefectJourneyHashing.flakinessProfileHash(profile).equals(profile.profileHash())
                || profile.evidence().stream().anyMatch(item -> !item.scopeHash().equals(scopeHash))) {
                throw invalid("TEST_HISTORY_BINDING_INVALID");
            }
        }

        Map<java.util.UUID, TestObservation> observations = new HashMap<>();
        originalRun.observations().forEach(item -> observations.put(item.observationId(), item));
        Set<String> clusterHashes = new HashSet<>();
        Set<String> clusterTestIds = new HashSet<>();
        for (FailureCluster cluster : analysis.clusters()) {
            if (!DefectJourneyHashing.failureClusterHash(cluster).equals(cluster.clusterHash())) {
                throw invalid("FAILURE_CLUSTER_HASH_INVALID");
            }
            clusterHashes.add(cluster.clusterHash());
            clusterTestIds.addAll(cluster.testIds());
            for (java.util.UUID observationId : cluster.observationIds()) {
                TestObservation observation = observations.get(observationId);
                if (observation == null
                    || observation.outcome() != TestOutcome.FAILED
                    || !cluster.testIds().contains(observation.testId())
                    || !DefectJourneyHashing.failureFingerprint(observation)
                    .equals(cluster.fingerprintHash())) {
                    throw invalid("FAILURE_CLUSTER_OBSERVATION_INVALID");
                }
            }
        }

        if (analysis.rootCause().isPresent()) {
            RootCauseAssessment cause = analysis.rootCause().orElseThrow();
            if (!cause.scopeHash().equals(scopeHash)
                || !cause.originalRunReceiptHash().equals(originalRun.receiptHash())
                || !DefectJourneyHashing.rootCauseHash(cause).equals(cause.assessmentHash())
                || !new HashSet<>(cause.clusterHashes()).equals(clusterHashes)
                || cause.assessedAt().isBefore(originalRun.verifiedAt())
                || cause.evidence().stream().anyMatch(item -> !item.scopeHash().equals(scopeHash))) {
                throw invalid("ROOT_CAUSE_BINDING_INVALID");
            }
            if (cause.evidence().stream().anyMatch(item -> item.observedAt().isAfter(cause.assessedAt())
                || item.observedAt().isBefore(originalRun.finishedAt()))) {
                throw invalid("ROOT_CAUSE_EVIDENCE_TIME_INVALID");
            }
        }
        if (analysis.recipe().isPresent()) {
            ReproductionRecipe recipe = analysis.recipe().orElseThrow();
            RootCauseAssessment cause = analysis.rootCause().orElseThrow();
            if (!recipe.scopeHash().equals(scopeHash)
                || !recipe.originalRunReceiptHash().equals(originalRun.receiptHash())
                || !recipe.rootCauseAssessmentHash().equals(cause.assessmentHash())
                || !DefectJourneyHashing.reproductionRecipeHash(recipe).equals(recipe.recipeHash())
                || !clusterTestIds.containsAll(recipe.targetTestIds())
                || recipe.createdAt().isBefore(cause.assessedAt())
                || recipe.evidence().stream().anyMatch(item -> !item.scopeHash().equals(scopeHash))) {
                throw invalid("REPRODUCTION_RECIPE_BINDING_INVALID");
            }
            if (recipe.evidence().stream().anyMatch(item -> item.observedAt().isAfter(recipe.createdAt())
                || item.observedAt().isBefore(cause.assessedAt()))) {
                throw invalid("REPRODUCTION_RECIPE_EVIDENCE_TIME_INVALID");
            }
        }
        if (analysis.status() == AnalysisStatus.READY) {
            RootCauseAssessment cause = analysis.rootCause().orElseThrow();
            ReproductionRecipe recipe = analysis.recipe().orElseThrow();
            boolean causeEvidence = cause.evidence().stream().anyMatch(item -> item.verified()
                && item.kind() == EvidenceKind.ROOT_CAUSE);
            boolean recipeEvidence = recipe.evidence().stream().anyMatch(item -> item.verified()
                && item.kind() == EvidenceKind.REPRODUCTION_PLAN);
            if (cause.status() != CauseStatus.ESTABLISHED || !causeEvidence || !recipeEvidence) {
                throw invalid("ANALYSIS_READY_EVIDENCE_INVALID");
            }
        }
    }

    private static void requireStageShape(JourneySnapshot snapshot) {
        boolean reproduction = snapshot.reproduction().isPresent();
        boolean draft = snapshot.defectDraft().isPresent();
        boolean approval = snapshot.approval().isPresent();
        boolean defect = snapshot.defectReceipt().isPresent();
        boolean retest = snapshot.retestReceipt().isPresent();
        boolean valid = switch (snapshot.stage()) {
            case ANALYZED -> !reproduction && !draft && !approval && !defect && !retest;
            case REPRODUCTION_FAILED, REPRODUCED -> reproduction
                && !draft && !approval && !defect && !retest;
            case DEFECT_APPROVED, DEFECT_REJECTED -> reproduction
                && draft && approval && !defect && !retest;
            case DEFECT_CREATED -> reproduction && draft && approval && defect && !retest;
            case RETEST_FAILED, RETEST_PASSED -> reproduction && draft && approval && defect && retest;
        };
        if (!valid) {
            throw invalid("J3_STAGE_ARTIFACT_SHAPE_INVALID");
        }
    }

    private static void requireReproduction(JourneySnapshot snapshot, ReproductionReceipt receipt) {
        requireRunReceipt(snapshot.scope(), receipt.runReceipt());
        ReproductionRecipe recipe = snapshot.analysis().recipe().orElseThrow();
        if (receipt.runReceipt().binding().purpose() != RunPurpose.REPRODUCTION
            || !receipt.runReceipt().binding().sourceHash().equals(recipe.recipeHash())
            || !receipt.runReceipt().binding().commitHash()
            .equals(snapshot.originalRun().binding().commitHash())
            || !receipt.runReceipt().binding().selectedTestSetHash()
            .equals(DefectJourneyHashing.selectedTestSetHash(recipe.targetTestIds()))
            || !DefectJourneyHashing.reproductionReceiptHash(receipt).equals(receipt.receiptHash())) {
            throw invalid("REPRODUCTION_RECEIPT_BINDING_INVALID");
        }
        Set<String> clusters = new HashSet<>(snapshot.analysis().clusters().stream()
            .map(FailureCluster::clusterHash).toList());
        if (!clusters.containsAll(receipt.matchedClusterHashes())) {
            throw invalid("REPRODUCTION_CLUSTER_BINDING_INVALID");
        }
        if ((snapshot.stage() == JourneyStage.REPRODUCED
            || snapshot.stage() == JourneyStage.DEFECT_APPROVED
            || snapshot.stage() == JourneyStage.DEFECT_REJECTED
            || snapshot.stage() == JourneyStage.DEFECT_CREATED
            || snapshot.stage() == JourneyStage.RETEST_FAILED
            || snapshot.stage() == JourneyStage.RETEST_PASSED)
            && receipt.status() != ReproductionStatus.REPRODUCED) {
            throw invalid("REPRODUCTION_STAGE_STATUS_INVALID");
        }
    }

    private static void requireApproval(JourneySnapshot snapshot, DefectApproval approval) {
        DefectDraft draft = snapshot.defectDraft().orElseThrow();
        ReproductionReceipt reproduction = snapshot.reproduction().orElseThrow();
        boolean initialApprovalStage = snapshot.stage() == JourneyStage.DEFECT_APPROVED
            || snapshot.stage() == JourneyStage.DEFECT_REJECTED;
        if (!approval.scopeHash().equals(snapshot.scope().scopeHash())
            || !approval.journeyId().equals(snapshot.journeyId())
            || !approval.reproductionReceiptHash().equals(reproduction.receiptHash())
            || !approval.defectDraftHash().equals(draft.draftHash())
            || !DefectJourneyHashing.approvalHash(approval).equals(approval.approvalHash())
            || !approval.evidence().verified()
            || approval.evidence().kind() != EvidenceKind.APPROVAL
            || !approval.evidence().scopeHash().equals(snapshot.scope().scopeHash())
            || !approval.evidence().contentHash().equals(draft.draftHash())
            || (initialApprovalStage
            && !approval.reproducedSnapshotHash().equals(snapshot.previousSnapshotHash()))) {
            throw invalid("DEFECT_APPROVAL_INVALID");
        }
        if ((snapshot.stage() == JourneyStage.DEFECT_REJECTED
            && approval.decision() != ApprovalDecision.REJECTED)
            || (snapshot.stage() != JourneyStage.DEFECT_REJECTED
            && approval.decision() != ApprovalDecision.APPROVED)) {
            throw invalid("DEFECT_APPROVAL_DECISION_INVALID");
        }
    }

    private static void requireDefectReceipt(
        JourneySnapshot snapshot,
        VerifiedDefectReceipt receipt
    ) {
        DefectDraft draft = snapshot.defectDraft().orElseThrow();
        DefectApproval approval = snapshot.approval().orElseThrow();
        boolean evidence = receipt.evidence().stream().anyMatch(item -> item.verified()
            && item.kind() == EvidenceKind.DEFECT_TRACKER
            && item.contentHash().equals(receipt.recordDigest()));
        if (!receipt.scopeHash().equals(snapshot.scope().scopeHash())
            || !receipt.defectDraftHash().equals(draft.draftHash())
            || !receipt.approvalHash().equals(approval.approvalHash())
            || !DefectJourneyHashing.defectReceiptHash(receipt).equals(receipt.receiptHash())
            || receipt.evidence().stream().anyMatch(item -> !item.scopeHash().equals(snapshot.scope().scopeHash()))
            || !evidence) {
            throw invalid("DEFECT_RECEIPT_INVALID");
        }
    }

    private static void requireRetest(JourneySnapshot snapshot, RetestReceipt receipt) {
        requireRunReceipt(snapshot.scope(), receipt.runReceipt());
        VerifiedDefectReceipt defect = snapshot.defectReceipt().orElseThrow();
        ReproductionRecipe recipe = snapshot.analysis().recipe().orElseThrow();
        if (!receipt.defectReceiptHash().equals(defect.receiptHash())
            || !receipt.fixedCommitHash().equals(receipt.runReceipt().binding().commitHash())
            || receipt.runReceipt().binding().purpose() != RunPurpose.RETEST
            || !receipt.runReceipt().binding().sourceHash().equals(defect.receiptHash())
            || !receipt.runReceipt().binding().selectedTestSetHash()
            .equals(DefectJourneyHashing.selectedTestSetHash(recipe.targetTestIds()))
            || receipt.runReceipt().locator().equals(snapshot.originalRun().locator())
            || !receipt.runReceipt().verifiedAt().isAfter(snapshot.originalRun().verifiedAt())
            || !DefectJourneyHashing.retestReceiptHash(receipt).equals(receipt.receiptHash())) {
            throw invalid("RETEST_RECEIPT_BINDING_INVALID");
        }
        RetestStatus expected = receipt.runReceipt().outcome() == RunOutcome.PASSED
            ? RetestStatus.PASSED
            : RetestStatus.FAILED;
        JourneyStage expectedStage = expected == RetestStatus.PASSED
            ? JourneyStage.RETEST_PASSED
            : JourneyStage.RETEST_FAILED;
        if (receipt.status() != expected || snapshot.stage() != expectedStage) {
            throw invalid("RETEST_RECEIPT_STATUS_INVALID");
        }
    }

    private static IllegalArgumentException invalid(String code) {
        return new IllegalArgumentException(code);
    }
}
