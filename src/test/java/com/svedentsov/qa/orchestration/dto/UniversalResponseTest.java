package com.svedentsov.qa.orchestration.dto;

import com.svedentsov.qa.rag.domain.model.QueryFormationStep;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UniversalResponseTest {

    @Test
    void sourcesSnapshotsListsBeforeExposingApiResponse() {
        SourceCitation citation = new SourceCitation("kb.md", "answer", Map.of("page", 1), "chunk-1", 0.9f);
        QueryFormationStep step = new QueryFormationStep("search", "query", Map.of("query", "test"));
        List<SourceCitation> sources = new ArrayList<>(List.of(citation));
        List<QueryFormationStep> history = new ArrayList<>(List.of(step));

        UniversalResponse.Sources response = new UniversalResponse.Sources(sources, history, "prompt");

        sources.add(new SourceCitation("late.md", "late", Map.of(), "chunk-2", 0.1f));
        history.add(new QueryFormationStep("late", "late", Map.of()));

        assertThat(response.sources()).containsExactly(citation);
        assertThat(response.queryFormationHistory()).containsExactly(step);
        assertThatThrownBy(() -> response.sources().add(citation))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> response.queryFormationHistory().add(step))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void workflowTraceSnapshotsDetailsDeeplyBeforeExposingApiResponse() {
        List<Object> steps = new ArrayList<>(List.of("start"));
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("steps", steps);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("status", "RUNNING");
        details.put("nested", nested);

        UniversalResponse.WorkflowTrace trace = new UniversalResponse.WorkflowTrace(
                "runtime.started",
                "started",
                details
        );

        details.put("status", "LATE");
        nested.put("late", true);
        steps.add("late");

        Map<String, Object> exportedNested = (Map<String, Object>) trace.details().get("nested");
        List<Object> exportedSteps = (List<Object>) exportedNested.get("steps");

        assertThat(trace.details()).containsEntry("status", "RUNNING");
        assertThat(exportedNested).doesNotContainKey("late");
        assertThat(exportedSteps).containsExactly("start");
        assertThatThrownBy(() -> trace.details().put("mutation", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedNested.put("mutation", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedSteps.add("mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
