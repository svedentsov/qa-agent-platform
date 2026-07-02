package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.dto.SkillInvocationDto;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeSkillMetadataTest {

    @Test
    void fromSkillKeepsOnlyRedactedPlannerVisibleMetadata() {
        SkillInvocationDto skill = new SkillInvocationDto(
                "skill-inline",
                "API E2E skill",
                "Use this skill for long API E2E scenario design",
                "SECRET_SKILL_MD",
                "https://secret.example/skill.md",
                "v1",
                "version-1",
                "hash-1",
                "VALID",
                "LOCAL",
                List.of()
        );

        Map<String, Object> metadata = AgentRuntimeSkillMetadata
                .fromSkill(skill, "custom-qa", 24)
                .toMap();

        assertThat(metadata)
                .containsEntry("id", "skill-inline")
                .containsEntry("name", "API E2E skill")
                .containsEntry("description", "Use this skill for long...")
                .containsEntry("version", "v1")
                .containsEntry("versionId", "version-1")
                .containsEntry("contentHash", "hash-1")
                .containsEntry("validationStatus", "VALID")
                .containsEntry("sourceType", "LOCAL")
                .containsEntry("ownerAgent", "custom-qa")
                .containsEntry("fileCount", 0)
                .containsEntry("hasSkillMd", true)
                .containsEntry("contentRedacted", true)
                .containsEntry("lazyLoadRequired", true)
                .containsEntry("skillLifecyclePolicy", "progressive_disclosure")
                .containsEntry("writeRequiresProposal", true)
                .containsEntry("protectedPinnedGuard", true)
                .containsEntry("platformGateChecked", true);
        assertThat(metadata.toString())
                .doesNotContain("SECRET_SKILL_MD")
                .doesNotContain("https://secret.example/skill.md");
        assertThatThrownBy(() -> metadata.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void unresolvedReferenceKeepsReferencePolicyFlags() {
        Map<String, Object> metadata = AgentRuntimeSkillMetadata
                .unresolvedReference("persisted-skill", "custom-qa")
                .toMap();

        assertThat(metadata)
                .containsEntry("id", "persisted-skill")
                .containsEntry("name", "skill:persisted-skill")
                .containsEntry("ownerAgent", "custom-qa")
                .containsEntry("resolved", false)
                .containsEntry("contentRedacted", true)
                .containsEntry("lazyLoadRequired", true)
                .containsEntry("skillLifecyclePolicy", "progressive_disclosure")
                .containsEntry("writeRequiresProposal", true)
                .containsEntry("protectedPinnedGuard", true)
                .containsEntry("platformGateChecked", true);
    }

    @Test
    void redactsPlannerVisibleSkillMetadataBeforeExportingMap() {
        String secret = "TOKEN_SECRET_SKILL_METADATA_20260630";
        SkillInvocationDto skill = new SkillInvocationDto(
                "skill token=" + secret,
                "Skill password=" + secret,
                "Description authorization=Bearer " + secret,
                "SECRET_SKILL_MD",
                "https://secret.example/skill.md",
                "v1 token=" + secret,
                "version token=" + secret,
                "hash token=" + secret,
                "VALID token=" + secret,
                "LOCAL token=" + secret,
                List.of()
        );

        Map<String, Object> metadata = AgentRuntimeSkillMetadata
                .fromSkill(skill, "owner token=" + secret, 200)
                .toMap();
        Map<String, Object> unresolved = AgentRuntimeSkillMetadata
                .unresolvedReference("persisted token=" + secret, "owner token=" + secret)
                .toMap();

        assertThat(metadata.toString())
                .doesNotContain(secret)
                .doesNotContain("SECRET_SKILL_MD")
                .doesNotContain("https://secret.example/skill.md")
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(unresolved.toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(metadata)
                .containsEntry("contentRedacted", true)
                .containsEntry("lazyLoadRequired", true);
    }
}
