package com.svedentsov.qa.orchestration.runtime.improvement.canary;

import reactor.core.publisher.Mono;

import static com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.*;

/** Выполняет идемпотентное восстановление базовой версии и возвращает настоящую квитанцию. */
public interface CanaryRollbackPort {

    Mono<RollbackReceipt> rollback(RollbackCommand command);
}
