package com.svedentsov.qa.knowledge.agent.skills;

import freemarker.template.Configuration;
import freemarker.template.Template;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class KnowledgeRequirementExtractionPromptTest {

    @Test
    void rendersDecompositionCategoriesWithNestedTemplates() throws Exception {
        ClassPathResource resource = new ClassPathResource(
                "prompts/knowledge-requirement-extraction-prompt.ftl");
        String source = new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        Template template = new Template(
                "knowledge-requirement-extraction-prompt",
                new StringReader(source),
                new Configuration(Configuration.VERSION_2_3_32));

        Map<String, Object> model = Map.of(
                "granularity", "HYBRID",
                "enabledAgents", List.of("apiContractSpecialist"),
                "fragmentTypes", List.of("API_CONTRACT"),
                "decompositionCategories", List.of(Map.of(
                        "key", "API_CONTRACT",
                        "name", "API-контракт",
                        "description", "Контракт REST-эндпоинта",
                        "defaultFragmentType", "API_CONTRACT",
                        "defaultRequirementType", "FUNCTIONAL",
                        "defaultPriority", "HIGH",
                        "formationRules", "Держать метод, путь, запрос и ответ в одном фрагменте.",
                        "outputTemplate", Map.of(
                                "method", "",
                                "path", "",
                                "request", Map.of(),
                                "response", Map.of()),
                        "validationRules", Map.of(
                                "requiredAny", List.of("method", "path", "request", "response"))
                )),
                "agentInstructions", List.of("Извлекать API-контракты."),
                "documentTitle", "API платежей",
                "chunkIndex", 1,
                "chunkTotal", 1,
                "documentContent", "POST /api/payments создает платеж."
        );

        StringWriter writer = new StringWriter();
        template.process(model, writer);

        String rendered = writer.toString();
        assertThat(rendered).contains("outputTemplateKeys:");
        assertThat(rendered).contains("method");
        assertThat(rendered).contains("validationRequiredAny:");
        assertThat(rendered).contains("request");
    }
}
