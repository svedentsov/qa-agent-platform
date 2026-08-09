package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess
        .EvaluationSubjectType;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess
        .ExpectedReference;
import com.svedentsov.qa.pushquality.application.PushSemanticStagePlanner
        .MaterializedStagePlan;
import com.svedentsov.qa.pushquality.application.PushSemanticStagePlanner
        .PlannedCall;
import com.svedentsov.qa.pushquality.application.PushSemanticStagePlanner
        .PlanningContext;
import com.svedentsov.qa.pushquality.application.PushSemanticStagePlanner
        .StageDependency;
import com.svedentsov.qa.pushquality.application.PushSemanticStagePlanner
        .StagePlan;
import com.svedentsov.qa.pushquality.application.PushSemanticResultReducer
        .AcceptedCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .FindingVerifyTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .RemediationTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .VerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .CacheStatus;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.springframework.beans.factory.annotation.Autowired;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Canonical entry facade for the typed initial, fresh-verification and
 * remediation semantic stage orchestrators of one immutable row revision.
 *
 * <p>Initial model output remains untrusted. Verification is always planned
 * as a separate task-scoped batch and a fresh durable attempt. Neither phase
 * can create an accepted finding through this boundary. Provider and contract
 * failures are reduced to bounded machine codes without retaining private
 * content or error text.</p>
 */
@Component
public final class PushRowSemanticInitialEvaluationService {

    private static final Logger LOGGER = LoggerFactory.getLogger(
            PushRowSemanticInitialEvaluationService.class
    );
    private static final String HASH_PATTERN = "[0-9a-f]{64}";
    private static final String MACHINE_CODE_PATTERN =
            "[A-Z][A-Z0-9_]{0,79}";
    private static final String INVOCATION_FAILED =
            "SEMANTIC_INITIAL_INVOCATION_FAILED";
    private final PushSemanticInitialStageOrchestrator initialStages;
    private final PushSemanticVerificationStageOrchestrator
            verificationStages;
    private final PushSemanticRemediationStageOrchestrator
            remediationStages;
    private final Clock clock;

    @Autowired
    PushRowSemanticInitialEvaluationService(
            PushSemanticInitialStageOrchestrator initialStages,
            PushSemanticVerificationStageOrchestrator verificationStages,
            PushSemanticRemediationStageOrchestrator remediationStages
    ) {
        this(
                initialStages,
                verificationStages,
                remediationStages,
                Clock.systemUTC()
        );
    }

    PushRowSemanticInitialEvaluationService(
            PushSemanticInitialStageOrchestrator initialStages,
            PushSemanticVerificationStageOrchestrator verificationStages,
            PushSemanticRemediationStageOrchestrator remediationStages,
            Clock clock
    ) {
        this.initialStages = Objects.requireNonNull(
                initialStages,
                "initialStages"
        );
        this.verificationStages = Objects.requireNonNull(
                verificationStages,
                "verificationStages"
        );
        this.remediationStages = Objects.requireNonNull(
                remediationStages,
                "remediationStages"
        );
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public PushRowSemanticInitialEvaluationService(
            PushSemanticStagePlanner planner,
            PushSemanticAgentInvoker invoker,
            PushSemanticStageRuntimeCoordinator runtime
    ) {
        this(planner, invoker, runtime, Clock.systemUTC());
    }

    PushRowSemanticInitialEvaluationService(
            PushSemanticStagePlanner planner,
            PushSemanticAgentInvoker invoker,
            PushSemanticStageRuntimeCoordinator runtime,
            Clock clock
    ) {
        PushSemanticStageReceiptMapper receiptMapper =
                new PushSemanticStageReceiptMapper();
        PushSemanticStageAttemptExecutor attempts =
                new PushSemanticStageAttemptExecutor(
                        invoker,
                        runtime,
                        receiptMapper,
                        clock
                );
        this.initialStages = new PushSemanticInitialStageOrchestrator(
                planner,
                attempts,
                clock
        );
        this.verificationStages =
                new PushSemanticVerificationStageOrchestrator(
                        planner,
                        attempts,
                        clock
                );
        this.remediationStages =
                new PushSemanticRemediationStageOrchestrator(
                        planner,
                        attempts,
                        clock
                );
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<Outcome> evaluate(EvaluationCommand command) {
        return evaluate(
                command,
                PushSemanticPlanningBudget.startAt(clock.instant())
        );
    }

    public Mono<Outcome> evaluate(
            EvaluationCommand command,
            PushSemanticPlanningBudget budget
    ) {
        EvaluationCommand required = Objects.requireNonNull(
                command,
                "command"
        );
        PushSemanticPlanningBudget requiredBudget =
                Objects.requireNonNull(budget, "budget");
        return initialStages.evaluate(required, requiredBudget);
    }

    /**
     * Runs one fresh verifier stage per server-authored candidate.
     *
     * <p>The returned receipts are still untrusted private-result references.
     * They must pass {@link PushRowSemanticVerificationResultValidator} before
     * the deterministic reducer may consume them.</p>
     */
    public Mono<VerificationOutcome> verifyCandidates(
            EvaluationCommand command,
            List<VerificationCandidate> candidates
    ) {
        return verifyCandidates(
                command,
                candidates,
                PushSemanticPlanningBudget.startAt(clock.instant())
        );
    }

    public Mono<VerificationOutcome> verifyCandidates(
            EvaluationCommand command,
            List<VerificationCandidate> candidates,
            PushSemanticPlanningBudget budget
    ) {
        EvaluationCommand requiredCommand = Objects.requireNonNull(
                command,
                "command"
        );
        List<VerificationCandidate> requiredCandidates =
                canonicalCandidates(
                        requiredCommand.item(),
                        candidates
                );
        PushSemanticPlanningBudget requiredBudget =
                Objects.requireNonNull(budget, "budget");
        return verificationStages.verify(
                requiredCommand,
                requiredCandidates,
                requiredBudget
        );
    }

    /**
     * Runs a bounded remediation-selection stage for reducer-accepted
     * candidates. The returned output still requires backend projection.
     */
    public Mono<RemediationOutcome> planRemediation(
            EvaluationCommand command,
            List<AcceptedCandidate> acceptedCandidates
    ) {
        return planRemediation(
                command,
                acceptedCandidates,
                PushSemanticPlanningBudget.startAt(clock.instant())
        );
    }

    public Mono<RemediationOutcome> planRemediation(
            EvaluationCommand command,
            List<AcceptedCandidate> acceptedCandidates,
            PushSemanticPlanningBudget budget
    ) {
        EvaluationCommand requiredCommand = Objects.requireNonNull(
                command,
                "command"
        );
        List<AcceptedCandidate> canonical = canonicalAccepted(
                acceptedCandidates
        );
        PushSemanticPlanningBudget requiredBudget =
                Objects.requireNonNull(budget, "budget");
        return remediationStages.remediate(
                requiredCommand,
                canonical,
                requiredBudget
        );
    }

    static Outcome complete(
            EvaluationCommand command,
            StagePlan plan,
            List<StageReceipt> receipts
    ) {
        if (receipts.size() == plan.calls().size()
                && receipts.stream().allMatch(receipt ->
                receipt.status() == StageStatus.STORED)) {
            return new Outcome(
                    OutcomeState.UNTRUSTED_CANDIDATES_READY,
                    command.projectId(),
                    command.runId(),
                    command.rowEvaluationId(),
                    command.item().itemRef(),
                    command.item().contentHash(),
                    provenance(plan, receipts),
                    0,
                    true,
                    true,
                    null,
                    false
            );
        }
        StageReceipt failure = receipts.stream()
                .filter(receipt ->
                        receipt.status() == StageStatus.FAILED)
                .findFirst()
                .orElse(null);
        return failed(
                command,
                plan,
                receipts,
                failure == null
                        ? INVOCATION_FAILED
                        : failure.failureCode(),
                failure == null || failure.retryable()
        );
    }

    static Outcome failed(
            EvaluationCommand command,
            StagePlan plan,
            List<StageReceipt> receipts,
            String failureCode,
            boolean retryable
    ) {
        return new Outcome(
                OutcomeState.REVIEW_REQUIRED,
                command.projectId(),
                command.runId(),
                command.rowEvaluationId(),
                command.item().itemRef(),
                command.item().contentHash(),
                provenance(plan, receipts),
                0,
                    true,
                    true,
                    failureCode,
                    false
            );
    }

    static VerificationOutcome completeVerification(
            EvaluationCommand command,
            StagePlan plan,
            List<StageReceipt> receipts,
            List<VerificationCandidate> candidates
    ) {
        if (receipts.size() == plan.calls().size()
                && receipts.stream().allMatch(receipt ->
                receipt.status() == StageStatus.STORED)) {
            return new VerificationOutcome(
                    VerificationOutcomeState.VERIFIED_OUTPUTS_READY,
                    command.projectId(),
                    command.runId(),
                    command.rowEvaluationId(),
                    command.item().itemRef(),
                    command.item().contentHash(),
                    candidates.stream()
                            .map(VerificationCandidate::candidateRef)
                            .toList(),
                    provenance(plan, receipts),
                    null,
                    false
            );
        }
        StageReceipt failure = receipts.stream()
                .filter(receipt ->
                        receipt.status() == StageStatus.FAILED)
                .findFirst()
                .orElse(null);
        return failedVerification(
                command,
                plan,
                receipts,
                candidates,
                failure == null
                        ? INVOCATION_FAILED
                        : failure.failureCode(),
                failure == null || failure.retryable()
        );
    }

    static VerificationOutcome failedVerification(
            EvaluationCommand command,
            StagePlan plan,
            List<StageReceipt> receipts,
            List<VerificationCandidate> candidates,
            String failureCode,
            boolean retryable
    ) {
        return new VerificationOutcome(
                VerificationOutcomeState.REVIEW_REQUIRED,
                command.projectId(),
                command.runId(),
                command.rowEvaluationId(),
                command.item().itemRef(),
                command.item().contentHash(),
                candidates.stream()
                        .map(VerificationCandidate::candidateRef)
                        .toList(),
                provenance(plan, receipts),
                failureCode,
                retryable
        );
    }

    static RemediationOutcome completeRemediation(
            EvaluationCommand command,
            StagePlan plan,
            List<StageReceipt> receipts,
            List<AcceptedCandidate> accepted
    ) {
        if (receipts.size() == plan.calls().size()
                && receipts.stream().allMatch(receipt ->
                receipt.status() == StageStatus.STORED)) {
            return new RemediationOutcome(
                    RemediationOutcomeState.REMEDIATION_OUTPUTS_READY,
                    command.projectId(),
                    command.runId(),
                    command.rowEvaluationId(),
                    command.item().itemRef(),
                    command.item().contentHash(),
                    accepted.stream()
                            .map(AcceptedCandidate::candidateRef)
                            .toList(),
                    provenance(plan, receipts),
                    null,
                    false
            );
        }
        StageReceipt failure = receipts.stream()
                .filter(receipt ->
                        receipt.status() == StageStatus.FAILED)
                .findFirst()
                .orElse(null);
        return failedRemediation(
                command,
                plan,
                receipts,
                accepted,
                failure == null
                        ? INVOCATION_FAILED
                        : failure.failureCode(),
                failure == null || failure.retryable()
        );
    }

    static RemediationOutcome failedRemediation(
            EvaluationCommand command,
            StagePlan plan,
            List<StageReceipt> receipts,
            List<AcceptedCandidate> accepted,
            String failureCode,
            boolean retryable
    ) {
        return new RemediationOutcome(
                RemediationOutcomeState.REVIEW_REQUIRED,
                command.projectId(),
                command.runId(),
                command.rowEvaluationId(),
                command.item().itemRef(),
                command.item().contentHash(),
                accepted.stream()
                        .map(AcceptedCandidate::candidateRef)
                        .toList(),
                provenance(plan, receipts),
                failureCode,
                retryable
        );
    }

    private static SemanticProvenance provenance(
            StagePlan plan,
            List<StageReceipt> receipts
    ) {
        return new SemanticProvenance(
                plan == null
                        ? PushSemanticStagePlanner.VERSION
                        : plan.plannerVersion(),
                plan == null ? 0 : plan.calls().size(),
                receipts.size(),
                plan == null ? null : plan.budgetSnapshot(),
                receipts
        );
    }

    static PlanningContext planningContext(
            EvaluationCommand command
    ) {
        return new PlanningContext(
                command.projectId(),
                command.runId(),
                command.evaluationSubjectType(),
                command.evaluationSubjectId(),
                command.configFingerprint(),
                command.taskVersions(),
                command.retentionDeadline(),
                command.executionPlan()
        );
    }

    static boolean validInitialPlan(
            EvaluationCommand command,
            StagePlan plan
    ) {
        List<SemanticTaskType> expected = expectedInitialTasks(command, plan);
        if (plan == null
                || !plan.unprocessed().isEmpty()
                || plan.calls().size() != expected.size()) {
            return false;
        }
        for (int index = 0; index < expected.size(); index++) {
            PlannedCall call = plan.calls().get(index);
            if (call.taskType() != expected.get(index)
                    || !validInitialDependency(call)
                    || !validInitialInput(
                    command.item(),
                    call.batchCommand().taskInput()
            )
                    || call.batchCommand().evaluationSubjectType()
                    != command.evaluationSubjectType()
                    || !command.projectId().equals(
                    call.batchCommand().projectId()
            )
                    || !command.runId().equals(
                    call.batchCommand().runId()
            )
                    || !command.evaluationSubjectId().equals(
                    call.batchCommand().evaluationSubjectId()
            )
                    || !command.configFingerprint().equals(
                    call.batchCommand().configFingerprint()
            )
                    || !command.retentionDeadline().equals(
                    call.batchCommand().retentionDeadline()
            )
                    || !command.taskVersions().get(call.taskType())
                    .equals(call.batchCommand().versions())) {
                return false;
            }
        }
        return true;
    }

    private static List<SemanticTaskType> expectedInitialTasks(
            EvaluationCommand command,
            StagePlan plan
    ) {
        boolean configurableEvaluatorLane = plan != null
                && !plan.calls().isEmpty()
                && plan.calls().stream().allMatch(call ->
                call.taskType() == SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
        );
        if (configurableEvaluatorLane) {
            return command.executionPlan().taskTypes();
        }
        return command.executionPlan().taskTypes().stream()
                .filter(taskType -> taskType
                        != SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE)
                .filter(taskType -> taskType != SemanticTaskType.FINDING_VERIFY)
                .filter(taskType -> taskType
                        != SemanticTaskType.REMEDIATION_PLAN)
                .toList();
    }

    private static boolean validInitialDependency(PlannedCall call) {
        return switch (call.batchCommand().taskInput()) {
            case ContentTaskInput ignored -> call.dependency()
                    == StageDependency.INITIAL_CONTENT;
            case ConfigurableEvaluatorTaskInput ignored -> call.dependency()
                    == StageDependency.CONFIGURABLE_EVALUATOR_CHECK;
            case FindingVerifyTaskInput ignored -> false;
            case RemediationTaskInput ignored -> false;
        };
    }

    static boolean validInitialInput(
            SemanticContentItem item,
            SemanticTaskInput input
    ) {
        return switch (input) {
            case ContentTaskInput content -> content.items().size() == 1
                    && sameItem(item, content.items().getFirst());
            case ConfigurableEvaluatorTaskInput evaluator ->
                    !evaluator.items().isEmpty()
                            && evaluator.items().stream().allMatch(ruleItem ->
                            ruleItem.contentHash().equals(item.contentHash())
                                    && sameItem(item, ruleItem.content())
                    );
            case FindingVerifyTaskInput ignored -> false;
            case RemediationTaskInput ignored -> false;
        };
    }

    static boolean validMaterialization(
            EvaluationCommand command,
            MaterializedStagePlan materialized
    ) {
        if (materialized == null
                || !validInitialPlan(
                command,
                materialized.stagePlan()
        )
                || materialized.batches().size()
                != materialized.stagePlan().calls().size()) {
            return false;
        }
        for (int index = 0;
             index < materialized.stagePlan().calls().size();
             index++) {
            if (!validAccess(
                    command,
                    materialized.stagePlan().calls().get(index),
                    materialized.batches().get(index)
            )) {
                return false;
            }
        }
        return true;
    }

    static boolean validVerificationPlan(
            EvaluationCommand command,
            List<VerificationCandidate> candidates,
            StagePlan plan
    ) {
        if (plan == null
                || !plan.unprocessed().isEmpty()
                || plan.calls().size() != candidates.size()) {
            return false;
        }
        for (int index = 0; index < candidates.size(); index++) {
            VerificationCandidate candidate = candidates.get(index);
            PlannedCall call = plan.calls().get(index);
            if (call.taskType() != SemanticTaskType.FINDING_VERIFY
                    || call.dependency()
                    != StageDependency.FRESH_CANDIDATE_VERIFICATION
                    || !(call.batchCommand().taskInput()
                    instanceof FindingVerifyTaskInput input)
                    || !sameItem(command.item(), input.item())
                    || !candidate.equals(input.candidate())
                    || !validBatchCommand(command, call)) {
                return false;
            }
        }
        return true;
    }

    static boolean validVerificationMaterialization(
            EvaluationCommand command,
            List<VerificationCandidate> candidates,
            MaterializedStagePlan materialized
    ) {
        if (materialized == null
                || !validVerificationPlan(
                command,
                candidates,
                materialized.stagePlan()
        )
                || materialized.batches().size()
                != candidates.size()) {
            return false;
        }
        for (int index = 0; index < candidates.size(); index++) {
            if (!validAccess(
                    command,
                    materialized.stagePlan().calls().get(index),
                    materialized.batches().get(index)
            )) {
                return false;
            }
        }
        return true;
    }

    static boolean validRemediationPlan(
            EvaluationCommand command,
            List<AcceptedCandidate> accepted,
            StagePlan plan
    ) {
        if (plan == null
                || !plan.unprocessed().isEmpty()
                || plan.calls().size() != accepted.size()) {
            return false;
        }
        for (int index = 0; index < accepted.size(); index++) {
            AcceptedCandidate candidate = accepted.get(index);
            PlannedCall call = plan.calls().get(index);
            if (call.taskType() != SemanticTaskType.REMEDIATION_PLAN
                    || call.dependency()
                    != StageDependency.ACCEPTED_FINDING_REMEDIATION
                    || !(call.batchCommand().taskInput()
                    instanceof RemediationTaskInput input)
                    || !sameItem(command.item(), input.item())
                    || !candidate.validatedFinding().equals(
                    input.validatedFinding()
            )
                    || !validBatchCommand(command, call)) {
                return false;
            }
        }
        return true;
    }

    static boolean validRemediationMaterialization(
            EvaluationCommand command,
            List<AcceptedCandidate> accepted,
            MaterializedStagePlan materialized
    ) {
        if (materialized == null
                || !validRemediationPlan(
                command,
                accepted,
                materialized.stagePlan()
        )
                || materialized.batches().size()
                != accepted.size()) {
            return false;
        }
        for (int index = 0; index < accepted.size(); index++) {
            if (!validAccess(
                    command,
                    materialized.stagePlan().calls().get(index),
                    materialized.batches().get(index)
            )) {
                return false;
            }
        }
        return true;
    }

    private static boolean validBatchCommand(
            EvaluationCommand command,
            PlannedCall call
    ) {
        return call.batchCommand().evaluationSubjectType()
                == command.evaluationSubjectType()
                && command.projectId().equals(
                call.batchCommand().projectId()
        )
                && command.runId().equals(
                call.batchCommand().runId()
        )
                && command.evaluationSubjectId().equals(
                call.batchCommand().evaluationSubjectId()
        )
                && command.configFingerprint().equals(
                call.batchCommand().configFingerprint()
        )
                && command.retentionDeadline().equals(
                call.batchCommand().retentionDeadline()
        )
                && command.taskVersions().get(call.taskType())
                .equals(call.batchCommand().versions());
    }

    static boolean validAccess(
            EvaluationCommand command,
            PlannedCall call,
            PushSemanticBatchAccess access
    ) {
        if (access == null) {
            LOGGER.warn("Semantic batch access rejected: ACCESS_MISSING");
            return false;
        }
        if (!validBatchCommand(command, call)) {
            LOGGER.warn(
                    "Semantic batch access rejected: BATCH_COMMAND_MISMATCH"
            );
            return false;
        }
        SemanticTaskInput input = call.batchCommand().taskInput();
        List<ExpectedReference> references = expectedReferences(input);
        String mismatch = accessMismatch(command, call, access, input,
                references);
        if (mismatch != null) {
            LOGGER.warn(
                    "Semantic batch access rejected: {} for task {}",
                    mismatch,
                    call.taskType()
            );
            return false;
        }
        return true;
    }

    private static String accessMismatch(
            EvaluationCommand command,
            PlannedCall call,
            PushSemanticBatchAccess access,
            SemanticTaskInput input,
            List<ExpectedReference> references
    ) {
        if (!access.projectId().equals(command.projectId())) {
            return "PROJECT_MISMATCH";
        }
        if (!access.runId().equals(command.runId())) {
            return "RUN_MISMATCH";
        }
        if (access.evaluationSubjectType()
                != command.evaluationSubjectType()) {
            return "SUBJECT_TYPE_MISMATCH";
        }
        if (!access.evaluationSubjectId().equals(
                command.evaluationSubjectId())) {
            return "SUBJECT_MISMATCH";
        }
        if (access.taskType() != call.taskType()) {
            return "TASK_MISMATCH";
        }
        if (!access.configFingerprint().equals(
                command.configFingerprint())) {
            return "CONFIG_MISMATCH";
        }
        if (!access.taskInputFingerprint().equals(
                PushSemanticTaskInputFingerprint.digest(input))) {
            return "INPUT_MISMATCH";
        }
        if (!access.versions().equals(call.batchCommand().versions())) {
            return "VERSIONS_MISMATCH";
        }
        if (!access.retentionDeadline().equals(
                command.retentionDeadline().truncatedTo(
                        java.time.temporal.ChronoUnit.MICROS))) {
            return "RETENTION_MISMATCH";
        }
        if (!access.expectedReferences().equals(references)) {
            return "REFERENCES_MISMATCH";
        }
        if (!PushSemanticTaskInputBindingPolicy.matches(
                input,
                command.item())) {
            return "ITEM_BINDING_MISMATCH";
        }
        return null;
    }

    private static List<ExpectedReference> expectedReferences(
            SemanticTaskInput input
    ) {
        return switch (input) {
            case ContentTaskInput content -> content.items().stream()
                    .map(item -> new ExpectedReference(
                            item.itemRef(),
                            item.contentHash(),
                            null
                    ))
                    .toList();
            case ConfigurableEvaluatorTaskInput evaluator ->
                    evaluator.items().stream()
                            .map(item -> new ExpectedReference(
                                    item.itemRef(),
                                    item.contentHash(),
                                    null
                            ))
                            .toList();
            case FindingVerifyTaskInput verification ->
                    List.of(new ExpectedReference(
                            verification.item().itemRef(),
                            verification.item().contentHash(),
                            verification.candidate().candidateRef()
                    ));
            case RemediationTaskInput remediation ->
                    List.of(new ExpectedReference(
                            remediation.item().itemRef(),
                            remediation.item().contentHash(),
                            remediation.validatedFinding().candidateRef()
                    ));
        };
    }

    static String candidateRef(SemanticTaskInput input) {
        return switch (input) {
            case ContentTaskInput ignored -> null;
            case ConfigurableEvaluatorTaskInput ignored -> null;
            case FindingVerifyTaskInput verification ->
                    verification.candidate().candidateRef();
            case RemediationTaskInput remediation ->
                    remediation.validatedFinding().candidateRef();
        };
    }

    private static List<VerificationCandidate> canonicalCandidates(
            SemanticContentItem item,
            List<VerificationCandidate> candidates
    ) {
        List<VerificationCandidate> canonical = List.copyOf(
                        Objects.requireNonNull(candidates, "candidates")
                ).stream()
                .sorted(java.util.Comparator.comparing(
                        VerificationCandidate::candidateRef
                ))
                .toList();
        Set<String> references = new HashSet<>();
        for (VerificationCandidate candidate : canonical) {
            Objects.requireNonNull(candidate, "candidate");
            new FindingVerifyTaskInput(item, candidate);
            if (!references.add(candidate.candidateRef())) {
                throw new IllegalArgumentException(
                        "semantic candidate references must be unique"
                );
            }
        }
        return canonical;
    }

    private static List<AcceptedCandidate> canonicalAccepted(
            List<AcceptedCandidate> accepted
    ) {
        List<AcceptedCandidate> canonical = List.copyOf(
                        Objects.requireNonNull(accepted, "accepted")
                ).stream()
                .sorted(java.util.Comparator.comparing(
                        AcceptedCandidate::candidateRef
                ))
                .toList();
        Set<String> references = new HashSet<>();
        for (AcceptedCandidate candidate : canonical) {
            Objects.requireNonNull(candidate, "acceptedCandidate");
            if (!references.add(candidate.candidateRef())) {
                throw new IllegalArgumentException(
                        "accepted semantic candidate references "
                                + "must be unique"
                );
            }
        }
        return canonical;
    }

    private static boolean sameItem(
            SemanticContentItem expected,
            SemanticContentItem actual
    ) {
        return expected.itemRef().equals(actual.itemRef())
                && expected.contentHash().equals(actual.contentHash());
    }

    public record EvaluationCommand(
            UUID projectId,
            UUID runId,
            UUID rowEvaluationId,
            UUID approvalId,
            String configFingerprint,
            SemanticContentItem item,
            Map<SemanticTaskType, PushSemanticBatchVersions> taskVersions,
            Instant retentionDeadline,
            SemanticCachePolicy semanticCachePolicy,
            EvaluationSubjectType evaluationSubjectType,
            UUID evaluationSubjectId,
            PushEvaluatorExecutionPlan evaluatorPlan
    ) implements PushSemanticEvaluationCommand {

        public EvaluationCommand {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(
                    rowEvaluationId,
                    "rowEvaluationId"
            );
            Objects.requireNonNull(approvalId, "approvalId");
            if (configFingerprint == null
                    || !configFingerprint.matches(HASH_PATTERN)) {
                throw new IllegalArgumentException(
                        "configFingerprint must be a lowercase SHA-256 hash"
                );
            }
            item = Objects.requireNonNull(item, "item");
            EnumMap<SemanticTaskType, PushSemanticBatchVersions> copy =
                    new EnumMap<>(SemanticTaskType.class);
            copy.putAll(Objects.requireNonNull(
                    taskVersions,
                    "taskVersions"
            ));
            evaluatorPlan = Objects.requireNonNull(
                    evaluatorPlan,
                    "evaluatorPlan"
            );
            boolean exactFrozenPlan = copy.keySet().equals(
                    Set.copyOf(evaluatorPlan.taskTypes())
            );
            if (!exactFrozenPlan
                    || copy.values().stream()
                    .anyMatch(Objects::isNull)) {
                throw new IllegalArgumentException(
                        "task versions must cover the exact evaluator plan"
                );
            }
            taskVersions = Map.copyOf(copy);
            retentionDeadline = Objects.requireNonNull(
                    retentionDeadline,
                    "retentionDeadline"
            );
            semanticCachePolicy = Objects.requireNonNull(
                    semanticCachePolicy,
                    "semanticCachePolicy"
            );
            evaluationSubjectType = Objects.requireNonNull(
                    evaluationSubjectType,
                    "evaluationSubjectType"
            );
            evaluationSubjectId = Objects.requireNonNull(
                    evaluationSubjectId,
                    "evaluationSubjectId"
            );
        }

        /** Exact immutable evaluator plan for this request. */
        public PushEvaluatorExecutionPlan executionPlan() {
            return evaluatorPlan;
        }

        @Override
        public String toString() {
            return "EvaluationCommand[projectId=" + projectId
                    + ", runId=" + runId
                    + ", rowEvaluationId=" + rowEvaluationId
                    + ", evaluationSubjectType="
                    + evaluationSubjectType
                    + ", evaluationSubjectId=" + evaluationSubjectId
                    + ", approvalId=[REFERENCE_ONLY]"
                    + ", configFingerprint=[HASH]"
                    + ", itemRef=" + item.itemRef()
                    + ", contentHash=" + item.contentHash()
                    + ", taskVersions=" + taskVersions.size()
                    + ", retentionDeadline=" + retentionDeadline
                    + ", semanticCachePolicy=" + semanticCachePolicy
                    + ", privateContent=[REDACTED]]";
        }
    }

    public record Outcome(
            OutcomeState state,
            UUID projectId,
            UUID runId,
            UUID rowEvaluationId,
            String itemRef,
            String contentHash,
            SemanticProvenance provenance,
            int acceptedFindingCount,
            boolean freshVerificationRequired,
            boolean reviewRequired,
            String failureCode,
            boolean retryable
    ) {

        public Outcome {
            Objects.requireNonNull(state, "state");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(
                    rowEvaluationId,
                    "rowEvaluationId"
            );
            if (itemRef == null || itemRef.isBlank()) {
                throw new IllegalArgumentException(
                        "itemRef is required"
                );
            }
            if (contentHash == null
                    || !contentHash.matches(HASH_PATTERN)) {
                throw new IllegalArgumentException(
                        "contentHash must be a lowercase SHA-256 hash"
                );
            }
            Objects.requireNonNull(provenance, "provenance");
            if (acceptedFindingCount != 0
                    || !freshVerificationRequired
                    || !reviewRequired) {
                throw new IllegalArgumentException(
                        "initial semantic output must remain untrusted"
                );
            }
            if (state == OutcomeState.UNTRUSTED_CANDIDATES_READY) {
                if (failureCode != null || retryable) {
                    throw new IllegalArgumentException(
                            "successful initial outcome cannot carry failure"
                    );
                }
            } else if (failureCode == null
                    || !failureCode.matches(MACHINE_CODE_PATTERN)) {
                throw new IllegalArgumentException(
                        "review outcome requires a bounded failure code"
                );
            }
        }
    }

    public record VerificationOutcome(
            VerificationOutcomeState state,
            UUID projectId,
            UUID runId,
            UUID rowEvaluationId,
            String itemRef,
            String contentHash,
            List<String> candidateRefs,
            SemanticProvenance provenance,
            String failureCode,
            boolean retryable
    ) {

        public VerificationOutcome {
            Objects.requireNonNull(state, "state");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(
                    rowEvaluationId,
                    "rowEvaluationId"
            );
            if (itemRef == null || itemRef.isBlank()) {
                throw new IllegalArgumentException(
                        "itemRef is required"
                );
            }
            if (contentHash == null
                    || !contentHash.matches(HASH_PATTERN)) {
                throw new IllegalArgumentException(
                        "contentHash must be a lowercase SHA-256 hash"
                );
            }
            candidateRefs = List.copyOf(candidateRefs);
            if (candidateRefs.stream().anyMatch(reference ->
                    reference == null
                            || !reference.matches(HASH_PATTERN))
                    || new HashSet<>(candidateRefs).size()
                    != candidateRefs.size()
                    || !candidateRefs.equals(
                    candidateRefs.stream().sorted().toList()
            )) {
                throw new IllegalArgumentException(
                        "verification candidate references are invalid"
                );
            }
            Objects.requireNonNull(provenance, "provenance");
            if (state
                    == VerificationOutcomeState.VERIFIED_OUTPUTS_READY) {
                if (failureCode != null
                        || retryable
                        || provenance.executedCalls()
                        != candidateRefs.size()
                        || provenance.plannedCalls()
                        != candidateRefs.size()) {
                    throw new IllegalArgumentException(
                            "verified semantic outcome is invalid"
                    );
                }
            } else if (failureCode == null
                    || !failureCode.matches(MACHINE_CODE_PATTERN)) {
                throw new IllegalArgumentException(
                        "verification review outcome requires failure code"
                );
            }
        }
    }

    public record RemediationOutcome(
            RemediationOutcomeState state,
            UUID projectId,
            UUID runId,
            UUID rowEvaluationId,
            String itemRef,
            String contentHash,
            List<String> candidateRefs,
            SemanticProvenance provenance,
            String failureCode,
            boolean retryable
    ) {

        public RemediationOutcome {
            Objects.requireNonNull(state, "state");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(
                    rowEvaluationId,
                    "rowEvaluationId"
            );
            if (itemRef == null || itemRef.isBlank()) {
                throw new IllegalArgumentException(
                        "itemRef is required"
                );
            }
            if (contentHash == null
                    || !contentHash.matches(HASH_PATTERN)) {
                throw new IllegalArgumentException(
                        "contentHash must be a lowercase SHA-256 hash"
                );
            }
            candidateRefs = List.copyOf(candidateRefs);
            if (candidateRefs.stream().anyMatch(reference ->
                    reference == null
                            || !reference.matches(HASH_PATTERN))
                    || new HashSet<>(candidateRefs).size()
                    != candidateRefs.size()
                    || !candidateRefs.equals(
                    candidateRefs.stream().sorted().toList()
            )) {
                throw new IllegalArgumentException(
                        "remediation candidate references are invalid"
                );
            }
            Objects.requireNonNull(provenance, "provenance");
            if (state
                    == RemediationOutcomeState.REMEDIATION_OUTPUTS_READY) {
                if (failureCode != null
                        || retryable
                        || provenance.executedCalls()
                        != candidateRefs.size()
                        || provenance.plannedCalls()
                        != candidateRefs.size()) {
                    throw new IllegalArgumentException(
                            "semantic remediation outcome is invalid"
                    );
                }
            } else if (failureCode == null
                    || !failureCode.matches(MACHINE_CODE_PATTERN)) {
                throw new IllegalArgumentException(
                        "remediation review outcome requires failure code"
                );
            }
        }
    }

    public record SemanticProvenance(
            String plannerVersion,
            int plannedCalls,
            int executedCalls,
            PushSemanticPlanningBudget.BudgetSnapshot budget,
            List<StageReceipt> stages
    ) {

        public SemanticProvenance {
            if (!PushSemanticStagePlanner.VERSION.equals(
                    plannerVersion
            )
                    || plannedCalls < 0
                    || executedCalls < 0
                    || executedCalls > plannedCalls) {
                throw new IllegalArgumentException(
                        "semantic provenance counters are invalid"
                );
            }
            stages = List.copyOf(stages);
            if (stages.size() != executedCalls
                    || stages.stream().anyMatch(Objects::isNull)) {
                throw new IllegalArgumentException(
                        "semantic provenance stages are invalid"
                );
            }
        }
    }

    public record StageReceipt(
            UUID semanticExecutionId,
            UUID semanticBatchId,
            SemanticTaskType taskType,
            @JsonIgnore PushSemanticBatchAccess access,
            StageStatus status,
            UUID stageResultId,
            String outputFingerprint,
            String securedRequestDigest,
            String sourceSecuredRequestDigest,
            String providerOutputDigest,
            int resultCount,
            boolean replay,
            boolean providerReasoningDiscarded,
            int inputTokens,
            int outputTokens,
            CacheStatus cacheStatus,
            String evaluationFingerprint,
            UUID cacheSourceExecutionId,
            UUID cacheSourceStageAttemptId,
            String failureCode,
            boolean retryable
    ) {

        public StageReceipt {
            Objects.requireNonNull(
                    semanticExecutionId,
                    "semanticExecutionId"
            );
            Objects.requireNonNull(
                    semanticBatchId,
                    "semanticBatchId"
            );
            Objects.requireNonNull(taskType, "taskType");
            Objects.requireNonNull(access, "access");
            Objects.requireNonNull(status, "status");
            if (inputTokens < 0 || outputTokens < 0) {
                throw new IllegalArgumentException(
                        "semantic receipt token usage is invalid"
                );
            }
            if (!semanticBatchId.equals(access.semanticBatchId())
                    || taskType != access.taskType()) {
                throw new IllegalArgumentException(
                        "semantic receipt access binding is invalid"
                );
            }
            if (status == StageStatus.STORED) {
                Objects.requireNonNull(stageResultId, "stageResultId");
                requireHash(outputFingerprint, "outputFingerprint");
                requireHash(
                        securedRequestDigest,
                        "securedRequestDigest"
                );
                requireHash(
                        sourceSecuredRequestDigest,
                        "sourceSecuredRequestDigest"
                );
                requireHash(
                        providerOutputDigest,
                        "providerOutputDigest"
                );
                requireHash(
                        evaluationFingerprint,
                        "evaluationFingerprint"
                );
                Objects.requireNonNull(cacheStatus, "cacheStatus");
                boolean reused = cacheStatus == CacheStatus.REUSED;
                if (resultCount != 1
                        || (reused
                        && (inputTokens != 0 || outputTokens != 0))
                        || reused != (cacheSourceExecutionId != null)
                        || reused != (cacheSourceStageAttemptId != null)
                        || failureCode != null
                        || retryable) {
                    throw new IllegalArgumentException(
                            "stored semantic receipt is invalid"
                    );
                }
            } else if (stageResultId != null
                    || outputFingerprint != null
                    || securedRequestDigest != null
                    || sourceSecuredRequestDigest != null
                    || providerOutputDigest != null
                    || cacheStatus != null
                    || evaluationFingerprint != null
                    || cacheSourceExecutionId != null
                    || cacheSourceStageAttemptId != null
                    || resultCount != 0
                    || replay
                    || providerReasoningDiscarded
                    || failureCode == null
                    || !failureCode.matches(MACHINE_CODE_PATTERN)) {
                throw new IllegalArgumentException(
                        "failed semantic receipt is invalid"
                );
            }
        }

        public StageReceipt(
                UUID semanticExecutionId,
                UUID semanticBatchId,
                SemanticTaskType taskType,
                PushSemanticBatchAccess access,
                StageStatus status,
                UUID stageResultId,
                String outputFingerprint,
                String securedRequestDigest,
                String sourceSecuredRequestDigest,
                String providerOutputDigest,
                int resultCount,
                boolean replay,
                boolean providerReasoningDiscarded,
                CacheStatus cacheStatus,
                String evaluationFingerprint,
                UUID cacheSourceExecutionId,
                UUID cacheSourceStageAttemptId,
                String failureCode,
                boolean retryable
        ) {
            this(
                    semanticExecutionId,
                    semanticBatchId,
                    taskType,
                    access,
                    status,
                    stageResultId,
                    outputFingerprint,
                    securedRequestDigest,
                    sourceSecuredRequestDigest,
                    providerOutputDigest,
                    resultCount,
                    replay,
                    providerReasoningDiscarded,
                    0,
                    0,
                    cacheStatus,
                    evaluationFingerprint,
                    cacheSourceExecutionId,
                    cacheSourceStageAttemptId,
                    failureCode,
                    retryable
            );
        }

        public StageReceipt(
                UUID semanticExecutionId,
                UUID semanticBatchId,
                SemanticTaskType taskType,
                PushSemanticBatchAccess access,
                StageStatus status,
                UUID stageResultId,
                String outputFingerprint,
                String securedRequestDigest,
                String providerOutputDigest,
                int resultCount,
                boolean replay,
                boolean providerReasoningDiscarded,
                String failureCode,
                boolean retryable
        ) {
            this(
                    semanticExecutionId,
                    semanticBatchId,
                    taskType,
                    access,
                    status,
                    stageResultId,
                    outputFingerprint,
                    securedRequestDigest,
                    status == StageStatus.STORED
                            ? securedRequestDigest
                            : null,
                    providerOutputDigest,
                    resultCount,
                    replay,
                    providerReasoningDiscarded,
                    0,
                    0,
                    status == StageStatus.STORED
                            ? CacheStatus.MISS
                            : null,
                    status == StageStatus.STORED
                            ? outputFingerprint
                            : null,
                    null,
                    null,
                    failureCode,
                    retryable
            );
        }

        static StageReceipt stored(
                PlannedCall call,
                PushSemanticBatchAccess access,
                UUID stageResultId,
                String outputFingerprint,
                String securedRequestDigest,
                String sourceSecuredRequestDigest,
                String providerOutputDigest,
                boolean replay,
                boolean providerReasoningDiscarded,
                int inputTokens,
                int outputTokens,
                CacheStatus cacheStatus,
                String evaluationFingerprint,
                UUID cacheSourceExecutionId,
                UUID cacheSourceStageAttemptId
        ) {
            return new StageReceipt(
                    call.plannedCallId(),
                    access.semanticBatchId(),
                    call.taskType(),
                    access,
                    StageStatus.STORED,
                    stageResultId,
                    outputFingerprint,
                    securedRequestDigest,
                    sourceSecuredRequestDigest,
                    providerOutputDigest,
                    1,
                    replay,
                    providerReasoningDiscarded,
                    inputTokens,
                    outputTokens,
                    cacheStatus,
                    evaluationFingerprint,
                    cacheSourceExecutionId,
                    cacheSourceStageAttemptId,
                    null,
                    false
            );
        }

        static StageReceipt failed(
                PlannedCall call,
                PushSemanticBatchAccess access,
                String failureCode,
                boolean retryable
        ) {
            return failed(
                    call,
                    access,
                    failureCode,
                    retryable,
                    0,
                    0
            );
        }

        static StageReceipt from(PushSemanticStageReceipt receipt) {
            Objects.requireNonNull(receipt, "receipt");
            return new StageReceipt(
                    receipt.semanticExecutionId(),
                    receipt.semanticBatchId(),
                    receipt.taskType(),
                    receipt.access(),
                    receipt.status() == PushSemanticStageReceipt.Status.STORED
                            ? StageStatus.STORED
                            : StageStatus.FAILED,
                    receipt.stageResultId(),
                    receipt.outputFingerprint(),
                    receipt.securedRequestDigest(),
                    receipt.sourceSecuredRequestDigest(),
                    receipt.providerOutputDigest(),
                    receipt.resultCount(),
                    receipt.replay(),
                    receipt.providerReasoningDiscarded(),
                    receipt.inputTokens(),
                    receipt.outputTokens(),
                    receipt.cacheStatus(),
                    receipt.evaluationFingerprint(),
                    receipt.cacheSourceExecutionId(),
                    receipt.cacheSourceStageAttemptId(),
                    receipt.failureCode(),
                    receipt.retryable()
            );
        }

        static StageReceipt failed(
                PlannedCall call,
                PushSemanticBatchAccess access,
                String failureCode,
                boolean retryable,
                int inputTokens,
                int outputTokens
        ) {
            return new StageReceipt(
                    call.plannedCallId(),
                    access.semanticBatchId(),
                    call.taskType(),
                    access,
                    StageStatus.FAILED,
                    null,
                    null,
                    null,
                    null,
                    null,
                    0,
                    false,
                    false,
                    inputTokens,
                    outputTokens,
                    null,
                    null,
                    null,
                    null,
                    failureCode,
                    retryable
            );
        }

        private static void requireHash(
                String value,
                String field
        ) {
            if (value == null || !value.matches(HASH_PATTERN)) {
                throw new IllegalArgumentException(
                        field + " must be a lowercase SHA-256 hash"
                );
            }
        }
    }

    public enum OutcomeState {
        UNTRUSTED_CANDIDATES_READY,
        REVIEW_REQUIRED
    }

    public enum VerificationOutcomeState {
        VERIFIED_OUTPUTS_READY,
        REVIEW_REQUIRED
    }

    public enum RemediationOutcomeState {
        REMEDIATION_OUTPUTS_READY,
        REVIEW_REQUIRED
    }

    public enum StageStatus {
        STORED,
        FAILED
    }
}
