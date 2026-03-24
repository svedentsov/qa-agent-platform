package com.svedentsov.rag.optimization;

import com.svedentsov.rag.evaluation.RagEvaluationService;
import com.svedentsov.rag.evaluation.model.EvaluationResult;
import com.svedentsov.rag.ingestion.IngestionProperties;
import com.svedentsov.rag.monitoring.domain.FeedbackLogRepository;
import com.svedentsov.rag.monitoring.domain.KnowledgeGapRepository;
import com.svedentsov.rag.monitoring.model.KnowledgeGap;
import com.svedentsov.rag.rag.retrieval.RetrievalProperties;
import lombok.Builder;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

@Service
@RequiredArgsConstructor
public class PerformanceDataAggregatorService {

    private final RagEvaluationService evaluationService;
    private final FeedbackLogRepository feedbackLogRepository;
    private final KnowledgeGapRepository knowledgeGapRepository;
    private final RetrievalProperties retrievalProperties;
    private final IngestionProperties ingestionProperties;

    @Builder
    public record PerformanceSnapshot(
            EvaluationResult evaluationResult,
            List<String> recentNegativeFeedback,
            List<String> recentKnowledgeGaps,
            Map<String, Object> currentConfig
    ) {
    }

    public CompletableFuture<PerformanceSnapshot> aggregatePerformanceData() {
        Mono<EvaluationResult> evalMono = evaluationService.evaluate();

        Mono<List<String>> feedbackMono = feedbackLogRepository.findAll()
                .filter(fb -> !fb.getIsHelpful())
                .map(fb -> fb.getUserComment() != null ? fb.getUserComment() : "Негативная оценка без комментария.")
                .take(20)
                .collectList();

        Mono<List<String>> gapsMono = knowledgeGapRepository.findAll()
                .map(KnowledgeGap::getQueryText)
                .take(20)
                .collectList();

        return Mono.zip(evalMono, feedbackMono, gapsMono)
                .map(tuple -> PerformanceSnapshot.builder()
                        .evaluationResult(tuple.getT1())
                        .recentNegativeFeedback(tuple.getT2())
                        .recentKnowledgeGaps(tuple.getT3())
                        .currentConfig(Map.of(
                                "retrieval", retrievalProperties,
                                "ingestion", ingestionProperties
                        ))
                        .build())
                .toFuture();
    }
}
