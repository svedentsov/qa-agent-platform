package com.svedentsov.qa.shared.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OpenApiRussianLocalizationConfigTest {

    @Test
    void fillsRussianDescriptionsForEnglishOpenApiMetadata() {
        Schema<?> requestSchema = new Schema<>()
                .description("Universal request payload")
                .addProperty("projectId", new StringSchema().description("Project identifier"))
                .addProperty("customField", new StringSchema());
        Operation operation = new Operation()
                .summary("Execute universal request")
                .description("Runs the selected agent")
                .responses(new ApiResponses()
                        .addApiResponse("200", new ApiResponse().description("OK")));
        OpenAPI openApi = new OpenAPI()
                .components(new Components().addSchemas("UniversalRequest", requestSchema))
                .path("/api/universal", new PathItem().post(operation));

        new OpenApiRussianLocalizationConfig().russianOpenApiCustomizer().customise(openApi);

        assertThat(operation.getSummary()).isEqualTo("Создать или запустить операцию ресурса /api/universal");
        assertThat(operation.getDescription()).isEqualTo("Операция POST для ресурса /api/universal.");
        assertThat(operation.getResponses().get("200").getDescription()).isEqualTo("Успешно");
        assertThat(requestSchema.getDescription()).isEqualTo("Схема запроса API «universal request».");
        assertThat(requestSchema.getProperties().get("projectId").getDescription())
                .isEqualTo("Идентификатор проекта, к которому относится запись.");
        assertThat(requestSchema.getProperties().get("customField").getDescription())
                .isEqualTo("Поле «custom field» схемы «universal request».");
    }
}
