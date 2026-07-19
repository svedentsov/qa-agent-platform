package com.svedentsov.qa.orchestration.security;

import com.svedentsov.qa.shared.processing.PiiRedactionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.LinkedHashMap;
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

    @Test
    void preservesNullAndAlreadyMarkedTextWhileRedactingEverySensitiveKeyForm() {
        when(piiRedactionService.isEnabled()).thenReturn(false);
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("password", "p");
        context.put("client-secret", "s");
        context.put("access_token", "t");
        context.put("api_key", "k");
        context.put("authorization", "a");
        context.put("cookie", "c");
        context.put("credential", "d");
        context.put("private_key", "e");
        context.put("connection-string", "f");
        context.put("email", "person@example.test");
        context.put("user-id", "user-1");
        context.put("content", "[UNTRUSTED_USER_OR_REFERENCE_TEXT]\nalready marked");
        context.put("nullable", null);
        context.put("query", List.of(42, "nested text"));

        PlannerPromptSanitizer.SanitizedPlannerInput result = sanitizer.sanitize(null, context);

        assertThat(result.goal()).isNull();
        assertThat(result.context())
                .containsEntry("password", "[REDACTED_SECRET]")
                .containsEntry("client-secret", "[REDACTED_SECRET]")
                .containsEntry("access_token", "[REDACTED_SECRET]")
                .containsEntry("api_key", "[REDACTED_SECRET]")
                .containsEntry("authorization", "[REDACTED_SECRET]")
                .containsEntry("cookie", "[REDACTED_SECRET]")
                .containsEntry("credential", "[REDACTED_SECRET]")
                .containsEntry("private_key", "[REDACTED_SECRET]")
                .containsEntry("connection-string", "[REDACTED_SECRET]")
                .containsEntry("email", "[REDACTED_IDENTITY]")
                .containsEntry("user-id", "[REDACTED_IDENTITY]")
                .containsEntry("nullable", null);
        assertThat((String) result.context().get("content"))
                .isEqualTo("[UNTRUSTED_USER_OR_REFERENCE_TEXT]\nalready marked");
        assertThat(result.report().piiRedactionEnabled()).isFalse();
        assertThat(result.report().untrustedFields()).containsExactly("query[1]");
        assertThat(result.report().redactedFields())
                .contains("password", "client-secret", "access_token", "api_key", "authorization",
                        "cookie", "credential", "private_key", "connection-string", "email", "user-id");
    }
}
