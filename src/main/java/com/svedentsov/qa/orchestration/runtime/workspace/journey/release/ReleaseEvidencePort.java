package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import reactor.core.publisher.Mono;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseContracts.*;

/** Нейтральный читающий порт; адаптеры источников переводят свои документы в общий снимок. */
public interface ReleaseEvidencePort {
    JourneySource source();

    Mono<EvidenceReadResult> read(EvidenceQuery query);
}
