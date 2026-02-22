package com.example.ragollama.agent.visualization.tools;

import com.example.ragollama.agent.visualization.model.DiagramOutput;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * Построитель диаграмм Mermaid.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MermaidDiagramBuilder {

    /**
     * Строит диаграмму Mermaid.
     */
    public Mono<DiagramOutput> build(Map<String, Object> data, String diagramType, String title) {
        log.debug("Построение {} диаграммы: {}", diagramType, title);

        return Mono.fromCallable(() -> {
            String code = generateCode(data, diagramType, title);
            return DiagramOutput.builder()
                    .title(title)
                    .code(code)
                    .diagramType(diagramType)
                    .format("mermaid")
                    .build();
        });
    }

    private String generateCode(Map<String, Object> data, String diagramType, String title) {
        if (data == null || data.isEmpty()) {
            return generateDemoCode(diagramType, title);
        }

        switch (diagramType.toLowerCase()) {
            case "flowchart":
                return generateFlowchart(data, title);
            case "sequence":
            case "sequencediagram":
                return generateSequenceDiagram(data, title);
            case "class":
            case "classdiagram":
                return generateClassDiagram(data, title);
            case "pie":
                return generatePieChart(data, title);
            case "gantt":
                return generateGantt(data, title);
            default:
                return generateFlowchart(data, title);
        }
    }

    private String generateFlowchart(Map<String, Object> data, String title) {
        StringBuilder sb = new StringBuilder();
        sb.append("flowchart TD\n");
        sb.append("    title[\"").append(title).append("\"]\n");
        
        // Добавляем узлы из данных
        int nodeCount = 0;
        for (Map.Entry<String, Object> entry : data.entrySet()) {
            String key = entry.getKey();
            String nodeId = "n" + nodeCount++;
            sb.append("    ").append(nodeId).append("[\"").append(key).append("\"]\n");
            
            if (entry.getValue() instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> children = (Map<String, Object>) entry.getValue();
                for (Map.Entry<String, Object> child : children.entrySet()) {
                    String childId = "n" + nodeCount++;
                    sb.append("    ").append(childId).append("[\"").append(child.getKey()).append("\"]\n");
                    sb.append("    ").append(nodeId).append(" --> ").append(childId).append("\n");
                }
            }
        }
        
        return sb.toString();
    }

    private String generateSequenceDiagram(Map<String, Object> data, String title) {
        StringBuilder sb = new StringBuilder();
        sb.append("sequenceDiagram\n");
        sb.append("    title ").append(title).append("\n");
        sb.append("    participant A as Agent\n");
        sb.append("    participant S as Service\n");
        sb.append("    participant DB as Database\n");
        sb.append("    A->>S: Request\n");
        sb.append("    S->>DB: Query\n");
        sb.append("    DB-->>S: Response\n");
        sb.append("    S-->>A: Result\n");
        return sb.toString();
    }

    private String generateClassDiagram(Map<String, Object> data, String title) {
        StringBuilder sb = new StringBuilder();
        sb.append("classDiagram\n");
        sb.append("    class Agent {\n");
        sb.append("        +String name\n");
        sb.append("        +execute()\n");
        sb.append("    }\n");
        sb.append("    class ToolAgent {\n");
        sb.append("        +canHandle()\n");
        sb.append("        +execute()\n");
        sb.append("    }\n");
        sb.append("    Agent <|-- ToolAgent\n");
        return sb.toString();
    }

    private String generatePieChart(Map<String, Object> data, String title) {
        StringBuilder sb = new StringBuilder();
        sb.append("pie title ").append(title).append("\n");
        
        if (data != null) {
            for (Map.Entry<String, Object> entry : data.entrySet()) {
                if (entry.getValue() instanceof Number) {
                    sb.append("    \"").append(entry.getKey()).append("\" : ")
                      .append(((Number) entry.getValue()).intValue()).append("\n");
                }
            }
        }
        
        return sb.toString();
    }

    private String generateGantt(Map<String, Object> data, String title) {
        StringBuilder sb = new StringBuilder();
        sb.append("gantt\n");
        sb.append("    title ").append(title).append("\n");
        sb.append("    dateFormat YYYY-MM-DD\n");
        sb.append("    section Planning\n");
        sb.append("    Analysis :a1, 2024-01-01, 7d\n");
        sb.append("    Design :a2, after a1, 5d\n");
        sb.append("    section Development\n");
        sb.append("    Implementation :a3, after a2, 14d\n");
        sb.append("    Testing :a4, after a3, 7d\n");
        return sb.toString();
    }

    private String generateDemoCode(String diagramType, String title) {
        switch (diagramType.toLowerCase()) {
            case "flowchart":
                return "flowchart TD\n" +
                        "    A[Start] --> B{Decision}\n" +
                        "    B -->|Yes| C[Action 1]\n" +
                        "    B -->|No| D[Action 2]\n" +
                        "    C --> E[End]\n" +
                        "    D --> E";
            case "sequence":
                return "sequenceDiagram\n" +
                        "    participant U as User\n" +
                        "    participant A as Agent\n" +
                        "    participant S as Service\n" +
                        "    U->>A: Request\n" +
                        "    A->>S: Process\n" +
                        "    S-->>A: Response\n" +
                        "    A-->>U: Result";
            case "pie":
                return "pie title " + title + "\n" +
                        "    \"Category A\" : 40\n" +
                        "    \"Category B\" : 30\n" +
                        "    \"Category C\" : 20\n" +
                        "    \"Category D\" : 10";
            default:
                return generateDemoCode("flowchart", title);
        }
    }
}