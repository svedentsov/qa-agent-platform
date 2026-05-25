package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentOpsJsonSchemaValidationServiceTest {

    private final AgentOpsJsonSchemaValidationService service = new AgentOpsJsonSchemaValidationService(new ObjectMapper());

    @Test
    void shouldPassStructuredResponseAgainstInlineSchema() {
        AgentResult result = new AgentResult(
                "agent",
                AgentResult.Status.SUCCESS,
                "ok",
                Map.of("response", """
                        {"answer":"ok","confidence":0.91,"items":[{"id":"A-1"}]}
                        """)
        );
        AgentOpsScenarioSchemaResolver.SchemaResolution schema = new AgentOpsScenarioSchemaResolver.SchemaResolution(
                true,
                true,
                "contract_schema",
                null,
                Map.of(
                        "type", "object",
                        "required", List.of("answer", "confidence", "items"),
                        "properties", Map.of(
                                "answer", Map.of("type", "string", "minLength", 1),
                                "confidence", Map.of("type", "number", "minimum", 0, "maximum", 1),
                                "items", Map.of(
                                        "type", "array",
                                        "minItems", 1,
                                        "items", Map.of(
                                                "type", "object",
                                                "required", List.of("id"),
                                                "properties", Map.of("id", Map.of("type", "string"))
                                        )
                                )
                        )
                ),
                null
        );

        AgentOpsJsonSchemaValidationService.ValidationResult validation = service.validate(result, schema);

        assertEquals("PASSED", validation.status());
        assertTrue(validation.violations().isEmpty());
    }

    @Test
    void shouldReportMissingRequiredField() {
        AgentResult result = new AgentResult(
                "agent",
                AgentResult.Status.SUCCESS,
                "ok",
                Map.of("response", "{\"answer\":\"ok\"}")
        );
        AgentOpsScenarioSchemaResolver.SchemaResolution schema = new AgentOpsScenarioSchemaResolver.SchemaResolution(
                true,
                true,
                "contract_schema",
                null,
                Map.of(
                        "type", "object",
                        "required", List.of("answer", "status"),
                        "properties", Map.of("status", Map.of("type", "string"))
                ),
                null
        );

        AgentOpsJsonSchemaValidationService.ValidationResult validation = service.validate(result, schema);

        assertEquals("FAILED", validation.status());
        assertEquals("$.status", validation.violations().get(0).path());
        assertEquals("required", validation.violations().get(0).code());
    }

    @Test
    void shouldWarnWhenSchemaContentIsUnavailableButJsonIsValid() {
        AgentResult result = new AgentResult(
                "agent",
                AgentResult.Status.SUCCESS,
                "ok",
                Map.of("response", "{\"answer\":\"ok\"}")
        );
        AgentOpsScenarioSchemaResolver.SchemaResolution schema = new AgentOpsScenarioSchemaResolver.SchemaResolution(
                true,
                false,
                "named_schema",
                null,
                Map.of(),
                "Содержимое JSON-схемы недоступно."
        );

        AgentOpsJsonSchemaValidationService.ValidationResult validation = service.validate(result, schema);

        assertEquals("WARNING", validation.status());
        assertEquals("schema_unresolved", validation.violations().get(0).code());
    }
}
