package com.svedentsov.qa.rag.domain.model;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SourceCitationTest {

    @Test
    @SuppressWarnings("unchecked")
    void snapshotsMetadataDeeplyAndExposesImmutableMetadata() {
        List<Object> tags = new ArrayList<>(List.of("gold"));
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("tags", tags);
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("rank", 1);
        metadata.put("nested", nested);

        SourceCitation citation = new SourceCitation("kb", "snippet", metadata, "chunk-1", 0.9f);
        tags.add("late");
        nested.put("late", true);
        metadata.put("late", true);

        assertThat(citation.metadata()).containsOnlyKeys("rank", "nested");
        assertThat((List<Object>) ((Map<String, Object>) citation.metadata().get("nested")).get("tags"))
                .containsExactly("gold");
        assertThatThrownBy(() -> citation.metadata().put("mutation", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> ((Map<String, Object>) citation.metadata().get("nested")).put("mutation", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> ((List<Object>) ((Map<String, Object>) citation.metadata().get("nested")).get("tags")).add("mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
