package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;

import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Строит политику границы промпта для одного хода агентской среды.
 *
 * <p>Политика фиксирует, какие поверхности считаются неизменяемыми внутри текущего turn:
 * историю, память, системный промпт, индекс навыков и каталог возможностей. Это защита от
 * попыток модели "переписать" уже загруженный контекст вместо добавления наблюдений.</p>
 */
@Service
public class AgentRuntimePromptBoundaryPolicyService {

    public AgentRuntimePromptBoundaryPolicy build(
            UniversalRequest request,
            AgentRuntimeIsolationEnvelope envelope
    ) {
        UUID sessionId = request == null ? null : request.sessionId();
        InteractionMode mode = request == null ? null : request.mode();
        CapabilityProfile profile = envelope == null ? CapabilityProfile.from(request) : envelope.capabilityProfile();
        Map<String, Object> requestShape = requestShape(request, profile, envelope);
        return new AgentRuntimePromptBoundaryPolicy(
                boundaryId(sessionId, mode, requestShape),
                sessionId == null ? "stateless-turn" : "session-turn",
                sessionId != null,
                true,
                requestShape,
                immutablePayloadKeys(),
                immutableRuntimeSurfaces(),
                mutableTurnSurfaces(),
                reviewOnlyMutationActions(),
                "Считай этот ход неизменяемой границей промпта и сессии: не переписывай прошлые сообщения, снимок памяти, индекс навыков, системный промпт или каталог возможностей. Можно только добавлять наблюдения, использовать сжатие контекста как сводку только для чтения и создавать ожидающие предложения по изменениям долговременной памяти или навыков."
        );
    }

    private Map<String, Object> requestShape(
            UniversalRequest request,
            CapabilityProfile profile,
            AgentRuntimeIsolationEnvelope envelope
    ) {
        Map<String, Object> shape = new LinkedHashMap<>();
        shape.put("mode", request == null || request.mode() == null ? null : request.mode().name());
        shape.put("capabilityProfile", profile == null ? CapabilityProfile.CHAT.name() : profile.name());
        shape.put("runtimeMode", envelope == null || envelope.runtimeModeId().isBlank() ? null : envelope.runtimeModeId());
        shape.put("runtimeModeFingerprint", envelope == null || envelope.runtimeModeFingerprint().isBlank() ? null : envelope.runtimeModeFingerprint());
        shape.put("historyMessageCount", request == null || request.history() == null ? 0 : request.history().size());
        shape.put("agentMentionCount", request == null || request.agentMentions() == null ? 0 : request.agentMentions().size());
        shape.put("promptUsageCount", request == null || request.promptUsages() == null ? 0 : request.promptUsages().size());
        shape.put("fileCount", request == null || request.fileIds() == null ? 0 : request.fileIds().size());
        shape.put("knowledgePageCount", request == null || request.knowledgePageIds() == null ? 0 : request.knowledgePageIds().size());
        shape.put("contextPresent", request != null && request.context() != null && !request.context().isBlank());
        shape.put("modelPinned", request != null && request.modelName() != null && !request.modelName().isBlank());
        return shape;
    }

    private String boundaryId(UUID sessionId, InteractionMode mode, Map<String, Object> requestShape) {
        String scope = sessionId == null ? "stateless" : sessionId.toString();
        String modeName = mode == null ? "UNKNOWN" : mode.name();
        return "turn:%s:%s:h%s:a%s:p%s:f%s:k%s".formatted(
                scope,
                modeName,
                requestShape.getOrDefault("historyMessageCount", 0),
                requestShape.getOrDefault("agentMentionCount", 0),
                requestShape.getOrDefault("promptUsageCount", 0),
                requestShape.getOrDefault("fileCount", 0),
                requestShape.getOrDefault("knowledgePageCount", 0)
        );
    }

    private List<String> immutablePayloadKeys() {
        return List.of(
                "history",
                "agentMentions",
                "promptUsages",
                "modelName",
                AgentTurnContextBuilder.ISOLATION_ENVELOPE_KEY,
                AgentTurnContextBuilder.CAPABILITY_PROFILE_KEY,
                AgentTurnContextBuilder.RUNTIME_MODE_RESOLUTION_KEY,
                AgentTurnContextBuilder.RUNTIME_MODE_KEY,
                AgentTurnContextBuilder.RUNTIME_MODE_ID_KEY,
                AgentTurnContextBuilder.RUNTIME_MODE_FINGERPRINT_KEY,
                AgentTurnContextBuilder.MEMORY_SNAPSHOT_KEY,
                AgentTurnContextBuilder.EXPERIENCE_MEMORY_KEY,
                AgentTurnContextBuilder.SKILL_INDEX_KEY
        );
    }

    private List<String> immutableRuntimeSurfaces() {
        return List.of(
                "pastMessages",
                "systemPrompt",
                "toolCatalog",
                "capabilityProfile",
                "runtimeMode",
                "memorySnapshot",
                "experienceMemory",
                "skillIndex",
                "selectedCustomAgents"
        );
    }

    private List<String> mutableTurnSurfaces() {
        return List.of(
                AgentTurnContextBuilder.CONTEXT_COMPRESSION_KEY,
                "runtimeObservations",
                "plannerRepairObservations",
                "pendingRuntimeUpdateProposals"
        );
    }

    private List<String> reviewOnlyMutationActions() {
        return List.of(
                AgentRuntimeDecisionType.MEMORY_PROPOSE.name(),
                AgentRuntimeDecisionType.SKILL_UPDATE_PROPOSE.name()
        );
    }
}
