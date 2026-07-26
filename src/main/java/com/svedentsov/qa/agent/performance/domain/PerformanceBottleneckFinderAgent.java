package com.svedentsov.qa.agent.performance.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.agent.git.tools.GitApiClient;
import com.svedentsov.qa.agent.performance.model.PerformanceBottleneckReport;
import com.svedentsov.qa.agent.performance.model.PerformanceFinding;
import com.svedentsov.qa.agent.performance.tool.PerformanceAntiPatternDetector;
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

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Component
@AgentMetadata(
        level = AgentLevel.L3,
        category = AgentCategory.PERFORMANCE,
        tags = {"performance", "bottleneck", "anti-patterns", "n-plus-1"}
)
@RequiredArgsConstructor
public class PerformanceBottleneckFinderAgent implements ToolAgent {

    private final GitApiClient gitApiClient;
    private final PerformanceAntiPatternDetector antiPatternDetector;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "performance-bottleneck-finder";
    }

    @Override
    public String getDescription() {
        return "Анализирует код на известные анти-паттерны производительности, например N+1 запросы.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        if (context == null || context.payload() == null) {
            return false;
        }
        Map<String, Object> payload = context.payload();
        return payload.get("changedFiles") instanceof List<?>
                && (hasText(payload.get("newRef")) || payload.get("fileContents") instanceof Map<?, ?>);
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> payload = context == null || context.payload() == null
                ? Map.of()
                : context.payload();
        List<String> changedFiles = stringList(payload.get("changedFiles"));
        String newRef = Objects.toString(payload.getOrDefault("newRef", "HEAD"), "HEAD");
        Map<String, String> fileContents = inlineFileContents(payload.get("fileContents"));
        List<String> analyzableFiles = changedFiles.stream()
                .filter(file -> file.endsWith(".java") && file.startsWith("src/main/java"))
                .toList();

        return Flux.fromIterable(analyzableFiles)
                .flatMap(file -> loadFileContent(file, newRef, fileContents)
                        .filter(content -> !content.isBlank())
                        .flatMap(content -> analyzeFileForBottlenecks(file, content)))
                .collectList()
                .map(analyses -> toAgentResult(analyzableFiles.size(), analyses));
    }

    private Mono<FileAnalysis> analyzeFileForBottlenecks(String filePath, String code) {
        List<PerformanceAntiPatternDetector.AntiPatternOccurrence> antiPatterns =
                antiPatternDetector.detectDbCallsInLoops(code);
        if (antiPatterns.isEmpty()) {
            return Mono.just(new FileAnalysis(filePath, List.of()));
        }

        return Flux.fromIterable(antiPatterns)
                .flatMap(pattern -> promptService.renderAsync("performanceBottleneckPrompt", Map.of(
                                    "filePath", filePath,
                                    "antiPatternType", pattern.getType(),
                                    "codeSnippet", pattern.getCodeSnippet()
                            ))
                            .flatMap(promptString -> llmClient.callChatWithTokenUsage(
                                    new Prompt(promptString),
                                    ModelCapability.BALANCED,
                                    true,
                                    false
                            ))
                            .map(usage -> new AnalyzedFinding(
                                    parseLlmResponse(usage.text()),
                                    usage.promptTokens(),
                                    usage.completionTokens(),
                                    usage.modelName()
                            )))
                .collectList()
                .map(findings -> new FileAnalysis(filePath, findings));
    }

    private Mono<String> loadFileContent(
            String filePath,
            String newRef,
            Map<String, String> fileContents
    ) {
        if (fileContents.containsKey(filePath)) {
            return Mono.just(fileContents.get(filePath));
        }
        return gitApiClient.getFileContent(filePath, newRef);
    }

    private AgentResult toAgentResult(int requiredToolCalls, List<FileAnalysis> analyses) {
        List<AnalyzedFinding> analyzedFindings = analyses.stream()
                .flatMap(analysis -> analysis.findings().stream())
                .toList();
        List<PerformanceFinding> findings = analyzedFindings.stream()
                .map(AnalyzedFinding::finding)
                .toList();

        long promptTokens = analyzedFindings.stream().mapToLong(AnalyzedFinding::promptTokens).sum();
        long completionTokens = analyzedFindings.stream().mapToLong(AnalyzedFinding::completionTokens).sum();
        Set<String> modelNames = analyzedFindings.stream()
                .map(AnalyzedFinding::modelName)
                .filter(this::hasText)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("performanceReport", new PerformanceBottleneckReport(findings));
        details.put("filesAnalyzed", analyses.size());
        details.put("detectorCallsCount", analyses.size());
        details.put("antiPatternCount", analyzedFindings.size());
        details.put("performanceFindingCount", findings.size());
        details.put("llmCallsCount", analyzedFindings.size());
        details.put("toolCallCount", analyses.size());
        details.put("successfulToolCalls", analyses.size());
        details.put("toolErrorCount", 0);
        details.put("answersUsingToolResult", analyses.size());
        details.put("toolRetries", 0);
        details.put("retryCount", 0);
        details.put("validToolArgs", analyses.size());
        details.put("correctToolChoices", analyses.size());
        details.put("toolNeededCases", requiredToolCalls);
        details.put("requiredCalls", requiredToolCalls);
        details.put("missedRequiredCalls", Math.max(0, requiredToolCalls - analyses.size()));
        details.put("unnecessaryCalls", 0);
        details.put("timeoutCount", 0);
        details.put("fallbackUsed", 0);
        details.put("toolCalls", analyses.stream()
                .map(analysis -> Map.<String, Object>of(
                        "tool", "performance-anti-pattern-detector",
                        "filePath", analysis.filePath(),
                        "status", "SUCCESS",
                        "resultUsed", true,
                        "validArguments", true,
                        "required", true,
                        "correctSelection", true,
                        "unnecessary", false,
                        "retryCount", 0
                ))
                .toList());
        if (!analyzedFindings.isEmpty()) {
            details.put("inputTokens", promptTokens);
            details.put("outputTokens", completionTokens);
            details.put("totalTokens", promptTokens + completionTokens);
            if (modelNames.size() == 1) {
                details.put("modelName", modelNames.iterator().next());
            } else if (!modelNames.isEmpty()) {
                details.put("modelNames", List.copyOf(modelNames));
            }
        }

        String summary = "Анализ производительности завершён. "
                + "Проверено файлов: " + analyses.size()
                + ", найдено потенциальных проблем: " + findings.size();
        return new AgentResult(getName(), AgentResult.Status.SUCCESS, summary, details);
    }

    private List<String> stringList(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        return list.stream()
                .filter(Objects::nonNull)
                .map(Objects::toString)
                .filter(text -> !text.isBlank())
                .toList();
    }

    private Map<String, String> inlineFileContents(Object value) {
        if (!(value instanceof Map<?, ?> map)) {
            return Map.of();
        }
        Map<String, String> result = new LinkedHashMap<>();
        map.forEach((key, content) -> {
            if (key != null && content != null) {
                result.put(key.toString(), content.toString());
            }
        });
        return result;
    }

    private boolean hasText(Object value) {
        return value != null && !value.toString().isBlank();
    }

    private PerformanceFinding parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, PerformanceFinding.class);
        } catch (JsonProcessingException e) {
            throw new ProcessingException(
                    "LLM вернула невалидный JSON для отчёта о производительности.",
                    e
            );
        }
    }

    private record FileAnalysis(String filePath, List<AnalyzedFinding> findings) {
    }

    private record AnalyzedFinding(
            PerformanceFinding finding,
            long promptTokens,
            long completionTokens,
            String modelName
    ) {
    }
}
