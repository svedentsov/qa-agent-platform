package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import java.time.Instant;
import java.util.Objects;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import static com.svedentsov.qa.pushquality.application.PushSemanticLlmSettingsPort.Match;

/** Exact private-input runtime comparison; callers must also attest saved batch version pins. */
@Component
public final class PushEvaluatorBatchRuntimeAttestation {
    private final PushSemanticBatchReadPort batches;
    private final PushSemanticOutputSchemaRegistry schemas;

    public PushEvaluatorBatchRuntimeAttestation(PushSemanticBatchReadPort batches, PushSemanticOutputSchemaRegistry schemas) {
        this.batches=Objects.requireNonNull(batches);
        this.schemas=Objects.requireNonNull(schemas);
    }

    /** Accepts only an already authorized, exact physical (including cache-source) capability. */
    public Mono<Match> compare(PushSemanticBatchAccess access, PushSemanticRuntimeContractReceipt receipt,
                              PushEvaluatorTestDependencies expected) {
        Objects.requireNonNull(access); Objects.requireNonNull(expected);
        return Mono.defer(() -> {
            if (!access.projectId().equals(expected.projectId())) {
                return Mono.error(new IllegalStateException("CONTROL_RUNTIME_SCOPE_MISMATCH"));
            }
            if (receipt==null) return Mono.just(Match.UNKNOWN);
            if (receipt.compare(expected.runtimeContracts(),null)==Match.MISMATCH) return Mono.just(Match.MISMATCH);
            if (!access.retentionDeadline().isAfter(Instant.now())) return Mono.just(Match.UNKNOWN);
            return batches.read(access).map(batch -> {
                if (batch.access()!=access) throw new IllegalStateException("CONTROL_BATCH_IDENTITY_CHANGED");
                if (!(batch.taskInput() instanceof ConfigurableEvaluatorTaskInput input)) return Match.UNKNOWN;
                var configuration=expected.compareRuntimeConfiguration(input.runtimeConfiguration());
                if (configuration!=Match.MATCH) return configuration;
                return receipt.compare(expected.runtimeContracts(),schemas.responseSchema(input).schemaDigest());
            }).defaultIfEmpty(Match.UNKNOWN);
        });
    }
}
