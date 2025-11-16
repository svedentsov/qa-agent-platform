package com.example.ragollama.agent.accessibility.domain;

import com.example.ragollama.agent.*;
import com.example.ragollama.agent.accessibility.model.AccessibilityReport;
import com.example.ragollama.shared.exception.PipelineContractException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * AI-агент (L3), который проводит аудит доступности (a11y) веб-страницы.
 * <p>
 * Эталонная реализация агента, следующего принципам Clean Architecture
 * и полностью адаптированного под реактивный стек. Он определяет высокоуровневый
 * бизнес-процесс, делегируя конкретные шаги специализированным компонентам:
 * <ol>
 *     <li>Детерминированный поиск нарушений через реализацию интерфейса {@link AccessibilityScanner}.</li>
 *     <li>Интеллектуальный анализ и обогащение найденных нарушений с помощью
 *     {@link LlmAccessibilityAnalyzer}.</li>
 * </ol>
 */
@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3)
@RequiredArgsConstructor
public class AccessibilityAuditorAgent implements QaAgent {

    /**
     * Публичная константа, определяющая уникальное имя этого агента.
     * Используется для его идентификации в системе и для создания надежных
     * контрактов между компонентами, например, между конвейером и контроллером.
     */
    public static final String AGENT_NAME = "accessibility-auditor";

    /**
     * Публичная константа, определяющая ключ для доступа к HTML-контенту
     * во входном {@link AgentContext}. Создает строгий контракт с сервисным слоем.
     */
    public static final String HTML_CONTENT_KEY = "htmlContent";

    /**
     * Публичная константа, определяющая ключ для доступа к отчету о доступности
     * в деталях {@link AgentResult}. Делает контракт между агентом и потребителями
     * его результата (например, {@link com.example.ragollama.agent.accessibility.mappers.AccessibilityMapper})
     * явным и типобезопасным.
     */
    public static final String ACCESSIBILITY_REPORT_KEY = "accessibilityReport";

    private final AccessibilityScanner scanner;
    private final LlmAccessibilityAnalyzer llmAnalyzer;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return AGENT_NAME;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getDescription() {
        return "Анализирует HTML-код на предмет нарушений доступности (a11y) и генерирует отчет.";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean canHandle(AgentContext context) {
        return context.getPayloadValue(HTML_CONTENT_KEY, String.class)
                .map(s -> !s.isBlank())
                .orElse(false);
    }

    /**
     * Асинхронно выполняет полный конвейер аудита доступности.
     * <p>
     * Эта реализация демонстрирует эталонный декларативный подход в реактивном стеке.
     * Логика извлечения данных инкапсулирована и выполняется в начале цепочки.
     * В случае отсутствия необходимых данных, конвейер завершается с семантически
     * верной ошибкой {@link PipelineContractException}.
     *
     * @param context Контекст, содержащий HTML-код страницы в поле `htmlContent`.
     * @return {@link Mono} с финальным отчетом {@link AgentResult}.
     * @throws PipelineContractException если в контексте отсутствуют необходимые данные.
     */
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

    /**
     * Создает успешный результат с полным отчетом.
     *
     * @param report Отчет о доступности.
     * @return Стандартизированный результат работы агента.
     */
    private AgentResult createSuccessResultWithReport(AccessibilityReport report) {
        return new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                report.summary(),
                Map.of(ACCESSIBILITY_REPORT_KEY, report)
        );
    }
}
