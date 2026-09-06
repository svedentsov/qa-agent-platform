package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushEvaluatorTestRunPort;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestRuntimeSnapshot;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Public metadata whitelist. Internal execution material/authorization/inputs are deliberately absent. */
public record PushEvaluatorTestRunResponse(
    String schemaVersion,UUID id,UUID projectId,String evaluatorCode,UUID evaluatorVersionId,int evaluatorVersion,
    String definitionDigest,String dependencyFingerprint,UUID datasetId,UUID datasetRevisionId,String datasetPurpose,
    String executionScope,String executionKind,String evidenceRole,PushEvaluatorTestRunPort.SelectionMode selectionMode,
    UUID parentRunId,int attempt,PushEvaluatorTestRunPort.Status status,long revision,Progress progress,List<Item> items,
    Instant createdAt,Instant updatedAt,Instant completedAt
) {
    public static final String SCHEMA_VERSION="push-evaluator-test-run-v1";

    public PushEvaluatorTestRunResponse { items=List.copyOf(items); }

    public record Progress(int total,int queued,int running,int completed,int failed,int cancelled) { }
    public record Item(UUID executionItemId,UUID itemId,UUID rowEvaluationId,int executionOrdinal,int frozenOrdinal,
        long frozenItemRevision,PushEvaluatorTestRunPort.ItemStatus status,long stateRevision,String failureCode,Instant startedAt,Instant completedAt) { }

    static PushEvaluatorTestRunResponse from(PushEvaluatorTestRunPort.Snapshot snapshot) {
        var job=snapshot.job(); var binding=job.material().bindings().getFirst();
        var counts=new java.util.EnumMap<PushEvaluatorTestRunPort.ItemStatus,Integer>(PushEvaluatorTestRunPort.ItemStatus.class);
        snapshot.items().forEach(item->counts.merge(item.status(),1,Integer::sum));
        var progress=new Progress(job.itemCount(),count(counts,"QUEUED"),count(counts,"RUNNING"),count(counts,"COMPLETED"),count(counts,"FAILED"),count(counts,"CANCELLED"));
        return new PushEvaluatorTestRunResponse(SCHEMA_VERSION,job.id(),job.projectId(),binding.evaluatorCode(),binding.evaluatorVersionId(),binding.evaluatorVersion(),
            binding.definitionDigest(),job.dependencyFingerprint(),job.datasetId(),job.datasetRevisionId(),job.datasetPurpose(),job.executionScope(),job.executionKind(),job.evidenceRole(),
            job.selectionMode(),job.parentRunId(),job.attempt(),job.status(),job.revision(),progress,snapshot.items().stream().map(item->new Item(item.executionItemId(),item.itemId(),
                PushEvaluatorTestRuntimeSnapshot.evaluationId(item.executionItemId()),item.executionOrdinal(),item.frozenOrdinal(),item.frozenItemRevision(),item.status(),item.stateRevision(),
                item.failureCode(),item.startedAt(),item.completedAt())).toList(),job.createdAt(),job.updatedAt(),job.completedAt());
    }

    private static int count(java.util.Map<PushEvaluatorTestRunPort.ItemStatus,Integer> counts,String status) {
        return counts.getOrDefault(PushEvaluatorTestRunPort.ItemStatus.valueOf(status),0);
    }
}
