package com.svedentsov.qa.orchestration.skillcurator;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SkillScopeTest {

    @Test
    void normalizesCollectionsAndKeepsThemImmutable() {
        SkillScope scope = new SkillScope(
                "project",
                "Test-Design",
                Set.of("Agent-B", "agent-a"),
                Set.of("QA", "qa"),
                Set.of("agent", "chat"),
                false
        );

        assertThat(scope.domain()).isEqualTo("test-design");
        assertThat(scope.tags()).containsExactlyInAnyOrder("qa");
        assertThat(scope.allowedRuntimeModes()).containsExactlyInAnyOrder("AGENT", "CHAT");
        assertThatThrownBy(() -> scope.tags().add("new")).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void detectsGlobalScopeExpansion() {
        SkillScope source = SkillScope.workspace("project", "test-design", Set.of("agent"), Set.of("AGENT"));
        SkillScope proposed = new SkillScope("project", "test-design", Set.of("agent"), Set.of("qa"), Set.of("AGENT"), true);

        assertThat(proposed.isWithin(source)).isFalse();
    }
}
