package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.*;

/** Канонические SHA-256 для точной связи всех стадий J2. */
public final class RegressionHashing {

    private RegressionHashing() {
    }

    public static String diffSnapshotHash(DiffSnapshot value) {
        Canonical canonical = new Canonical("j2-diff-v1")
            .add(value.snapshotId()).add(value.workspaceId()).add(value.repositoryId())
            .add(value.base().ref()).add(value.base().commitHash())
            .add(value.head().ref()).add(value.head().commitHash())
            .add(value.mergeBaseCommit()).add(value.diffHash()).add(value.observedAt());
        value.changedFiles().stream()
            .sorted(Comparator.comparing(ChangedFile::path).thenComparing(item -> item.kind().name()))
            .forEach(item -> canonical.add(item.path()).add(item.previousPath()).add(item.kind())
                .add(item.patchHash()).add(item.additions()).add(item.deletions()));
        appendEvidence(canonical, value.evidence());
        return canonical.digest();
    }

    public static String impactHash(ChangeImpact value) {
        Canonical canonical = new Canonical("j2-impact-v1").add(value.diffSnapshotHash());
        value.targets().stream().sorted(Comparator.comparing(ImpactTarget::targetId)).forEach(target -> {
            canonical.add(target.targetId()).add(target.kind()).add(target.risk())
                .add(target.confidenceBasisPoints());
            target.changedPaths().stream().sorted().forEach(canonical::add);
            appendEvidence(canonical, target.evidence());
        });
        value.unknownAreas().stream().sorted(Comparator.comparing(UnknownArea::code)).forEach(area -> {
            canonical.add(area.code()).add(area.description());
            area.changedPaths().stream().sorted().forEach(canonical::add);
        });
        return canonical.digest();
    }

    public static String affectedTestSetHash(AffectedTestSet value) {
        Canonical canonical = new Canonical("j2-affected-v2")
            .add(value.diffSnapshotHash()).add(value.impactHash());
        value.tests().stream().sorted(Comparator.comparing(AffectedTest::testId)).forEach(test -> {
            canonical.add(test.testId()).add(test.type()).add(test.sourcePath())
                .add(test.estimatedDurationMillis()).add(test.historicalFailureBasisPoints())
                .add(test.flakinessBasisPoints()).add(test.confidenceBasisPoints()).add(test.risk());
            test.impactTargetIds().stream().sorted().forEach(canonical::add);
            test.coveredUnknownAreaCodes().stream().sorted().forEach(canonical::add);
            test.reasons().stream().sorted().forEach(canonical::add);
            appendEvidence(canonical, test.evidence());
        });
        value.unknownAreas().stream().sorted(Comparator.comparing(UnknownArea::code)).forEach(area -> {
            canonical.add(area.code()).add(area.description());
            area.changedPaths().stream().sorted().forEach(canonical::add);
        });
        return canonical.digest();
    }

    public static String selectedTestSetHash(List<String> testIds) {
        Canonical canonical = new Canonical("j2-selected-tests-v1");
        testIds.stream().sorted().forEach(canonical::add);
        return canonical.digest();
    }

    public static String planHash(RegressionPlan value) {
        Canonical canonical = new Canonical("j2-plan-v1")
            .add(value.diffSnapshotHash()).add(value.impactHash()).add(value.affectedTestSetHash())
            .add(value.algorithmVersion()).add(value.status()).add(value.reasonCode())
            .add(value.selectedTestSetHash()).add(value.plannedAt());
        value.selectedTests().stream().sorted(Comparator.comparingInt(PrioritizedTest::rank)).forEach(test -> {
            canonical.add(test.testId()).add(test.rank()).add(test.score()).add(test.mandatory());
            test.reasons().stream().sorted().forEach(canonical::add);
            test.evidenceHashes().stream().sorted().forEach(canonical::add);
        });
        return canonical.digest();
    }

    public static String oracleHash(SelectionOracle value) {
        Canonical canonical = new Canonical("j2-oracle-v1")
            .add(value.oracleId()).add(value.diffSnapshotHash());
        value.relevantTestIds().stream().sorted().forEach(canonical::add);
        value.evaluatedUniverse().stream().sorted().forEach(canonical::add);
        appendEvidence(canonical, value.evidence());
        return canonical.digest();
    }

    public static String evaluationHash(RegressionEvaluation value) {
        Canonical canonical = new Canonical("j2-evaluation-v1")
            .add(value.status()).add(value.reasonCode())
            .add(value.recall().evaluated()).add(value.recall().basisPoints())
            .add(value.precision().evaluated()).add(value.precision().basisPoints())
            .add(value.truePositives()).add(value.falsePositives()).add(value.falseNegatives())
            .add(value.targetRecallBasisPoints()).add(value.targetPrecisionBasisPoints());
        appendEvidence(canonical, value.evidence());
        return canonical.digest();
    }

    public static String assessmentHash(RegressionAssessment value) {
        return new Canonical("j2-assessment-v1")
            .add(value.journeyId()).add(value.workspaceId()).add(value.idempotencyKey())
            .add(value.diff().snapshotHash()).add(value.impact().impactHash())
            .add(value.affectedTests().testSetHash()).add(value.plan().planHash())
            .add(value.evaluation().evaluationHash()).add(value.createdAt())
            .digest();
    }

    public static String ciApprovalTargetHash(CiApprovalTarget value) {
        return new Canonical("j2-ci-approval-target-v1")
            .add(value.scopeHash()).add(value.workspaceId()).add(value.journeyId())
            .add(value.ciStepId()).add(value.ciRequestId()).add(value.ciIdempotencyKey())
            .add(value.assessmentHash()).add(value.regressionPlanHash())
            .add(value.selectedTestSetHash()).add(value.ciConfigurationHash())
            .digest();
    }

    public static String ciApprovalHash(ServerCiApprovalClaim value) {
        Canonical canonical = new Canonical("j2-ci-approval-v1")
            .add(value.approvalId()).add(value.target().targetHash())
            .add(value.authorityId()).add(value.approvedBy()).add(value.approvalTokenHash())
            .add(value.approvedAt()).add(value.expiresAt());
        appendEvidence(canonical, List.of(value.evidence()));
        return canonical.digest();
    }

    public static String ciBindingHash(CiRunBinding value) {
        return new Canonical("j2-ci-binding-v2")
            .add(value.workspaceId()).add(value.diffSnapshotHash())
            .add(value.baseCommit()).add(value.headCommit())
            .add(value.assessmentHash()).add(value.regressionPlanHash())
            .add(value.selectedTestSetHash()).add(value.approvalTargetHash())
            .add(value.approvalHash())
            .add(value.ciConfigurationHash())
            .digest();
    }

    public static String ciReceiptHash(VerifiedCiReceipt value) {
        Canonical canonical = new Canonical("j2-ci-receipt-v2")
            .add(value.receiptId()).add(value.journeyId())
            .add(value.handle().provider()).add(value.handle().project()).add(value.handle().pipeline())
            .add(value.handle().externalRunId()).add(value.handle().attempt())
            .add(value.handle().requestBindingHash()).add(value.handle().acceptedAt())
            .add(value.binding().bindingHash()).add(value.outcome()).add(value.exitCode())
            .add(value.resultDigest()).add(value.verifierId())
            .add(value.startedAt()).add(value.finishedAt()).add(value.verifiedAt());
        value.executedTestIds().stream().sorted().forEach(canonical::add);
        appendEvidence(canonical, value.evidence());
        return canonical.digest();
    }

    private static void appendEvidence(Canonical canonical, List<EvidenceRef> evidence) {
        evidence.stream().sorted(Comparator.comparing(item -> item.evidenceId().toString())).forEach(item ->
            canonical.add(item.evidenceId()).add(item.kind()).add(item.contentHash())
                .add(item.integrity()).add(item.source()).add(item.subjectId()).add(item.observedAt())
        );
    }

    private static final class Canonical {
        private final StringBuilder value = new StringBuilder();

        private Canonical(String schema) {
            add(schema);
        }

        private Canonical add(Object item) {
            String text = item == null ? "" : item instanceof Instant instant ? instant.toString() : String.valueOf(item);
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
