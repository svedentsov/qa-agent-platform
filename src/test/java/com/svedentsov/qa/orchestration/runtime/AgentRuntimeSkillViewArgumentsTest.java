package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeSkillViewArguments;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeSkillViewArgumentsTest {

    @Test
    void targetWinsOverArgumentAliases() {
        AgentRuntimeSkillViewArguments arguments = AgentRuntimeSkillViewArguments.from(
                AgentRuntimeDecision.skillView("  skill:from-target  ", Map.of(
                        "id", "skill:from-id",
                        "skillId", "skill:from-skill-id",
                        "name", "from-name"
                ), "need full skill")
        );

        assertThat(arguments.target()).isEqualTo("skill:from-target");
    }

    @Test
    void normalizesIdAliasWhenTargetIsMissing() {
        AgentRuntimeSkillViewArguments arguments = AgentRuntimeSkillViewArguments.from(
                new AgentRuntimeDecision(
                        AgentRuntimeDecisionType.SKILL_VIEW,
                        null,
                        Map.of("id", "  skill:from-id  "),
                        "need id alias"
                )
        );

        assertThat(arguments.target()).isEqualTo("skill:from-id");
    }

    @Test
    void normalizesLegacySkillIdAndNameAliases() {
        AgentRuntimeSkillViewArguments skillIdArguments = AgentRuntimeSkillViewArguments.from(
                new AgentRuntimeDecision(
                        AgentRuntimeDecisionType.SKILL_VIEW,
                        null,
                        Map.of("skillId", "  persisted-skill  "),
                        "need skillId alias"
                )
        );
        AgentRuntimeSkillViewArguments nameArguments = AgentRuntimeSkillViewArguments.from(
                new AgentRuntimeDecision(
                        AgentRuntimeDecisionType.SKILL_VIEW,
                        null,
                        Map.of("name", "  readable skill name  "),
                        "need name alias"
                )
        );

        assertThat(skillIdArguments.target()).isEqualTo("persisted-skill");
        assertThat(nameArguments.target()).isEqualTo("readable skill name");
    }

    @Test
    void keepsEmptyTargetWhenNoAliasIsPresent() {
        assertThat(AgentRuntimeSkillViewArguments.from(null).target()).isEmpty();
        assertThat(AgentRuntimeSkillViewArguments.from(new AgentRuntimeDecision(
                AgentRuntimeDecisionType.SKILL_VIEW,
                null,
                Map.of(),
                "missing target"
        )).target()).isEmpty();
    }
}
