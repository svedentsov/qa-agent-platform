package com.svedentsov.qa.assistant.contract.generated;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Generated from assistant-contract-v1.schema.json. Do not edit manually. */
public interface AssistantTurnCommandContract {
    UUID commandId();
    UUID sessionId();
    UUID parentTurnId();
    String text();
    String context();
    String model();
    String interactionMode();
    List<UUID> attachmentIds();
    List<UUID> knowledgeSourceIds();
    Map<String, String> attributes();
}
