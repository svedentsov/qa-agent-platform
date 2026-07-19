package com.svedentsov.qa.orchestration.runtime.improvement.canary;

import reactor.core.publisher.Mono;

import static com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.*;

/** Читает неизменяемое окно сравнения пробной и контрольной групп. */
public interface CanaryObservationPort {

    Mono<ObservationReadResult> read(ObservationQuery query);
}
