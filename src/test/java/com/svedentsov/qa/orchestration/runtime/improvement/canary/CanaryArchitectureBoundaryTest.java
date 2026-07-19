package com.svedentsov.qa.orchestration.runtime.improvement.canary;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CanaryArchitectureBoundaryTest {

    @Test
    void packageDependsOnNeutralPortsInsteadOfLearningImplementations() throws Exception {
        Path root = Path.of(
            "src/main/java/com/svedentsov/qa/orchestration/runtime/improvement/canary");
        assertTrue(Files.isDirectory(root));
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                String source = Files.readString(file);
                assertFalse(source.contains("runtime.learning."), file.toString());
                assertFalse(source.contains("runtime.postrun."), file.toString());
                assertFalse(source.contains("AgentLearningEvaluation"), file.toString());
                assertFalse(source.contains("AgentLearningCandidate"), file.toString());
                assertFalse(source.contains("AgentLearningPromotion"), file.toString());
            }
        }
    }

    @Test
    void skillRuntimeUsesNeutralSelectorWhileLearningOwnsCanaryImplementation() throws Exception {
        String skillRuntime = Files.readString(Path.of(
            "src/main/java/com/svedentsov/qa/skills/application/SkillRuntimeService.java"));
        String selector = Files.readString(Path.of(
            "src/main/java/com/svedentsov/qa/skills/application/SkillRuntimeVersionSelector.java"));
        String implementation = Files.readString(Path.of(
            "src/main/java/com/svedentsov/qa/orchestration/runtime/learning/AgentLearningSkillCanaryExecutor.java"));

        assertTrue(skillRuntime.contains("SkillRuntimeVersionSelector"));
        assertFalse(skillRuntime.contains("com.svedentsov.qa.orchestration"));
        assertFalse(selector.contains("com.svedentsov.qa.orchestration"));
        assertTrue(implementation.contains("implements SkillRuntimeVersionSelector"));
        assertTrue(implementation.contains("canaryService.execute("));
        assertTrue(implementation.contains("skill-version://"));
    }
}
