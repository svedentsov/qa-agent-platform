package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.*;

@Component
public final class QaAssistantRunVerifier {

    public AssistantRun accepted(
        AssistantScope scope,
        AssistantPlan plan,
        StartRunRequest request,
        OfficialRunHandle handle,
        java.util.Optional<VerifiedRunApproval> approval
    ) {
        Objects.requireNonNull(handle, "handle");
        boolean evidence = handle.acceptedEvidence().verified()
            && handle.acceptedEvidence().scopeHash().equals(scope.scopeHash())
            && handle.acceptedEvidence().kind() == EvidenceKind.RUN_ACCEPTED
            && handle.acceptedEvidence().contentHash().equals(request.binding().bindingHash())
            && handle.acceptedEvidence().observedAt().equals(handle.acceptedAt());
        if (!request.scope().equals(scope)
            || !handle.bindingHash().equals(request.binding().bindingHash())
            || approval.map(value -> value.approvedAt().isAfter(handle.acceptedAt()))
                .orElse(false)
            || !evidence) {
            throw new IllegalStateException("QA_ASSISTANT_RUN_ACCEPTANCE_INVALID");
        }
        requireBinding(scope, plan, request.binding());
        AssistantRun draft = new AssistantRun(
            request.runId(), request.binding(), handle, approval, List.of(), RunStatus.RUNNING,
            java.util.Optional.empty(), NO_HASH, List.of(), handle.acceptedAt(),
            handle.acceptedAt(), NO_HASH
        );
        return withHash(draft);
    }

    public AssistantRun verifyProgress(
        AssistantScope scope,
        AssistantPlan plan,
        AssistantRun current,
        OfficialRunProgressClaim claim
    ) {
        Objects.requireNonNull(claim, "claim");
        requireBinding(scope, plan, claim.binding());
        if (!claim.handle().equals(current.handle())
            || !claim.binding().equals(current.binding())
            || claim.fetchedAt().isBefore(current.updatedAt())) {
            throw new IllegalStateException("QA_ASSISTANT_OFFICIAL_PROGRESS_BINDING_INVALID");
        }
        Map<String, PlanStep> steps = new HashMap<>();
        plan.steps().forEach(step -> steps.put(step.stepCode(), step));
        List<ProgressEvent> events = claim.events();
        for (int index = 0; index < events.size(); index++) {
            ProgressEvent event = events.get(index);
            if (event.sequence() != index + 1L
                || (index > 0 && event.occurredAt().isBefore(
                    events.get(index - 1).occurredAt()))
                || !steps.containsKey(event.stepCode())
                || !QaAssistantHashing.progressEventHash(event).equals(event.eventHash())
                || !validEventEvidence(scope, current, claim, event)) {
                throw new IllegalStateException("QA_ASSISTANT_PROGRESS_EVENT_INVALID");
            }
        }
        if (events.size() < current.events().size()) {
            throw new IllegalStateException("QA_ASSISTANT_PROGRESS_REWIND_DENIED");
        }
        for (int index = 0; index < current.events().size(); index++) {
            if (!current.events().get(index).eventHash().equals(events.get(index).eventHash())) {
                throw new IllegalStateException("QA_ASSISTANT_PROGRESS_REWRITE_DENIED");
            }
        }
        if (claim.status() == RunStatus.FINISHED) {
            RunOutcome expected = expectedOutcome(plan.steps(), events);
            if (claim.outcome().orElse(null) != expected
                || !hasResultEvidence(scope, claim, current)) {
                throw new IllegalStateException("QA_ASSISTANT_FALSE_RUN_OUTCOME");
            }
        }
        AssistantRun draft = new AssistantRun(
            current.runId(), current.binding(), current.handle(), current.approval(),
            events, claim.status(),
            claim.outcome(), claim.resultDigest(), claim.resultEvidence(), current.startedAt(),
            claim.fetchedAt(), NO_HASH
        );
        return withHash(draft);
    }

    private void requireBinding(
        AssistantScope scope,
        AssistantPlan plan,
        RunBinding binding
    ) {
        List<String> stepCodes = plan.steps().stream().map(PlanStep::stepCode).toList();
        if (!binding.scopeHash().equals(scope.scopeHash())
            || binding.intent() != plan.intent()
            || !binding.planHash().equals(plan.planHash())
            || !binding.stepSetHash().equals(QaAssistantHashing.stepSetHash(stepCodes))
            || !QaAssistantHashing.bindingHash(binding).equals(binding.bindingHash())) {
            throw new IllegalStateException("QA_ASSISTANT_RUN_BINDING_INVALID");
        }
    }

    private boolean validEventEvidence(
        AssistantScope scope,
        AssistantRun current,
        OfficialRunProgressClaim claim,
        ProgressEvent event
    ) {
        EvidenceRef evidence = event.evidence();
        return evidence.verified()
            && evidence.scopeHash().equals(scope.scopeHash())
            && evidence.kind() == EvidenceKind.RUN_EVENT
            && evidence.contentHash().equals(event.eventArtifactHash())
            && !evidence.observedAt().isBefore(current.startedAt())
            && !evidence.observedAt().isBefore(event.occurredAt())
            && !evidence.observedAt().isAfter(claim.fetchedAt())
            && !event.occurredAt().isBefore(current.startedAt())
            && !event.occurredAt().isAfter(claim.fetchedAt());
    }

    private boolean hasResultEvidence(
        AssistantScope scope,
        OfficialRunProgressClaim claim,
        AssistantRun current
    ) {
        java.time.Instant lastEventAt = claim.events().stream()
            .map(ProgressEvent::occurredAt)
            .max(java.util.Comparator.naturalOrder())
            .orElse(current.startedAt());
        return claim.resultEvidence().stream().allMatch(item ->
                item.scopeHash().equals(scope.scopeHash()))
            && claim.resultEvidence().stream().anyMatch(item -> item.verified()
                && item.kind() == EvidenceKind.RUN_RESULT
                && item.contentHash().equals(claim.resultDigest())
                && !item.observedAt().isBefore(lastEventAt)
                && !item.observedAt().isAfter(claim.fetchedAt()));
    }

    static RunOutcome expectedOutcome(List<PlanStep> steps, List<ProgressEvent> events) {
        Map<String, ProgressStatus> latest = new HashMap<>();
        events.forEach(event -> latest.put(event.stepCode(), event.status()));
        if (events.stream().anyMatch(event -> event.status() == ProgressStatus.FAILED)) {
            return RunOutcome.FAILED;
        }
        Set<String> completed = new HashSet<>(latest.entrySet().stream()
            .filter(entry -> entry.getValue() == ProgressStatus.COMPLETED)
            .map(Map.Entry::getKey).toList());
        Set<String> planned = new HashSet<>(steps.stream().map(PlanStep::stepCode).toList());
        return completed.equals(planned)
            ? RunOutcome.PASSED
            : RunOutcome.NOT_EVALUATED;
    }

    private AssistantRun withHash(AssistantRun value) {
        return new AssistantRun(
            value.runId(), value.binding(), value.handle(), value.approval(),
            value.events(), value.status(),
            value.outcome(), value.resultDigest(), value.resultEvidence(), value.startedAt(),
            value.updatedAt(), QaAssistantHashing.runHash(value)
        );
    }
}
