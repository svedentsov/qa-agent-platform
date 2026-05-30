package com.svedentsov.qa.agenttesting.api.controller;

import com.svedentsov.qa.agenttesting.application.dto.AiAgentTestingStructureDtos.ExecutionDiagnosticsDto;
import com.svedentsov.qa.agenttesting.application.dto.AiAgentTestingStructureDtos.ExecutionSkillStatusDto;
import com.svedentsov.qa.agenttesting.application.dto.AiAgentTestingStructureDtos.ExecutionStrategyStatusDto;
import com.svedentsov.qa.agenttesting.application.dto.AiAgentTestingStructureDtos.ExecutionToolStatusDto;
import com.svedentsov.qa.agenttesting.application.service.AiAgentTestingStructureService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.time.OffsetDateTime;
import java.util.List;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AiAgentTestingStructureControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private AiAgentTestingStructureService structureService;

    @BeforeEach
    void setUp() {
        webTestClient = WebTestClient
                .bindToController(new AiAgentTestingStructureController(structureService))
                .build();
    }

    @Test
    void returnsExecutionDiagnostics() {
        ExecutionDiagnosticsDto diagnostics = new ExecutionDiagnosticsDto(
                OffsetDateTime.parse("2026-05-30T10:00:00Z"),
                6,
                List.of(
                        new ExecutionStrategyStatusDto("SINGLE", true, "com.svedentsov.qa.agenttesting.agent.execution.SingleAiAgentTestingExecutionStrategy"),
                        new ExecutionStrategyStatusDto("COMBINED", true, "com.svedentsov.qa.agenttesting.agent.execution.CombinedAiAgentTestingExecutionStrategy"),
                        new ExecutionStrategyStatusDto("AUTO", true, "com.svedentsov.qa.agenttesting.agent.execution.AutoAiAgentTestingExecutionStrategy"),
                        new ExecutionStrategyStatusDto("SEQUENTIAL", true, "com.svedentsov.qa.agenttesting.agent.execution.SequentialAiAgentTestingExecutionStrategy"),
                        new ExecutionStrategyStatusDto("ADAPTIVE", true, "com.svedentsov.qa.agenttesting.agent.execution.AdaptiveAiAgentTestingExecutionStrategy"),
                        new ExecutionStrategyStatusDto("BATCH", true, "com.svedentsov.qa.agenttesting.agent.execution.BatchAiAgentTestingExecutionStrategy")
                ),
                2,
                1,
                List.of(
                        new ExecutionSkillStatusDto(
                                "scenario-oracle-validation",
                                "Validate expected behavior against input payload",
                                "QUALITY_GATE",
                                List.of("SCHEMA", "EXPECTED_BEHAVIOR"),
                                List.of("json-shape-inspection"),
                                List.of(),
                                true
                        ),
                        new ExecutionSkillStatusDto(
                                "risk-signal-synthesis",
                                "Synthesize quality risk profile",
                                "QUALITY_GATE",
                                List.of("QUALITY", "RISK"),
                                List.of("policy-constraint"),
                                List.of("policy-constraint"),
                                false
                        )
                ),
                2,
                List.of(
                        new ExecutionToolStatusDto("json-shape-inspection", "Inspect json structure and schema", List.of("SCHEMA")),
                        new ExecutionToolStatusDto("policy-constraint", "Enforce policy constraints", List.of("POLICY"))
                )
        );

        when(structureService.diagnostics()).thenReturn(diagnostics);

        webTestClient.get()
                .uri("/api/v1/ai-agent-testing/execution-diagnostics")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.registeredStrategies").isEqualTo(6)
                .jsonPath("$.registeredSkills").isEqualTo(2)
                .jsonPath("$.executableSkills").isEqualTo(1)
                .jsonPath("$.registeredTools").isEqualTo(2)
                .jsonPath("$.strategies[0].mode").isEqualTo("SINGLE")
                .jsonPath("$.strategies[4].mode").isEqualTo("ADAPTIVE")
                .jsonPath("$.skills[0].name").isEqualTo("scenario-oracle-validation")
                .jsonPath("$.skills[0].executable").isEqualTo(true)
                .jsonPath("$.tools[1].name").isEqualTo("policy-constraint");

        verify(structureService).diagnostics();
    }
}