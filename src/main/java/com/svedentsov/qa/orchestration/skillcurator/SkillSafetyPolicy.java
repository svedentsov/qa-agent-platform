package com.svedentsov.qa.orchestration.skillcurator;

import java.util.List;

/**
 * Минимальная политика безопасности, которую утвержденный навык должен соблюдать при использовании.
 */
public record SkillSafetyPolicy(
        boolean approvalRequired,
        boolean externalWriteForbidden,
        boolean secretsForbidden,
        List<String> boundaries
) {
    public SkillSafetyPolicy {
        boundaries = SkillCuratorCollections.strings(boundaries);
    }

    public static SkillSafetyPolicy defaultPolicy() {
        return new SkillSafetyPolicy(true, true, true, List.of(
                "Не сохранять секреты и персональные данные",
                "Не расширять runtime permissions",
                "Не выполнять внешние записи без отдельного approval"
        ));
    }
}
