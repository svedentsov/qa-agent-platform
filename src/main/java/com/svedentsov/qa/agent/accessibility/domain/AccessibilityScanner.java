package com.svedentsov.qa.agent.accessibility.domain;

import com.svedentsov.qa.agent.accessibility.model.AccessibilityViolation;
import reactor.core.publisher.Mono;

import java.util.List;

public interface AccessibilityScanner {
    Mono<List<AccessibilityViolation>> scan(String htmlContent);
}
