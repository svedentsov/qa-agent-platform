package com.example.ragollama.agent.copilot;

import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CachePut;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class CopilotSessionService {

    @Cacheable(value = "copilot_sessions", key = "#sessionId")
    public CopilotSession getSession(UUID sessionId) {
        return new CopilotSession();
    }

    @CachePut(value = "copilot_sessions", key = "#sessionId")
    public CopilotSession updateSession(UUID sessionId, CopilotSession session) {
        return session;
    }

    public UUID getOrCreateSessionId(UUID sessionId) {
        return (sessionId != null) ? sessionId : UUID.randomUUID();
    }
}
