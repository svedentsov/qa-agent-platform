package com.svedentsov.qa.agent.accessibility.tools;

import com.svedentsov.qa.agent.accessibility.model.AccessibilityViolation;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AccessibilityScannerServiceTest {

    private final AccessibilityScannerService scanner = new AccessibilityScannerService();

    @Test
    void scanDetectsEmptyButtonAndInputWithoutAccessibleName() {
        List<AccessibilityViolation> violations = scanner.scan("<button></button><input id=\"email\">");

        assertThat(violations)
                .extracting(AccessibilityViolation::id)
                .contains("button-name", "label");
    }

    @Test
    void scanAllowsButtonAndInputWithAccessibleNames() {
        String html = """
                <button aria-label="Закрыть"></button>
                <label for="email">Email</label>
                <input id="email">
                """;

        List<AccessibilityViolation> violations = scanner.scan(html);

        assertThat(violations).isEmpty();
    }
}
