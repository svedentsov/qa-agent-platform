package com.example.ragollama.agent.accessibility.domain;

import com.example.ragollama.agent.*;
import com.example.ragollama.agent.accessibility.model.AccessibilityReport;
import com.example.ragollama.agent.accessibility.tools.ExternalAccessibilityScannerClient;
import com.example.ragollama.shared.exception.ScannerServiceException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Collections;
import java.util.Map;
import java.util.Optional;

/**
 * AI-агент (L3), который проводит аудит доступности (a11y) веб-страницы.
 * <p>
 * Эталонная реализация агента, следующего принципам Clean Architecture
 * и полностью адаптированного под реактивный стек. Он определяет высокоуровневый
 * бизнес-процесс, делегируя конкретные шаги специализированным компонентам:
 * <ol>
 *     <li>Детерминированный поиск нарушений через асинхронный вызов внешнего
 *     сервиса-сканера ({@link ExternalAccessibilityScannerClient}).</li>
 *     <li>Интеллектуальный анализ и обогащение найденных нарушений с помощью
 *     {@link LlmAccessibilityAnalyzer}.</li>
 * </ol>
 * <p>
 * Агент теперь корректно обрабатывает сбои внешних зависимостей, возвращая
 * результат со статусом {@link AgentResult.Status#FAILURE} вместо "тихого"
 * игнорирования проблемы.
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
     * Публичная константа, определяющая ключ для доступа к отчету о доступности
     * в деталях {@link AgentResult}. Делает контракт между агентом и потребителями
     * его результата (например, {@link com.example.ragollama.agent.accessibility.mappers.AccessibilityMapper})
     * явным и типобезопасным.
     */
    public static final String ACCESSIBILITY_REPORT_KEY = "accessibilityReport";

    private final ExternalAccessibilityScannerClient scannerClient;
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
        return context.getPayloadValue("htmlContent", String.class)
                .map(s -> !s.isBlank())
                .orElse(false);
    }

    /**
     * Асинхронно выполняет полный конвейер аудита доступности с явной обработкой ошибок.
     * <p>
     * Эта реализация демонстрирует эталонный подход к работе с внешними системами:
     * вызов сканера инкапсулирован в асинхронном клиенте, который не блокирует
     * основной event loop. В случае сбоя сканера, конвейер перехватывает ошибку
     * и завершается с осмысленным статусом FAILURE, предотвращая ложноположительные результаты.
     *
     * @param context Контекст, содержащий HTML-код страницы в поле `htmlContent`.
     * @return {@link Mono} с финальным отчетом {@link AgentResult}.
     */
    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Optional<String> htmlContentOpt = context.getPayloadValue("htmlContent", String.class);
        if (htmlContentOpt.isEmpty() || htmlContentOpt.get().isBlank()) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.FAILURE,
                    "Нарушение контракта: HTML-контент не предоставлен или пуст.",
                    Collections.emptyMap()
            ));
        }

        String htmlContent = htmlContentOpt.get();
        log.info("Запуск аудита доступности для HTML-контента (длина: {} символов)...", htmlContent.length());

        return scannerClient.scan(htmlContent)
                .doOnNext(violations -> log.info("Сканер доступности обнаружил {} нарушений.", violations.size()))
                .flatMap(llmAnalyzer::analyze)
                .map(this::createSuccessResultWithReport)
                .onErrorResume(ScannerServiceException.class, this::handleScannerFailure);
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

    /**
     * Обрабатывает сбой внешнего сканера и создает результат со статусом FAILURE.
     *
     * @param ex Исключение, выброшенное клиентом.
     * @return {@link Mono} с результатом-ошибкой.
     */
    private Mono<AgentResult> handleScannerFailure(ScannerServiceException ex) {
        log.error("Аудит доступности не может быть выполнен: внешний сканер недоступен.", ex);
        return Mono.just(new AgentResult(
                getName(),
                AgentResult.Status.FAILURE,
                "Не удалось выполнить аудит: сервис сканирования доступности недоступен.",
                Collections.emptyMap()
        ));
    }
}
