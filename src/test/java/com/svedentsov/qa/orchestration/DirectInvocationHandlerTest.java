package com.svedentsov.qa.orchestration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DirectInvocationHandlerTest {

    @Mock
    private AgentPipelineExecutionService orchestratorService;

    @Mock
    private DialogManager dialogManager;

    @Test
    void directExplainerInvocationAddsRequiredContextKeys() {
        DirectInvocationHandler handler = handler();
        UUID sessionId = UUID.randomUUID();
        UniversalRequest request = request(
                "/explainer Explain HTTP 500 for QA triage",
                sessionId
        );
        when(orchestratorService.runSingleAgent(eq("explainer"), any(AgentContext.class)))
                .thenReturn(Mono.just(AgentResult.success("explainer", Map.of("explanation", "ok"))));
        when(dialogManager.findOrCreateSession(eq(sessionId))).thenReturn(Mono.error(new RuntimeException("skip save")));

        StepVerifier.create(handler.handleStream(request, UUID.randomUUID()))
                .expectNextCount(4)
                .verifyComplete();

        ArgumentCaptor<AgentContext> captor = ArgumentCaptor.forClass(AgentContext.class);
        verify(orchestratorService).runSingleAgent(eq("explainer"), captor.capture());
        Map<String, Object> payload = captor.getValue().payload();
        assertThat(payload)
                .containsEntry("question", "Explain HTTP 500 for QA triage")
                .containsEntry("message", "Explain HTTP 500 for QA triage")
                .containsEntry("userMessage", "Explain HTTP 500 for QA triage");
        assertThat(payload.get("context")).isInstanceOf(Map.class);
    }

    @Test
    void directAccessibilityInvocationExtractsHtmlContent() {
        DirectInvocationHandler handler = handler();
        UUID sessionId = UUID.randomUUID();
        UniversalRequest request = request(
                "/accessibility-auditor analyze html: <button></button><input id=\"email\">. Return issues.",
                sessionId
        );
        when(orchestratorService.runSingleAgent(eq("accessibility-auditor"), any(AgentContext.class)))
                .thenReturn(Mono.just(AgentResult.success("accessibility-auditor", Map.of("summary", "ok"))));
        when(dialogManager.findOrCreateSession(eq(sessionId))).thenReturn(Mono.error(new RuntimeException("skip save")));

        StepVerifier.create(handler.handleStream(request, UUID.randomUUID()))
                .expectNextCount(3)
                .verifyComplete();

        ArgumentCaptor<AgentContext> captor = ArgumentCaptor.forClass(AgentContext.class);
        verify(orchestratorService).runSingleAgent(eq("accessibility-auditor"), captor.capture());
        assertThat(captor.getValue().payload().get("htmlContent"))
                .isEqualTo("<button></button><input id=\"email\">");
    }

    private DirectInvocationHandler handler() {
        return new DirectInvocationHandler(orchestratorService, new ObjectMapper(), dialogManager);
    }

    private UniversalRequest request(String query, UUID sessionId) {
        return new UniversalRequest(
                query,
                sessionId,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                InteractionMode.AGENT
        );
    }
}
