package com.svedentsov.qa.orchestration.security;

import com.svedentsov.qa.shared.processing.PiiRedactionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PlannerPromptSanitizerTest {

    @Mock
    private PiiRedactionService piiRedactionService;

    private PlannerPromptSanitizer sanitizer;

    @BeforeEach
    void setUp() {
        sanitizer = new PlannerPromptSanitizer(piiRedactionService);
        when(piiRedactionService.isEnabled()).thenReturn(true);
        when(piiRedactionService.redact(anyString())).thenAnswer(invocation -> ((String) invocation.getArgument(0))
                .replace("qa@example.test", "[REDACTED]")
                .replace("+79991234567", "[REDACTED]"));
    }

    @Test
    void redactsSecretsIdentityPiiAndMarksUntrustedText() {
        PlannerPromptSanitizer.SanitizedPlannerInput result = sanitizer.sanitize(
                "Build tests for qa@example.test",
                Map.of(
                        "query", "Use qa@example.test and +79991234567",
                        "apiToken", "raw-token",
                        "requestIdentity", Map.of(
                                "username", "qa-user",
                                "userId", "user-123",
                                "permissions", List.of("AGENTOPS_VIEW")
                        ),
                        "knowledgeContext", Map.of(
                                "summary", "Document mentions qa@example.test",
                                "snippets", List.of(Map.of(
                                        "source", "KB",
                                        "text", "Call +79991234567"
                                ))
                        )
                )
        );

        assertThat(result.goal())
                .startsWith("[UNTRUSTED_USER_OR_REFERENCE_TEXT]")
                .contains("[REDACTED]")
                .doesNotContain("qa@example.test");
        assertThat(result.context()).containsEntry("apiToken", "[REDACTED_SECRET]");

        @SuppressWarnings("unchecked")
        Map<String, Object> requestIdentity = (Map<String, Object>) result.context().get("requestIdentity");
        assertThat(requestIdentity)
                .containsEntry("username", "[REDACTED_IDENTITY]")
                .containsEntry("userId", "[REDACTED_IDENTITY]")
                .containsEntry("permissions", List.of("AGENTOPS_VIEW"));

        assertThat((String) result.context().get("query"))
                .startsWith("[UNTRUSTED_USER_OR_REFERENCE_TEXT]")
                .contains("[REDACTED]")
                .doesNotContain("+79991234567");

        @SuppressWarnings("unchecked")
        Map<String, Object> knowledgeContext = (Map<String, Object>) result.context().get("knowledgeContext");
        assertThat(knowledgeContext)
                .containsEntry("trustBoundary", "UNTRUSTED_USER_OR_REFERENCE_TEXT");
        assertThat((String) knowledgeContext.get("summary"))
                .startsWith("[UNTRUSTED_USER_OR_REFERENCE_TEXT]")
                .contains("[REDACTED]")
                .doesNotContain("qa@example.test");

        assertThat(result.report().piiRedactionEnabled()).isTrue();
        assertThat(result.report().redactedFields())
                .contains("goal", "apiToken", "requestIdentity.username", "requestIdentity.userId", "knowledgeContext.summary");
        assertThat(result.report().untrustedFields())
                .contains("goal", "query", "knowledgeContext");
    }

    @Test
    void truncatesLongGoalAndContextStrings() {
        String longText = "a".repeat(4_050);

        PlannerPromptSanitizer.SanitizedPlannerInput result = sanitizer.sanitize(
                longText,
                Map.of("query", longText)
        );

        assertThat(result.goal())
                .startsWith("[UNTRUSTED_USER_OR_REFERENCE_TEXT]")
                .contains("[TRUNCATED]")
                .hasSizeLessThan(longText.length() + PlannerPromptSanitizer.TRUST_BOUNDARY.length() + 20);
        assertThat((String) result.context().get("query"))
                .startsWith("[UNTRUSTED_USER_OR_REFERENCE_TEXT]")
                .contains("[TRUNCATED]");
        assertThat(result.report().redactedFields()).contains("goal", "query");
    }
}
