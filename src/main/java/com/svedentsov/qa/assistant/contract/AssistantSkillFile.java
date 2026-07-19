package com.svedentsov.qa.assistant.contract;

/** Text support file attached to a skill invocation. */
public record AssistantSkillFile(
        String path,
        String mimeType,
        String contentText,
        Long sizeBytes,
        String sha256
) {
}
