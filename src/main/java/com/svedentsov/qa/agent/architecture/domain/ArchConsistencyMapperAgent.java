package com.svedentsov.qa.agent.architecture.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.agent.architecture.model.ArchValidationReport;
import com.svedentsov.qa.agent.architecture.model.ArchViolation;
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
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.ARCHITECTURE, tags = {"architecture", "consistency", "validation", "compliance"})
@RequiredArgsConstructor
public class ArchConsistencyMapperAgent implements ToolAgent {

    private static final Duration LLM_FALLBACK_TIMEOUT = Duration.ofSeconds(45);

    private final GitApiClient gitApiClient;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "arch-consistency-mapper";
    }

    @Override
    public String getDescription() {
        return "Сравнивает измененный код с эталонной архитектурой и находит отклонения.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("architecturePrinciples") &&
                context.payload().containsKey("changedFiles");
    }

    @Override
    @SuppressWarnings("unchecked")
    public Mono<AgentResult> execute(AgentContext context) {
        String principles = (String) context.payload().get("architecturePrinciples");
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
                        return promptService.renderAsync("archConsistencyMapperPrompt", Map.of(
                                        "architecture_principles", principles,
                                        "changed_code_json", codeJson
                                )).flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true)
                                        .timeout(LLM_FALLBACK_TIMEOUT))
                                .map(tuple -> parseLlmResponseOrFallback(tuple.getT1(), filesContentMap))
                                .onErrorResume(error -> {
                                    log.warn("ArchConsistencyMapperAgent: falling back after LLM call failure: {}", error.getMessage());
                                    return Mono.just(fallbackReport(filesContentMap));
                                })
                                .map(report -> new AgentResult(
                                        getName(),
                                        AgentResult.Status.SUCCESS,
                                        summary(report),
                                        Map.of("archValidationReport", report)
                                ));
                    } catch (JsonProcessingException e) {
                        return Mono.error(new ProcessingException("Ошибка сериализации кода для анализа", e));
                    }
                });
    }

    private String summary(ArchValidationReport report) {
        if (report == null) {
            return "Проверка архитектуры завершена. overallStatus=UNKNOWN; violations=0; firstFilePath=<none>";
        }
        List<ArchViolation> violations = report.violations() == null ? List.of() : report.violations();
        String firstFilePath = violations.isEmpty() || violations.getFirst() == null || violations.getFirst().filePath() == null
                ? "<none>"
                : violations.getFirst().filePath();
        return "Проверка архитектуры завершена. overallStatus=" + report.overallStatus()
                + "; violations=" + violations.size()
                + "; firstFilePath=" + firstFilePath;
    }

    private ArchValidationReport parseLlmResponseOrFallback(String jsonResponse, Map<String, String> filesContentMap) {
        try {
            return parseLlmResponse(jsonResponse);
        } catch (ProcessingException e) {
            log.warn("ArchConsistencyMapperAgent: falling back after invalid LLM JSON: {}", e.getMessage());
            return fallbackReport(filesContentMap);
        }
    }

    private ArchValidationReport fallbackReport(Map<String, String> filesContentMap) {
        List<ArchViolation> reviewRequired = filesContentMap.keySet().stream()
                .sorted()
                .limit(3)
                .map(filePath -> new ArchViolation(
                        filePath,
                        "Unknown",
                        "LLM_JSON_CONTRACT",
                        "Fallback architecture review: provider response was not valid JSON, so no automated violation verdict was asserted.",
                        "",
                        "Run a manual architecture review or retry with a provider response that satisfies the ArchValidationReport JSON contract."
                ))
                .toList();
        return new ArchValidationReport("FALLBACK_REVIEW_REQUIRED", reviewRequired);
    }

    private ArchValidationReport parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, ArchValidationReport.class);
        } catch (JsonProcessingException e) {
            log.error("Не удалось распарсить JSON-ответ от Arch Mapper LLM: {}", jsonResponse, e);
            throw new ProcessingException("Arch Mapper LLM вернул невалидный JSON.", e);
        }
    }
}
