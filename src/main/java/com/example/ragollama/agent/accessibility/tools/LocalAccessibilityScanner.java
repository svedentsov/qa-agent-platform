package com.example.ragollama.agent.accessibility.tools;

import com.example.ragollama.agent.accessibility.domain.AccessibilityScanner;
import com.example.ragollama.agent.accessibility.model.AccessibilityViolation;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.List;

/**
 * Адаптер, реализующий интерфейс {@link AccessibilityScanner} через вызов
 * локального mock-сервиса. Является компонентом инфраструктурного слоя.
 * <p>
 * Этот класс является "заглушкой" для локальной разработки и тестирования.
 * Он делегирует всю работу блокирующему {@link AccessibilityScannerService},
 * оборачивая вызов в {@code Mono.fromCallable} и выполняя его на отдельном
 * планировщике, чтобы не блокировать event loop.
 * <p>
 * Активируется во всех профилях, **кроме** `production`.
 */
@Slf4j
@Component
@Profile("!production")
public class LocalAccessibilityScanner implements AccessibilityScanner {

    private final AccessibilityScannerService mockScannerService;

    /**
     * Конструктор, логирующий активацию данного адаптера.
     *
     * @param mockScannerService Mock-сервис для сканирования.
     */
    public LocalAccessibilityScanner(AccessibilityScannerService mockScannerService) {
        this.mockScannerService = mockScannerService;
        log.warn("ВНИМАНИЕ: Активирован mock-адаптер LocalAccessibilityScanner. Внешние вызовы к сканеру выполняться не будут.");
    }

    /**
     * {@inheritDoc}
     * <p>
     * Выполняет вызов к {@link AccessibilityScannerService} на отдельном
     * пуле потоков, чтобы не блокировать основной event loop.
     *
     * @param htmlContent HTML-код для анализа.
     * @return {@link Mono} с результатом сканирования.
     */
    @Override
    public Mono<List<AccessibilityViolation>> scan(String htmlContent) {
        return Mono.fromCallable(() -> mockScannerService.scan(htmlContent))
                .subscribeOn(Schedulers.boundedElastic());
    }
}
