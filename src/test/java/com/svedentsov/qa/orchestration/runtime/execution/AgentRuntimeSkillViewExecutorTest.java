package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.SkillInvocationDto;
import com.svedentsov.qa.orchestration.dto.SkillInvocationFileDto;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeSkillViewExecutorTest {

    private final AgentRuntimeSkillViewExecutor executor = new AgentRuntimeSkillViewExecutor(null);

    @Test
    void executeLoadsInlineSkillWithoutRuntimeServiceAndKeepsTraceRedacted() {
        SkillInvocationDto skill = new SkillInvocationDto(
                "api-e2e",
                "API E2E",
                "Навык для сложных API E2E проверок",
                "# API E2E\nПроверь SECRET_INLINE_SKILL только в planner context.",
                "https://example.local/private-skill",
                "1.0",
                "version-1",
                "hash-123",
                "VALID",
                "INLINE",
                List.of(new SkillInvocationFileDto(
                        "examples/retry.md",
                        "text/markdown",
                        "Файл содержит SECRET_FILE_CONTEXT",
                        34L,
                        "file-hash"
                ))
        );
        AgentInvocationDto owner = new AgentInvocationDto(
                "custom-agent-1",
                "QA Agent",
                "Пользовательский QA агент",
                "Действуй как QA агент",
                "local-model",
                List.of(skill),
                List.of("api-e2e"),
                true
        );

        StepVerifier.create(executor.execute(
                        AgentRuntimeDecision.skillView("skill:api-e2e", Map.of("target", "skill:api-e2e"), "load skill"),
                        state(owner),
                        UUID.randomUUID()
                ))
                .assertNext(observation -> {
                    assertThat(observation.capabilityName()).isEqualTo("SKILL_VIEW");
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.details())
                            .containsEntry("capabilityName", "skill:api-e2e")
                            .containsEntry("ownerAgent", "custom-agent-1")
                            .containsEntry("id", "api-e2e")
                            .containsEntry("name", "API E2E")
                            .containsEntry("contentRedacted", true)
                            .containsEntry("sourceUrlRedacted", true)
                            .containsEntry("fileCount", 1);
                    assertThat(skillFiles(observation)).singleElement()
                            .satisfies(file -> assertThat(file)
                                    .containsEntry("path", "examples/retry.md")
                                    .containsEntry("contentRedacted", true)
                                    .doesNotContainKey("contentText"));
                    assertThat(observation.messageContent())
                            .doesNotContain("SECRET_INLINE_SKILL")
                            .doesNotContain("SECRET_FILE_CONTEXT");
                    assertThat(observation.plannerMessageContent())
                            .contains("SKILL.md")
                            .contains("examples/retry.md")
                            .contains("[скрыто]")
                            .doesNotContain("SECRET_INLINE_SKILL")
                            .doesNotContain("SECRET_FILE_CONTEXT");
                })
                .verifyComplete();
    }

    @Test
    void explicitSkillViewFailureIsTerminalWhenTargetIsUnavailable() {
        AgentRuntimeDecision decision = AgentRuntimeDecision.skillView(
                "skill:missing",
                Map.of(
                        "target", "skill:missing",
                        "terminalAnswer", true,
                        "terminalFailureReason", "EXPLICIT_SKILL_VIEW_FAILURE"
                ),
                "load explicit skill"
        );

        StepVerifier.create(executor.execute(decision, stateWithoutSkill(), UUID.randomUUID()))
                .assertNext(observation -> {
                    assertThat(observation.capabilityName()).isEqualTo("SKILL_VIEW");
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
                    assertThat(observation.summary()).isEqualTo("Целевой навык недоступен в текущем каталоге.");
                    assertThat(observation.details())
                            .containsEntry("target", "skill:missing")
                            .containsEntry("terminalAnswer", true)
                            .containsEntry("terminalAnswerReason", "EXPLICIT_SKILL_VIEW_FAILURE");
                })
                .verifyComplete();
    }

    @Test
    void scalarHelpersCoverBlankBudgetAndLanguageBoundaries() {
        assertThat(invoke("hasText", new Class<?>[]{String.class}, (Object) null)).isEqualTo(false);
        assertThat(invoke("hasText", new Class<?>[]{String.class}, " ")).isEqualTo(false);
        assertThat(invoke("hasText", new Class<?>[]{String.class}, "x")).isEqualTo(true);
        assertThat(invoke("safeText", new Class<?>[]{String.class}, (Object) null)).isEqualTo("");
        assertThat(invoke("safeText", new Class<?>[]{String.class}, "x")).isEqualTo("x");
        assertThat(invoke("length", new Class<?>[]{String.class}, (Object) null)).isEqualTo(0);
        assertThat(invoke("length", new Class<?>[]{String.class}, "abc")).isEqualTo(3);

        Map<String, String> languages = Map.of(
            "data.json", "json", "config.yml", "yaml", "config.yaml", "yaml",
            "Main.java", "java", "index.ts", "typescript", "view.tsx", "tsx",
            "README.md", "markdown", "file.bin", "");
        languages.forEach((path, expected) -> assertThat(invoke(
            "languageHint", new Class<?>[]{String.class}, path)).isEqualTo(expected));
        assertThat(invoke("languageHint", new Class<?>[]{String.class}, (Object) null)).isEqualTo("");

        StringBuilder omitted = new StringBuilder();
        invoke("appendBudgeted", new Class<?>[]{StringBuilder.class, String.class, int.class}, omitted, "abc", 0);
        assertThat(omitted).contains("[");
        StringBuilder complete = new StringBuilder();
        invoke("appendBudgeted", new Class<?>[]{StringBuilder.class, String.class, int.class}, complete, "abc", 3);
        assertThat(complete.toString()).isEqualTo("abc");
        StringBuilder truncated = new StringBuilder();
        invoke("appendBudgeted", new Class<?>[]{StringBuilder.class, String.class, int.class}, truncated, "abcdef", 3);
        assertThat(truncated).startsWith("abc").contains("[");

        StringBuilder lines = new StringBuilder();
        invoke("appendSkillLine", new Class<?>[]{StringBuilder.class, String.class, String.class}, lines, "id", " value ");
        invoke("appendSkillLine", new Class<?>[]{StringBuilder.class, String.class, String.class}, lines, "blank", " ");
        assertThat(lines.toString()).isEqualTo("id: value\n");
    }

    @Test
    void tokenMatchingAndSkillSelectionCoverEveryAlias() {
        assertThat(matchToken(null, "target")).isFalse();
        assertThat(matchToken("value", " ")).isFalse();
        assertThat(matchToken(" value ", "value")).isTrue();
        assertThat(matchToken("value", "skill:value")).isTrue();
        assertThat(matchToken("skill:value", "value")).isFalse();

        AgentCapability metadataId = capability("skill:api", AgentCapabilityType.SKILL, false,
            CapabilityAvailability.available(), Map.of("id", " api-id "));
        AgentCapability nameId = capability("skill:name-id", AgentCapabilityType.SKILL, false,
            CapabilityAvailability.available(), Map.of());
        AgentCapability missingId = capability("plain", AgentCapabilityType.SKILL, false,
            CapabilityAvailability.available(), Map.of());
        assertThat(invoke("selectedSkillId", new Class<?>[]{AgentCapability.class}, (Object) null)).isEqualTo("");
        assertThat(invoke("selectedSkillId", new Class<?>[]{AgentCapability.class}, metadataId)).isEqualTo("api-id");
        assertThat(invoke("selectedSkillId", new Class<?>[]{AgentCapability.class}, nameId)).isEqualTo("name-id");
        assertThat(invoke("selectedSkillId", new Class<?>[]{AgentCapability.class}, missingId)).isEqualTo("");

        SkillInvocationDto byId = skill("api-id", "other", "body", List.of());
        SkillInvocationDto byName = skill("other", "api-id", "body", List.of());
        assertThat(invoke("skillMatches", new Class<?>[]{SkillInvocationDto.class, AgentCapability.class}, null, metadataId))
            .isEqualTo(false);
        assertThat(invoke("skillMatches", new Class<?>[]{SkillInvocationDto.class, AgentCapability.class}, byId, null))
            .isEqualTo(false);
        assertThat(invoke("skillMatches", new Class<?>[]{SkillInvocationDto.class, AgentCapability.class}, byId, metadataId))
            .isEqualTo(true);
        assertThat(invoke("skillMatches", new Class<?>[]{SkillInvocationDto.class, AgentCapability.class}, byName, metadataId))
            .isEqualTo(true);
        assertThat(invoke("findSkill", new Class<?>[]{List.class, AgentCapability.class}, null, metadataId)).isNull();
        assertThat(invoke("findSkill", new Class<?>[]{List.class, AgentCapability.class}, List.of(), metadataId)).isNull();
        assertThat(invoke("findSkill", new Class<?>[]{List.class, AgentCapability.class},
            Arrays.asList(null, byId), metadataId)).isEqualTo(byId);
    }

    @Test
    void capabilityMatchingIsStrictAboutTypeApprovalAndAvailability() {
        AgentCapability matching = capability("skill:api", AgentCapabilityType.SKILL, false,
            CapabilityAvailability.available(), Map.of("id", "api-id", "name", "Pretty API"));
        assertThat(matchesCapability(null, "api")).isFalse();
        assertThat(matchesCapability(matching, " ")).isFalse();
        assertThat(matchesCapability(capability("skill:api", AgentCapabilityType.RUNTIME_ACTION, false,
            CapabilityAvailability.available(), Map.of()), "api")).isFalse();
        assertThat(matchesCapability(capability("skill:api", AgentCapabilityType.SKILL, true,
            CapabilityAvailability.available(), Map.of()), "api")).isFalse();
        assertThat(matchesCapability(capability("skill:api", AgentCapabilityType.SKILL, false,
            CapabilityAvailability.unavailable("off"), Map.of()), "api")).isFalse();
        assertThat(matchesCapability(matching, "skill:api")).isTrue();
        assertThat(matchesCapability(matching, "api")).isTrue();
        assertThat(matchesCapability(matching, "api-id")).isTrue();
        assertThat(matchesCapability(matching, "Pretty API")).isTrue();
        assertThat(matchesCapability(matching, "missing")).isFalse();
    }

    @Test
    void plannerRenderingHandlesNullFilesExtensionsAndBudgets() {
        List<SkillInvocationFileDto> files = Arrays.asList(
            null,
            file("a.json", "{}", null),
            file("b.yml", "x: 1", "hash"),
            file("c.java", "class C {}", "hash"),
            file("d.ts", "const x = 1", "hash"),
            file("e.tsx", "<X />", "hash"),
            file("f.md", "# title", "hash"),
            file("g.bin", "x".repeat(13_000), "hash"));
        String rendered = (String) invoke(
            "renderSkillForPlanner",
            new Class<?>[]{SkillInvocationDto.class},
            skill("skill", "Skill", "body", files));
        assertThat(rendered)
            .contains("```json", "```yaml", "```java", "```typescript", "```tsx", "```markdown")
            .contains("a.json", "g.bin")
            .doesNotContain("sha256: null");

        String oversized = (String) invoke(
            "renderSkillForPlanner",
            new Class<?>[]{SkillInvocationDto.class},
            skill("large", null, "x".repeat(81_000), List.of(file("late.md", "late", "hash"))));
        assertThat(oversized.length()).isGreaterThan(80_000);
        assertThat(oversized).contains("[");
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> skillFiles(AgentRuntimeObservation observation) {
        return (List<Map<String, Object>>) observation.details().get("files");
    }

    private AgentRuntimeState state(AgentInvocationDto owner) {
        UniversalRequest request = new UniversalRequest(
                "skill view",
                UUID.randomUUID(),
                null,
                null,
                List.of(),
                null,
                null,
                List.of(),
                List.of(),
                List.of(),
                List.of(owner),
                null,
                InteractionMode.AGENT
        );
        AgentCapability capability = new AgentCapability(
                "skill:api-e2e",
                AgentCapabilityType.SKILL,
                "Навык для API E2E",
                CapabilityProfile.AGENT,
                false,
                true,
                false,
                CapabilityAvailability.available(),
                Map.of("id", "api-e2e", "name", "API E2E", "ownerAgent", "custom-agent-1"),
                List.of("skill", "custom-agent-skill")
        );
        AgentCapabilityCatalog catalog = new AgentCapabilityCatalog(
                1,
                CapabilityProfile.AGENT,
                Instant.parse("2026-06-30T00:00:00Z"),
                List.of(),
                List.of(capability)
        );
        return new AgentRuntimeState(request, null, catalog, List.of(), 0);
    }

    private AgentRuntimeState stateWithoutSkill() {
        UniversalRequest request = new UniversalRequest(
                "skill view",
                UUID.randomUUID(),
                null,
                null,
                List.of(),
                null,
                null,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                null,
                InteractionMode.AGENT
        );
        AgentCapabilityCatalog catalog = new AgentCapabilityCatalog(
                1,
                CapabilityProfile.AGENT,
                Instant.parse("2026-06-30T00:00:00Z"),
                List.of(),
                List.of()
        );
        return new AgentRuntimeState(request, null, catalog, List.of(), 0);
    }

    private boolean matchToken(String value, String target) {
        return (boolean) invoke("matchesSkillToken", new Class<?>[]{String.class, String.class}, value, target);
    }

    private boolean matchesCapability(AgentCapability capability, String target) {
        return (boolean) invoke(
            "matchesSkillCapability",
            new Class<?>[]{AgentCapability.class, String.class}, capability, target);
    }

    private AgentCapability capability(
        String name,
        AgentCapabilityType type,
        boolean approval,
        CapabilityAvailability availability,
        Map<String, Object> metadata
    ) {
        return new AgentCapability(
            name, type, "description", CapabilityProfile.AGENT,
            false, true, approval, availability, metadata, List.of("skill"));
    }

    private SkillInvocationDto skill(
        String id,
        String name,
        String body,
        List<SkillInvocationFileDto> files
    ) {
        return new SkillInvocationDto(
            id, name, null, body, null, null, null, null, null, null, files);
    }

    private SkillInvocationFileDto file(String path, String content, String hash) {
        return new SkillInvocationFileDto(path, null, content, (long) content.length(), hash);
    }

    private Object invoke(String name, Class<?>[] parameterTypes, Object... arguments) {
        try {
            Method method = AgentRuntimeSkillViewExecutor.class.getDeclaredMethod(name, parameterTypes);
            method.setAccessible(true);
            return method.invoke(executor, arguments);
        } catch (InvocationTargetException error) {
            Throwable cause = error.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new AssertionError(cause);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }
}
