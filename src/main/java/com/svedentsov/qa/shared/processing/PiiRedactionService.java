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

    /** Pins effective compiled rules; callers may reuse it across a multi-field operation. */
    public java.util.Optional<PolicySnapshot> snapshot() {
        var effective=compiledPatterns;
        return !properties.isEnabled() || effective==null || effective.isEmpty()
            ? java.util.Optional.empty() : java.util.Optional.of(new PolicySnapshot(effective));
    }

    public static final class PolicySnapshot {
        private final List<Pattern> patterns;
        private final String fingerprint;
        private PolicySnapshot(List<Pattern> patterns) {
            this.patterns=List.copyOf(patterns);
            try {
                var bytes=new java.io.ByteArrayOutputStream();
                try(var output=new java.io.DataOutputStream(bytes)) {
                    output.writeUTF("pii-redaction-policy-v1");
                    for(var pattern:this.patterns) {
                        byte[] text=pattern.pattern().getBytes(java.nio.charset.StandardCharsets.UTF_8);
                        output.writeInt(text.length); output.write(text); output.writeInt(pattern.flags());
                    }
                }
                fingerprint=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()));
            } catch(java.io.IOException | java.security.NoSuchAlgorithmException impossible) {
                throw new IllegalStateException("Redaction policy fingerprint unavailable",impossible);
            }
        }
        public String fingerprint() { return fingerprint; }
        public String redact(String text) {
            if(text==null || text.isBlank()) return text;
            String result=text;
            for(var pattern:patterns) result=pattern.matcher(result).replaceAll("[REDACTED]");
            return result;
        }
        @Override public String toString() { return "PiiRedactionPolicySnapshot[REDACTED]"; }
    }
}
