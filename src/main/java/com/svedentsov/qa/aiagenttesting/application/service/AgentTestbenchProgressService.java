package com.svedentsov.qa.aiagenttesting.application.service;

import com.svedentsov.qa.aiagenttesting.api.dto.AgentTestbenchDtos.ProgressEventDto;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class AgentTestbenchProgressService {

    private final Sinks.Many<ProgressEventDto> eventSink = Sinks.many().replay().limit(200);
    private final Map<UUID, ProgressEventDto> latestEvents = new ConcurrentHashMap<>();

    public void emit(UUID runId, UUID scenarioVersionId, String status, String stage, int progress, String message) {
        ProgressEventDto event = new ProgressEventDto(
                runId,
                scenarioVersionId,
                status,
                stage,
                progress,
                message,
                OffsetDateTime.now()
        );
        latestEvents.put(runId, event);
        eventSink.tryEmitNext(event);
    }

    public Flux<ProgressEventDto> subscribeToRun(UUID runId) {
        ProgressEventDto latest = latestEvents.get(runId);
        Flux<ProgressEventDto> stream = eventSink.asFlux()
                .filter(event -> runId.equals(event.runId()));
        return latest != null
                ? Flux.concat(Flux.just(latest), stream.filter(event -> event.timestamp().isAfter(latest.timestamp())))
                : stream;
    }
}
