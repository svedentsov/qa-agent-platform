package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.*;

final class QaAssistantIntegrity {

    private QaAssistantIntegrity() {
    }

    static void requireSnapshot(AssistantSessionSnapshot snapshot) {
        AssistantSessionSnapshot value = Objects.requireNonNull(snapshot, "snapshot");
        if (value.sequence() == 1 && !value.previousSnapshotHash().equals(NO_HASH)) {
            throw invalid("QA_ASSISTANT_INITIAL_PREDECESSOR_INVALID");
        }
        if (value.sequence() > 1 && value.previousSnapshotHash().equals(NO_HASH)) {
            throw invalid("QA_ASSISTANT_PREDECESSOR_MISSING");
        }
        value.latestPlan().ifPresent(plan -> requirePlan(value.scope(), value.intent(), plan));
        value.activeRun().ifPresent(run -> requireRun(
            value.scope(), value.latestPlan().orElseThrow(), run
        ));
        requireShape(value);
        if (value.latestPlan().isPresent()
            && value.createdAt().isBefore(value.latestPlan().orElseThrow().createdAt())) {
            throw invalid("QA_ASSISTANT_SNAPSHOT_TIME_INVALID");
        }
        if (value.activeRun().isPresent()
            && value.createdAt().isBefore(value.activeRun().orElseThrow().updatedAt())) {
            throw invalid("QA_ASSISTANT_RUN_SNAPSHOT_TIME_INVALID");
        }
        if (!QaAssistantHashing.snapshotHash(value).equals(value.snapshotHash())) {
            throw invalid("QA_ASSISTANT_SNAPSHOT_HASH_INVALID");
        }
    }

    static void requirePlan(AssistantScope scope, QaIntent intent, AssistantPlan plan) {
        QaIntentCatalog.Definition definition = new QaIntentCatalog().definition(intent);
        Set<ContextKind> present = new HashSet<>();
        for (VerifiedContext context : plan.context()) {
            if (!present.add(context.kind())
                || !context.evidence().verified()
                || context.evidence().kind() != EvidenceKind.CONTEXT
                || !context.evidence().scopeHash().equals(scope.scopeHash())
                || !context.evidence().contentHash().equals(context.artifactHash())
                || context.evidence().observedAt().isAfter(plan.createdAt())) {
                throw invalid("QA_ASSISTANT_CONTEXT_INVALID");
            }
        }
        Set<ContextKind> missing = new HashSet<>(definition.requiredContext());
        missing.removeAll(present);
        Set<ContextKind> questions = new HashSet<>(plan.questions().stream()
            .map(ClarificationQuestion::contextKind).toList());
        Set<String> expectedSteps = new HashSet<>(definition.steps().stream()
            .map(QaIntentCatalog.StepTemplate::code).toList());
        Map<String, QaIntentCatalog.StepTemplate> templates = new HashMap<>();
        definition.steps().forEach(item -> templates.put(item.code(), item));
        Set<String> actualSteps = new HashSet<>();
        boolean stepsValid = plan.steps().stream().allMatch(step -> {
            actualSteps.add(step.stepCode());
            QaIntentCatalog.StepTemplate template = templates.get(step.stepCode());
            return template != null
                && step.title().equals(template.title())
                && step.description().equals(template.description())
                && step.effect() == template.effect()
                && step.requiresApproval() == template.requiresApproval()
                && new HashSet<>(step.requiredContext())
                    .equals(new HashSet<>(template.requiredContext()))
                && QaAssistantHashing.stepHash(step).equals(step.stepHash());
        });
        boolean questionsValid = plan.questions().stream().allMatch(question ->
            question.questionId().equals(
                "missing:" + question.contextKind().name().toLowerCase()
            ) && question.blocksExecution());
        if (!plan.scopeHash().equals(scope.scopeHash())
            || plan.intent() != intent
            || !plan.intentTitle().equals(definition.title())
            || !QaAssistantHashing.objectiveHash(plan.objective()).equals(plan.objectiveHash())
            || !QaAssistantHashing.planHash(plan).equals(plan.planHash())
            || !missing.equals(questions)
            || (missing.isEmpty() != (plan.status() == PlanStatus.READY))
            || plan.risk() != definition.risk()
            || !questionsValid
            || !stepsValid
            || !actualSteps.equals(expectedSteps)) {
            throw invalid("QA_ASSISTANT_PLAN_INVALID");
        }
    }

    static void requireRun(AssistantScope scope, AssistantPlan plan, AssistantRun run) {
        Set<String> steps = new HashSet<>(plan.steps().stream().map(PlanStep::stepCode).toList());
        if (!run.binding().scopeHash().equals(scope.scopeHash())
            || run.binding().intent() != plan.intent()
            || !run.binding().planHash().equals(plan.planHash())
            || !run.binding().stepSetHash().equals(
                QaAssistantHashing.stepSetHash(steps.stream().toList()))
            || !QaAssistantHashing.bindingHash(run.binding()).equals(run.binding().bindingHash())
            || !run.handle().bindingHash().equals(run.binding().bindingHash())
            || !run.handle().acceptedEvidence().verified()
            || run.handle().acceptedEvidence().kind() != EvidenceKind.RUN_ACCEPTED
            || !run.handle().acceptedEvidence().scopeHash().equals(scope.scopeHash())
            || !run.handle().acceptedEvidence().contentHash().equals(run.binding().bindingHash())
            || !run.handle().acceptedEvidence().observedAt().equals(run.handle().acceptedAt())
            || run.startedAt().isBefore(run.handle().acceptedAt())
            || !QaAssistantHashing.runHash(run).equals(run.runHash())) {
            throw invalid("QA_ASSISTANT_RUN_INVALID");
        }
        if ((plan.risk() == ActionRisk.DANGEROUS) != run.approval().isPresent()) {
            throw invalid("QA_ASSISTANT_RUN_APPROVAL_SHAPE_INVALID");
        }
        run.approval().ifPresent(approval -> {
            boolean valid = approval.scopeHash().equals(scope.scopeHash())
                && approval.planHash().equals(plan.planHash())
                && approval.approvalHash().equals(run.binding().approvalHash())
                && QaAssistantHashing.approvalHash(approval).equals(approval.approvalHash())
                && approval.evidence().verified()
                && approval.evidence().kind() == EvidenceKind.APPROVAL
                && approval.evidence().scopeHash().equals(scope.scopeHash())
                && approval.evidence().contentHash().equals(plan.planHash())
                && approval.evidence().observedAt().equals(approval.approvedAt())
                && !approval.approvedAt().isAfter(run.startedAt());
            if (!valid) {
                throw invalid("QA_ASSISTANT_RUN_APPROVAL_INVALID");
            }
        });
        if (run.approval().isEmpty() && !run.binding().approvalHash().equals(NO_HASH)) {
            throw invalid("QA_ASSISTANT_RUN_APPROVAL_HASH_INVALID");
        }
        for (int index = 0; index < run.events().size(); index++) {
            ProgressEvent event = run.events().get(index);
            if (event.sequence() != index + 1L
                || (index > 0 && event.occurredAt().isBefore(
                    run.events().get(index - 1).occurredAt()))
                || !steps.contains(event.stepCode())
                || !QaAssistantHashing.progressEventHash(event).equals(event.eventHash())
                || !event.evidence().verified()
                || event.evidence().kind() != EvidenceKind.RUN_EVENT
                || !event.evidence().scopeHash().equals(scope.scopeHash())
                || !event.evidence().contentHash().equals(event.eventArtifactHash())
                || event.evidence().observedAt().isBefore(event.occurredAt())
                || event.evidence().observedAt().isAfter(run.updatedAt())) {
                throw invalid("QA_ASSISTANT_RUN_EVENT_INVALID");
            }
        }
        if (run.status() == RunStatus.FINISHED) {
            RunOutcome expected = QaAssistantRunVerifier.expectedOutcome(plan.steps(), run.events());
            boolean evidence = run.resultEvidence().stream().allMatch(item ->
                    item.scopeHash().equals(scope.scopeHash()))
                && run.resultEvidence().stream().anyMatch(item -> item.verified()
                    && item.kind() == EvidenceKind.RUN_RESULT
                    && item.contentHash().equals(run.resultDigest())
                    && !item.observedAt().isAfter(run.updatedAt()));
            if (run.outcome().orElse(null) != expected || !evidence) {
                throw invalid("QA_ASSISTANT_FALSE_RUN_OUTCOME");
            }
        }
    }

    private static void requireShape(AssistantSessionSnapshot snapshot) {
        boolean plan = snapshot.latestPlan().isPresent();
        boolean run = snapshot.activeRun().isPresent();
        boolean valid = switch (snapshot.state()) {
            case PLANNING -> snapshot.sequence() == 1
                && snapshot.eventType() == JournalEventType.SESSION_CREATED
                && !plan && !run;
            case AWAITING_CLARIFICATION -> plan && !run
                && snapshot.latestPlan().orElseThrow().status() == PlanStatus.NEEDS_CLARIFICATION
                && (snapshot.eventType() == JournalEventType.PLAN_SHOWN
                    || snapshot.eventType() == JournalEventType.CLARIFICATION_ANSWERED);
            case READY_TO_RUN -> plan && !run
                && snapshot.latestPlan().orElseThrow().status() == PlanStatus.READY
                && (snapshot.eventType() == JournalEventType.PLAN_SHOWN
                    || snapshot.eventType() == JournalEventType.CLARIFICATION_ANSWERED);
            case RUNNING -> plan && run
                && snapshot.latestPlan().orElseThrow().status() == PlanStatus.READY
                && snapshot.activeRun().orElseThrow().status() == RunStatus.RUNNING
                && (snapshot.eventType() == JournalEventType.RUN_STARTED
                    || snapshot.eventType() == JournalEventType.RUN_SYNCHRONIZED);
            case FINISHED -> plan && run
                && snapshot.activeRun().orElseThrow().status() == RunStatus.FINISHED
                && snapshot.eventType() == JournalEventType.RUN_SYNCHRONIZED;
        };
        if (!valid) {
            throw invalid("QA_ASSISTANT_STATE_SHAPE_INVALID");
        }
    }

    private static IllegalArgumentException invalid(String code) {
        return new IllegalArgumentException(code);
    }
}
