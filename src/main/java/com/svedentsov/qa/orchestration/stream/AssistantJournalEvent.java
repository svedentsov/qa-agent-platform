package com.svedentsov.qa.orchestration.stream;

import java.util.UUID;

public record AssistantJournalEvent(
        UUID eventId,
        UUID streamId,
        long sequence,
        String eventType,
        String envelopeJson,
        boolean terminal
) {
}
