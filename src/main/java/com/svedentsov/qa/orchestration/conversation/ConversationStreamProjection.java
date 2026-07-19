package com.svedentsov.qa.orchestration.conversation;

import reactor.core.publisher.Mono;

/** Transactional public-stream projection of a canonical assistant commit. */
public interface ConversationStreamProjection {

    Mono<Void> committed(SaveTurnCommand command, TurnWriteResult result);
}
