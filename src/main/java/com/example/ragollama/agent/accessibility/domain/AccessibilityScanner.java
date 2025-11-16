package com.example.ragollama.agent.accessibility.domain;

import com.example.ragollama.agent.accessibility.model.AccessibilityViolation;
import reactor.core.publisher.Mono;

import java.util.List;

/**
 * Порт в терминах Clean Architecture, определяющий контракт для любого сканера доступности.
 * <p>
 * Этот интерфейс является частью доменного слоя и определяет, *что* система должна делать
 * (сканировать HTML), но не *как* она это делает. Реализации (адаптеры) могут использовать
 * внешние API, локальные библиотеки или mock-данные.
 */
public interface AccessibilityScanner {

    /**
     * Асинхронно сканирует предоставленный HTML-контент на предмет нарушений доступности.
     *
     * @param htmlContent HTML-код для анализа.
     * @return {@link Mono}, который по завершении будет содержать список
     * обнаруженных нарушений или эммитить ошибку в случае сбоя.
     */
    Mono<List<AccessibilityViolation>> scan(String htmlContent);
}
