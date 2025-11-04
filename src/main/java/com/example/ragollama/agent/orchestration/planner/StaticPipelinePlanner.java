package com.example.ragollama.agent.orchestration.planner;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.orchestration.model.ComputableGraph;
import com.example.ragollama.shared.exception.ProcessingException;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Планировщик, который преобразует статически определенный {@link AgentPipeline}
 * в универсальный {@link ComputableGraph}.
 * <p>
 * Использует {@link ObjectProvider} для ленивой инициализации,
 * чтобы разорвать циклическую зависимость при старте приложения.
 */
@Component
@RequiredArgsConstructor
public class StaticPipelinePlanner implements Planner {

    private final ObjectProvider<List<AgentPipeline>> pipelinesProvider;
    private Map<String, AgentPipeline> pipelines;

    /**
     * Лениво инициализирует карту конвейеров после полного построения контекста.
     */
    @PostConstruct
    public void init() {
        this.pipelines = pipelinesProvider.getIfAvailable(List::of).stream()
                .collect(Collectors.toUnmodifiableMap(AgentPipeline::getName, Function.identity()));
    }

    /**
     * {@inheritDoc}
     * <p>
     * Ожидает найти в контексте ключ 'pipelineName'.
     */
    @Override
    public Mono<ComputableGraph> plan(AgentContext context) {
        return Mono.fromCallable(() -> {
            String pipelineName = (String) context.payload().get("pipelineName");
            if (pipelineName == null) {
                throw new ProcessingException("StaticPipelinePlanner требует 'pipelineName' в контексте.");
            }
            AgentPipeline pipeline = pipelines.get(pipelineName);
            if (pipeline == null) {
                throw new ProcessingException("Статический конвейер с именем '" + pipelineName + "' не найден.");
            }

            List<ComputableGraph.Node> allNodes = new ArrayList<>();
            List<String> previousStageNodeIds = new ArrayList<>();

            List<List<QaAgent>> stages = pipeline.getStages();
            for (int i = 0; i < stages.size(); i++) {
                List<QaAgent> agentsInStage = stages.get(i);
                List<String> currentNodeIds = new ArrayList<>();

                for (int j = 0; j < agentsInStage.size(); j++) {
                    QaAgent agent = agentsInStage.get(j);
                    String nodeId = String.format("stage%d_agent%d_%s", i, j, agent.getName());
                    currentNodeIds.add(nodeId);

                    ComputableGraph.Node node = new ComputableGraph.Node(nodeId, agent.getName(), Map.of(), previousStageNodeIds);
                    allNodes.add(node);
                }
                previousStageNodeIds = currentNodeIds;
            }
            return new ComputableGraph(allNodes);
        });
    }
}
