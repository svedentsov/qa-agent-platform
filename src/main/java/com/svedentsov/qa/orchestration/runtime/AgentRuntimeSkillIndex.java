package com.svedentsov.qa.orchestration.runtime;

import java.util.List;
import java.util.Map;

/**
 * Redacted index навыков, доступных упомянутым custom-агентам в текущем запросе.
 *
 * <p>Индекс хранит только метаданные и признаки отложенной загрузки/политики предложений; полный
 * skill.md не попадает в промпт планировщика до явного {@code SKILL_VIEW}.</p>
 */
public record AgentRuntimeSkillIndex(
        int skillCount,
        int unresolvedSkillIdCount,
        boolean contentRedacted,
        List<Map<String, Object>> skills
) {

    public AgentRuntimeSkillIndex {
        skills = List.copyOf(skills == null ? List.of() : skills);
    }

    public static AgentRuntimeSkillIndex empty() {
        return new AgentRuntimeSkillIndex(0, 0, true, List.of());
    }
}
