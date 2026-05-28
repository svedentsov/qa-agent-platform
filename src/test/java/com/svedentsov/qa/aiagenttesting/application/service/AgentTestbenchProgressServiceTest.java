package com.svedentsov.qa.aiagenttesting.application.service;

import com.svedentsov.qa.aiagenttesting.api.dto.AgentTestbenchDtos.ProgressEventDto;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.util.UUID;

class AgentTestbenchProgressServiceTest {

    private final AgentTestbenchProgressService service = new AgentTestbenchProgressService();

    @Test
    void subscribeToRunReceivesLatestAndNextEventsForRun() {
        UUID runId = UUID.randomUUID();
        UUID scenarioVersionId = UUID.randomUUID();

        service.emit(runId, scenarioVersionId, "QUEUED", "QUEUED", 0, "queued");

        StepVerifier.create(service.subscribeToRun(runId).take(2))
                .expectNextMatches(event -> matches(event, runId, "QUEUED", 0))
                .then(() -> service.emit(runId, scenarioVersionId, "RUNNING", "BUILD_INPUT", 16, "input"))
                .expectNextMatches(event -> matches(event, runId, "BUILD_INPUT", 16))
                .verifyComplete();
    }

    @Test
    void subscribeToRunIgnoresEventsForOtherRuns() {
        UUID runId = UUID.randomUUID();
        UUID otherRunId = UUID.randomUUID();
        UUID scenarioVersionId = UUID.randomUUID();

        StepVerifier.create(service.subscribeToRun(runId).take(1))
                .then(() -> service.emit(otherRunId, scenarioVersionId, "RUNNING", "BUILD_INPUT", 24, "other run"))
                .then(() -> service.emit(runId, scenarioVersionId, "RUNNING", "CALL_MODEL", 48, "target run"))
                .expectNextMatches(event -> matches(event, runId, "CALL_MODEL", 48))
                .verifyComplete();
    }

    private boolean matches(ProgressEventDto event, UUID runId, String stage, int progress) {
        return runId.equals(event.runId())
                && stage.equals(event.stage())
                && progress == event.progress();
    }
}
