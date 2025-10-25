package com.example.ragollama.monitor.dto;

import com.example.ragollama.agent.dynamic.ExecutionState;
import com.example.ragollama.agent.dynamic.PlanStep;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

/**
 * DTO для представления информации об автономно поставленной и выполненной цели.
 *
 * @param executionId ID выполнения.
 * @param goal        Текст цели, извлеченный из первого шага плана.
 * @param status      Текущий статус выполнения.
 * @param createdAt   Время создания.
 * @param updatedAt   Время последнего обновления.
 */
@Schema(description = "Автономно поставленная и выполненная цель")
public record AutonomousGoalDto(
        UUID executionId,
        String goal,
        ExecutionState.Status status,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
    /**
     * Фабричный метод для преобразования сущности ExecutionState в DTO.
     *
     * @param entity Сущность для преобразования.
     * @return Новый экземпляр DTO.
     */
    public static AutonomousGoalDto fromEntity(ExecutionState entity) {
        // Эвристика: извлекаем цель из аргументов первого шага плана
        String goal = Optional.ofNullable(entity.getPlanSteps())
                .filter(steps -> !steps.isEmpty())
                .map(steps -> steps.get(0))
                .map(PlanStep::arguments)
                .map(args -> args.get("goal"))
                .map(Object::toString)
                .orElse("Цель не определена");

        return new AutonomousGoalDto(
                entity.getId(),
                goal,
                entity.getStatus(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }
}
