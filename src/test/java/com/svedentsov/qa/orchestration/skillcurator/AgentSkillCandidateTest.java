package com.svedentsov.qa.orchestration.skillcurator;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentSkillCandidateTest {

    @Test
    void candidateIsImmutable() {
        List<String> refs = new ArrayList<>(List.of("trajectory:1"));
        Map<String, Object> metadata = new HashMap<>();
        metadata.put("notes", new ArrayList<>(List.of("initial")));

        AgentSkillCandidate candidate = candidate(refs, metadata);
        refs.add("trajectory:2");
        metadata.put("new", "value");
        @SuppressWarnings("unchecked")
        List<String> nestedNotes = (List<String>) metadata.get("notes");
        nestedNotes.add("mutated");

        assertThat(candidate.evidence().evidenceRefs()).containsExactly("trajectory:1");
        assertThat(candidate.metadata()).doesNotContainKey("new");
        assertThat(candidate.metadata().get("notes")).isEqualTo(List.of("initial"));
        assertThatThrownBy(() -> candidate.evidence().evidenceRefs().add("trajectory:3"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> candidate.metadata().put("another", "value"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private AgentSkillCandidate candidate(List<String> refs, Map<String, Object> metadata) {
        Instant now = Instant.parse("2026-07-03T00:00:00Z");
        SkillScope scope = SkillScope.workspace("project", "test-design", Set.of("agent"), Set.of("AGENT"));
        return new AgentSkillCandidate(
                UUID.randomUUID(),
                "Reusable test design skill",
                "Candidate captures a reusable test design procedure.",
                """
                        # Reusable test design skill

                        ## When to use
                        Use for similar test design tasks.
                        """,
                CandidateSource.RUNTIME_TRAJECTORY,
                CandidateStatus.EXTRACTED,
                scope,
                new SkillEvidence(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        refs,
                        List.of("runtime_completed"),
                        "Successful redacted runtime evidence",
                        scope,
                        now
                ),
                null,
                null,
                SkillQualityScore.emptyDraft("not_scored"),
                metadata,
                now,
                now
        );
    }
}
