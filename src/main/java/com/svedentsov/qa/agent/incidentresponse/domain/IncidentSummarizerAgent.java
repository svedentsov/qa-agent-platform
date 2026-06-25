package com.svedentsov.qa.agent.incidentresponse.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.agent.incidentresponse.model.IncidentReport;
import com.svedentsov.qa.shared.exception.ProcessingException;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class IncidentSummarizerAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "incident-summarizer";
    }

    @Override
    public String getDescription() {
        return "Анализирует данные об инциденте и формирует сводный отчет с гипотезой о причине.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("alertName") && context.payload().containsKey("changedFiles");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        try {
            String contextJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(context.payload());
            Map<String, Object> promptModel = new HashMap<>(context.payload());
            promptModel.put("incident_context_json", contextJson);
            promptModel.putIfAbsent("details", promptModel.getOrDefault("severity", "No details provided"));
            promptModel.putIfAbsent("applicationLogs", stringifyLogs(promptModel.get("logs")));

            return promptService.renderAsync("incidentSummarizerPrompt", promptModel)
                    .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true))
                    .map(tuple -> parseLlmResponse(tuple.getT1()))
                    .map(report -> new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            report.summary(),
                            Map.of("incidentReport", report)
                    ));

        } catch (JsonProcessingException e) {
            return Mono.error(new ProcessingException("Ошибка сериализации контекста инцидента", e));
        }
    }

    private String stringifyLogs(Object logs) {
        if (logs instanceof Collection<?> collection) {
            return collection.stream()
                    .map(String::valueOf)
                    .reduce((left, right) -> left + "\n" + right)
                    .orElse("");
        }
        return logs == null ? "" : logs.toString();
    }

    private IncidentReport parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, IncidentReport.class);
        } catch (JsonProcessingException e) {
            throw new ProcessingException("Incident Summarizer LLM вернул невалидный JSON.", e);
        }
    }
}
