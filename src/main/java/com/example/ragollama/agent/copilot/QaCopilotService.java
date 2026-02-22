package com.example.ragollama.agent.copilot;

import com.example.ragollama.agent.AgentCategory;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentOrchestratorService;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.copilot.api.dto.CopilotRequest;
import com.example.ragollama.agent.copilot.api.dto.CopilotResponse;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@AgentMetadata(level = AgentLevel.L4, category = AgentCategory.XAI, tags = {"copilot", "qa", "chat", "assistant"})
@RequiredArgsConstructor
public class QaCopilotService {

    private final CopilotSessionService sessionService;
    private final AgentOrchestratorService orchestratorService;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;

    public Mono<CopilotResponse> processUserMessage(CopilotRequest request) {
        UUID sessionId = sessionService.getOrCreateSessionId(request.sessionId());
        CopilotSession session = sessionService.getSession(sessionId);

        session.addMessage(new CopilotSession.ChatMessage(CopilotSession.Role.USER, request.message()));
        return orchestratorService.invokeWorkflow(request.message(), session.toAgentContext())
                .flatMap(results -> {
                    Mono<String> summaryMono = summarizeResults(request.message(), results);
                    return summaryMono.map(summary -> {
                        session.addMessage(new CopilotSession.ChatMessage(CopilotSession.Role.ASSISTANT, summary));
                        results.forEach(result -> session.updateContext(result.details()));
                        if (!results.isEmpty()) {
                            session.setLastAgentResult(results.getLast().details());
                        }
                        sessionService.updateSession(sessionId, session);
                        return summary;
                    });
                })
                .map(summary -> new CopilotResponse(summary, sessionId));
    }

    private Mono<String> summarizeResults(String userQuery, List<AgentResult> results) {
        if (results.isEmpty()) {
            return Mono.just("Я не смог выполнить эту задачу, так как не нашел подходящих инструментов или план выполнения был пуст.");
        }

        AgentResult lastResult = results.get(results.size() - 1);
        if ("human-in-the-loop-gate-agent".equals(lastResult.agentName())) {
            return Mono.just("Для продолжения выполнения задачи требуется ваше утверждение. " +
                    "ID операции для утверждения: `" + lastResult.details().get("executionId") + "`.\n\n" +
                    "Вы можете утвердить, выполнив запрос: `POST /api/v1/reviews/" + lastResult.details().get("executionId") + "/approve`");
        }

        try {
            String resultsAsJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(results);
            return promptService.renderAsync("copilotResultSummarizerPrompt", Map.of(
                    "userQuery", userQuery,
                    "resultsJson", resultsAsJson
            )).flatMap(promptString -> {
                return llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED);
            }).map(tuple -> tuple.getT1());

        } catch (JsonProcessingException e) {
            log.error("Не удалось сериализовать результаты агентов в JSON", e);
            return Mono.just("Произошла внутренняя ошибка при форматировании ответа.");
        }
    }
}
