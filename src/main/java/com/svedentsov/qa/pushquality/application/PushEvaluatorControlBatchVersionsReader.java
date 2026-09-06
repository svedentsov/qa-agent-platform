package com.svedentsov.qa.pushquality.application;

import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import java.util.LinkedHashMap;
import java.util.Objects;
import static com.svedentsov.qa.pushquality.application.PushSemanticLlmSettingsPort.Match;

/** Observes physical batch pins and runtime receipts, not all pipeline/material dependencies. */
@Component
public final class PushEvaluatorControlBatchVersionsReader {
    private final PushSemanticBatchService batches;
    private final PushEvaluatorBatchRuntimeAttestation runtime;
    public PushEvaluatorControlBatchVersionsReader(PushSemanticBatchService batches, PushEvaluatorBatchRuntimeAttestation runtime) {
        this.batches=Objects.requireNonNull(batches);
        this.runtime=Objects.requireNonNull(runtime);
    }

    /** Caller resolves exact physical/cache lineage and authorizes project before calling. */
    public Mono<Match> read(PushSemanticAttemptSettingsReader.Result execution, PushEvaluatorTestDependencies expected) {
        Objects.requireNonNull(execution); Objects.requireNonNull(expected);
        var physical=execution.physical();
        if (physical==null) return Mono.just(Match.UNKNOWN);
        if (!expected.projectId().equals(physical.projectId())) return Mono.error(new IllegalStateException("CONTROL_BATCH_VERSIONS_SCOPE_MISMATCH"));
        return Mono.defer(()->batches.findBatchAccess(physical.projectId(),physical.semanticBatchId()))
            .flatMap(access->{
                if (!physical.projectId().equals(access.projectId()) || !physical.runId().equals(access.runId())
                    || !physical.semanticBatchId().equals(access.semanticBatchId())) {
                    throw new IllegalStateException("CONTROL_BATCH_VERSIONS_SCOPE_MISMATCH");
                }
                var pins=comparePins(access,expected);
                if (pins==Match.MISMATCH) return Mono.just(Match.MISMATCH);
                return runtime.compare(access,physical.runtimeReceipt(),expected).defaultIfEmpty(Match.UNKNOWN)
                    .map(actual -> actual==Match.MISMATCH ? Match.MISMATCH
                        : pins==Match.UNKNOWN || actual==Match.UNKNOWN ? Match.UNKNOWN : Match.MATCH);
            }).defaultIfEmpty(Match.UNKNOWN);
    }

    private Match comparePins(PushSemanticBatchAccess access, PushEvaluatorTestDependencies expected) {
                var saved=access.versions();
                if (saved==null || expected.capability()==null || expected.runtimeContracts()==null) return Match.UNKNOWN;
                if (!Objects.equals(saved.modelCapabilityProfileVersion(),expected.capability().profileVersion())
                    || !Objects.equals(saved.modelFingerprint(),expected.capability().runtimeFingerprint())) return Match.MISMATCH;
                var observed=new LinkedHashMap<String,String>();
                observed.put("rubricVersion",saved.rubricVersion());
                observed.put("rubricDigest",saved.rubricDigest());
                observed.put("outputContractVersion",saved.outputSchemaVersion());
                observed.put("baseOutputSchemaDigest",saved.outputSchemaDigest());
                observed.put("batchSanitizerVersion",saved.sanitizerVersion());
                Match result=Match.MATCH;
                for(var field:observed.entrySet()) {
                    var wanted=expected.runtimeContracts().get(field.getKey());
                    if (wanted==null || field.getValue()==null) result=Match.UNKNOWN;
                    else if (!wanted.equals(field.getValue())) return Match.MISMATCH;
                }
                return result;
    }
}
