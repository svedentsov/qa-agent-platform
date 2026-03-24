package com.svedentsov.rag.agent.accessibility.domain;

import com.svedentsov.rag.agent.accessibility.model.AccessibilityViolation;
import reactor.core.publisher.Mono;

import java.util.List;

public interface AccessibilityScanner {
    Mono<List<AccessibilityViolation>> scan(String htmlContent);
}
