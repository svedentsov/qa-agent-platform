package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .EmbeddedContent;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .EmbeddingInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .RuntimeProfile;
import reactor.core.publisher.Mono;

import java.util.List;

/**
 * Private, bounded embedding boundary for semantic duplicate analysis.
 *
 * <p>Inputs never contain recipient identity and implementations must not log
 * or persist source text.</p>
 */
public interface PushSemanticEmbeddingPort {

    /**
     * Verifies the actual local embedding runtime before a run writes any
     * vectors. Implementations that do not use an external runtime may keep
     * the default no-op.
     */
    default Mono<Void> verifyRuntime(RuntimeProfile profile) {
        return Mono.empty();
    }

    List<EmbeddedContent> embed(
            RuntimeProfile profile,
            List<EmbeddingInput> inputs
    );
}
