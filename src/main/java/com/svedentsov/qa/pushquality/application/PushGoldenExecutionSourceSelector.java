package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import java.time.Instant;
import java.util.Objects;

/** Internal private source selection, not an HTTP projection or a redaction/curation approval. */
public final class PushGoldenExecutionSourceSelector {
    private PushGoldenExecutionSourceSelector() { }

    /** No model output, deterministic verdict, rubric or reference evidence is carried into annotation input. */
    public record PrivateSource(String title, String body, String campaignContext,
                                String insightTitle, String insightDescription, String sourceContentHash) {
        @Override public String toString() { return "PrivateGoldenExecutionSource[REDACTED]"; }
    }

    /** Caller must authorize and retain the exact binding transaction through artifact read and intake write. */
    public static PrivateSource select(PushEvaluatorAttemptExchangeBindingPort.Binding binding,
                                       PushSemanticBatchAccess access, PrivateSemanticBatch batch, Instant now) {
        Objects.requireNonNull(binding); Objects.requireNonNull(access); Objects.requireNonNull(batch); Objects.requireNonNull(now);
        var selected=binding.selection();
        if (binding.visibility()!=PushEvaluatorAttemptExchangeBindingPort.Visibility.AVAILABLE
            || !binding.expiresAt().isAfter(now) || !access.retentionDeadline().isAfter(now)) {
            throw new IllegalStateException("GOLDEN_EXECUTION_SOURCE_UNAVAILABLE");
        }
        if (batch.access()!=access || !selected.projectId().equals(access.projectId())
            || !selected.runId().equals(access.runId()) || !binding.semanticBatchId().equals(access.semanticBatchId())
            || !binding.taskType().equals(access.taskType().name())) {
            throw new IllegalStateException("GOLDEN_EXECUTION_SOURCE_IDENTITY_CONFLICT");
        }
        if (!(batch.taskInput() instanceof ConfigurableEvaluatorTaskInput input)) {
            throw new IllegalStateException("GOLDEN_EXECUTION_SOURCE_UNSUPPORTED");
        }
        var matches=input.items().stream().filter(item -> selected.memberId().equals(item.itemRef())
            && selected.evaluatorCode().equals(item.ruleCode().name())).toList();
        if (matches.size()!=1) throw new IllegalStateException("GOLDEN_EXECUTION_SUBJECT_NOT_FOUND");
        var item=matches.getFirst();
        var content=item.content();
        if (!item.contentHash().equals(content.contentHash())) throw new IllegalStateException("GOLDEN_EXECUTION_SOURCE_IDENTITY_CONFLICT");
        return new PrivateSource(content.title(),content.description(),content.campaignContext(),
            content.insightTitle(),content.insightDescription(),content.contentHash());
    }
}
