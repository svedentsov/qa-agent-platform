package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.assistant.contract.AssistantSafePathPolicy;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AssistantSafePathPolicyTest {

    private final AssistantSafePathPolicy validator = new AssistantSafePathPolicy();

    @Test
    void acceptsSafeNamesAndRejectsReservedOrPathLikeNames() {
        assertThat(validator.validateName("agent-profile_01.md", "name").accepted()).isTrue();

        assertRejected(validator.validateName(" ", "name"), "blank");
        assertRejected(validator.validateName("bad name", "name"), "unsupported-characters");
        assertRejected(validator.validateName(".", "name"), "dot-segment");
        assertRejected(validator.validateName("CON", "name"), "reserved-name");
        assertRejected(validator.validateName("../profile", "name"), "unsupported-characters");
        assertRejected(validator.validateName("C:/temp/profile", "name"), "unsupported-characters");
    }

    @Test
    void resolvesOnlyRelativePathsInsideRoot() {
        Path root = Path.of("build", "safe-root");

        AssistantSafePathPolicy.SafePathDecision accepted =
                validator.resolveUnderRoot(root, "profiles/main.agent.md", "profilePath");
        AssistantSafePathPolicy.SafePathDecision rejected =
                validator.resolveUnderRoot(root, "../outside.agent.md", "profilePath");

        assertThat(accepted.accepted()).isTrue();
        assertThat(accepted.normalized()).endsWith(Path.of("build", "safe-root", "profiles", "main.agent.md").toString());
        assertThat(rejected.accepted()).isFalse();
        assertThat(rejected.reason()).isEqualTo("outside-root");
        assertThatThrownBy(rejected::requireAccepted)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Небезопасное значение поля profilePath: путь выходит за пределы корневого каталога.");
    }

    @Test
    void rejectsUnsafeRootResolutionInputsWithStableReasonCodes() {
        Path root = Path.of("build", "safe-root");

        assertRejected(validator.resolveUnderRoot(null, "profiles/main.md", "profilePath"), "missing-root");
        assertRejected(validator.resolveUnderRoot(root, " ", "profilePath"), "blank");
        assertRejected(validator.resolveUnderRoot(root, "C:/temp/profile.md", "profilePath"), "path-syntax");
        assertRejected(validator.resolveUnderRoot(root, "../outside.md", "profilePath"), "outside-root");
        assertRejected(validator.resolveUnderRoot(root, "profiles/../outside.md", "profilePath"), "dot-segment");
        assertRejected(validator.resolveUnderRoot(root, "profiles/\0/secret.md", "profilePath"), "path-syntax");
    }

    @Test
    void normalizesArchiveMembersWithoutTraversalOrBackslashes() {
        assertThat(validator.normalizeArchiveMember("skills/review/SKILL.md", "path").accepted()).isTrue();

        assertRejected(validator.normalizeArchiveMember(" ", "path"), "blank");
        assertRejected(validator.normalizeArchiveMember("skills\\review\\SKILL.md", "path"), "backslash");
        assertRejected(validator.normalizeArchiveMember("skills/../secret.txt", "path"), "dot-segment");
        assertRejected(validator.normalizeArchiveMember("/absolute.txt", "path"), "path-syntax");
        assertRejected(validator.normalizeArchiveMember("skills//SKILL.md", "path"), "dot-segment");
        assertRejected(validator.normalizeArchiveMember("CON/SKILL.md", "path"), "reserved-name");
    }

    private void assertRejected(AssistantSafePathPolicy.SafePathDecision decision, String reason) {
        assertThat(decision.accepted()).isFalse();
        assertThat(decision.reason()).isEqualTo(reason);
    }
}
