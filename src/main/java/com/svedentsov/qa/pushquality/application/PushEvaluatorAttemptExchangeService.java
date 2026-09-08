package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluatorAttemptExchangeBindingPort.Binding;
import com.svedentsov.qa.pushquality.application.PushEvaluatorAttemptExchangeBindingPort.Selection;
import com.svedentsov.qa.pushquality.application.PushEvaluatorAttemptExchangeBindingPort.Visibility;
import com.svedentsov.qa.pushquality.application.PushEvaluatorAttemptExchangeView.*;
import com.svedentsov.qa.pushquality.application.PushSemanticLlmExchangePort.Exchange;
import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorAttemptResultContracts.ExecutionAttemptResult;
import org.springframework.stereotype.Service;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

import static com.svedentsov.qa.pushquality.application.port.identity.PushCapabilityCodes.LLM_TRACE_READ;
import static com.svedentsov.qa.pushquality.application.port.identity.PushCapabilityCodes.PROFILE_READ;

/**
 * Read-only, exact-member trace boundary shared by profile and standalone diagnostic history.
 */
@Service
public final class PushEvaluatorAttemptExchangeService {
    private final PushProjectScopeAuthorizer projects;
    private final PushPermissionPort permissions;
    private final PushEvaluatorExecutionHistoryService profiles;
    private final PushEvaluatorTestResultService diagnostics;
    private final PushEvaluatorAttemptExchangeBindingPort bindings;
    private final PushSemanticLlmExchangePort exchanges;
    private final TransactionalOperator transactions;

    public PushEvaluatorAttemptExchangeService(PushProjectScopeAuthorizer projects, PushPermissionPort permissions,
                                               PushEvaluatorExecutionHistoryService profiles, PushEvaluatorTestResultService diagnostics,
                                               PushEvaluatorAttemptExchangeBindingPort bindings, PushSemanticLlmExchangePort exchanges,
                                               ReactiveTransactionManager transactionManager) {
        this.projects = Objects.requireNonNull(projects);
        this.permissions = Objects.requireNonNull(permissions);
        this.profiles = Objects.requireNonNull(profiles);
        this.diagnostics = Objects.requireNonNull(diagnostics);
        this.bindings = Objects.requireNonNull(bindings);
        this.exchanges = Objects.requireNonNull(exchanges);
        this.transactions = TransactionalOperator.create(Objects.requireNonNull(transactionManager));
    }

    public Mono<PushEvaluatorAttemptExchangeView> profile(UUID projectId, String code, UUID runId,
                                                          UUID attemptId, String memberId) {
        return read(Source.PROFILE, projectId, code, null, runId, attemptId, memberId,
            () -> profiles.attemptResult(projectId, code, runId, attemptId, memberId));
    }

    public Mono<PushEvaluatorAttemptExchangeView> diagnostic(UUID projectId, String code, UUID versionId,
                                                             UUID runId, UUID attemptId, String memberId) {
        Objects.requireNonNull(versionId, "versionId");
        return read(Source.EVALUATOR_TEST, projectId, code, versionId, runId, attemptId, memberId,
            () -> diagnostics.readAttemptResult(projectId, code, versionId, runId, attemptId, memberId));
    }

    private Mono<PushEvaluatorAttemptExchangeView> read(Source source, UUID projectId, String code, UUID versionId,
                                                        UUID runId, UUID attemptId, String memberId, Supplier<Mono<ExecutionAttemptResult>> selectedResult) {
        return Mono.defer(() -> projects.requireProjectAccess(projectId))
            .then(Mono.defer(() -> permissions.require(PROFILE_READ)))
            .then(Mono.defer(() -> permissions.require(LLM_TRACE_READ)))
            .then(Mono.defer(selectedResult))
            .switchIfEmpty(Mono.error(notFound()))
            .map(result -> {
                var subject = result.subject();
                if (!projectId.equals(result.projectId()) || !code.equals(result.evaluatorCode())
                    || !runId.equals(result.runId()) || !attemptId.equals(result.attemptId())
                    || !memberId.equals(subject.itemRef()) || !code.equals(subject.evaluatorCode())
                    || !result.evaluatorVersionId().equals(subject.evaluatorVersionId())
                    || versionId != null && !versionId.equals(result.evaluatorVersionId())) throw notFound();
                return new Selection(projectId, code, result.evaluatorVersionId(), runId, attemptId, memberId,
                    subject.rowEvaluationId(), subject.rowId(), subject.rowNumber());
            })
            .flatMap(selection -> binding(selection).flatMap(binding -> {
                if (binding.visibility() != Visibility.AVAILABLE) return Mono.just(hidden(source, binding));
                return exchanges.find(projectId, runId, binding.semanticBatchId(), binding.physicalExchangeId())
                    .flatMap(exchange -> {
                        requireExchange(binding, exchange);
                        // Recheck the database clock after payload I/O; no source text escapes on expiry.
                        return bindings.findCost(selection).defaultIfEmpty(Cost.unavailable()).flatMap(cost -> binding(selection).map(current -> {
                            if (!binding.sameIdentity(current)) throw invalidBinding();
                            return current.visibility() == Visibility.AVAILABLE
                                ? saved(source, current, exchange, cost) : hidden(source, current);
                        }));
                    }).switchIfEmpty(Mono.fromSupplier(() -> missing(source, binding)));
            }))
            .onErrorMap(IllegalArgumentException.class, ignored -> invalidBinding())
            // In diagnostics this also extends the existing manifest SHARE lock across the entire trace read.
            .as(transactions::transactional);
    }

    private Mono<Binding> binding(Selection selection) {
        return Mono.defer(() -> bindings.find(selection))
            .filter(value -> selection.equals(value.selection())
                && selection.attemptId().equals(value.physicalExchangeId()))
            .switchIfEmpty(Mono.error(notFound()));
    }

    private static void requireExchange(Binding binding, Exchange exchange) {
        var selection = binding.selection();
        if (!selection.projectId().equals(exchange.projectId()) || !selection.runId().equals(exchange.runId())
            || !binding.semanticBatchId().equals(exchange.semanticBatchId())
            || !binding.physicalExchangeId().equals(exchange.attemptId()) || !binding.taskType().equals(exchange.taskType())
            || (exchange.inputTokens() == null) != (exchange.outputTokens() == null)) throw invalidBinding();
    }

    private static PushEvaluatorAttemptExchangeView saved(Source source, Binding binding, Exchange exchange, Cost cost) {
        return view(source, binding, new Part(State.SAVED, exchange.requestText(), null),
            exchange.responseText() == null
                ? new Part(State.UNAVAILABLE, null, exchange.unavailableReason())
                : new Part(State.SAVED, exchange.responseText(), null),
            new Metadata(exchange.providerName(), exchange.modelName(), exchange.promptVersion(),
                exchange.inferenceManifest(), exchange.transportSnapshot()),
            new Usage(UsageScope.PHYSICAL_EXCHANGE, exchange.tokenUsageConfirmed(), exchange.inputTokens(), exchange.outputTokens(),
                exchange.inputProcessingNanos(), exchange.outputProcessingNanos(),
                exchange.providerTotalDurationNanos(), exchange.providerLoadDurationNanos(), cost));
    }

    private static PushEvaluatorAttemptExchangeView missing(Source source, Binding binding) {
        boolean pending = "QUEUED".equals(binding.attemptStatus()) || "RUNNING".equals(binding.attemptStatus());
        var part = new Part(pending ? State.PENDING : State.UNAVAILABLE, null,
            pending ? "TRACE_NOT_YET_PERSISTED" : "TRACE_NOT_PERSISTED");
        return view(source, binding, part, part, null, null);
    }

    private static PushEvaluatorAttemptExchangeView hidden(Source source, Binding binding) {
        var part = switch (binding.visibility()) {
            case EXPIRED -> new Part(State.EXPIRED, null, "TRACE_RETENTION_EXPIRED");
            case DELETED -> new Part(State.DELETED, null, "TRACE_SOURCE_DELETED");
            default -> new Part(State.UNAVAILABLE, null, "TRACE_SOURCE_UNAVAILABLE");
        };
        return view(source, binding, part, part, null, null);
    }

    private static PushEvaluatorAttemptExchangeView view(Source source, Binding binding, Part request, Part response,
                                                         Metadata metadata, Usage usage) {
        return new PushEvaluatorAttemptExchangeView(PushEvaluatorAttemptExchangeView.VERSION, source, binding.selection(),
            binding.physicalExchangeId(), binding.taskType(), binding.attemptStatus(), binding.startedAt(), binding.completedAt(),
            binding.subjectCount(), binding.expiresAt(), request, response, metadata, usage);
    }

    private static PushQualityFailure notFound() {
        return new PushQualityFailure(PushQualityFailure.FailureKind.NOT_FOUND, "EVALUATOR_ATTEMPT_EXCHANGE_NOT_FOUND");
    }

    private static PushQualityFailure invalidBinding() {
        return new PushQualityFailure(PushQualityFailure.FailureKind.CONFLICT, "EVALUATOR_ATTEMPT_EXCHANGE_IDENTITY_CONFLICT");
    }
}
