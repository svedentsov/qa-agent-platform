package com.svedentsov.qa.agent.registry.model;

import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentLevel;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.List;

@Schema(description = "Runtime definition of a registered AI agent")
public record AgentDefinition(
        @NotBlank
        String name,

        @NotBlank
        String description,

        @NotBlank
        String implementationClass,

        @NotNull
        AgentLevel level,

        AgentCategory category,
        List<String> tags,
        String promptTemplateName,
        String version,
        String owner,
        AgentLifecycleStatus lifecycleStatus,
        AgentContract contract,
        AgentPolicy policy,
        List<String> tools,
        List<String> permissions,
        boolean requiresApproval,
        AgentRuntimeSummary runtime,
        String lastRunAt,
        String createdAt,
        String updatedAt
) {
    public AgentDefinition {
        tags = tags == null ? List.of() : List.copyOf(tags);
        tools = tools == null ? List.of() : List.copyOf(tools);
        permissions = permissions == null ? List.of() : List.copyOf(permissions);
        version = hasText(version) ? version.trim() : "1.0.0";
        owner = hasText(owner) ? owner.trim() : "platform";
        lifecycleStatus = lifecycleStatus == null ? AgentLifecycleStatus.ACTIVE : lifecycleStatus;
        contract = contract == null ? AgentContract.defaultFor(name) : contract;
        policy = policy == null ? AgentPolicy.none() : policy;
        runtime = runtime == null ? AgentRuntimeSummary.empty() : runtime;
    }

    public AgentDefinition(
            String name,
            String description,
            String implementationClass,
            AgentLevel level,
            AgentCategory category,
            List<String> tags,
            String promptTemplateName,
            String lastRunAt,
            String createdAt,
            String updatedAt
    ) {
        this(
                name,
                description,
                implementationClass,
                level,
                category,
                tags,
                promptTemplateName,
                "1.0.0",
                "platform",
                AgentLifecycleStatus.ACTIVE,
                AgentContract.defaultFor(name),
                AgentPolicy.none(),
                List.of(),
                List.of(),
                false,
                AgentRuntimeSummary.empty(),
                lastRunAt,
                createdAt,
                updatedAt
        );
    }

    public AgentDefinition(String name, String description, String implementationClass, AgentLevel level) {
        this(name, description, implementationClass, level, AgentCategory.ANALYTICS, List.of(), null, null, null, null);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
