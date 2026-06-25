package com.svedentsov.qa.agent.compliance.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.shared.exception.ProcessingException;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class ComplianceReportGeneratorAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;

    @Override
    public String getName() {
        return "compliance-report-generator";
    }

    @Override
    public String getDescription() {
        return "Агрегирует все собранные доказательства и генерирует финальный отчет для аудита.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("changedFiles");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        log.info("ComplianceReportGeneratorAgent: начало генерации финального аудиторского отчета...");
        try {
            Map<String, Object> contextForPrompt = new HashMap<>(context.payload());
            contextForPrompt.remove("applicationLogs");
            contextForPrompt.remove("jacocoReportContent");

            String evidenceJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(contextForPrompt);

            return promptService.renderAsync("complianceReportGeneratorPrompt", Map.of(
                            "evidence_json", contextForPrompt,
                            "evidence_json_pretty", evidenceJson
                    ))
                    .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED))
                    .map(tuple -> new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            "Отчет о соответствии для аудита успешно сгенерирован.",
                            Map.of("complianceReportMarkdown", tuple.getT1())
                    ));
        } catch (JsonProcessingException e) {
            return Mono.error(new ProcessingException("Ошибка сериализации доказательств для отчета", e));
        }
    }
}
