package com.example.ragollama.agent.architecture.api.dto;

import com.example.ragollama.agent.AgentContext;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import org.hibernate.validator.constraints.Length;

import java.util.List;
import java.util.Map;

@Schema(description = "DTO для запроса на проверку архитектурной консистентности")
public record ArchConsistencyRequest(
        @Schema(description = "Описание эталонной архитектуры", requiredMode = Schema.RequiredMode.REQUIRED,
                example = "Мы используем трехслойную архитектуру: Controller -> Service -> Repository. Контроллеры не должны содержать бизнес-логику и не могут вызывать репозитории напрямую.")
        @NotEmpty @Length(min = 50)
        String architecturePrinciples,

        @Schema(description = "Список путей к измененным файлам для анализа", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotEmpty
        List<String> changedFiles
) {
    public AgentContext toAgentContext() {
        return new AgentContext(Map.of(
                "architecturePrinciples", this.architecturePrinciples,
                "changedFiles", this.changedFiles
        ));
    }
}
