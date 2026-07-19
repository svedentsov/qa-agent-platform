package com.svedentsov.qa.orchestration.runtime.postrun;

import com.svedentsov.qa.orchestration.improvement.contract.ImprovementContractValues;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Хранит компактный набор данных Post Run Evidence Package, передаваемый внутри контура post-run анализа agent runtime.
 */
public record PostRunEvidencePackage(
        UUID trajectoryId,
        UUID sourceTaskId,
        String source,
        String status,
        boolean containsError,
        String finalEvent,
        int eventCount,
        String interactionMode,
        String runtimeModeId,
        String runtimeModeFingerprint,
        List<String> traceEvents,
        List<String> artifactRefs,
        List<PostRunReviewSignal> signals,
        Map<String, Object> summary,
        PostRunEvidenceProvenance provenance
) {
    public PostRunEvidencePackage {
        traceEvents = List.copyOf(traceEvents == null ? List.of() : traceEvents);
        artifactRefs = List.copyOf(artifactRefs == null ? List.of() : artifactRefs);
        signals = List.copyOf(signals == null ? List.of() : signals);
        summary = ImprovementContractValues.immutableMap(summary);
        provenance = provenance == null ? PostRunEvidenceProvenance.INCOMPLETE : provenance;
    }

    public boolean hasSignal(PostRunReviewSignal signal) {
        return signal != null && signals.contains(signal);
    }
}
