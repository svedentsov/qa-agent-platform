package com.example.ragollama.agent.orchestration.planner;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.orchestration.model.ComputableGraph;
import com.example.ragollama.shared.exception.ProcessingException;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class StaticPipelinePlanner implements Planner {

    private final ObjectProvider<List<AgentPipeline>> pipelinesProvider;

    @Override
    public Mono<ComputableGraph> plan(AgentContext context) {
        return Mono.fromCallable(() -> {
            String pipelineName = (String) context.payload().get("pipelineName");
            if (pipelineName == null) {
                throw new ProcessingException("StaticPipelinePlanner missing 'pipelineName' in context");
            }

            AgentPipeline pipeline = pipelinesProvider.getIfAvailable(List::of).stream()
                    .filter(p -> pipelineName.equals(p.getName()))
                    .findFirst()
                    .orElseThrow(() -> new ProcessingException("Static pipeline not found: " + pipelineName));

            List<ComputableGraph.Node> nodes = new ArrayList<>();
            List<String> lastStageNodeIds = new ArrayList<>();

            List<List<QaAgent>> stages = pipeline.getStages();
            for (int i = 0; i < stages.size(); i++) {
                List<QaAgent> currentStageAgents = stages.get(i);
                List<String> currentStageNodeIds = new ArrayList<>();

                for (int j = 0; j < currentStageAgents.size(); j++) {
                    QaAgent agent = currentStageAgents.get(j);
                    String nodeId = "s" + i + "_a" + j + "_" + agent.getName();
                    currentStageNodeIds.add(nodeId);

                    nodes.add(new ComputableGraph.Node(nodeId, agent.getName(), Map.of(), lastStageNodeIds));
                }
                lastStageNodeIds = currentStageNodeIds;
            }
            return new ComputableGraph(nodes);
        });
    }
}
