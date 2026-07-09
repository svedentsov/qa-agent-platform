package com.svedentsov.qa.agent.compliance.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.agent.compliance.model.GeoLegalReport;
import com.svedentsov.qa.agent.git.tools.GitApiClient;
import com.svedentsov.qa.shared.exception.ProcessingException;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class GeoLegalNavigatorAgent implements ToolAgent {

    private static final Duration LLM_FALLBACK_TIMEOUT = Duration.ofSeconds(45);

    private final GitApiClient gitApiClient;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "geo-legal-navigator";
    }

    @Override
    public String getDescription() {
        return "Проверяет код на соответствие гео-специфичным юридическим нормам (GDPR, CCPA).";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("jurisdiction") &&
                context.payload().containsKey("changedFiles");
    }

    @Override
    @SuppressWarnings("unchecked")
    public Mono<AgentResult> execute(AgentContext context) {
        String jurisdiction = (String) context.payload().get("jurisdiction");
        List<String> changedFiles = (List<String>) context.payload().get("changedFiles");
        String ref = (String) context.payload().getOrDefault("newRef", "main");

        return Flux.fromIterable(changedFiles)
                .filter(file -> file.endsWith(".java"))
                .flatMap(file -> gitApiClient.getFileContent(file, ref)
                        .map(content -> Map.entry(file, content))
                )
                .collectMap(Map.Entry::getKey, Map.Entry::getValue)
                .flatMap(filesContentMap -> {
                    if (filesContentMap.isEmpty()) {
                        return Mono.just(new AgentResult(getName(), AgentResult.Status.SUCCESS, "Не найдено Java-файлов для анализа.", Map.of()));
                    }
                    try {
                        String codeJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(filesContentMap);
                        return promptService.renderAsync("geoLegalNavigatorPrompt", Map.of(
                                        "jurisdiction", jurisdiction,
                                        "changed_code_json", codeJson
                                )).flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true)
                                        .timeout(LLM_FALLBACK_TIMEOUT))
                                .map(tuple -> parseLlmResponseOrFallback(tuple.getT1(), jurisdiction, filesContentMap))
                                .onErrorResume(error -> {
                                    log.warn("GeoLegalNavigatorAgent: falling back after LLM call failure: {}", error.getMessage());
                                    return Mono.just(fallbackReport(jurisdiction, filesContentMap));
                                })
                                .map(report -> new AgentResult(
                                        getName(),
                                        AgentResult.Status.SUCCESS,
                                        summary(report),
                                        Map.of("geoLegalReport", report)
                                ));
                    } catch (JsonProcessingException e) {
                        return Mono.error(new ProcessingException("Ошибка сериализации кода для Geo-Legal анализа", e));
                    }
                });
    }

    private GeoLegalReport parseLlmResponseOrFallback(
            String jsonResponse,
            String jurisdiction,
            Map<String, String> filesContentMap
    ) {
        try {
            return parseLlmResponse(jsonResponse);
        } catch (ProcessingException e) {
            log.warn("GeoLegalNavigatorAgent: falling back after invalid LLM JSON: {}", e.getMessage());
            return fallbackReport(jurisdiction, filesContentMap);
        }
    }

    private GeoLegalReport fallbackReport(String jurisdiction, Map<String, String> filesContentMap) {
        String summary = "Fallback geo-legal review for " + jurisdiction +
                ": provider response was not valid JSON; " + filesContentMap.size() +
                " Java file(s) require manual legal review.";
        return new GeoLegalReport(jurisdiction, "FALLBACK_REVIEW_REQUIRED", summary, List.of());
    }

    private String summary(GeoLegalReport report) {
        if (report == null) {
            return "Geo-legal review completed. findings=0";
        }
        int findings = report.violations() == null ? 0 : report.violations().size();
        return "Geo-legal review completed. jurisdiction=%s; overallStatus=%s; findings=%d; summary=%s"
                .formatted(report.jurisdiction(), report.overallStatus(), findings, report.summary());
    }

    private GeoLegalReport parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, GeoLegalReport.class);
        } catch (JsonProcessingException e) {
            log.error("Не удалось распарсить JSON-ответ от Geo-Legal Navigator LLM: {}", jsonResponse, e);
            throw new ProcessingException("Geo-Legal Navigator LLM вернул невалидный JSON.", e);
        }
    }
}
