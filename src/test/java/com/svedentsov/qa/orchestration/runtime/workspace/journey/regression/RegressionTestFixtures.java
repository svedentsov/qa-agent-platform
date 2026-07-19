package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.*;

final class RegressionTestFixtures {

    static final Instant NOW = Instant.parse("2026-07-11T10:15:30Z");
    static final UUID WORKSPACE_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    static final UUID JOURNEY_ID = UUID.fromString("20000000-0000-0000-0000-000000000002");
    static final String BASE_COMMIT = "a".repeat(40);
    static final String HEAD_COMMIT = "b".repeat(40);

    private RegressionTestFixtures() {
    }

    static DiffSnapshot diff(boolean verifiedEvidence) {
        String diffHash = sha("diff-content");
        EvidenceRef evidence = evidence(
            "diff",
            EvidenceKind.SCM_DIFF,
            diffHash,
            verifiedEvidence ? EvidenceIntegrity.VERIFIED : EvidenceIntegrity.UNKNOWN
        );
        DiffSnapshot unhashed = new DiffSnapshot(
            UUID.fromString("30000000-0000-0000-0000-000000000003"),
            WORKSPACE_ID,
            "repo/main",
            new CommitBinding("main", BASE_COMMIT),
            new CommitBinding("feature/j2", HEAD_COMMIT),
            BASE_COMMIT,
            diffHash,
            List.of(
                new ChangedFile("src/main/java/example/OrderService.java", "", ChangeKind.MODIFIED, sha("patch-1"), 12, 3),
                new ChangedFile("src/main/resources/openapi.yaml", "", ChangeKind.MODIFIED, sha("patch-2"), 4, 1)
            ),
            List.of(evidence),
            NOW.plusSeconds(1),
            "0".repeat(64)
        );
        return new DiffSnapshot(
            unhashed.snapshotId(), unhashed.workspaceId(), unhashed.repositoryId(),
            unhashed.base(), unhashed.head(), unhashed.mergeBaseCommit(), unhashed.diffHash(),
            unhashed.changedFiles(), unhashed.evidence(), unhashed.observedAt(),
            RegressionHashing.diffSnapshotHash(unhashed)
        );
    }

    static ChangeImpact impact(DiffSnapshot diff, boolean verifiedEvidence, boolean unknownArea) {
        EvidenceRef evidence = evidence(
            "impact",
            EvidenceKind.DEPENDENCY_GRAPH,
            sha("dependency-graph"),
            verifiedEvidence ? EvidenceIntegrity.VERIFIED : EvidenceIntegrity.UNKNOWN
        );
        ChangeImpact unhashed = new ChangeImpact(
            diff.snapshotHash(),
            List.of(
                new ImpactTarget(
                    "component:orders",
                    ImpactKind.COMPONENT,
                    RiskLevel.HIGH,
                    8_500,
                    List.of("src/main/java/example/OrderService.java"),
                    List.of(evidence)
                ),
                new ImpactTarget(
                    "contract:orders-api",
                    ImpactKind.API_CONTRACT,
                    RiskLevel.CRITICAL,
                    9_000,
                    List.of("src/main/resources/openapi.yaml"),
                    List.of(evidence("contract", EvidenceKind.CONTRACT, sha("contract"), EvidenceIntegrity.VERIFIED))
                )
            ),
            unknownArea
                ? List.of(new UnknownArea(
                    "DYNAMIC_DISPATCH",
                    "Динамическая регистрация обработчика не раскрыта статическим графом",
                    List.of("src/main/java/example/OrderService.java")
                ))
                : List.of(),
            "0".repeat(64)
        );
        return new ChangeImpact(
            unhashed.diffSnapshotHash(), unhashed.targets(), unhashed.unknownAreas(),
            RegressionHashing.impactHash(unhashed)
        );
    }

    static AffectedTest test(String id, RiskLevel risk, Set<SelectionReason> reasons, boolean verifiedEvidence) {
        return test(id, risk, reasons, List.of(), verifiedEvidence);
    }

    static AffectedTest test(
        String id,
        RiskLevel risk,
        Set<SelectionReason> reasons,
        List<String> coveredUnknownAreaCodes,
        boolean verifiedEvidence
    ) {
        return new AffectedTest(
            id,
            id.contains("contract") ? TestType.CONTRACT : TestType.INTEGRATION,
            "src/test/java/example/" + id.replace(':', '_') + ".java",
            id.endsWith("slow") ? 30_000 : 2_000,
            id.endsWith("history") ? 4_000 : 500,
            300,
            8_000,
            risk,
            List.of(id.contains("contract") ? "contract:orders-api" : "component:orders"),
            coveredUnknownAreaCodes,
            reasons,
            List.of(evidence(
                "test-" + id,
                EvidenceKind.TEST_MAPPING,
                sha("mapping-" + id),
                verifiedEvidence ? EvidenceIntegrity.VERIFIED : EvidenceIntegrity.UNKNOWN
            ))
        );
    }

    static AffectedTestSet affected(
        DiffSnapshot diff,
        ChangeImpact impact,
        List<AffectedTest> tests,
        List<UnknownArea> unknownAreas
    ) {
        AffectedTestSet unhashed = new AffectedTestSet(
            diff.snapshotHash(), impact.impactHash(), tests, unknownAreas, "0".repeat(64)
        );
        return new AffectedTestSet(
            unhashed.diffSnapshotHash(), unhashed.impactHash(), unhashed.tests(), unhashed.unknownAreas(),
            RegressionHashing.affectedTestSetHash(unhashed)
        );
    }

    static SelectionOracle oracle(DiffSnapshot diff, Set<String> relevant, Set<String> universe, boolean verified) {
        SelectionOracle unhashed = new SelectionOracle(
            "oracle:j2-golden",
            diff.snapshotHash(),
            relevant,
            universe,
            List.of(evidence(
                "oracle",
                EvidenceKind.ORACLE,
                sha("oracle-dataset"),
                verified ? EvidenceIntegrity.VERIFIED : EvidenceIntegrity.UNVERIFIED
            )),
            "0".repeat(64)
        );
        return new SelectionOracle(
            unhashed.oracleId(), unhashed.diffSnapshotHash(), unhashed.relevantTestIds(),
            unhashed.evaluatedUniverse(), unhashed.evidence(), RegressionHashing.oracleHash(unhashed)
        );
    }

    static RegressionAssessment assessment(RegressionPlan plan, DiffSnapshot diff, ChangeImpact impact, AffectedTestSet set) {
        RegressionSelectionEvaluator evaluator = new RegressionSelectionEvaluator(new RegressionJourneyProperties());
        RegressionEvaluation evaluation = evaluator.evaluate(plan, Optional.empty());
        RegressionAssessment unhashed = new RegressionAssessment(
            JOURNEY_ID, WORKSPACE_ID, "prepare:j2:1", diff, impact, set, plan, evaluation,
            diff.observedAt(), "0".repeat(64)
        );
        return new RegressionAssessment(
            unhashed.journeyId(), unhashed.workspaceId(), unhashed.idempotencyKey(),
            unhashed.diff(), unhashed.impact(), unhashed.affectedTests(), unhashed.plan(),
            unhashed.evaluation(), unhashed.createdAt(), RegressionHashing.assessmentHash(unhashed)
        );
    }

    static ServerCiApprovalClaim ciApprovalClaim(
        RegressionAssessment assessment,
        String scopeHash,
        String ciConfigurationHash,
        UUID ciStepId,
        UUID ciRequestId,
        String ciIdempotencyKey
    ) {
        CiApprovalTarget unhashedTarget = new CiApprovalTarget(
            scopeHash,
            assessment.workspaceId(),
            assessment.journeyId(),
            ciStepId,
            ciRequestId,
            ciIdempotencyKey,
            assessment.assessmentHash(),
            assessment.plan().planHash(),
            assessment.plan().selectedTestSetHash(),
            ciConfigurationHash,
            "0".repeat(64)
        );
        CiApprovalTarget target = new CiApprovalTarget(
            unhashedTarget.scopeHash(), unhashedTarget.workspaceId(), unhashedTarget.journeyId(),
            unhashedTarget.ciStepId(), unhashedTarget.ciRequestId(),
            unhashedTarget.ciIdempotencyKey(),
            unhashedTarget.assessmentHash(), unhashedTarget.regressionPlanHash(),
            unhashedTarget.selectedTestSetHash(), unhashedTarget.ciConfigurationHash(),
            RegressionHashing.ciApprovalTargetHash(unhashedTarget)
        );
        Instant approvedAt = NOW.plusSeconds(5);
        EvidenceRef evidence = new EvidenceRef(
            UUID.nameUUIDFromBytes("ci-approval".getBytes(StandardCharsets.UTF_8)),
            EvidenceKind.APPROVAL,
            target.targetHash(),
            EvidenceIntegrity.VERIFIED,
            "trusted-approval-server",
            "approval:j2-ci",
            approvedAt
        );
        return new ServerCiApprovalClaim(
            UUID.fromString("61000000-0000-0000-0000-000000000061"),
            target,
            "workspace-approval-authority",
            "tester@example.test",
            sha("ci-approval-token"),
            evidence,
            approvedAt,
            NOW.plusSeconds(300)
        );
    }

    static VerifiedCiApproval verifiedCiApproval(ServerCiApprovalClaim claim) {
        return new VerifiedCiApproval(
            claim,
            "trusted-ci-approval-verifier-v1",
            claim.approvedAt().plusSeconds(1),
            RegressionHashing.ciApprovalHash(claim)
        );
    }

    static EvidenceRef evidence(
        String seed,
        EvidenceKind kind,
        String contentHash,
        EvidenceIntegrity integrity
    ) {
        return new EvidenceRef(
            UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8)),
            kind,
            contentHash,
            integrity,
            "fixture:j2",
            "subject:" + seed.replace(':', '-'),
            NOW
        );
    }

    static String sha(String value) {
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }
}
