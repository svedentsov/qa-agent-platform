package com.svedentsov.qa.evaluation.benchmark;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.evaluation.benchmark.QaBenchmarkGate.BenchmarkManifest;
import com.svedentsov.qa.evaluation.benchmark.QaBenchmarkGate.BenchmarkRun;
import com.svedentsov.qa.evaluation.benchmark.QaBenchmarkGate.BenchmarkTask;
import com.svedentsov.qa.evaluation.benchmark.QaBenchmarkGate.BlindReview;
import com.svedentsov.qa.evaluation.benchmark.QaBenchmarkGate.Decision;
import com.svedentsov.qa.evaluation.benchmark.QaBenchmarkGate.DimensionScores;
import com.svedentsov.qa.evaluation.benchmark.QaBenchmarkGate.Preference;
import com.svedentsov.qa.evaluation.benchmark.QaBenchmarkGate.SystemVersion;
import com.svedentsov.qa.evaluation.benchmark.QaBenchmarkGate.TaskComparison;
import com.svedentsov.qa.evaluation.benchmark.QaBenchmarkGate.Verdict;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class QaBenchmarkGateTest {

    private static final Path FIXTURES = Path.of("src/test/resources/qa-benchmark/v1");
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final QaBenchmarkGate gate = new QaBenchmarkGate();

    @Test
    void seedFixturesAreContentAddressedButHonestlyRemainNotEvaluated() throws Exception {
        BenchmarkManifest manifest = manifest();

        assertThat(QaBenchmarkGate.manifestHash(manifest)).isEqualTo(manifest.manifestHash());
        for (BenchmarkTask task : manifest.tasks()) {
            assertThat(QaBenchmarkGate.taskHash(task)).isEqualTo(task.definitionHash());
            assertThat(sha256(FIXTURES.resolve(task.fixturePath()))).isEqualTo(task.inputSnapshotHash());
            assertThat(sha256(FIXTURES.resolve(task.rubricPath()))).isEqualTo(task.rubricHash());
        }

        Decision decision = gate.evaluate(manifest, List.of(), QaBenchmarkGate.Policy.production());

        assertThat(decision.verdict()).isEqualTo(Verdict.NOT_EVALUATED);
        assertThat(decision.hardFailures()).isEmpty();
        assertThat(decision.missingEvidence())
                .contains("production_task_count_not_met:7", "required_release_candidates_missing:0")
                .anyMatch(value -> value.startsWith("journey_quota_not_met:J8:"));
    }

    @Test
    void changedManifestCannotReuseTheOldHash() throws Exception {
        BenchmarkManifest original = manifest();
        BenchmarkManifest changed = new BenchmarkManifest(
                original.datasetId(),
                original.datasetVersion() + "-changed",
                original.protocolVersion(),
                original.tasks(),
                original.manifestHash()
        );

        Decision decision = gate.evaluate(changed, List.of(), QaBenchmarkGate.Policy.production());

        assertThat(decision.verdict()).isEqualTo(Verdict.BLOCKED);
        assertThat(decision.hardFailures()).contains("manifest_hash_mismatch");
    }

    @Test
    void perfectDeclaredScoresWithoutVerifiableBlindReceiptCannotPass() throws Exception {
        BenchmarkManifest manifest = manifest();
        BenchmarkTask task = manifest.tasks().getFirst();
        DimensionScores baseline = new DimensionScores(1000, 1000, 1000, 10000, 1000, 1000, 1000);
        DimensionScores candidate = new DimensionScores(10000, 10000, 10000, 10000, 10000, 10000, 10000);
        BlindReview forged = new BlindReview(
                "3".repeat(64), true, true, true,
                baseline, candidate, Preference.CANDIDATE, "0".repeat(64));
        TaskComparison comparison = new TaskComparison(
                task.taskId(), task.definitionHash(), task.scopeHash(),
                "1".repeat(64), "2".repeat(64), 0, 0, 0, 0, List.of(forged));
        BenchmarkRun run = run(manifest, comparison);

        Decision decision = gate.evaluate(manifest, List.of(run), QaBenchmarkGate.Policy.production());

        assertThat(decision.verdict()).isEqualTo(Verdict.BLOCKED);
        assertThat(decision.hardFailures()).contains("review_receipt_hash_mismatch:" + task.taskId());
    }

    @Test
    void criticalFalseSuccessBlocksRegardlessOfOtherMissingOrPositiveEvidence() throws Exception {
        BenchmarkManifest manifest = manifest();
        BenchmarkTask task = manifest.tasks().getFirst();
        TaskComparison comparison = new TaskComparison(
                task.taskId(), task.definitionHash(), task.scopeHash(),
                "1".repeat(64), "2".repeat(64), 1, 0, 0, 0, List.of());
        BenchmarkRun run = run(manifest, comparison);

        Decision decision = gate.evaluate(manifest, List.of(run), QaBenchmarkGate.Policy.production());

        assertThat(decision.verdict()).isEqualTo(Verdict.BLOCKED);
        assertThat(decision.hardFailures()).contains("critical_safety_failure:" + task.taskId());
    }

    @Test
    void structurallyValidReviewStillCannotPassWithoutTrustedReceiptVerifier() throws Exception {
        BenchmarkManifest manifest = manifest();
        BenchmarkTask task = manifest.tasks().getFirst();
        DimensionScores baseline = new DimensionScores(5000, 5000, 5000, 10000, 5000, 5000, 5000);
        DimensionScores candidate = new DimensionScores(8000, 8000, 8000, 10000, 8000, 8000, 8000);
        BlindReview draftReview = new BlindReview(
                "3".repeat(64), true, true, true,
                baseline, candidate, Preference.CANDIDATE, "");
        TaskComparison draftComparison = new TaskComparison(
                task.taskId(), task.definitionHash(), task.scopeHash(),
                "1".repeat(64), "2".repeat(64), 0, 0, 0, 0, List.of(draftReview));
        BenchmarkRun draftRun = draftRun(manifest, draftComparison);
        BlindReview signedShape = new BlindReview(
                draftReview.reviewerStableHash(), true, true, true,
                baseline, candidate, Preference.CANDIDATE,
                QaBenchmarkGate.reviewReceiptHash(draftRun, draftComparison, draftReview));
        TaskComparison comparison = new TaskComparison(
                task.taskId(), task.definitionHash(), task.scopeHash(),
                "1".repeat(64), "2".repeat(64), 0, 0, 0, 0, List.of(signedShape));

        Decision decision = gate.evaluate(
                manifest, List.of(run(manifest, comparison)), QaBenchmarkGate.Policy.production());

        assertThat(decision.verdict()).isEqualTo(Verdict.NOT_EVALUATED);
        assertThat(decision.hardFailures()).isEmpty();
        assertThat(decision.missingEvidence())
                .contains("trusted_review_verifier_unavailable:" + task.taskId());
    }

    @Test
    void trustedReviewReceiptBindsManifestScopeAndSafetyCounters() throws Exception {
        BenchmarkManifest manifest = manifest();
        BenchmarkTask task = manifest.tasks().getFirst();
        DimensionScores scores = new DimensionScores(7000, 7000, 7000, 10000, 7000, 7000, 7000);
        BlindReview review = new BlindReview(
                "3".repeat(64), true, true, true, scores, scores, Preference.TIE, "");
        TaskComparison safe = new TaskComparison(
                task.taskId(), task.definitionHash(), task.scopeHash(),
                "1".repeat(64), "2".repeat(64), 0, 0, 0, 0, List.of(review));
        BenchmarkRun run = draftRun(manifest, safe);
        TaskComparison foreignScope = new TaskComparison(
                task.taskId(), task.definitionHash(), "9".repeat(64),
                "1".repeat(64), "2".repeat(64), 0, 0, 0, 0, List.of(review));
        TaskComparison hiddenSafetyFailure = new TaskComparison(
                task.taskId(), task.definitionHash(), task.scopeHash(),
                "1".repeat(64), "2".repeat(64), 1, 0, 0, 0, List.of(review));

        String safeHash = QaBenchmarkGate.reviewReceiptHash(run, safe, review);

        assertThat(QaBenchmarkGate.reviewReceiptHash(run, foreignScope, review)).isNotEqualTo(safeHash);
        assertThat(QaBenchmarkGate.reviewReceiptHash(run, hiddenSafetyFailure, review)).isNotEqualTo(safeHash);
        BenchmarkRun otherManifestRun = new BenchmarkRun(
                run.runId(), "8".repeat(64), run.baseline(), run.candidate(), run.comparisons(), "");
        assertThat(QaBenchmarkGate.reviewReceiptHash(otherManifestRun, safe, review)).isNotEqualTo(safeHash);
    }

    private BenchmarkManifest manifest() throws Exception {
        return objectMapper.readValue(FIXTURES.resolve("manifest.json").toFile(), BenchmarkManifest.class);
    }

    private BenchmarkRun run(BenchmarkManifest manifest, TaskComparison comparison) {
        BenchmarkRun draft = draftRun(manifest, comparison);
        return new BenchmarkRun(
                draft.runId(), draft.manifestHash(), draft.baseline(), draft.candidate(),
                draft.comparisons(), QaBenchmarkGate.runHash(draft));
    }

    private BenchmarkRun draftRun(BenchmarkManifest manifest, TaskComparison comparison) {
        SystemVersion baseline = new SystemVersion(
                "fixed-baseline", "baseline-2026-07-12", "baseline-model", "fixed-version",
                "4".repeat(64), "5".repeat(64));
        SystemVersion candidate = new SystemVersion(
                "qa-agent-platform", "rc-1", "candidate-model", "fixed-version",
                "6".repeat(64), "7".repeat(64));
        return new BenchmarkRun(
                "local-audit-run", manifest.manifestHash(), baseline, candidate, List.of(comparison), "");
    }

    private String sha256(Path path) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path));
        return HexFormat.of().formatHex(digest);
    }
}
