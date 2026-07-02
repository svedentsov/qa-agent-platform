package com.svedentsov.qa.agent;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentResultTest {

    @Test
    @SuppressWarnings("unchecked")
    void snapshotsDetailsDeeplyAndExposesImmutableDataAlias() {
        List<Object> evidence = new ArrayList<>(List.of("first"));
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("evidence", evidence);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("status", "SUCCESS");
        details.put("nested", nested);

        AgentResult result = new AgentResult("agent", AgentResult.Status.SUCCESS, "done", details);

        details.put("status", "LATE");
        nested.put("late", true);
        evidence.add("late");

        Map<String, Object> exportedNested = (Map<String, Object>) result.details().get("nested");
        List<Object> exportedEvidence = (List<Object>) exportedNested.get("evidence");

        assertThat(result.details()).isSameAs(result.data());
        assertThat(result.details()).containsEntry("status", "SUCCESS");
        assertThat(exportedNested).doesNotContainKey("late");
        assertThat(exportedEvidence).containsExactly("first");
        assertThatThrownBy(() -> result.details().put("mutation", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedNested.put("mutation", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedEvidence.add("mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
