package com.svedentsov.qa.pushquality.infrastructure;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

/** Validates the Push Quality integrity HMAC at the module's production edge. */
@Component
@Profile({"prod", "production"})
public final class PushQualityIntegrityStartupValidator
    implements InitializingBean {

    private static final String SECRET_PROPERTY =
        "app.pushquality.integrity.hmac-secret";
    private static final List<String> PLACEHOLDER_MARKERS = List.of(
        "replace-with", "change-me", "changeme", "example.invalid",
        "example.com", "<secret", "<password", "${", "todo",
        "initial.admin", "local-development", "demo-only"
    );

    private final Environment environment;

    public PushQualityIntegrityStartupValidator(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void afterPropertiesSet() {
        String secret = environment.getProperty(SECRET_PROPERTY, "").trim();
        if (secret.isEmpty()
            || isPlaceholder(secret)
            || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException(
                "Push Quality requires a non-placeholder integrity HMAC secret of at least 32 bytes"
            );
        }
    }

    private boolean isPlaceholder(String candidate) {
        String normalized = candidate.toLowerCase(Locale.ROOT).trim();
        return PLACEHOLDER_MARKERS.stream().anyMatch(normalized::contains)
            || normalized.startsWith("your-")
            || normalized.endsWith("-here");
    }
}
