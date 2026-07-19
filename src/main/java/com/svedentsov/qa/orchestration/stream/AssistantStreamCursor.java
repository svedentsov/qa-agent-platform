package com.svedentsov.qa.orchestration.stream;

import java.util.UUID;

public record AssistantStreamCursor(UUID streamId, UUID commandId, long sequence, boolean terminal) {
}
