package com.svedentsov.qa.orchestration.conversation.projection;

enum ConversationProjectionStatus {
    PENDING,
    CLAIMED,
    RETRY_WAIT,
    PUBLISHED,
    DEAD_LETTER
}
