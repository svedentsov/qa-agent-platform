package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.*;

public final class QaAssistantHashing {

    private QaAssistantHashing() {
    }

    public static String scopeHash(AssistantScope scope) {
        return new Canonical("j8-scope-v1")
            .add(scope.tenantId()).add(scope.projectId()).add(scope.sessionId())
            .add(scope.workspaceId()).digest();
    }

    public static String objectiveHash(String objective) {
        return new Canonical("j8-objective-v1").add(objective).digest();
    }

    public static String answerHash(String answer) {
        return new Canonical("j8-answer-v1").add(answer).digest();
    }

    public static String stepHash(PlanStep step) {
        Canonical value = new Canonical("j8-plan-step-v1")
            .add(step.stepCode()).add(step.title()).add(step.description())
            .add(step.effect()).add(step.requiresApproval());
        step.requiredContext().stream().sorted().forEach(value::add);
        return value.digest();
    }

    public static String planHash(AssistantPlan plan) {
        Canonical value = new Canonical("j8-plan-v1")
            .add(plan.planId()).add(plan.scopeHash()).add(plan.intent()).add(plan.intentTitle())
            .add(plan.objectiveHash()).add(plan.status()).add(plan.risk()).add(plan.createdAt());
        plan.context().stream().sorted(Comparator.comparing(item -> item.kind().name()))
            .forEach(item -> value.add(item.kind()).add(item.artifactRef())
                .add(item.artifactType()).add(item.schemaVersion())
                .add(item.artifactHash()).add(item.evidence().evidenceId())
                .add(item.evidence().contentHash()));
        plan.questions().stream().sorted(Comparator.comparing(ClarificationQuestion::questionId))
            .forEach(item -> value.add(item.questionId()).add(item.contextKind())
                .add(item.prompt()).add(item.blocksExecution()));
        plan.answers().stream().sorted(Comparator.comparing(AnswerDigest::questionId))
            .forEach(item -> value.add(item.questionId()).add(item.answerHash()));
        plan.steps().stream().forEach(item -> value.add(item.stepHash()));
        return value.digest();
    }

    public static String approvalHash(VerifiedRunApproval approval) {
        return new Canonical("j8-run-approval-v1")
            .add(approval.approvalId()).add(approval.scopeHash()).add(approval.planHash())
            .add(approval.actorId()).add(approval.evidence().evidenceId())
            .add(approval.evidence().contentHash()).add(approval.approvedAt()).digest();
    }

    public static String stepSetHash(List<String> stepCodes) {
        Canonical value = new Canonical("j8-step-set-v1");
        stepCodes.stream().sorted().forEach(value::add);
        return value.digest();
    }

    public static String bindingHash(RunBinding binding) {
        return new Canonical("j8-run-binding-v1")
            .add(binding.scopeHash()).add(binding.intent()).add(binding.planHash())
            .add(binding.approvalHash()).add(binding.stepSetHash()).digest();
    }

    public static String progressEventHash(ProgressEvent event) {
        return new Canonical("j8-progress-event-v1")
            .add(event.sequence()).add(event.stepCode()).add(event.status())
            .add(event.message()).add(event.eventArtifactHash())
            .add(event.evidence().evidenceId()).add(event.evidence().contentHash())
            .add(event.occurredAt()).digest();
    }

    public static String runHash(AssistantRun run) {
        Canonical value = new Canonical("j8-run-v1")
            .add(run.runId()).add(run.binding().bindingHash())
            .add(run.handle().provider()).add(run.handle().externalRunId())
            .add(run.handle().acceptedEvidence().evidenceId())
            .add(run.approval().map(VerifiedRunApproval::approvalHash).orElse(""))
            .add(run.status()).add(run.outcome().map(Enum::name).orElse(""))
            .add(run.resultDigest()).add(run.startedAt()).add(run.updatedAt());
        run.events().stream().forEach(item -> value.add(item.eventHash()));
        appendEvidence(value, run.resultEvidence());
        return value.digest();
    }

    public static String snapshotHash(AssistantSessionSnapshot snapshot) {
        return new Canonical("j8-session-snapshot-v1")
            .add(snapshot.scope().scopeHash()).add(snapshot.sequence()).add(snapshot.intent())
            .add(snapshot.state()).add(snapshot.eventType()).add(snapshot.previousSnapshotHash())
            .add(snapshot.latestPlan().map(AssistantPlan::planHash).orElse(""))
            .add(snapshot.activeRun().map(AssistantRun::runHash).orElse(""))
            .add(snapshot.lastIdempotencyKey()).add(snapshot.lastCommandHash())
            .add(snapshot.createdAt()).digest();
    }

    public static String createCommandHash(CreateSessionCommand command) {
        return new Canonical("j8-create-session-command-v1")
            .add(command.scope().scopeHash()).add(command.intent())
            .add(command.idempotencyKey()).add(command.requestedAt()).digest();
    }

    public static String showPlanCommandHash(ShowPlanCommand command) {
        Canonical value = new Canonical("j8-show-plan-command-v1")
            .add(command.scope().scopeHash()).add(command.planId()).add(command.intent())
            .add(objectiveHash(command.objective())).add(command.idempotencyKey())
            .add(command.requestedAt());
        command.contextClaims().stream().sorted(Comparator.comparing(item -> item.kind().name()))
            .forEach(item -> value.add(item.kind()).add(item.artifactRef())
                .add(item.evidenceReceiptRef()).add(item.schemaVersion()));
        return value.digest();
    }

    public static String answerCommandHash(AnswerClarificationsCommand command) {
        Canonical value = new Canonical("j8-answer-command-v1")
            .add(command.scope().scopeHash()).add(command.planId())
            .add(command.currentPlanHash()).add(command.idempotencyKey())
            .add(command.requestedAt());
        command.answers().stream().sorted(Comparator.comparing(ClarificationAnswer::questionId))
            .forEach(item -> value.add(item.questionId()).add(answerHash(item.answer())));
        command.additionalContextClaims().stream()
            .sorted(Comparator.comparing(item -> item.kind().name()))
            .forEach(item -> value.add(item.kind()).add(item.artifactRef())
                .add(item.evidenceReceiptRef()).add(item.schemaVersion()));
        return value.digest();
    }

    public static String verifiedContextHash(List<VerifiedContext> context) {
        Canonical value = new Canonical("j8-verified-context-v1");
        List.copyOf(context == null ? List.of() : context).stream()
            .sorted(Comparator.comparing(item -> item.kind().name()))
            .forEach(item -> value.add(item.kind()).add(item.artifactRef())
                .add(item.artifactType()).add(item.schemaVersion())
                .add(item.artifactHash()).add(item.evidence().evidenceId())
                .add(item.evidence().scopeHash()).add(item.evidence().kind())
                .add(item.evidence().contentHash()).add(item.evidence().integrity())
                .add(item.evidence().source()).add(item.evidence().subjectId())
                .add(item.evidence().observedAt()));
        return value.digest();
    }

    public static String startCommandHash(StartRunCommand command) {
        return new Canonical("j8-start-run-command-v1")
            .add(command.scope().scopeHash()).add(command.runId()).add(command.planHash())
            .add(command.executionConfirmed())
            .add(command.dangerousApproval().map(DangerousRunApprovalClaim::approvalId).orElse(null))
            .add(command.dangerousApproval().map(DangerousRunApprovalClaim::serverReceiptRef).orElse(""))
            .add(command.idempotencyKey()).add(command.requestedAt()).digest();
    }

    public static String synchronizeCommandHash(SynchronizeRunCommand command) {
        return new Canonical("j8-sync-run-command-v1")
            .add(command.scope().scopeHash()).add(command.runId())
            .add(command.idempotencyKey()).add(command.requestedAt()).digest();
    }

    public static String derivedHash(String domain, List<String> values) {
        Canonical value = new Canonical("j8-derived:" + domain);
        values.forEach(value::add);
        return value.digest();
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
