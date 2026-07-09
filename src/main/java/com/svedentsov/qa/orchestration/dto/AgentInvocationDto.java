package com.svedentsov.qa.orchestration.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Хранит компактный набор данных Agent Invocation DTO, передаваемый внутри контура DTO универсального orchestration API.
 */
@Schema(description = "Агент, выбранный в поле ввода чата. Пользовательские агенты передают инструкции времени выполнения из конструктора.")
public record AgentInvocationDto(
        @Schema(description = "Локальный идентификатор пользовательского агента на клиенте")
        @Size(max = 120)
        String id,

        @Schema(description = "Отображаемое имя агента")
        @Size(max = 120)
        String name,

        @Schema(description = "Описание агента")
        @Size(max = 500)
        String description,

        @Schema(description = "Промпт или инструкции пользовательского агента")
        @Size(max = 20_000)
        String prompt,

        @Schema(description = "Предпочитаемая модель для этого агента")
        @Size(max = 120)
        String modelName,

        @Schema(description = "Навыки, прикрепленные к этому пользовательскому агенту")
        @Valid
        @Size(max = 20)
        List<SkillInvocationDto> skills,

        @Schema(description = "Сохраненные идентификаторы навыков, выбранные для этого агента")
        @Size(max = 20)
        List<@Size(max = 120) String> skillIds,

        @Schema(description = "Признак того, что упоминание пришло из конструктора или локального каталога пользовательских агентов")
        Boolean custom
) {
    public AgentInvocationDto {
        skills = immutableList(skills);
        skillIds = immutableList(skillIds);
    }

    public AgentInvocationDto(
            String id,
            String name,
            String description,
            String prompt,
            String modelName,
            List<SkillInvocationDto> skills,
            Boolean custom
    ) {
        this(id, name, description, prompt, modelName, skills, List.of(), custom);
    }

    public AgentInvocationDto withResolvedSkills(List<SkillInvocationDto> resolvedSkills) {
        return new AgentInvocationDto(id, name, description, prompt, modelName, resolvedSkills, skillIds, custom);
    }

    public boolean isCustomAgent() {
        return Boolean.TRUE.equals(custom) || (prompt != null && !prompt.isBlank());
    }

    private static <T> List<T> immutableList(List<T> values) {
        return values == null ? null : Collections.unmodifiableList(new ArrayList<>(values));
    }
}
