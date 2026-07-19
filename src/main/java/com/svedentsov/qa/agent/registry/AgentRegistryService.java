package com.svedentsov.qa.agent.registry;

import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.registry.model.AgentContract;
import com.svedentsov.qa.agent.registry.model.AgentContractCatalog;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import com.svedentsov.qa.agent.registry.model.AgentPolicy;
import com.svedentsov.qa.agent.registry.model.AgentRuntimeSummary;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.aop.support.AopUtils;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class AgentRegistryService {

    private final Map<String, QaAgent> agentMap = new ConcurrentHashMap<>();
    private final Map<String, AgentDefinition> definitionMap = new ConcurrentHashMap<>();

    public void register(QaAgent agent) {
        Objects.requireNonNull(agent, "Agent bean must not be null");
        AgentDefinition definition = createDefinition(agent);
        String name = definition.name();
        agentMap.put(name, agent);
        definitionMap.put(name, definition);
    }

    public Optional<QaAgent> getAgent(String agentName) {
        return Optional.ofNullable(agentMap.get(agentName));
    }

    public Optional<AgentDefinition> getDefinition(String agentName) {
        return Optional.ofNullable(definitionMap.get(agentName));
    }

    public Collection<AgentDefinition> getAllAgents() {
        return definitionMap.values().stream()
                .sorted(Comparator.comparing(AgentDefinition::name))
                .collect(Collectors.toList());
    }

    public Map<String, AgentDefinition> getDefinitionMap() {
        return Map.copyOf(definitionMap);
    }

    /**
     * Получить всех агентов определенной категории.
     */
    public List<AgentDefinition> getAgentsByCategory(AgentCategory category) {
        return definitionMap.values().stream()
                .filter(def -> def.category() == category)
                .sorted(Comparator.comparing(AgentDefinition::name))
                .collect(Collectors.toList());
    }

    /**
     * Получить все уникальные категории агентов.
     */
    public Set<AgentCategory> getUsedCategories() {
        return definitionMap.values().stream()
                .map(AgentDefinition::category)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(AgentCategory.class)));
    }

    /**
     * Получить количество агентов по категориям.
     */
    public Map<AgentCategory, Long> getAgentCountByCategory() {
        return definitionMap.values().stream()
                .collect(Collectors.groupingBy(
                        def -> def.category() != null ? def.category() : AgentCategory.ANALYTICS,
                        Collectors.counting()
                ));
    }

    private AgentDefinition createDefinition(QaAgent agent) {
        Class<?> targetClass = AopUtils.getTargetClass(agent);
        AgentMetadata metadata = targetClass.getAnnotation(AgentMetadata.class);

        AgentLevel level = (metadata != null) ? metadata.level() : AgentLevel.L2;
        AgentCategory category = (metadata != null) ? metadata.category() : AgentCategory.ANALYTICS;
        List<String> tags = (metadata != null) ? Arrays.asList(metadata.tags()) : List.of();
        String promptTemplateName = (metadata != null && metadata.promptTemplateName() != null
                && !metadata.promptTemplateName().isBlank())
                ? metadata.promptTemplateName()
                : null;
        String version = metadata != null ? metadata.version() : "1.0.0";
        String owner = metadata != null ? metadata.owner() : "platform";
        boolean requiresApproval = metadata != null && metadata.requiresApproval();
        List<String> permissions = metadata != null ? normalize(metadata.permissions()) : List.of();
        List<String> tools = metadata != null && metadata.tools().length > 0
                ? normalize(metadata.tools())
                : inferTools(tags);
        AgentPolicy policy = new AgentPolicy(
                requiresApproval,
                riskLevel(metadata, level, category, permissions),
                permissions,
                metadata != null ? normalize(metadata.readScopes()) : List.of(),
                metadata != null ? normalize(metadata.writeScopes()) : List.of(),
                metadata != null ? normalize(metadata.externalIntegrations()) : List.of()
        );
        String contractId = metadata != null && metadata.contractId() != null && !metadata.contractId().isBlank()
                ? metadata.contractId().trim()
                : agent.getName() + "@" + version;

        Map<String, Object> declaredInputSchema = agent.getInputSchema();
        boolean ownsInputContract = declaredInputSchema != null && !declaredInputSchema.isEmpty();
        AgentContract baseContract = new AgentContract(
                contractId,
                "https://json-schema.org/draft/2020-12/schema",
                ownsInputContract
                        ? Map.copyOf(declaredInputSchema)
                        : AgentContract.defaultFor(agent.getName()).inputSchema(),
                AgentContract.defaultFor(agent.getName()).outputSchema()
        );

        AgentContract resolvedContract = ownsInputContract
                ? baseContract
                : AgentContractCatalog.enrich(agent.getName(), baseContract);

        return new AgentDefinition(
                agent.getName(),
                agent.getDescription(),
                targetClass.getName(),
                level,
                category,
                tags,
                promptTemplateName,
                version,
                owner,
                metadata != null ? metadata.lifecycleStatus() : com.svedentsov.qa.agent.registry.model.AgentLifecycleStatus.ACTIVE,
                resolvedContract,
                policy,
                tools,
                permissions,
                requiresApproval,
                AgentRuntimeSummary.empty(),
                null,
                null,
                null
        );
    }

    private List<String> normalize(String[] values) {
        if (values == null || values.length == 0) {
            return List.of();
        }
        return Arrays.stream(values)
                .filter(value -> value != null && !value.isBlank())
                .map(String::trim)
                .distinct()
                .toList();
    }

    private List<String> inferTools(List<String> tags) {
        if (tags == null || tags.isEmpty()) {
            return List.of();
        }
        return tags.stream()
                .filter(tag -> tag != null && tag.matches("(?i).*(tool|runner|checker|parser|builder|generator|fetcher|loader).*"))
                .distinct()
                .toList();
    }

    private String riskLevel(AgentMetadata metadata, AgentLevel level, AgentCategory category, List<String> permissions) {
        if (metadata != null && metadata.riskLevel() != null && !metadata.riskLevel().isBlank()) {
            return metadata.riskLevel().trim().toUpperCase(Locale.ROOT);
        }
        if (metadata != null && metadata.requiresApproval()) {
            return "HIGH";
        }
        if (level == AgentLevel.L5 || level == AgentLevel.L6) {
            return "HIGH";
        }
        if (category == AgentCategory.SECURITY || category == AgentCategory.INFRASTRUCTURE || !permissions.isEmpty()) {
            return "MEDIUM";
        }
        return "LOW";
    }
}
