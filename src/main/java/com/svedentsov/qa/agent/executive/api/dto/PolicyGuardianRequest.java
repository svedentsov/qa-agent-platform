package com.svedentsov.qa.agent.executive.api.dto;

import com.svedentsov.qa.agent.AgentContext;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

import java.util.Map;

@Schema(description = "DTO для запроса на запуск губернатора политик и безопасности")
public record PolicyGuardianRequest(
        @Schema(description = "Исходная Git-ссылка", requiredMode = Schema.RequiredMode.REQUIRED, example = "main")
        @NotBlank @Pattern(regexp = "^[\\w\\-./]+$")
        String oldRef,

        @Schema(description = "Конечная Git-ссылка", requiredMode = Schema.RequiredMode.REQUIRED, example = "feature/refactoring")
        @NotBlank @Pattern(regexp = "^[\\w\\-./]+$")
        String newRef,

        @Schema(description = "Описание эталонной архитектуры", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank
        String architecturePrinciples,

        @Schema(description = "Политика конфиденциальности компании", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank
        String privacyPolicy,

        @Schema(description = "Политика лицензирования ПО с открытым исходным кодом", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank
        String licensePolicy
) {
    public AgentContext toAgentContext() {
        return new AgentContext(Map.of(
                "oldRef", this.oldRef,
                "newRef", this.newRef,
                "architecturePrinciples", this.architecturePrinciples,
                "privacyPolicy", this.privacyPolicy,
                "licensePolicy", this.licensePolicy
        ));
    }
}
