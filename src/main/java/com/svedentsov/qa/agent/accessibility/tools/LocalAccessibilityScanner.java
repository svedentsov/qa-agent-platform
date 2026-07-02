package com.svedentsov.qa.agent.accessibility.tools;

import com.svedentsov.qa.agent.accessibility.domain.AccessibilityScanner;
import com.svedentsov.qa.agent.accessibility.model.AccessibilityViolation;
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

    private final AccessibilityScannerService scannerService;

    public LocalAccessibilityScanner(AccessibilityScannerService scannerService) {
        this.scannerService = scannerService;
        log.info("Активен локальный адаптер LocalAccessibilityScanner.");
    }

    @Override
    public Mono<List<AccessibilityViolation>> scan(String htmlContent) {
        return Mono.fromCallable(() -> scannerService.scan(htmlContent))
                .subscribeOn(Schedulers.boundedElastic());
    }
}
