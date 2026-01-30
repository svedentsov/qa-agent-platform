package com.example.ragollama.agent.accessibility.tools;

import com.example.ragollama.agent.accessibility.domain.AccessibilityScanner;
import com.example.ragollama.agent.accessibility.model.AccessibilityViolation;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.List;

@Slf4j
@Component
@Profile("!production")
public class LocalAccessibilityScanner implements AccessibilityScanner {

    private final AccessibilityScannerService mockScannerService;

    public LocalAccessibilityScanner(AccessibilityScannerService mockScannerService) {
        this.mockScannerService = mockScannerService;
        log.warn("ВНИМАНИЕ: Активирован mock-адаптер LocalAccessibilityScanner. Внешние вызовы к сканеру выполняться не будут.");
    }

    @Override
    public Mono<List<AccessibilityViolation>> scan(String htmlContent) {
        return Mono.fromCallable(() -> mockScannerService.scan(htmlContent))
                .subscribeOn(Schedulers.boundedElastic());
    }
}
