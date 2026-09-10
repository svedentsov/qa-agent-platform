package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorCloneContracts.CloneSource;
import reactor.core.publisher.Mono;

/** Commands are serialized inside the caller's reactive transaction. */
public interface PushGlobalEvaluatorClonePort {
    Mono<Void> lockCommand(String actorId, String keyHash);
    Mono<StoredClone> findCommand(String actorId, String keyHash);
    Mono<CloneSource> findSource(String evaluatorCode);
    Mono<CloneSource> save(CloneSource source, String keyHash, String requestFingerprint);

    record StoredClone(CloneSource source, String requestFingerprint) { }
}
