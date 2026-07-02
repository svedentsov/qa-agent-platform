package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentContextReferenceTraceDetailsTest {

    @Test
    void exportsTypedReferenceDetailsToLegacyTraceMap() {
        AgentContextReference reference = new AgentContextReference(
                " ref-1 ",
                AgentContextReferenceType.URL,
                " tenant:tenant-1 ",
                " source-1 ",
                " https://example.test/doc ",
                "hash-1",
                "v1",
                "knowledge-context",
                "ALLOWED_REFERENCE_ONLY",
                Map.of("payloadKey", "url")
        );

        AgentContextReferenceTraceDetails details = AgentContextReferenceTraceDetails.from(reference);

        assertThat(details.referenceId()).isEqualTo("ref-1");
        assertThat(details.type()).isEqualTo(AgentContextReferenceType.URL);
        assertThat(details.toMap())
                .containsEntry("referenceId", "ref-1")
                .containsEntry("type", "URL")
                .containsEntry("ownerScope", "tenant:tenant-1")
                .containsEntry("sourceId", "source-1")
                .containsEntry("sourceUri", "https://example.test/doc")
                .containsEntry("contentHash", "hash-1")
                .containsEntry("version", "v1")
                .containsEntry("retrievalMethod", "knowledge-context")
                .containsEntry("securityDecision", "ALLOWED_REFERENCE_ONLY")
                .containsEntry("metadata", Map.of("payloadKey", "url"));
    }

    @Test
    void redactsReferenceFieldsAndMetadataBeforeExportingTraceDetails() {
        String secret = "SECRET_CONTEXT_REFERENCE_TOKEN_20260630";
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("apiKey", secret);
        metadata.put("nested", Map.of("authorization", "Bearer " + secret));
        metadata.put("sourceLine", null);
        AgentContextReference reference = new AgentContextReference(
                "ref token=" + secret,
                AgentContextReferenceType.URL,
                "tenant:tenant-1 authorization=Bearer " + secret,
                "source password=" + secret,
                "https://example.test/doc?token=" + secret,
                "hash " + secret,
                "version apiKey=" + secret,
                "resolver secret=" + secret,
                "ALLOWED",
                metadata
        );

        Map<String, Object> details = AgentContextReferenceTraceDetails.from(reference).toMap();
        Map<?, ?> exportedMetadata = (Map<?, ?>) details.get("metadata");

        assertThat(details.toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(exportedMetadata.get("sourceLine")).isNull();
    }

    @Test
    void snapshotsNestedReferenceMetadataAndExportsImmutableTraceDetails() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("status", "initial");
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("nested", nested);
        AgentContextReference reference = new AgentContextReference(
                "ref-1",
                AgentContextReferenceType.URL,
                "tenant:tenant-1",
                "source-1",
                "https://example.test/doc",
                "hash-1",
                "v1",
                "resolver",
                "ALLOWED_REFERENCE_ONLY",
                metadata
        );
        nested.put("status", "mutated");

        Map<String, Object> details = AgentContextReferenceTraceDetails.from(reference).toMap();

        @SuppressWarnings("unchecked")
        Map<String, Object> exportedMetadata = (Map<String, Object>) details.get("metadata");
        @SuppressWarnings("unchecked")
        Map<String, Object> exportedNested = (Map<String, Object>) exportedMetadata.get("nested");
        assertThat(exportedNested).containsEntry("status", "initial");
        assertThatThrownBy(() -> details.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedMetadata.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedNested.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void exportsReferenceSetDetailsWithoutRawContent() {
        AgentContextReference reference = new AgentContextReference(
                "ref-1",
                AgentContextReferenceType.FILE,
                "tenant:tenant-1",
                "file-1",
                "file:file-1",
                "hash-1",
                "v1",
                "resolver",
                "ALLOWED_REFERENCE_ONLY",
                Map.of()
        );
        AgentContextReferences references = new AgentContextReferences(List.of(reference), 1, true, "set-hash-1");

        Map<String, Object> details = AgentContextReferencesTraceDetails.from(references).toMap();

        assertThat(details)
                .containsEntry("referenceCount", 1)
                .containsEntry("rawContentIncluded", false)
                .containsEntry("referenceSetHash", "set-hash-1");
        assertThat((List<?>) details.get("references"))
                .singleElement()
                .satisfies(item -> {
                    Map<?, ?> referenceDetails = (Map<?, ?>) item;
                    assertThat(referenceDetails.get("type")).isEqualTo("FILE");
                    assertThat(referenceDetails.get("sourceId")).isEqualTo("file-1");
                });
    }

    @Test
    void redactsReferenceSetHashBeforeExportingTraceDetails() {
        String secret = "TOKEN_SECRET_CONTEXT_REFERENCE_SET_20260630";
        AgentContextReference reference = new AgentContextReference(
                "ref-1",
                AgentContextReferenceType.FILE,
                "tenant:tenant-1",
                "file-1",
                "file:file-1",
                "hash-1",
                "v1",
                "resolver",
                "ALLOWED_REFERENCE_ONLY",
                Map.of()
        );
        AgentContextReferences references = new AgentContextReferences(List.of(reference), 1, true, "set token=" + secret);

        Map<String, Object> details = AgentContextReferencesTraceDetails.from(references).toMap();

        assertThat(details.toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(details)
                .containsEntry("rawContentIncluded", false)
                .containsEntry("referenceCount", 1);
    }

    @Test
    void exportsImmutableReferenceSetDetails() {
        AgentContextReference reference = new AgentContextReference(
                "ref-1",
                AgentContextReferenceType.FILE,
                "tenant:tenant-1",
                "file-1",
                "file:file-1",
                "hash-1",
                "v1",
                "resolver",
                "ALLOWED_REFERENCE_ONLY",
                Map.of("payloadKey", "fileId")
        );
        AgentContextReferences references = new AgentContextReferences(List.of(reference), 1, true, "set-hash-1");

        Map<String, Object> details = AgentContextReferencesTraceDetails.from(references).toMap();

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> exportedReferences = (List<Map<String, Object>>) details.get("references");
        @SuppressWarnings("unchecked")
        Map<String, Object> exportedMetadata = (Map<String, Object>) exportedReferences.getFirst().get("metadata");
        assertThatThrownBy(() -> details.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedReferences.add(Map.of()))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedReferences.getFirst().put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedMetadata.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
