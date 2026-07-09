package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import com.svedentsov.qa.orchestration.dto.SkillInvocationDto;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Строит безопасный индекс навыков из custom-agent mentions.
 *
 * <p>Сервис поддерживает постепенное раскрытие: публикует id/name/hash/summary,
 * ограничивает размер списка и помечает содержимое навыка как скрытое, чтобы агентская среда
 * не подмешивала полный skill.md в общий промпт без отдельного действия.</p>
 */
@Component
public class AgentRuntimeSkillIndexService {

    private static final int MAX_SKILLS = 40;
    private static final int MAX_DESCRIPTION_CHARS = 320;

    public AgentRuntimeSkillIndex index(UniversalRequest request) {
        if (request == null || request.agentMentions() == null || request.agentMentions().isEmpty()) {
            return AgentRuntimeSkillIndex.empty();
        }
        List<Map<String, Object>> skills = new java.util.ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        int unresolvedSkillIdCount = 0;
        for (AgentInvocationDto mention : request.agentMentions()) {
            if (mention == null || !mention.isCustomAgent()) {
                continue;
            }
            String ownerAgent = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(mention.id(), mention.name(), "custom-agent");
            if (mention.skills() != null) {
                for (SkillInvocationDto skill : mention.skills()) {
                    if (skill == null || skills.size() >= MAX_SKILLS) {
                        continue;
                    }
                    String key = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(skill.id(), skill.name(), "inline-skill");
                    if (seen.add(ownerAgent + "|" + key)) {
                        skills.add(skillMetadata(skill, ownerAgent));
                    }
                }
            }
            if (mention.skillIds() != null) {
                for (String skillId : mention.skillIds()) {
                    if (skillId == null || skillId.isBlank() || skills.size() >= MAX_SKILLS) {
                        continue;
                    }
                    unresolvedSkillIdCount++;
                    String normalizedId = skillId.trim();
                    if (seen.add(ownerAgent + "|" + normalizedId)) {
                        skills.add(skillReferenceMetadata(normalizedId, ownerAgent));
                    }
                }
            }
        }
        if (skills.isEmpty()) {
            return AgentRuntimeSkillIndex.empty();
        }
        return new AgentRuntimeSkillIndex(skills.size(), unresolvedSkillIdCount, true, skills);
    }

    private Map<String, Object> skillMetadata(SkillInvocationDto skill, String ownerAgent) {
        return AgentRuntimeSkillMetadata.fromSkill(skill, ownerAgent, MAX_DESCRIPTION_CHARS).toMap();
    }

    private Map<String, Object> skillReferenceMetadata(String skillId, String ownerAgent) {
        return AgentRuntimeSkillMetadata.unresolvedReference(skillId, ownerAgent).toMap();
    }
}
