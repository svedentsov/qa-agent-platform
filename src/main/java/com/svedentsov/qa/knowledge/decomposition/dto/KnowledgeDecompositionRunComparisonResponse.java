package com.svedentsov.qa.knowledge.decomposition.dto;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record KnowledgeDecompositionRunComparisonResponse(
        UUID currentRunId,
        UUID baselineRunId,
        Integer currentFragmentCount,
        Integer baselineFragmentCount,
        Double currentQualityScore,
        Double baselineQualityScore,
        Double qualityDelta,
        Integer addedCount,
        Integer removedCount,
        Integer changedCount,
        Integer unchangedCount,
        List<FragmentChange> added,
        List<FragmentChange> removed,
        List<FragmentChange> changed,
        Map<String, Long> currentCountsByType,
        Map<String, Long> baselineCountsByType
) {
    public record FragmentChange(
            String fragmentId,
            String title,
            String fragmentType,
            String sourcePath,
            String changeReason
    ) {
    }
}
