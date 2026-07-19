package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.*;

/**
 * Канонические SHA-256, связывающие все стадии J3.
 */
public final class DefectJourneyHashing {

    private DefectJourneyHashing() {
    }

    public static String scopeHash(DataScope scope) {
        return new Canonical("j3-scope-v1")
            .add(scope.tenantId()).add(scope.projectId()).add(scope.workspaceId()).digest();
    }

    public static String selectedTestSetHash(List<String> testIds) {
        Canonical value = new Canonical("j3-selected-tests-v1");
        testIds.stream().sorted().forEach(value::add);
        return value.digest();
    }

    public static String runBindingHash(RunBinding binding) {
        return new Canonical("j3-run-binding-v1")
            .add(binding.scopeHash()).add(binding.purpose()).add(binding.commitHash())
            .add(binding.selectedTestSetHash()).add(binding.configurationHash())
            .add(binding.sourceHash()).digest();
    }

    public static String failureFingerprint(TestObservation observation) {
        return new Canonical("j3-failure-fingerprint-v1")
            .add(observation.errorClass()).add(observation.failureMessageHash())
            .add(observation.stackTraceHash()).digest();
    }

    public static String runReceiptHash(VerifiedRunReceipt receipt) {
        Canonical value = new Canonical("j3-run-receipt-v1")
            .add(receipt.receiptId())
            .add(receipt.locator().provider()).add(receipt.locator().project())
            .add(receipt.locator().pipeline()).add(receipt.locator().externalRunId())
            .add(receipt.locator().attempt()).add(receipt.binding().bindingHash())
            .add(receipt.outcome()).add(receipt.exitCode()).add(receipt.resultDigest())
            .add(receipt.startedAt()).add(receipt.finishedAt()).add(receipt.verifiedAt());
        receipt.executedTestIds().stream().sorted().forEach(value::add);
        appendObservations(value, receipt.observations());
        appendEvidence(value, receipt.evidence());
        return value.digest();
    }

    public static String flakinessProfileHash(FlakinessProfile profile) {
        Canonical value = new Canonical("j3-flakiness-profile-v1")
            .add(profile.scopeHash()).add(profile.testId()).add(profile.observedRuns())
            .add(profile.failedRuns()).add(profile.outcomeTransitions());
        appendEvidence(value, profile.evidence());
        return value.digest();
    }

    public static String failureClusterHash(FailureCluster cluster) {
        Canonical value = new Canonical("j3-failure-cluster-v1")
            .add(cluster.clusterId()).add(cluster.fingerprintHash()).add(cluster.kind());
        cluster.testIds().stream().sorted().forEach(value::add);
        cluster.observationIds().stream().map(Object::toString).sorted().forEach(value::add);
        cluster.profileHashes().stream().sorted().forEach(value::add);
        cluster.evidenceHashes().stream().sorted().forEach(value::add);
        return value.digest();
    }

    public static String rootCauseHash(RootCauseAssessment assessment) {
        Canonical value = new Canonical("j3-root-cause-v1")
            .add(assessment.scopeHash()).add(assessment.originalRunReceiptHash())
            .add(assessment.status()).add(assessment.reasonCode()).add(assessment.cause())
            .add(assessment.confidenceBasisPoints()).add(assessment.assessedAt());
        assessment.clusterHashes().stream().sorted().forEach(value::add);
        assessment.suspectedArtifactHashes().stream().sorted().forEach(value::add);
        appendEvidence(value, assessment.evidence());
        return value.digest();
    }

    public static String reproductionRecipeHash(ReproductionRecipe recipe) {
        Canonical value = new Canonical("j3-reproduction-recipe-v1")
            .add(recipe.recipeId()).add(recipe.scopeHash()).add(recipe.originalRunReceiptHash())
            .add(recipe.rootCauseAssessmentHash()).add(recipe.environmentHash())
            .add(recipe.inputBundleHash()).add(recipe.runnerProfile()).add(recipe.createdAt());
        recipe.targetTestIds().stream().sorted().forEach(value::add);
        appendEvidence(value, recipe.evidence());
        return value.digest();
    }

    public static String analysisHash(AnalysisBundle analysis) {
        Canonical value = new Canonical("j3-analysis-v1")
            .add(analysis.originalRunReceiptHash()).add(analysis.status())
            .add(analysis.reasonCode()).add(analysis.analyzedAt());
        analysis.history().stream().map(FlakinessProfile::profileHash).sorted().forEach(value::add);
        analysis.clusters().stream().map(FailureCluster::clusterHash).sorted().forEach(value::add);
        value.add(analysis.rootCause().map(RootCauseAssessment::assessmentHash).orElse(""));
        value.add(analysis.recipe().map(ReproductionRecipe::recipeHash).orElse(""));
        return value.digest();
    }

    public static String reproductionReceiptHash(ReproductionReceipt receipt) {
        Canonical value = new Canonical("j3-reproduction-receipt-v1")
            .add(receipt.runReceipt().receiptHash()).add(receipt.status()).add(receipt.createdAt());
        receipt.matchedClusterHashes().stream().sorted().forEach(value::add);
        return value.digest();
    }

    public static String defectDraftHash(DefectDraft draft) {
        Canonical value = new Canonical("j3-defect-draft-v3")
            .add(draft.scopeHash()).add(draft.reproductionReceiptHash())
            .add(draft.trackerProject()).add(draft.issueType()).add(draft.severity())
            .add(draft.titleArtifact().artifactId()).add(draft.titleArtifact().contentHash())
            .add(draft.titleArtifact().mediaType())
            .add(draft.descriptionArtifact().artifactId())
            .add(draft.descriptionArtifact().contentHash())
            .add(draft.descriptionArtifact().mediaType());
        draft.attachmentArtifacts()
            .forEach(item -> value.add(item.artifactId()).add(item.contentHash()).add(item.mediaType()));
        return value.digest();
    }

    public static String approvalHash(DefectApproval approval) {
        Canonical value = new Canonical("j3-defect-approval-v1")
            .add(approval.approvalId()).add(approval.scopeHash()).add(approval.journeyId())
            .add(approval.reproducedSnapshotHash()).add(approval.reproductionReceiptHash())
            .add(approval.defectDraftHash()).add(approval.actorId()).add(approval.decision())
            .add(approval.decidedAt());
        appendEvidence(value, List.of(approval.evidence()));
        return value.digest();
    }

    public static String defectCreateRequestHash(DefectCreateRequest request) {
        return new Canonical("j3-defect-create-request-v1")
            .add(request.requestId()).add(request.idempotencyKey()).add(request.scope().scopeHash())
            .add(request.draft().draftHash()).add(request.approvalHash())
            .add(request.requestedAt()).digest();
    }

    public static String defectReceiptHash(VerifiedDefectReceipt receipt) {
        Canonical value = new Canonical("j3-defect-receipt-v1")
            .add(receipt.receiptId()).add(receipt.handle().provider())
            .add(receipt.handle().trackerProject()).add(receipt.handle().externalDefectId())
            .add(receipt.handle().requestHash()).add(receipt.handle().createdAt())
            .add(receipt.scopeHash()).add(receipt.defectDraftHash()).add(receipt.approvalHash())
            .add(receipt.status()).add(receipt.recordDigest()).add(receipt.verifiedAt());
        appendEvidence(value, receipt.evidence());
        return value.digest();
    }

    public static String retestReceiptHash(RetestReceipt receipt) {
        return new Canonical("j3-retest-receipt-v1")
            .add(receipt.runReceipt().receiptHash()).add(receipt.defectReceiptHash())
            .add(receipt.fixedCommitHash()).add(receipt.status()).add(receipt.createdAt()).digest();
    }

    public static String snapshotHash(JourneySnapshot snapshot) {
        return new Canonical("j3-snapshot-v1")
            .add(snapshot.journeyId()).add(snapshot.scope().scopeHash()).add(snapshot.sequence())
            .add(snapshot.stage()).add(snapshot.previousSnapshotHash())
            .add(snapshot.originalRun().receiptHash()).add(snapshot.analysis().analysisHash())
            .add(snapshot.reproduction().map(ReproductionReceipt::receiptHash).orElse(""))
            .add(snapshot.defectDraft().map(DefectDraft::draftHash).orElse(""))
            .add(snapshot.approval().map(DefectApproval::approvalHash).orElse(""))
            .add(snapshot.defectReceipt().map(VerifiedDefectReceipt::receiptHash).orElse(""))
            .add(snapshot.retestReceipt().map(RetestReceipt::receiptHash).orElse(""))
            .add(snapshot.lastIdempotencyKey()).add(snapshot.lastCommandHash())
            .add(snapshot.createdAt()).digest();
    }

    public static String analyzeCommandHash(AnalyzeCommand command) {
        Canonical value = new Canonical("j3-analyze-command-v1")
            .add(command.journeyId()).add(command.scope().scopeHash())
            .add(command.originalRunReceiptId())
            .add(command.originalRunLocator().provider()).add(command.originalRunLocator().project())
            .add(command.originalRunLocator().pipeline()).add(command.originalRunLocator().externalRunId())
            .add(command.originalRunLocator().attempt()).add(command.commitHash())
            .add(command.configurationHash()).add(command.codeSnapshotHash())
            .add(command.idempotencyKey()).add(command.requestedAt());
        command.expectedTestIds().forEach(value::add);
        return value.digest();
    }

    public static String reproduceCommandHash(ReproduceCommand command) {
        ReproductionRecipe recipe = command.snapshot().analysis().recipe().orElseThrow();
        Canonical value = new Canonical("j3-reproduce-command-v2")
            .add(command.snapshot().snapshotHash()).add(command.requestId()).add(command.runReceiptId())
            .add(command.idempotencyKey()).add(command.configurationHash())
            .add(command.requestedAt()).add(recipe.runnerProfile())
            .add(recipe.environmentHash()).add(recipe.inputBundleHash());
        recipe.targetTestIds().forEach(value::add);
        return value.digest();
    }

    public static String approveCommandHash(ApproveDefectCommand command) {
        return new Canonical("j3-approve-command-v1")
            .add(command.snapshot().snapshotHash()).add(command.approvalId())
            .add(command.idempotencyKey()).add(command.actorId()).add(command.decision())
            .add(command.approvalEvidence().evidenceId()).add(command.approvalEvidence().contentHash())
            .add(command.draft().draftHash()).add(command.requestedAt()).digest();
    }

    public static String createDefectCommandHash(CreateDefectCommand command) {
        return new Canonical("j3-create-defect-command-v1")
            .add(command.snapshot().snapshotHash()).add(command.requestId())
            .add(command.defectReceiptId()).add(command.idempotencyKey())
            .add(command.requestedAt()).digest();
    }

    public static String retestCommandHash(RetestCommand command) {
        ReproductionRecipe recipe = command.snapshot().analysis().recipe().orElseThrow();
        Canonical value = new Canonical("j3-retest-command-v2")
            .add(command.snapshot().snapshotHash()).add(command.requestId())
            .add(command.runReceiptId()).add(command.retestReceiptId())
            .add(command.idempotencyKey()).add(command.fixedCommitHash())
            .add(command.configurationHash()).add(command.requestedAt())
            .add(recipe.runnerProfile()).add(recipe.environmentHash()).add(recipe.inputBundleHash());
        recipe.targetTestIds().forEach(value::add);
        return value.digest();
    }

    private static void appendObservations(Canonical value, List<TestObservation> observations) {
        observations.stream().sorted(Comparator.comparing(item -> item.observationId().toString()))
            .forEach(item -> {
                value.add(item.observationId()).add(item.testId()).add(item.attempt()).add(item.outcome())
                    .add(item.errorClass()).add(item.failureMessageHash()).add(item.stackTraceHash())
                    .add(item.durationMillis()).add(item.observedAt());
                appendEvidence(value, item.evidence());
            });
    }

    private static void appendEvidence(Canonical value, List<EvidenceRef> evidence) {
        evidence.stream().sorted(Comparator.comparing(item -> item.evidenceId().toString()))
            .forEach(item -> value.add(item.evidenceId()).add(item.scopeHash()).add(item.kind())
                .add(item.contentHash()).add(item.integrity()).add(item.source())
                .add(item.subjectId()).add(item.observedAt()));
    }

    private static final class Canonical {
        private final StringBuilder value = new StringBuilder();

        private Canonical(String schema) {
            add(schema);
        }

        private Canonical add(Object item) {
            String text = item == null ? "" : item instanceof Instant instant
                                              ? instant.toString()
                                              : String.valueOf(item);
            value.append(text.length()).append(':').append(text).append(';');
            return this;
        }

        private String digest() {
            try {
                byte[] bytes = MessageDigest.getInstance("SHA-256")
                    .digest(value.toString().getBytes(StandardCharsets.UTF_8));
                return HexFormat.of().formatHex(bytes);
            } catch (NoSuchAlgorithmException error) {
                throw new IllegalStateException("SHA-256 недоступен", error);
            }
        }
    }
}
