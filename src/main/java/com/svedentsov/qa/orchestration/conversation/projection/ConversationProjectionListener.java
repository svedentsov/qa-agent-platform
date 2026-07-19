package com.svedentsov.qa.orchestration.conversation.projection;

import reactor.core.publisher.Mono;

interface ConversationProjectionListener {
    String consumerName();

    boolean supports(ConversationProjectionEventType eventType);

    Mono<Void> project(ConversationProjectionEvent event);
}
