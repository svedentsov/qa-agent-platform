package com.svedentsov.qa.orchestration.runtime.postrun;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.List;

/**
 * Хранит компактный набор данных Post Run Candidate Routing Result, передаваемый внутри контура post-run анализа agent runtime.
 */
public record PostRunCandidateRoutingResult(List<PostRunCandidateRef> refs) {

    public PostRunCandidateRoutingResult {
        refs = refs == null ? List.of() : List.copyOf(refs);
    }

    public boolean hasCandidates() {
        return refs.stream().anyMatch(PostRunCandidateRef::success);
    }

    public boolean hasFailures() {
        return refs.stream().anyMatch(ref -> !ref.success());
    }

    public String refsJson(ObjectMapper objectMapper) {
        ObjectMapper mapper = objectMapper == null ? new ObjectMapper().findAndRegisterModules() : objectMapper;
        try {
            return mapper.writeValueAsString(refs);
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("Failed to serialize post-run candidate refs", error);
        }
    }
}
