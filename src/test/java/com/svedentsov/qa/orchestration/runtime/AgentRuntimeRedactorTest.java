package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeRedactorTest {

    @Test
    void redactsSensitiveKeysAndValuesWithoutDestroyingSafeMetadata() {
        Map<String, Object> redacted = AgentRuntimeRedactor.redactMap(Map.of(
                "message", Map.of("content", "token=TOKEN_SECRET_123"),
                "contentHash", "abc123",
                "apiKey", "sk-supersecret123456",
                "safe", "RAG_FAST_INDEX_MARKER_20260624235844"
        ));

        assertThat(redacted.get("contentHash")).isEqualTo("abc123");
        assertThat(redacted.get("safe")).isEqualTo("RAG_FAST_INDEX_MARKER_20260624235844");
        assertThat(redacted.get("apiKey")).isEqualTo(AgentRuntimeRedactor.REDACTED);
        assertThat(redacted.toString())
                .doesNotContain("TOKEN_SECRET_123")
                .doesNotContain("sk-supersecret123456");
    }

    @Test
    void keepsNumericTokenAndCostTelemetryVisible() {
        Map<String, Object> redacted = AgentRuntimeRedactor.redactMap(Map.of(
                "actualPromptTokens", 1_000L,
                "costAccounting", "provider_usage_token_pricing",
                "providerUsageLedger", Map.of(
                        "promptTokens", 1_000L,
                        "completionTokens", 250L,
                        "totalCost", 4.0,
                        "token", "TOKEN_SECRET_123"
                )
        ));

        assertThat(redacted.get("actualPromptTokens")).isEqualTo(1_000L);
        assertThat(redacted.get("costAccounting")).isEqualTo("provider_usage_token_pricing");
        assertThat(redacted.toString())
                .contains("promptTokens=1000")
                .contains("completionTokens=250")
                .contains("totalCost=4.0")
                .doesNotContain("TOKEN_SECRET_123");
    }

    @Test
    void keepsOnlyBooleanAuthorizationOrderingEvidenceAndStillRedactsRawAuthorization() {
        Map<String, Object> redacted = AgentRuntimeRedactor.redactMap(Map.of(
                "authorizationCheckedBeforeApproval", true,
                "authorization", "Bearer visible-token",
                "authorizationCheckedBeforeApprovalText", "true"
        ));

        assertThat(redacted)
                .containsEntry("authorizationCheckedBeforeApproval", true)
                .containsEntry("authorization", AgentRuntimeRedactor.REDACTED)
                .containsEntry("authorizationCheckedBeforeApprovalText", AgentRuntimeRedactor.REDACTED);
        assertThat(redacted.toString()).doesNotContain("visible-token");
    }

    @Test
    @SuppressWarnings("unchecked")
    void nullableMapRedactionPreservesNullValuesAndRedactsSecrets() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("optional", null);
        nested.put("token", "TOKEN_SECRET_NESTED_NULLABLE_MAP_20260630");
        Map<String, Object> source = new LinkedHashMap<>();
        source.put("scheduledHeartbeatAt", null);
        source.put("authorization", "Bearer TOKEN_SECRET_NULLABLE_MAP_20260630");
        source.put("tokenCount", 17);
        source.put("details", nested);

        Map<String, Object> redacted = AgentRuntimeRedactor.redactNullableMap(source);

        assertThat(redacted)
                .containsEntry("scheduledHeartbeatAt", null)
                .containsEntry("authorization", AgentRuntimeRedactor.REDACTED)
                .containsEntry("tokenCount", 17);
        Map<String, Object> details = (Map<String, Object>) redacted.get("details");
        assertThat(details)
                .containsEntry("optional", null)
                .containsEntry("token", AgentRuntimeRedactor.REDACTED);
        assertThat(redacted.toString())
                .doesNotContain("TOKEN_SECRET_NULLABLE_MAP_20260630")
                .doesNotContain("TOKEN_SECRET_NESTED_NULLABLE_MAP_20260630");
        assertThatThrownBy(() -> redacted.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void nestedMapRedactionStringifiesNonStringKeys() {
        Map<Object, Object> nested = new LinkedHashMap<>();
        nested.put(42, "token=TOKEN_SECRET_NUMERIC_KEY_20260630");
        nested.put("tokenCount", 7);

        Map<String, Object> redacted = AgentRuntimeRedactor.redactMap(Map.of("payload", nested));

        assertThat(redacted.get("payload")).isInstanceOf(Map.class);
        Map<?, ?> redactedNested = (Map<?, ?>) redacted.get("payload");
        assertThat(redactedNested.containsKey("42")).isTrue();
        assertThat(String.valueOf(redactedNested.get("42")))
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain("TOKEN_SECRET_NUMERIC_KEY_20260630");
        assertThat(redactedNested.get("tokenCount")).isEqualTo(7);
    }

    @Test
    void observationConstructorSanitizesProviderVisibleContent() {
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "CALL_AGENT",
                AgentRuntimeObservation.Status.SUCCESS,
                "done token=TOKEN_SECRET_456",
                Map.of("authorization", "Bearer abc.def.ghi"),
                "tool",
                "CALL_AGENT",
                "result password=SECRET_VALUE_789",
                "planner password=SECRET_VALUE_789"
        );

        assertThat(observation.summary()).doesNotContain("TOKEN_SECRET_456");
        assertThat(observation.messageContent()).doesNotContain("SECRET_VALUE_789");
        assertThat(observation.plannerMessageContent()).doesNotContain("SECRET_VALUE_789");
        assertThat(observation.details()).containsEntry("authorization", AgentRuntimeRedactor.REDACTED);
    }

    @Test
    void redactsUrlEnvAuthorizationAndQuerySecrets() {
        String raw = """
                https://user:pass@example.test/path?token=abc123&safe=value
                Authorization: Bearer visible-token
                export API_KEY=plain-secret
                {"password":"body-secret","access_token":"body-token"}
                """;

        String redacted = AgentRuntimeRedactor.redactText(raw);

        assertThat(redacted)
                .doesNotContain("user:pass")
                .doesNotContain("abc123")
                .doesNotContain("visible-token")
                .doesNotContain("plain-secret")
                .doesNotContain("body-secret")
                .doesNotContain("body-token")
                .contains(AgentRuntimeRedactor.REDACTED);
    }
}
