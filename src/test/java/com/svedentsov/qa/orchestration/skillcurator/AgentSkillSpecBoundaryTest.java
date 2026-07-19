package com.svedentsov.qa.orchestration.skillcurator;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class AgentSkillSpecBoundaryTest {
    private final SkillBody body = mock(SkillBody.class);
    private final SkillScope scope = mock(SkillScope.class);
    private final SkillQualityScore quality = mock(SkillQualityScore.class);
    private final SkillProvenance provenance = mock(SkillProvenance.class);

    @Test
    void normalizesDefaultsAndSnapshotsSuppliedValues() {
        AgentSkillSpec defaults = spec("name", " ", null, null, body, scope, null, quality, provenance, null);
        assertThat(defaults.version()).isEqualTo("0.1.0");
        assertThat(defaults.safety()).isNotNull();
        assertThat(defaults.metadata()).isEmpty();

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("key", "value");
        SkillSafetyPolicy safety = mock(SkillSafetyPolicy.class);
        AgentSkillSpec supplied = spec(
            " name ", " 1.2.3 ", " DOMAIN ", "description",
            body, scope, safety, quality, provenance, metadata);
        metadata.put("late", true);
        assertThat(supplied.displayName()).isEqualTo("name");
        assertThat(supplied.version()).isEqualTo("1.2.3");
        assertThat(supplied.domain()).isEqualTo("domain");
        assertThat(supplied.safety()).isSameAs(safety);
        assertThat(supplied.metadata()).containsOnlyKeys("key").containsEntry("key", "value");
    }

    @Test
    void rejectsEveryRequiredCollaboratorAndBlankDisplayName() {
        assertThatThrownBy(() -> spec(" ", "1", "domain", "description", body, scope, null, quality, provenance, null))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> spec("name", "1", "domain", "description", null, scope, null, quality, provenance, null))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> spec("name", "1", "domain", "description", body, null, null, quality, provenance, null))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> spec("name", "1", "domain", "description", body, scope, null, null, provenance, null))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> spec("name", "1", "domain", "description", body, scope, null, quality, null, null))
            .isInstanceOf(IllegalArgumentException.class);
    }

    private AgentSkillSpec spec(
        String displayName, String version, String domain, String description,
        SkillBody body, SkillScope scope, SkillSafetyPolicy safety,
        SkillQualityScore quality, SkillProvenance provenance, Map<String, Object> metadata
    ) {
        return new AgentSkillSpec(
            "skill-id", displayName, description, domain, version,
            body, scope, safety, quality, provenance, metadata);
    }
}
