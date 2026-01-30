package com.example.ragollama.agent.accessibility.domain;

import com.example.ragollama.agent.accessibility.model.AccessibilityViolation;
import reactor.core.publisher.Mono;

import java.util.List;

public interface AccessibilityScanner {
    Mono<List<AccessibilityViolation>> scan(String htmlContent);
}
