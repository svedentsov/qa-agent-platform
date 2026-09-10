package com.svedentsov.qa.pushquality.dataset.application;

import com.svedentsov.qa.pushquality.dataset.application.PushDatasetPort.QualityExample;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunPort.*;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.*;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetQualityContracts.Prediction;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.*;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

@Service
public final class PushDatasetTestRunProcessor {

    private static final int MAX_ACTIVE_RUN_SCAN = 64;
    private final PushDatasetTestRunPort runs;
    private final PushDatasetQualityCalculator calculator;
    private final Clock clock;
    private final PushDatasetTestRunService provisioning;

    public PushDatasetTestRunProcessor(PushDatasetTestRunPort runs, PushDatasetQualityCalculator calculator,
        Clock clock, PushDatasetTestRunService provisioning) {
        this.runs = Objects.requireNonNull(runs, "runs");
        this.calculator = Objects.requireNonNull(calculator, "calculator");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.provisioning = Objects.requireNonNull(provisioning, "provisioning");
    }

    public Mono<Boolean> processNext() {
        return runs.findActiveRuns(MAX_ACTIVE_RUN_SCAN)
            .concatMap(this::process)
            .filter(Boolean::booleanValue)
            .next()
            .defaultIfEmpty(false);
    }

    Mono<Boolean> process(TestRun run) {
        if (run.status() == RunStatus.PREPARING) {
            return runs.loadRunPlan(run.projectId(), run.id()).defaultIfEmpty(Map.of()).flatMap(plan ->
                "push-dataset-provisioning-v1".equals(plan.get("provisioningVersion"))
                    ? provisioning.recoverProvisioning(run).map(resumed -> resumed.status() != RunStatus.PREPARING)
                        .onErrorReturn(false)
                    : failUnsupportedPreparation(run));
        }
        return processStarted(run);
    }

    private Mono<Boolean> failUnsupportedPreparation(TestRun run) {
        return runs.failRun(
                run.projectId(), run.id(), run.revision(),
                "PUSH_DATASET_PROVISIONING_CONTRACT_UNSUPPORTED", clock.instant()
            )
            .flatMap(this::refreshSuite)
            .thenReturn(true);
    }

    private Mono<Boolean> processStarted(TestRun run) {
        if (run.operationalRunId() == null) {
            return runs.failRun(
                    run.projectId(), run.id(), run.revision(),
                    "PUSH_DATASET_OPERATIONAL_RUN_MISSING", clock.instant()
                )
                .flatMap(this::refreshSuite)
                .thenReturn(true);
        }
        return runs.loadOperationalRun(run.operationalRunId())
            .flatMap(operational -> terminal(operational.status())
                ? finalizeRun(run, operational)
                : Mono.just(false))
            .switchIfEmpty(Mono.defer(() -> runs.failRun(
                        run.projectId(), run.id(), run.revision(),
                        "PUSH_DATASET_OPERATIONAL_RUN_NOT_FOUND",
                        clock.instant()
                    )
                    .flatMap(this::refreshSuite)
                    .thenReturn(true)));
    }

    private Mono<Boolean> finalizeRun(
        TestRun run, OperationalRunSnapshot operational
    ) {
        return Mono.zip(
                runs.loadRevisionItems(run.datasetRevisionId()).collectList(),
                runs.loadOperationalItems(run.operationalRunId()).collectList(),
                optionalExactBinding(run)
            )
            .flatMap(parts -> {
                Optional<ExactEvaluatorBinding> exact = parts.getT3();
                String exactFailure = exact
                    .map(binding -> validateExactEvidence(
                        parts.getT1(), parts.getT2(), binding
                    ))
                    .orElse(null);
                if (exactFailure != null) {
                    // Missing output after a technical audit failure is a consequence,
                    // not the primary cause. Keep the exact-output gate closed while
                    // exposing the server's original failure in the common dataset UI.
                    String failureCode = "PUSH_DATASET_EXACT_EVALUATOR_OUTPUT_MISSING".equals(exactFailure)
                        && "FAILED".equals(operational.status())
                        && operational.failureCode() != null && !operational.failureCode().isBlank()
                        ? operational.failureCode() : exactFailure;
                    return runs.failRun(
                            run.projectId(), run.id(), run.revision(),
                            failureCode, clock.instant()
                        )
                        .flatMap(this::refreshSuite)
                        .thenReturn(true);
                }
                return complete(
                    run, operational, parts.getT1(), parts.getT2(), exact
                );
            });
    }

    private Mono<Optional<ExactEvaluatorBinding>> optionalExactBinding(
        TestRun run
    ) {
        return Mono.defer(() -> runs.findExactBinding(run.projectId(), run.id()))
            .map(Optional::of).defaultIfEmpty(Optional.empty());
    }

    private Mono<Boolean> complete(
        TestRun run,
        OperationalRunSnapshot operational,
        List<RevisionItemSnapshot> snapshots,
        List<OperationalItemResult> results,
        Optional<ExactEvaluatorBinding> exact
    ) {
        Map<UUID, OperationalItemResult> byItem = results.stream()
            .collect(Collectors.toMap(
                OperationalItemResult::itemId, value -> value,
                (left, right) -> left, LinkedHashMap::new
            ));
        Set<String> evaluatorCodes = new TreeSet<>();
        snapshots.forEach(snapshot -> evaluatorCodes.addAll(
            snapshot.oracle().evaluatorExpectations().keySet()
        ));
        results.forEach(result -> result.evaluators().forEach(
            output -> evaluatorCodes.add(output.evaluatorCode())
        ));
        if (evaluatorCodes.isEmpty()) {
            return runs.failRun(
                    run.projectId(), run.id(), run.revision(),
                    "PUSH_DATASET_NO_EVALUATOR_RESULTS", clock.instant()
                )
                .flatMap(this::refreshSuite)
                .thenReturn(true);
        }

        Map<String, List<Prediction>> predictions = new LinkedHashMap<>();
        evaluatorCodes.forEach(code -> predictions.put(code, new ArrayList<>()));
        List<CompletedItem> completedItems = new ArrayList<>();
        int failedItems = 0;
        Instant completedAt = Optional.ofNullable(operational.completedAt())
            .orElseGet(clock::instant);

        for (RevisionItemSnapshot snapshot : snapshots) {
            OperationalItemResult result = byItem.get(snapshot.itemId());
            Map<String, Prediction> itemPredictions = new LinkedHashMap<>();
            Map<String, com.svedentsov.qa.pushquality.dataset.domain
                .PushDatasetQualityContracts.QualityMetrics> itemQuality =
                new LinkedHashMap<>();
            boolean failed = result == null
                || result.evaluators().isEmpty()
                || "FAILED".equals(result.semanticState());
            if (failed) failedItems++;
            for (String code : evaluatorCodes) {
                EvaluatorOutput output = result == null ? null
                    : result.evaluators().stream()
                        .filter(candidate -> code.equals(candidate.evaluatorCode()))
                        .findFirst().orElse(null);
                String exactSystemVerdict = result != null
                    && exact.filter(binding ->
                        code.equals(binding.evaluatorCode())
                    ).isPresent()
                    ? result.systemVerdict() : null;
                Prediction prediction = prediction(
                    snapshot.itemId(), output, exactSystemVerdict
                );
                predictions.get(code).add(prediction);
                itemPredictions.put(code, prediction);
                itemQuality.put(code, calculator.calculate(
                    run.purpose(), examples(List.of(snapshot), code),
                    List.of(prediction)
                ).metrics());
            }
            completedItems.add(new CompletedItem(
                snapshot.itemId(), snapshot.ordinal(),
                failed ? ItemStatus.FAILED : ItemStatus.COMPLETED,
                Map.copyOf(itemPredictions),
                Map.copyOf(itemQuality),
                failed ? safeError(result) : null,
                result != null && result.completedAt() != null
                    ? result.completedAt() : completedAt
            ));
        }

        Map<String, com.svedentsov.qa.pushquality.dataset.domain
            .PushDatasetQualityContracts.QualityMetrics> metrics =
            new LinkedHashMap<>();
        evaluatorCodes.forEach(code -> metrics.put(code, calculator.calculate(
            run.purpose(), examples(snapshots, code), predictions.get(code)
        ).metrics()));
        int completed = snapshots.size() - failedItems;
        RunMetrics aggregate = new RunMetrics(completed, failedItems, metrics);
        RunStatus status = failedItems > 0
            || "FAILED".equals(operational.status())
            || "CANCELLED".equals(operational.status())
            ? RunStatus.PARTIAL : RunStatus.COMPLETED;
        return runs.completeRun(new CompleteRunCommand(
                run.projectId(), run.id(), run.revision(), status,
                aggregate, completedItems, completedAt
            ))
            .flatMap(this::refreshSuite)
            .thenReturn(true);
    }

    private Mono<TestRun> refreshSuite(TestRun run) {
        if (run.suiteId() == null) return Mono.just(run);
        return runs.refreshSuite(run.projectId(), run.suiteId(), clock.instant())
            .thenReturn(run);
    }

    private static List<QualityExample> examples(
        List<RevisionItemSnapshot> snapshots, String evaluatorCode
    ) {
        return snapshots.stream().map(snapshot -> {
            EvaluatorExpectation expectation = snapshot.oracle()
                .evaluatorExpectations().get(evaluatorCode);
            return new QualityExample(
                snapshot.itemId(),
                expectation == null
                    ? snapshot.oracle().overallVerdict()
                    : expectation.decision(),
                expectation == null ? null : expectation.minimumScore(),
                expectation == null ? null : expectation.maximumScore(),
                expectation == null ? List.of() : expectation.findingCodes()
            );
        }).toList();
    }

    private static Prediction prediction(
        UUID itemId,
        EvaluatorOutput output,
        String exactSystemVerdict
    ) {
        if (output == null) {
            return new Prediction(itemId, Decision.ABSTAIN, null, List.of());
        }
        Decision decision = decision(output, exactSystemVerdict);
        return new Prediction(
            itemId, decision, output.score(), output.findingCodes()
        );
    }

    private static Decision decision(
        EvaluatorOutput output,
        String exactSystemVerdict
    ) {
        if (!"COMPLETED".equals(output.status())) {
            return Decision.ABSTAIN;
        }
        if (output.outcomeCode() == null) {
            // Numeric-v2 results intentionally have no fabricated categorical
            // verdict in generic runs. The strict single-evaluator endpoint
            // owns an exact isolated runtime, so its computed row verdict is
            // valid categorical control evidence for that one evaluator.
            return exactSystemVerdict == null
                ? Decision.ABSTAIN : decision(exactSystemVerdict);
        }
        return decision(output.outcomeCode());
    }

    private static Decision decision(String outcomeCode) {
        return switch (outcomeCode) {
            case "PASS", "COMPLIANT", "GOOD", "NOT_APPLICABLE" -> Decision.PASS;
            case "WARN", "NEAR_MISS" -> Decision.WARN;
            case "REVIEW", "MISSING_CONTEXT" -> Decision.REVIEW;
            case "BLOCK", "VIOLATION", "BAD" -> Decision.BLOCK;
            default -> Decision.ABSTAIN;
        };
    }

    private static String safeError(OperationalItemResult result) {
        if (result == null) return "PUSH_DATASET_OPERATIONAL_ITEM_MISSING";
        if (result.failureCode() != null
            && result.failureCode().matches("[A-Z][A-Z0-9_]{2,119}")) {
            return result.failureCode();
        }
        return "PUSH_DATASET_EVALUATOR_ITEM_FAILED";
    }

    private static String validateExactEvidence(
        List<RevisionItemSnapshot> snapshots,
        List<OperationalItemResult> results,
        ExactEvaluatorBinding binding
    ) {
        if (snapshots.stream().anyMatch(snapshot -> !snapshot.oracle()
            .evaluatorExpectations().containsKey(binding.evaluatorCode()))) {
            return "PUSH_DATASET_EXACT_ORACLE_EXPECTATION_MISSING";
        }
        Set<UUID> expectedItems = snapshots.stream()
            .map(RevisionItemSnapshot::itemId)
            .collect(Collectors.toCollection(LinkedHashSet::new));
        Set<UUID> actualItems = new LinkedHashSet<>();
        for (OperationalItemResult result : results) {
            if (!actualItems.add(result.itemId())) {
                return "PUSH_DATASET_EXACT_OUTPUT_ITEM_DUPLICATE";
            }
            if (!expectedItems.contains(result.itemId())
                || result.evaluators().size() != 1) {
                return "PUSH_DATASET_EXACT_EVALUATOR_OUTPUT_MISSING";
            }
            EvaluatorOutput output = result.evaluators().getFirst();
            if (!binding.evaluatorCode().equals(output.evaluatorCode())) {
                return "PUSH_DATASET_EXACT_EVALUATOR_CODE_MISMATCH";
            }
            if (!binding.evaluatorVersionId().equals(
                output.evaluatorVersionId()
            ) || binding.evaluatorVersionNumber()
                != output.evaluatorVersion()) {
                return "PUSH_DATASET_EXACT_EVALUATOR_VERSION_MISMATCH";
            }
        }
        if (!actualItems.equals(expectedItems)) {
            return "PUSH_DATASET_EXACT_EVALUATOR_OUTPUT_MISSING";
        }
        return null;
    }

    private static boolean terminal(String status) {
        return Set.of("COMPLETED", "FAILED", "CANCELLED").contains(status);
    }
}
