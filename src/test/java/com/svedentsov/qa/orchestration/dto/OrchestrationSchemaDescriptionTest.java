package com.svedentsov.qa.orchestration.dto;

import com.svedentsov.qa.orchestration.api.UniversalController;
import com.svedentsov.qa.orchestration.runtime.api.AgentRuntimeAsyncDelegationController;
import com.svedentsov.qa.orchestration.runtime.api.AgentRuntimeController;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.junit.jupiter.api.Test;

import java.lang.reflect.RecordComponent;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class OrchestrationSchemaDescriptionTest {

    @Test
    void dtoDescriptionsUseRussianUserFacingTerms() {
        assertThat(schema(UniversalRequest.class).description())
                .isEqualTo("Универсальный объект передачи данных для запросов к ИИ-оркестратору")
                .doesNotContain("DTO", "AI");
        assertThat(schema(MessageDto.class).description())
                .isEqualTo("Объект передачи данных для одного сообщения в истории чата")
                .doesNotContain("DTO");
        assertThat(schema(UniversalSyncResponse.class).description())
                .isEqualTo("Универсальный объект передачи данных для полного непотокового ответа")
                .doesNotContain("DTO");

        assertThat(schema(AgentInvocationDto.class, "id").description())
                .isEqualTo("Локальный идентификатор пользовательского агента на клиенте")
                .doesNotContain("ID", "фронтенде");
        assertThat(schema(AgentInvocationDto.class, "skillIds").description())
                .isEqualTo("Сохраненные идентификаторы навыков, выбранные для этого агента")
                .doesNotContain("ID");
        assertThat(schema(SkillInvocationDto.class, "versionId").description())
                .isEqualTo("Сохраненный идентификатор версии навыка, если он определен сервером")
                .doesNotContain("ID", "бэкендом");
        assertThat(schema(PromptUsageDto.class, "insertMode").description())
                .isEqualTo("Способ применения промпта в черновике чата: вставить, заменить или сразу отправить")
                .doesNotContain("insert", "replace", "send");
    }

    @Test
    void universalControllerTagUsesRussianDescription() {
        Tag tag = UniversalController.class.getAnnotation(Tag.class);

        assertThat(tag.name()).isEqualTo("Универсальный ИИ-оркестратор");
        assertThat(tag.description())
                .isEqualTo("Единый интерфейс для поиска по базе знаний, чата и агентов")
                .doesNotContain("API", "RAG");
    }

    @Test
    void agentRuntimeControllerSummariesUseRussianDescriptions() {
        Operation operation = Arrays.stream(AgentRuntimeAsyncDelegationController.class.getDeclaredMethods())
                .filter(method -> method.getName().equals("listRuntimeProcesses"))
                .findFirst()
                .orElseThrow()
                .getAnnotation(Operation.class);

        assertThat(operation.summary())
                .contains("только для чтения")
                .doesNotContain("read-only");
    }

    private Schema schema(Class<?> type) {
        Schema schema = type.getAnnotation(Schema.class);
        assertThat(schema)
                .as("У класса %s должна быть Schema-аннотация", type.getSimpleName())
                .isNotNull();
        return schema;
    }

    private Schema schema(Class<?> type, String componentName) {
        RecordComponent component = Arrays.stream(type.getRecordComponents())
                .filter(candidate -> candidate.getName().equals(componentName))
                .findFirst()
                .orElseThrow();
        Schema schema = component.getAnnotation(Schema.class);
        if (schema == null) {
            schema = component.getAccessor().getAnnotation(Schema.class);
        }
        if (schema == null) {
            try {
                schema = type.getDeclaredField(componentName).getAnnotation(Schema.class);
            } catch (NoSuchFieldException ignored) {
                // The assertion below reports the missing Schema annotation with the DTO field name.
            }
        }
        assertThat(schema)
                .as("У поля %s.%s должна быть Schema-аннотация", type.getSimpleName(), componentName)
                .isNotNull();
        return schema;
    }
}
