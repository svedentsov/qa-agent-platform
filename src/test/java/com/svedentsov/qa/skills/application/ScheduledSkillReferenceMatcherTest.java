package com.svedentsov.qa.skills.application;

import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.skills.api.dto.SkillDtos.SkillSummaryResponse;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ScheduledSkillReferenceMatcherTest {

    private final ScheduledSkillReferenceMatcher matcher = new ScheduledSkillReferenceMatcher();

    @Test
    void detectsEnabledScheduledJobReferencingSkillInParameters() {
        UUID skillId = UUID.randomUUID();
        ScheduledJob job = new ScheduledJob();
        job.setEnabled(true);
        job.setParameters("""
                {"agentMentions":[{"skills":[{"id":"%s","name":"Nightly Review"}]}]}
                """.formatted(skillId));

        assertThat(matcher.references(skill(skillId, "nightly-review", "Nightly Review"), job)).isTrue();
    }

    @Test
    void ignoresDisabledOrUnrelatedScheduledJobs() {
        UUID skillId = UUID.randomUUID();
        ScheduledJob disabled = new ScheduledJob();
        disabled.setEnabled(false);
        disabled.setParameters("{\"skillId\":\"%s\"}".formatted(skillId));
        ScheduledJob unrelated = new ScheduledJob();
        unrelated.setEnabled(true);
        unrelated.setParameters("{\"skillId\":\"another-skill\"}");

        SkillSummaryResponse skill = skill(skillId, "nightly-review", "Nightly Review");

        assertThat(matcher.references(skill, disabled)).isFalse();
        assertThat(matcher.references(skill, unrelated)).isFalse();
    }

    private SkillSummaryResponse skill(UUID id, String slug, String name) {
        OffsetDateTime now = OffsetDateTime.now();
        return new SkillSummaryResponse(
                id,
                slug,
                name,
                "description",
                "active",
                "workspace",
                "manual",
                null,
                null,
                UUID.randomUUID(),
                1,
                "hash",
                "valid",
                0,
                now,
                now
        );
    }
}
