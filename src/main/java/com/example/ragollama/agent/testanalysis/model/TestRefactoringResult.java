package com.example.ragollama.agent.testanalysis.model;

import com.example.ragollama.agent.testanalysis.domain.TestSmellRefactorerAgent;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Результат рефакторинга кода автотеста")
@JsonIgnoreProperties(ignoreUnknown = true)
public record TestRefactoringResult(
        @Schema(description = "Список 'запахов', найденных в исходном коде")
        List<String> smellsFound,
        @Schema(description = "Объяснение, почему рефакторинг улучшает код")
        String justification,
        @Schema(description = "Предложенный улучшенный код теста")
        String refactoredCode
) {
}
