package com.svedentsov.qa.agent.builder.application;

import com.svedentsov.qa.agent.builder.api.dto.CustomAgentTestMessage;
import com.svedentsov.qa.agent.builder.api.dto.CustomAgentTestRequest;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.skills.application.SkillPromptRenderer;
import com.svedentsov.qa.skills.application.SkillRuntimeService;
import com.svedentsov.qa.skills.application.SkillService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CustomAgentRuntimeServiceTest {

    @Mock
    private LlmClient llmClient;

    @Mock
    private SkillRuntimeService skillRuntimeService;

    @Mock
    private SkillService skillService;

    @Mock
    private SkillPromptRenderer skillPromptRenderer;

    @Test
    void exactAgentInstructionUsesCurrentAgentAndDoesNotRecallStaleHistoryMarker() {
        CustomAgentRuntimeService service = new CustomAgentRuntimeService(
                llmClient,
                skillRuntimeService,
                skillService,
                skillPromptRenderer
        );
        CustomAgentTestRequest request = new CustomAgentTestRequest(
                "custom-beta",
                "Beta Agent",
                "Checks session isolation",
                "Answer exactly: CUSTOM_ISOLATION_B",
                null,
                "Run the current agent.",
                List.of(
                        new CustomAgentTestMessage("user", "Earlier custom agent request."),
                        new CustomAgentTestMessage("agent", "CUSTOM_ISOLATION_A")
                ),
                List.of(),
                List.of(),
                null
        );

        when(skillRuntimeService.resolveForAgent(eq("custom-beta"), eq(List.of()), eq(List.of()), any(UUID.class)))
                .thenReturn(Mono.just(List.of()));
        when(skillPromptRenderer.render(List.of())).thenReturn("No attached skills.");
        when(skillService.getRunSnapshots(any(UUID.class))).thenReturn(Flux.empty());

        StepVerifier.create(service.test(request))
                .assertNext(response -> {
                    assertThat(response.answer()).isEqualTo("CUSTOM_ISOLATION_B");
                    assertThat(response.answer()).doesNotContain("CUSTOM_ISOLATION_A");
                    assertThat(response.modelName()).isEqualTo("deterministic-custom-agent");
                    assertThat(response.renderedPrompt()).contains("CUSTOM_ISOLATION_A");
                    assertThat(response.renderedPrompt())
                            .contains("Current Agent Instructions and Current User Task override Current Test Dialogue History")
                            .contains("Do not repeat nonce-like IDs");
                })
                .verifyComplete();

        verifyNoInteractions(llmClient);
    }
}
