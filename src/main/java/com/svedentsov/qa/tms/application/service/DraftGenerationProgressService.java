package com.svedentsov.qa.tms.application.service;

import com.svedentsov.qa.tms.api.dto.DraftGenerationDtos.DraftGenerationProgressEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Service
@Slf4j
public class DraftGenerationProgressService {

    private final Sinks.Many<DraftGenerationProgressEvent> eventSink = Sinks.many().replay().limit(100);
    private final Map<UUID, DraftGenerationProgressEvent> latestEvents = new ConcurrentHashMap<>();

    public void emit(UUID runId, UUID projectId, String status, String stage, int progress, String message) {
        DraftGenerationProgressEvent event = new DraftGenerationProgressEvent(
                runId,
                projectId,
                status,
                stage,
                Math.max(0, Math.min(100, progress)),
                message,
                OffsetDateTime.now()
        );
        latestEvents.put(runId, event);
        Sinks.EmitResult result = eventSink.tryEmitNext(event);
        if (result == Sinks.EmitResult.FAIL_NON_SERIALIZED) {
            eventSink.tryEmitNext(event);
        } else if (result.isFailure() && result != Sinks.EmitResult.FAIL_CANCELLED) {
            log.warn("Не удалось отправить событие генерации черновиков для прогона {}: {}", runId, result);
        }
    }

    public Flux<DraftGenerationProgressEvent> subscribeToRun(UUID runId) {
        DraftGenerationProgressEvent latest = latestEvents.get(runId);
        Flux<DraftGenerationProgressEvent> stream = eventSink.asFlux()
                .filter(event -> runId.equals(event.runId()));
        if (latest == null) {
            return stream;
        }
        return Flux.concat(
                Flux.just(latest),
                stream.filter(event -> event.timestamp().isAfter(latest.timestamp()))
        );
    }
}
