package com.svedentsov.qa.orchestration.conversation;

import reactor.core.publisher.Mono;

/** Required durable lifecycle journal boundary for accepted and committed conversation turns. */
public interface ConversationJournal {

    Mono<Void> accepted(AcceptedUserTurn turn, String ownerUserId);

    Mono<Void> committed(
            SaveTurnCommand command,
            TurnWriteResult result,
            String ownerUserId
    );
}
