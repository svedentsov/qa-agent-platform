package com.svedentsov.qa.knowledge.decomposition.service;

import com.svedentsov.qa.knowledge.analysis.dto.KnowledgeAnalysisFragmentDto;
import com.svedentsov.qa.knowledge.analysis.dto.KnowledgeAnalysisFragmentRelationDto;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionPreviewResponse;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionRunComparisonResponse;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionRunExportResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class KnowledgeDecompositionRunInsightService {

    private final KnowledgeDecompositionPreviewService previewService;
    private final KnowledgeAnalysisFragmentRelationService relationService;

    public Mono<KnowledgeDecompositionRunExportResponse> exportRun(UUID runId) {
        return previewService.getRunPreview(runId)
                .zipWith(relationService.listRelations(runId).collectList())
                .map(tuple -> {
                    KnowledgeDecompositionPreviewResponse preview = tuple.getT1();
                    List<KnowledgeAnalysisFragmentRelationDto> relations = tuple.getT2();
                    return new KnowledgeDecompositionRunExportResponse(
                            preview.run(),
                            preview.quality(),
                            preview.fragments(),
                            relations,
                            preview.events(),
                            Map.of(
                                    "schema", "knowledge-decomposition-run-export/v1",
                                    "exportedAt", OffsetDateTime.now().toString(),
                                    "fragmentCount", preview.fragments().size(),
                                    "relationCount", relations.size()
                            )
                    );
                });
    }

    public Mono<KnowledgeDecompositionRunComparisonResponse> compareRuns(UUID currentRunId, UUID baselineRunId) {
        return previewService.getRunPreview(currentRunId)
                .zipWith(previewService.getRunPreview(baselineRunId))
                .map(tuple -> compare(tuple.getT1(), tuple.getT2()));
    }

    private KnowledgeDecompositionRunComparisonResponse compare(
            KnowledgeDecompositionPreviewResponse current,
            KnowledgeDecompositionPreviewResponse baseline) {

        Map<String, KnowledgeAnalysisFragmentDto> currentByKey = current.fragments().stream()
                .collect(Collectors.toMap(this::stableKey, Function.identity(), (left, right) -> left, LinkedHashMap::new));
        Map<String, KnowledgeAnalysisFragmentDto> baselineByKey = baseline.fragments().stream()
                .collect(Collectors.toMap(this::stableKey, Function.identity(), (left, right) -> left, LinkedHashMap::new));

        List<KnowledgeDecompositionRunComparisonResponse.FragmentChange> added = new ArrayList<>();
        List<KnowledgeDecompositionRunComparisonResponse.FragmentChange> removed = new ArrayList<>();
        List<KnowledgeDecompositionRunComparisonResponse.FragmentChange> changed = new ArrayList<>();
        int unchanged = 0;

        for (Map.Entry<String, KnowledgeAnalysisFragmentDto> entry : currentByKey.entrySet()) {
            KnowledgeAnalysisFragmentDto currentFragment = entry.getValue();
            KnowledgeAnalysisFragmentDto baselineFragment = baselineByKey.get(entry.getKey());
            if (baselineFragment == null) {
                added.add(change(currentFragment, "Фрагмент появился в текущем запуске."));
                continue;
            }
            if (sameContent(currentFragment, baselineFragment)) {
                unchanged += 1;
            } else {
                changed.add(change(currentFragment, "Изменились contentHash, тип, источник или review status."));
            }
        }

        for (Map.Entry<String, KnowledgeAnalysisFragmentDto> entry : baselineByKey.entrySet()) {
            if (!currentByKey.containsKey(entry.getKey())) {
                removed.add(change(entry.getValue(), "Фрагмент отсутствует в текущем запуске."));
            }
        }

        double currentScore = current.quality().qualityScore();
        double baselineScore = baseline.quality().qualityScore();
        return new KnowledgeDecompositionRunComparisonResponse(
                current.run().id(),
                baseline.run().id(),
                current.fragments().size(),
                baseline.fragments().size(),
                currentScore,
                baselineScore,
                Math.round((currentScore - baselineScore) * 100.0) / 100.0,
                added.size(),
                removed.size(),
                changed.size(),
                unchanged,
                added,
                removed,
                changed,
                countsByType(current.fragments()),
                countsByType(baseline.fragments())
        );
    }

    private String stableKey(KnowledgeAnalysisFragmentDto fragment) {
        if (hasText(fragment.fragmentId())) {
            return "fragment:" + fragment.fragmentId();
        }
        if (hasText(fragment.sourcePath())) {
            return "source:" + fragment.sourcePath();
        }
        return "title:" + nullToBlank(fragment.title()).toLowerCase(java.util.Locale.ROOT);
    }

    private boolean sameContent(KnowledgeAnalysisFragmentDto current, KnowledgeAnalysisFragmentDto baseline) {
        return nullToBlank(current.contentHash()).equals(nullToBlank(baseline.contentHash()))
                && nullToBlank(current.fragmentType()).equals(nullToBlank(baseline.fragmentType()))
                && nullToBlank(current.sourcePath()).equals(nullToBlank(baseline.sourcePath()))
                && nullToBlank(current.reviewStatus()).equals(nullToBlank(baseline.reviewStatus()));
    }

    private KnowledgeDecompositionRunComparisonResponse.FragmentChange change(
            KnowledgeAnalysisFragmentDto fragment,
            String reason) {

        return new KnowledgeDecompositionRunComparisonResponse.FragmentChange(
                fragment.fragmentId(),
                fragment.title(),
                fragment.fragmentType(),
                fragment.sourcePath(),
                reason
        );
    }

    private Map<String, Long> countsByType(List<KnowledgeAnalysisFragmentDto> fragments) {
        return fragments.stream()
                .collect(Collectors.groupingBy(
                        fragment -> hasText(fragment.fragmentType()) ? fragment.fragmentType() : "UNKNOWN",
                        LinkedHashMap::new,
                        Collectors.counting()
                ));
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private String nullToBlank(String value) {
        return value == null ? "" : value;
    }
}
