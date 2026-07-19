package com.svedentsov.qa.orchestration.runtime.improvement.canary;

import reactor.core.publisher.Mono;

import static com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.*;

/** Проверяет аварийное полномочие администратора по доверенной серверной квитанции. */
public interface EmergencyStopVerifier {

    Mono<VerifiedEmergencyStop> verify(EmergencyStopClaim claim);
}
