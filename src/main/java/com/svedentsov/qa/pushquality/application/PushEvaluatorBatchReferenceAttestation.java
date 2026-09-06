package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContractContracts.ReferenceDependency;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContractContracts.ReferenceState;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.EvaluatorReferenceContentState;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.EvaluatorReferenceSource;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import static com.svedentsov.qa.pushquality.application.PushSemanticLlmSettingsPort.Match;

/** Exact retained input comparison. No private data leaves this boundary; not publication authority. */
@Component
public final class PushEvaluatorBatchReferenceAttestation {
    private final PushSemanticBatchReadPort batches;
    public PushEvaluatorBatchReferenceAttestation(PushSemanticBatchReadPort batches) { this.batches=Objects.requireNonNull(batches); }

    /** Caller must first resolve the exact authorized control subject and its opaque batch capability. */
    public Mono<Match> compare(PushSemanticBatchAccess access, String itemRef, String evaluatorCode,
                              List<ReferenceDependency> expected) {
        Objects.requireNonNull(access); Objects.requireNonNull(itemRef); Objects.requireNonNull(evaluatorCode);
        var dependencies=List.copyOf(Objects.requireNonNull(expected));
        return Mono.defer(() -> batches.read(access)).map(batch -> {
            if (batch.access() != access) {
                throw new IllegalStateException("CONTROL_BATCH_IDENTITY_CHANGED");
            }
            if (!(batch.taskInput() instanceof ConfigurableEvaluatorTaskInput input)) return Match.UNKNOWN;
            var items=input.items().stream().filter(item -> itemRef.equals(item.itemRef())
                && evaluatorCode.equals(item.ruleCode().name())).toList();
            if (items.size()!=1) return Match.UNKNOWN;
            var actual=items.getFirst().referenceMaterials();
            if (actual.size()!=dependencies.size()) return Match.MISMATCH;
            var types=new HashSet<>();
            Match outcome=Match.MATCH;
            for (var dependency:dependencies) {
                if (!types.add(dependency.type())) throw new IllegalArgumentException("Ambiguous expected reference type");
                var candidates=actual.stream().filter(reference -> reference.type()==dependency.type()).toList();
                if (candidates.size()!=1) return Match.MISMATCH;
                var reference=candidates.getFirst();
                if (dependency.state()!=ReferenceState.AVAILABLE || dependency.versionId()==null
                    || dependency.contentDigest()==null || dependency.sourceEntryCount()==null || dependency.selectedEntryCount()==null) {
                    outcome=Match.UNKNOWN; continue;
                }
                if (reference.source()!=EvaluatorReferenceSource.PROJECT
                    || !dependency.versionId().toString().equals(reference.versionRef())
                    || !dependency.contentDigest().equals(reference.referenceDigest())) return Match.MISMATCH;
                if (reference.contentState()!=EvaluatorReferenceContentState.AVAILABLE || reference.truncated()) {
                    outcome=Match.UNKNOWN; continue;
                }
                var entryIds=reference.entries().stream().map(entry -> entry.entryId()).toList();
                if (reference.sourceEntryCount()!=dependency.sourceEntryCount()
                    || entryIds.size()!=dependency.selectedEntryCount()
                    || reference.matchedEntryCount()!=entryIds.size()
                    || new HashSet<>(entryIds).size()!=entryIds.size()) return Match.MISMATCH;
                if (dependency.selectedEntryIds().isEmpty()) {
                    if (entryIds.size()!=reference.sourceEntryCount()) return Match.MISMATCH;
                } else if (!new HashSet<>(dependency.selectedEntryIds()).equals(new HashSet<>(entryIds))) return Match.MISMATCH;
            }
            return outcome;
        }).defaultIfEmpty(Match.UNKNOWN);
    }
}
