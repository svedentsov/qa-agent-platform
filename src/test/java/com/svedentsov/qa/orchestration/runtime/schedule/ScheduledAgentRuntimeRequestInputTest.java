package com.svedentsov.qa.orchestration.runtime.schedule;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScheduledAgentRuntimeRequestInputTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void normalizesScheduleParametersIntoRuntimeRequest() {
        UUID sessionId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        ScheduledJob job = job(42L, "Nightly regression");
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("prompt", "  Проанализируй ночной прогон  ");
        parameters.put("context", "CI pipeline #77");
        parameters.put("model", "  qa-scheduled  ");
        parameters.put("sessionId", sessionId.toString());
        parameters.put("ragOptions", Map.of("topK", 5, "similarityThreshold", "0.73"));
        parameters.put("fileIds", List.of(fileId.toString()));
        parameters.put("knowledgePageIds", List.of(pageId.toString()));
        parameters.put("agentMentions", List.of(Map.of(
                "id", "test-quality-gate",
                "name", "Quality gate"
        )));

        UniversalRequest request = ScheduledAgentRuntimeRequestInput.from(job, parameters, objectMapper).toRequest();

        assertThat(request.query()).isEqualTo("Проанализируй ночной прогон");
        assertThat(request.context()).isEqualTo("CI pipeline #77");
        assertThat(request.mode()).isEqualTo(InteractionMode.AGENT);
        assertThat(request.modelName()).isEqualTo("qa-scheduled");
        assertThat(request.sessionId()).isEqualTo(sessionId);
        assertThat(request.ragOptions().topK()).isEqualTo(5);
        assertThat(request.ragOptions().similarityThreshold()).isEqualTo(0.73);
        assertThat(request.fileIds()).containsExactly(fileId);
        assertThat(request.knowledgePageIds()).containsExactly(pageId);
        assertThat(request.agentMentions()).hasSize(1);
        assertThat(request.agentMentions().get(0).id()).isEqualTo("test-quality-gate");
    }

    @Test
    void fallsBackToJobNameAndStableJobSession() {
        ScheduledJob job = job(900L, "Плановый анализ релиза");

        UniversalRequest first = ScheduledAgentRuntimeRequestInput.from(job, Map.of(), objectMapper).toRequest();
        UniversalRequest second = ScheduledAgentRuntimeRequestInput.from(job, Map.of(), objectMapper).toRequest();

        assertThat(first.query()).isEqualTo("Плановый анализ релиза");
        assertThat(first.sessionId()).isEqualTo(second.sessionId());
        assertThat(first.modelName()).isEmpty();
    }

    @Test
    void rejectsInvalidSessionIdWithTypedValidationFailure() {
        ScheduledJob job = job(901L, "Scheduled validation");

        assertThatThrownBy(() -> ScheduledAgentRuntimeRequestInput.from(
                job,
                Map.of("query", "Check schedule", "sessionId", "not-a-uuid"),
                objectMapper
        ))
                .isInstanceOf(ScheduledAgentRuntimeRequestValidationException.class)
                .hasMessageContaining("sessionId")
                .satisfies(error -> assertThat(((ScheduledAgentRuntimeRequestValidationException) error).fieldName())
                        .isEqualTo("sessionId"));
    }

    @Test
    void rejectsInvalidRagOptionsWithTypedValidationFailure() {
        ScheduledJob job = job(902L, "Scheduled validation");

        assertThatThrownBy(() -> ScheduledAgentRuntimeRequestInput.from(
                job,
                Map.of("query", "Check schedule", "ragOptions", Map.of("topK", "many")),
                objectMapper
        ))
                .isInstanceOf(ScheduledAgentRuntimeRequestValidationException.class)
                .hasMessageContaining("ragOptions")
                .satisfies(error -> assertThat(((ScheduledAgentRuntimeRequestValidationException) error).fieldName())
                        .isEqualTo("ragOptions"));
    }

    @Test
    void rejectsInvalidAgentMentionsWithTypedValidationFailure() {
        ScheduledJob job = job(903L, "Scheduled validation");

        assertThatThrownBy(() -> ScheduledAgentRuntimeRequestInput.from(
                job,
                Map.of("query", "Check schedule", "agentMentions", "not-a-list"),
                objectMapper
        ))
                .isInstanceOf(ScheduledAgentRuntimeRequestValidationException.class)
                .hasMessageContaining("agentMentions")
                .satisfies(error -> assertThat(((ScheduledAgentRuntimeRequestValidationException) error).fieldName())
                        .isEqualTo("agentMentions"));
    }

    private ScheduledJob job(Long id, String name) {
        ScheduledJob job = new ScheduledJob();
        job.setId(id);
        job.setName(name);
        return job;
    }
}
