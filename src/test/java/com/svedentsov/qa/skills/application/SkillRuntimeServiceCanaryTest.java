package com.svedentsov.qa.skills.application;

import com.svedentsov.qa.assistant.contract.AssistantSkillInvocation;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SkillRuntimeServiceCanaryTest {

    @Test
    void recordsOnlyVersionSelectedAtTheSingleRuntimeBoundary() {
        SkillService skillService = mock(SkillService.class);
        SkillValidationService validationService = mock(SkillValidationService.class);
        SkillRuntimeVersionSelector selector = mock(SkillRuntimeVersionSelector.class);
        UUID runId = UUID.randomUUID();
        UUID skillId = UUID.randomUUID();
        UUID baselineId = UUID.randomUUID();
        UUID candidateId = UUID.randomUUID();
        AssistantSkillInvocation baseline = invocation(skillId, baselineId, "baseline");
        AssistantSkillInvocation candidate = invocation(skillId, candidateId, "candidate");
        when(skillService.resolveSkillInvocationsUnrecorded(
                eq(List.of(skillId.toString())), eq("test-agent")))
                .thenReturn(Mono.just(List.of(baseline)));
        when(selector.select(any())).thenReturn(Mono.just(candidate));
        when(skillService.recordRunSnapshots(runId, "test-agent", List.of(candidate)))
                .thenReturn(Mono.empty());
        SkillRuntimeService service = new SkillRuntimeService(
                skillService, validationService, List.of(selector));

        StepVerifier.create(service.resolveForAgent(
                        "test-agent", List.of(skillId.toString()), List.of(), runId))
                .expectNext(List.of(candidate))
                .verifyComplete();

        verify(skillService).recordRunSnapshots(runId, "test-agent", List.of(candidate));
    }

    private AssistantSkillInvocation invocation(UUID skillId, UUID versionId, String content) {
        return new AssistantSkillInvocation(
                skillId.toString(), "skill", "description", content,
                null, "1", versionId.toString(),
                ("candidate".equals(content) ? "b" : "a").repeat(64),
                "valid", "runtime", List.of());
    }
}
