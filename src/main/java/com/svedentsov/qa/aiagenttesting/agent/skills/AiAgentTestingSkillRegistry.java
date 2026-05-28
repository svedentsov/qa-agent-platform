package com.svedentsov.qa.aiagenttesting.agent.skills;

import com.svedentsov.qa.aiagenttesting.agent.core.AiAgentTestingCapability;
import com.svedentsov.qa.aiagenttesting.agent.tools.AiAgentTestingToolRegistry;
import com.svedentsov.qa.aiagenttesting.domain.model.AiAgentTestingLevel;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Component
public class AiAgentTestingSkillRegistry {

    private final Map<String, AiAgentTestingSkill> skills = new ConcurrentHashMap<>();
    private final AiAgentTestingToolRegistry toolRegistry;

    public AiAgentTestingSkillRegistry(List<AiAgentTestingSkill> discoveredSkills, AiAgentTestingToolRegistry toolRegistry) {
        this.toolRegistry = toolRegistry;
        discoveredSkills.forEach(this::register);
        log.info("AI Agent Testing skill registry initialized with {} skills", skills.size());
    }

    public void register(AiAgentTestingSkill skill) {
        skills.put(skill.getName(), skill);
    }

    public Optional<AiAgentTestingSkill> find(String name) {
        return Optional.ofNullable(skills.get(name));
    }

    public Collection<AiAgentTestingSkill> all() {
        return skills.values();
    }

    public boolean canExecute(String skillName) {
        return find(skillName)
                .map(skill -> skill.getRequiredTools().stream().allMatch(toolRegistry::hasTool))
                .orElse(false);
    }

    public Set<String> missingTools(String skillName) {
        return find(skillName)
                .map(skill -> skill.getRequiredTools().stream()
                        .filter(name -> !toolRegistry.hasTool(name))
                        .collect(java.util.stream.Collectors.toSet()))
                .orElse(Set.of());
    }

    public Map<String, com.svedentsov.qa.aiagenttesting.agent.tools.AiAgentTestingTool<?, ?>> toolsFor(String skillName) {
        return find(skillName)
                .map(skill -> toolRegistry.getTools(skill.getRequiredTools()))
                .orElse(Map.of());
    }

    public List<AiAgentTestingCapability> capabilities() {
        return skills.values().stream()
                .map(skill -> new AiAgentTestingCapability(
                        skill.getName(),
                        skill.getDescription(),
                        AiAgentTestingLevel.L3_SPECIALIST,
                        skill.getDomain(),
                        skill.getSignals()
                ))
                .sorted(Comparator.comparing(AiAgentTestingCapability::name))
                .toList();
    }
}
