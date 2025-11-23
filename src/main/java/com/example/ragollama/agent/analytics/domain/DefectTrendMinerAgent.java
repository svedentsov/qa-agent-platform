package com.example.ragollama.agent.analytics.domain;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.ToolAgent;
import com.example.ragollama.agent.analytics.model.Defect;
import com.example.ragollama.agent.analytics.model.DefectCluster;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.*;
import java.util.stream.Collectors;

/**
 * QA-агент, который анализирует исторические данные о дефектах,
 * кластеризует их по семантической схожести и генерирует отчет о трендах.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DefectTrendMinerAgent implements ToolAgent {

    private final DefectRepository defectRepository;
    private final VectorStore vectorStore;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "defect-trend-miner";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getDescription() {
        return "Кластеризует баг-репорты по семантической схожести и определяет общие темы/первопричины.";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("days");
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Integer days = (Integer) context.payload().get("days");
        Double threshold = (Double) context.payload().get("clusterThreshold");
        List<Document> defects = defectRepository.findRecentDefects(days);

        if (defects.isEmpty()) {
            return Mono.just(new AgentResult(getName(), AgentResult.Status.SUCCESS, "Дефекты за указанный период не найдены.", Map.of()));
        }

        List<DefectCluster> clusters = clusterDefects(defects, threshold);

        return Flux.fromIterable(clusters)
                .flatMap(this::summarizeCluster)
                .collectList()
                .map(summarizedClusters -> new AgentResult(
                        getName(),
                        AgentResult.Status.SUCCESS,
                        "Анализ трендов дефектов завершен. Найдено " + summarizedClusters.size() + " кластеров.",
                        Map.of("defectClusters", summarizedClusters)
                ));
    }

    private List<DefectCluster> clusterDefects(List<Document> defects, double threshold) {
        List<DefectCluster> clusters = new ArrayList<>();
        Set<String> processedDocIds = new HashSet<>();

        for (Document seedDoc : defects) {
            if (processedDocIds.contains(seedDoc.getId())) {
                continue;
            }

            SearchRequest request = SearchRequest.builder()
                    .query(seedDoc.getText())
                    .topK(10)
                    .similarityThreshold(threshold)
                    .build();
            List<Document> neighbors = vectorStore.similaritySearch(request);

            List<Defect> clusterDefects = new ArrayList<>();
            clusterDefects.add(toDefect(seedDoc));
            processedDocIds.add(seedDoc.getId());

            for (Document neighbor : neighbors) {
                if (!processedDocIds.contains(neighbor.getId()) && defects.stream().anyMatch(d -> d.getId().equals(neighbor.getId()))) {
                    clusterDefects.add(toDefect(neighbor));
                    processedDocIds.add(neighbor.getId());
                }
            }

            if (clusterDefects.size() > 1) {
                clusters.add(new DefectCluster(clusterDefects.size(), clusterDefects));
            }
        }
        return clusters;
    }

    private Mono<DefectCluster> summarizeCluster(DefectCluster cluster) {
        String defectsText = cluster.getDefects().stream()
                .map(defect -> String.format("ID: %s\nТекст: %s\n", defect.sourceName(), defect.content()))
                .collect(Collectors.joining("---\n"));

        return promptService.renderAsync("defectTrendAnalyzerPrompt", Map.of("defectsText", defectsText))
                .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true))
                .map(tuple -> {
                    String summaryJson = tuple.getT1();
                    try {
                        String extractedJson = jsonExtractorUtil.extractJsonBlock(summaryJson);
                        Map<String, String> summaryMap = objectMapper.readValue(extractedJson, new TypeReference<>() {
                        });
                        cluster.setSummary(summaryMap.getOrDefault("theme", "Не удалось определить тему"));
                    } catch (Exception e) {
                        log.error("Не удалось распарсить резюме кластера: {}", summaryJson, e);
                        cluster.setSummary("Ошибка анализа");
                    }
                    return cluster;
                });
    }

    private Defect toDefect(Document doc) {
        return new Defect(
                doc.getId(),
                (String) doc.getMetadata().getOrDefault("source", "N/A"),
                doc.getText()
        );
    }
}
