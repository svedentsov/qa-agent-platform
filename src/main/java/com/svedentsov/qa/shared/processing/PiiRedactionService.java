package com.svedentsov.qa.shared.processing;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class PiiRedactionService {

    private final PiiRedactionProperties properties;
    private List<Pattern> compiledPatterns;

    @Getter
    @Setter
    @ConfigurationProperties(prefix = "app.security.pii-redaction")
    public static class PiiRedactionProperties {
        private boolean enabled = false;
        private List<String> patterns = Collections.emptyList();
    }

    @jakarta.annotation.PostConstruct
    private void init() {
        if (properties.isEnabled()) {
            this.compiledPatterns = properties.getPatterns().stream()
                    .map(Pattern::compile)
                    .collect(Collectors.toList());
            log.info("PII Redaction Service активирован. Загружено {} паттернов.", compiledPatterns.size());
        } else {
            this.compiledPatterns = Collections.emptyList();
            log.warn("PII Redaction Service выключен. Чувствительные данные НЕ будут маскироваться.");
        }
    }

    public String redact(String rawText) {
        if (!properties.isEnabled() || rawText == null || rawText.isBlank()) {
            return rawText;
        }

        String redactedText = rawText;
        for (Pattern pattern : compiledPatterns) {
            redactedText = pattern.matcher(redactedText).replaceAll("[REDACTED]");
        }
        return redactedText;
    }

    public boolean isEnabled() {
        return properties.isEnabled();
    }

    public int patternCount() {
        return compiledPatterns == null ? 0 : compiledPatterns.size();
    }
}
