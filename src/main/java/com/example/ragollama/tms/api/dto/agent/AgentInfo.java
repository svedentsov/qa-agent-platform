package com.example.ragollama.tms.api.dto.agent;

import com.example.ragollama.agent.AgentMetadata;

import java.util.Arrays;
import java.util.List;

/**
 * Информация об AI-агенте.
 */
public record AgentInfo(
        String name,
        String description,
        String level,
        List<String> categories,
        boolean requiresApproval
) {
    public AgentInfo(String name, String description, String level, List<String> categories, boolean requiresApproval) {
        this.name = name;
        this.description = description;
        this.level = level;
        this.categories = categories;
        this.requiresApproval = requiresApproval;
    }

    /**
     * Создаёт AgentInfo из аннотации AgentMetadata.
     *
     * @param metadata аннотация с метаданными агента
     * @return AgentInfo
     */
    public static AgentInfo fromMetadata(AgentMetadata metadata) {
        return new AgentInfo(
                metadata.name(),
                metadata.description(),
                metadata.level().name(),
                Arrays.asList(metadata.categories()),
                metadata.requiresApproval()
        );
    }
}