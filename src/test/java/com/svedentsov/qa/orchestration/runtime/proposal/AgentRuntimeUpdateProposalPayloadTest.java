package com.svedentsov.qa.orchestration.runtime.proposal;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeUpdateProposalPayloadTest {

    @Test
    void dropsNullKeysAndValuesAndKeepsMapImmutable() {
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put("summary", "Запомнить предпочтение");
        raw.put(null, "ignored");
        raw.put("empty", null);

        AgentRuntimeUpdateProposalPayload payload = AgentRuntimeUpdateProposalPayload.from(raw);

        assertThat(payload.toMap())
                .containsExactly(Map.entry("summary", "Запомнить предпочтение"))
                .doesNotContainKeys("empty");
        assertThatThrownBy(() -> payload.toMap().put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void detectsTruthyFlagsFromBooleanAndStringValues() {
        assertThat(AgentRuntimeUpdateProposalPayload.from(Map.of("sessionOnly", "yes"))
                .hasTruthyFlag(List.of("sessionOnly"))).isTrue();
        assertThat(AgentRuntimeUpdateProposalPayload.from(Map.of("turnLocal", "1"))
                .hasTruthyFlag(List.of("turnLocal"))).isTrue();
        assertThat(AgentRuntimeUpdateProposalPayload.from(Map.of("transient", false))
                .hasTruthyFlag(List.of("transient"))).isFalse();
    }

    @Test
    void normalizesNonStringFlagsTextAndNestedKeysThroughRuntimeHelper() {
        Map<Object, Object> metadata = new LinkedHashMap<>();
        metadata.put(42, "numeric key");
        metadata.put("apiKey", "plain-api-key");
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put("sessionOnly", 1);
        raw.put("summary", 20260630);
        raw.put("metadata", metadata);

        AgentRuntimeUpdateProposalPayload payload = AgentRuntimeUpdateProposalPayload.from(raw);

        assertThat(payload.hasTruthyFlag(List.of("sessionOnly"))).isTrue();
        assertThat(payload.textFrom(List.of("summary"))).isEqualTo("20260630");
        assertThat(payload.toMap().get("metadata")).isInstanceOf(Map.class);
        Map<?, ?> safeMetadata = (Map<?, ?>) payload.toMap().get("metadata");
        assertThat(safeMetadata.containsKey("42")).isTrue();
        assertThat(safeMetadata.get("42")).isEqualTo("numeric key");
        assertThat(safeMetadata.get("apiKey")).isEqualTo(AgentRuntimeRedactor.REDACTED);
    }

    @Test
    @SuppressWarnings("unchecked")
    void snapshotsNestedPayloadBeforeExportingDeepImmutableMap() {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("status", "исходный");
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put("metadata", metadata);

        AgentRuntimeUpdateProposalPayload payload = AgentRuntimeUpdateProposalPayload.from(raw);

        metadata.put("status", "измененный");
        Map<String, Object> safeMetadata = (Map<String, Object>) payload.toMap().get("metadata");
        assertThat(safeMetadata).containsEntry("status", "исходный");
        assertThatThrownBy(() -> safeMetadata.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void readsTextOnlyFromAllowedKeys() {
        AgentRuntimeUpdateProposalPayload payload = AgentRuntimeUpdateProposalPayload.from(Map.of(
                "summary", "Коротко",
                "content", "TODO только для этого хода",
                "secret", "не читать"
        ));

        assertThat(payload.textFrom(List.of("summary", "content")))
                .isEqualTo("Коротко TODO только для этого хода");
    }

    @Test
    void redactsSecretsRecursivelyButKeepsUsefulContentText() {
        String secret = "TOKEN_SECRET_PROPOSAL_PAYLOAD_20260630";

        AgentRuntimeUpdateProposalPayload payload = AgentRuntimeUpdateProposalPayload.from(Map.of(
                "summary", "Обновить навык",
                "content", "Patch includes token=" + secret,
                "metadata", Map.of(
                        "apiKey", "plain-api-key",
                        "note", "Authorization: Bearer abcdef12345",
                        "tokenCount", 17
                ),
                "steps", List.of("safe step", "Bearer hidden123456789")
        ));

        String rendered = payload.toMap().toString();
        assertThat(rendered)
                .doesNotContain(secret, "plain-api-key", "abcdef12345", "hidden123456789")
                .contains("Patch includes token=" + AgentRuntimeRedactor.REDACTED)
                .contains("tokenCount=17")
                .contains(AgentRuntimeRedactor.REDACTED);
    }
}
