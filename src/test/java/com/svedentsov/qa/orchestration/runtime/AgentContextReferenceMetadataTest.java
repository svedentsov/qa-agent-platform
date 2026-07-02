package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentContextReferenceMetadataTest {

    @Test
    void exportsStableMetadataContracts() {
        assertThat(AgentContextReferenceMetadata.sessionScoped().toMap())
                .containsOnlyKeys("sessionScoped")
                .containsEntry("sessionScoped", true);
        assertThat(AgentContextReferenceMetadata.explicitRequestId().toMap())
                .containsOnlyKeys("explicit")
                .containsEntry("explicit", true);
        assertThat(AgentContextReferenceMetadata.openApiInlineContent().toMap())
                .containsEntry("sourceKind", "openapi")
                .containsEntry("rawContentIncluded", false);
        assertThat(AgentContextReferenceMetadata.inlineContext(42).toMap())
                .containsEntry("rawContentIncluded", false)
                .containsEntry("length", 42);
        assertThat(AgentContextReferenceMetadata.payloadKey("artifactId").toMap())
                .containsOnlyKeys("payloadKey")
                .containsEntry("payloadKey", "artifactId");
    }

    @Test
    void knowledgeSourceSkipsBlankOptionalFields() {
        assertThat(AgentContextReferenceMetadata.knowledgeSource(1, "file", " ").toMap())
                .containsEntry("ordinal", 1)
                .containsEntry("docType", "file")
                .doesNotContainKey("chunkId");

        assertThat(AgentContextReferenceMetadata.knowledgeSource(" ", 7, "\t").toMap())
                .containsOnlyKeys("docType")
                .containsEntry("docType", 7);
    }

    @Test
    void redactsSensitiveMetadataValuesAndKeepsNullableFields() {
        String secret = "SECRET_CONTEXT_REFERENCE_METADATA_20260630";
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("sourceLine", null);
        values.put("token", secret);
        values.put("nested", Map.of("authorization", "Bearer " + secret));

        Map<String, Object> metadata = new AgentContextReferenceMetadata(values).toMap();

        assertThat(metadata.get("sourceLine")).isNull();
        assertThat(metadata.toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
    }

    @Test
    void snapshotsNestedMetadataAndExportsImmutableMap() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("status", "initial");
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("nested", nested);

        AgentContextReferenceMetadata metadata = new AgentContextReferenceMetadata(values);
        nested.put("status", "mutated");

        Map<String, Object> exported = metadata.toMap();

        @SuppressWarnings("unchecked")
        Map<String, Object> exportedNested = (Map<String, Object>) exported.get("nested");
        assertThat(exportedNested).containsEntry("status", "initial");
        assertThatThrownBy(() -> exported.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedNested.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
