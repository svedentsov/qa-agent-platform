package com.example.ragollama.agent.visualization.domain;

import com.example.ragollama.agent.AgentCategory;
import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.ToolAgent;
import com.example.ragollama.agent.Toolbox;
import com.example.ragollama.agent.visualization.model.DiagramOutput;
import com.example.ragollama.agent.visualization.tools.MermaidDiagramBuilder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * L2 Tool Agent для генерации кода диаграмм Mermaid.js.
 */
@Slf4j
@Component
@Toolbox(name = "VisualizationTools", description = "Инструменты для генерации визуализаций.")
@AgentMetadata(level = AgentLevel.L2, category = AgentCategory.ANALYTICS, tags = {"visualization", "mermaid", "diagram"})
@RequiredArgsConstructor
public class MermaidDiagramGeneratorAgent implements ToolAgent {

    public static final String DATA_KEY = "data";
    public static final String DIAGRAM_TYPE_KEY = "diagramType";
    public static final String TITLE_KEY = "title";

    private final MermaidDiagramBuilder diagramBuilder;

    @Override
    public String getName() {
        return "mermaid-diagram-generator";
    }

    @Override
    public String getDescription() {
        return "Генерирует код диаграммы Mermaid.js на основе агрегированных данных.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey(DATA_KEY) || 
               context.payload().containsKey(DIAGRAM_TYPE_KEY);
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> payload = context.payload();
        
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) payload.get(DATA_KEY);
        String diagramType = (String) payload.getOrDefault(DIAGRAM_TYPE_KEY, "flowchart");
        String title = (String) payload.getOrDefault(TITLE_KEY, "Diagram");

        log.info("MermaidDiagramGeneratorAgent: генерация диаграммы типа {}", diagramType);

        return diagramBuilder.build(data, diagramType, title)
                .map(diagram -> {
                    String summary = String.format("Сгенерирована %s диаграмма '%s': %d строк кода",
                            diagramType, title, diagram.getCode().split("\n").length);

                    log.info(summary);

                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            summary,
                            Map.of(
                                    "diagramType", diagramType,
                                    "title", diagram.getTitle(),
                                    "code", diagram.getCode(),
                                    "renderUrl", diagram.getRenderUrl() != null ? diagram.getRenderUrl() : ""
                            )
                    );
                })
                .onErrorResume(error -> {
                    log.error("Ошибка при генерации диаграммы: {}", error.getMessage());
                    return Mono.just(new AgentResult(
                            getName(),
                            AgentResult.Status.FAILURE,
                            "Ошибка при генерации диаграммы: " + error.getMessage(),
                            Map.of("error", error.getMessage())
                    ));
                });
    }
}