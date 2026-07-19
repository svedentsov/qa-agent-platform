package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import reactor.core.publisher.Mono;

/**
 * Создаёт дефект с ключом повторяемости и затем читает официальную запись трекера.
 */
public interface DefectTrackerGateway {

    Mono<DefectJourneyContracts.DefectHandle> create(
        DefectJourneyContracts.DefectCreateRequest request
    );

    Mono<DefectJourneyContracts.AuthoritativeDefect> fetchOfficial(
        DefectJourneyContracts.DefectHandle handle
    );
}
