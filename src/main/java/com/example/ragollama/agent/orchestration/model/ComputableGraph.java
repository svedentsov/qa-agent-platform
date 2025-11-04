package com.example.ragollama.agent.orchestration.model;

import io.swagger.v3.oas.annotations.media.Schema;

import java.io.Serializable;
import java.util.List;
import java.util.Map;

/**
 * Универсальное, неизменяемое представление вычислительного графа (DAG).
 * <p>
 * Является канонической структурой данных для описания любого рабочего процесса,
 * от простого линейного плана до сложного графа с параллельным выполнением.
 *
 * @param nodes Список узлов, составляющих граф. Порядок не имеет значения,
 *              так как зависимости определяются внутри каждого узла.
 */
@Schema(description = "Универсальное представление вычислительного графа (DAG)")
public record ComputableGraph(
        List<Node> nodes
) implements Serializable {

    /**
     * DTO для представления одного узла в графе рабочего процесса (Workflow DAG).
     *
     * @param id           Уникальный идентификатор узла в рамках одного плана.
     * @param agentName    Имя агента-инструмента для выполнения.
     * @param arguments    Аргументы для этого агента.
     * @param dependencies Список ID узлов, которые должны успешно завершиться
     *                     перед запуском этого узла.
     */
    @Schema(description = "Один узел в графе рабочего процесса (DAG)")
    public record Node(
            String id,
            String agentName,
            Map<String, Object> arguments,
            List<String> dependencies
    ) implements Serializable {
    }
}
