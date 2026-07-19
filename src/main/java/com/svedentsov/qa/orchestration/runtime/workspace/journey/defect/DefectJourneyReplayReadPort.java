package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Читает уже сохранённый результат до внешнего действия повторяемой команды.
 * Рабочая сборка обязана предоставить эту границу явно.
 */
public interface DefectJourneyReplayReadPort {

    Mono<DefectJourneyContracts.JourneySnapshot> findByIdempotencyKey(
        UUID journeyId,
        String idempotencyKey
    );
}
