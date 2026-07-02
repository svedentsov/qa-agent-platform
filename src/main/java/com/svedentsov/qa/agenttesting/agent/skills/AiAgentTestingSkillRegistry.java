package com.svedentsov.qa.agenttesting.agent.skills;

import com.svedentsov.qa.agenttesting.agent.core.AiAgentTestingCapability;
import com.svedentsov.qa.agenttesting.agent.tools.AiAgentTestingToolRegistry;
import com.svedentsov.qa.agenttesting.domain.model.AiAgentTestingLevel;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Slf4j
@Component
public class AiAgentTestingSkillRegistry {

    private final Map<String, AiAgentTestingSkill> skills = new ConcurrentHashMap<>();
    private final AiAgentTestingToolRegistry toolRegistry;

    public AiAgentTestingSkillRegistry(List<AiAgentTestingSkill> discoveredSkills, AiAgentTestingToolRegistry toolRegistry) {
        this.toolRegistry = toolRegistry;
        if (discoveredSkills != null) {
            discoveredSkills.forEach(this::register);
        }
        log.info("Реестр навыков тестирования AI-агентов инициализирован: {} навыков", skills.size());
    }

    public AiAgentTestingSkillRegistry register(AiAgentTestingSkill skill) {
        if (skill == null || skill.getName() == null || skill.getName().isBlank()) {
            log.warn("Попытка зарегистрировать навык тестирования AI-агентов с пустым именем");
            return this;
        }

        String name = skill.getName();
        if (skills.containsKey(name)) {
            log.warn("Навык '{}' уже зарегистрирован в реестре тестирования AI-агентов, заменяем", name);
        }
        skills.put(name, skill);
        return this;
    }

    public Optional<AiAgentTestingSkill> find(String name) {
        return Optional.ofNullable(skills.get(name));
    }

    public AiAgentTestingSkill get(String name) {
        return skills.get(name);
    }

    public boolean has(String name) {
        return name != null && skills.containsKey(name);
    }

    public boolean findPresent(String name) {
        return has(name);
    }

    public Collection<AiAgentTestingSkill> all() {
        return skills.values();
    }

    public Set<String> names() {
        return skills.keySet();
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
                        .collect(Collectors.toSet()))
                .orElse(Set.of());
    }

    public Map<String, com.svedentsov.qa.agenttesting.agent.tools.AiAgentTestingTool<?, ?>> toolsFor(String skillName) {
        return find(skillName)
                .map(skill -> toolRegistry.getTools(skill.getRequiredTools()))
                .orElse(Map.of());
    }

    public List<String> executableSkills() {
        return names().stream()
                .sorted()
                .filter(this::canExecute)
                .toList();
    }

    public long executableSkillCount() {
        return getSkillInfoList().stream().filter(SkillInfo::isReady).count();
    }

    public List<SkillInfo> getSkillInfoList() {
        return skills.values().stream()
                .map(skill -> new SkillInfo(
                        skill.getName(),
                        skill.getDescription(),
                        skill.getRequiredTools(),
                        missingTools(skill.getName())
                ))
                .sorted(Comparator.comparing(SkillInfo::name))
                .toList();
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

    public record SkillInfo(
            String name,
            String description,
            Set<String> requiredTools,
            Set<String> missingTools
    ) {
        public boolean isReady() {
            return missingTools == null || missingTools.isEmpty();
        }
    }
}
