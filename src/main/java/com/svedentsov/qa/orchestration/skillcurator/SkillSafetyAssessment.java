package com.svedentsov.qa.orchestration.skillcurator;

import java.time.Instant;
import java.util.List;

/**
 * Результат safety-проверок кандидата перед созданием proposal.
 */
public record SkillSafetyAssessment(
    boolean safeToPropose,
    boolean containsSecrets,
    boolean containsPii,
    boolean promptInjectionRisk,
    boolean unsafeShellRisk,
    boolean externalIntegrationRisk,
    boolean hiddenInstructionRisk,
    String verdict,
    List<String> warnings,
    List<String> blockers,
    Instant checkedAt
) {
    public SkillSafetyAssessment {
        verdict = SkillCuratorCollections.text(verdict);
        warnings = SkillCuratorCollections.strings(warnings);
        blockers = SkillCuratorCollections.strings(blockers);
        if (checkedAt == null) {
            throw new IllegalArgumentException("Время проверки безопасности обязательно");
        }
    }
}
