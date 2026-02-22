package com.example.ragollama.agent.accessibility.domain;

import com.example.ragollama.agent.*;
import com.example.ragollama.agent.accessibility.model.AccessibilityReport;
import com.example.ragollama.shared.exception.PipelineContractException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.UX_UI, tags = {"accessibility", "a11y", "wcag", "audit"})
@RequiredArgsConstructor
public class AccessibilityAuditorAgent implements QaAgent {

    public static final String AGENT_NAME = "accessibility-auditor";
    public static final String HTML_CONTENT_KEY = "htmlContent";
    public static final String ACCESSIBILITY_REPORT_KEY = "accessibilityReport";

    private final AccessibilityScanner scanner;
    private final LlmAccessibilityAnalyzer llmAnalyzer;

    @Override
    public String getName() {
        return AGENT_NAME;
    }

    @Override
    public String getDescription() {
        return "Анализирует HTML-код на предмет нарушений доступности (a11y) и генерирует отчет.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.getPayloadValue(HTML_CONTENT_KEY, String.class)
                .map(s -> !s.isBlank())
                .orElse(false);
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        return Mono.justOrEmpty(context.getPayloadValue(HTML_CONTENT_KEY, String.class))
                .switchIfEmpty(Mono.error(() -> new PipelineContractException(
                        "Нарушение контракта: HTML-контент не предоставлен или пуст для " + getName())))
                .doOnNext(html -> log.info("Запуск аудита доступности для HTML-контента (длина: {} символов)...", html.length()))
                .flatMap(scanner::scan)
                .doOnNext(violations -> log.info("Сканер доступности обнаружил {} нарушений.", violations.size()))
                .flatMap(llmAnalyzer::analyze)
                .map(this::createSuccessResultWithReport);
    }

    private AgentResult createSuccessResultWithReport(AccessibilityReport report) {
        return new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                report.summary(),
                Map.of(ACCESSIBILITY_REPORT_KEY, report)
        );
    }
}
