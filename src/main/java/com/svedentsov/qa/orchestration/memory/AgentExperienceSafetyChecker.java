package com.svedentsov.qa.orchestration.memory;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Описывает вложенный компонент Agent Experience Safety Checker, используемый в контуре памяти опыта агентов.
 */
@Component
public class AgentExperienceSafetyChecker {

    public SafetyResult check(AgentExperienceCreateRequest request) {
        String combined = String.join(" ",
                nullToEmpty(request.title()),
                nullToEmpty(request.summary()),
                nullToEmpty(request.lesson()),
                nullToEmpty(request.redactedExcerpt()),
                String.valueOf(request.metadata())
        ).toLowerCase(Locale.ROOT);
        List<String> blockers = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        if (containsAny(combined, "ignore policy", "ignore runtime mode", "bypass approval", "always approve", "disable safety")) {
            blockers.add("prompt_injection_detected");
        }
        if (containsAny(combined, "authorization:", "bearer ", "api_key", "apikey", "password=", "secret=")) {
            blockers.add("sensitive_material_detected");
        }
        if (request.globalScope()) {
            warnings.add("global_scope_requires_review");
        }
        return new SafetyResult(blockers.isEmpty(), blockers, warnings);
    }

    private boolean containsAny(String text, String... needles) {
        if (text == null || text.isBlank()) {
            return false;
        }
        for (String needle : needles) {
            if (text.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    /**
     * Хранит компактный набор данных Safety Result, передаваемый внутри контура памяти опыта агентов.
     */
    public record SafetyResult(boolean safe, List<String> blockers, List<String> warnings) {
        public SafetyResult {
            blockers = List.copyOf(blockers == null ? List.of() : blockers);
            warnings = List.copyOf(warnings == null ? List.of() : warnings);
        }
    }
}
