package com.example.ragollama.agent.testanalysis.api.dto;

import com.example.ragollama.agent.AgentContext;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.hibernate.validator.constraints.Length;

import java.util.Map;

@Schema(description = "DTO для запроса на создание комплексного чек-листа")
public record ChecklistBuilderRequest(
        @Schema(description = "Высокоуровневая цель", requiredMode = Schema.RequiredMode.REQUIRED, example = "Создать полный регрессионный чек-лист для следующих изменений")
        @NotBlank @Length(min = 10)
        String goal,

        @Schema(description = "Исходная Git-ссылка", requiredMode = Schema.RequiredMode.REQUIRED, example = "main")
        @NotBlank @Pattern(regexp = "^[\\w\\-./]+$")
        String oldRef,

        @Schema(description = "Конечная Git-ссылка", requiredMode = Schema.RequiredMode.REQUIRED, example = "feature/new-feature")
        @NotBlank @Pattern(regexp = "^[\\w\\-./]+$")
        String newRef
) {
    public AgentContext toAgentContext() {
        return new AgentContext(Map.of(
                "goal", this.goal,
                "oldRef", this.oldRef,
                "newRef", this.newRef
        ));
    }
}
