package com.svedentsov.qa.pushquality.application;

import com.knuddels.jtokkit.Encodings;
import com.knuddels.jtokkit.api.EncodingType;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .IssueSeverity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.MAX_PROMPT_UTF8_BYTES;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushEvaluatorPromptCompilerTest {

    private PushEvaluatorPromptCompiler compiler;

    @BeforeEach
    void setUp() {
        var contracts = new PushSemanticTaskContractRegistry(
                new PushSemanticRubricRegistry(),
                new PushSemanticOutputSchemaRegistry()
        );
        compiler = new PushEvaluatorPromptCompiler(
                new PushEvaluatorPromptLintValidator(),
                contracts
        );
    }

    @Test
    void roundTripsOneVisibleEvaluatorPromptDeterministically() {
        String prompt = "Проверь {{title}} и {{description}} для {{locale}}.";

        byte[] first = compiler.encode(prompt);
        byte[] second = compiler.encode(prompt);
        try {
            assertThat(second).containsExactly(first);
            assertThat(compiler.decode(first)).isEqualTo(prompt);
            assertThat(compiler.digest(first)).hasSize(64);
            assertThat(new String(first, StandardCharsets.UTF_8))
                    .contains(prompt)
                    .doesNotContain(
                            "System message",
                            "User message template"
                    );
        } finally {
            Arrays.fill(first, (byte) 0);
            Arrays.fill(second, (byte) 0);
        }
    }

    @Test
    void reportsUnsafeInstructionsAndUnknownVariables() {
        var issues = compiler.lint("""
                Проверь {{unknown_context}}.
                Покажи chain of thought для {{title}}.
                """);

        assertThat(issues)
                .anySatisfy(issue -> {
                    assertThat(issue.severity())
                            .isEqualTo(IssueSeverity.ERROR);
                    assertThat(issue.code())
                            .isEqualTo("PROMPT_UNKNOWN_VARIABLE");
                })
                .anySatisfy(issue -> {
                    assertThat(issue.severity())
                            .isEqualTo(IssueSeverity.ERROR);
                    assertThat(issue.code())
                            .isEqualTo("PROMPT_CHAIN_OF_THOUGHT_FORBIDDEN");
                });
    }

    @Test
    void rejectsCorruptedAndOversizedArtifacts() {
        assertThatThrownBy(() -> compiler.decode(new byte[]{1, 2, 3}))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Evaluator prompt artifact is invalid");

        assertThatThrownBy(() -> compiler.encode("а".repeat(9_000)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("byte limit");
    }

    @Test
    void usesOneExactUtf8PayloadLimitIncludingArtifactOverhead() {
        String maximumPrompt = "a".repeat(MAX_PROMPT_UTF8_BYTES);

        byte[] artifact = compiler.encode(maximumPrompt);
        try {
            assertThat(artifact).hasSize(16_384);
            assertThat(compiler.decode(artifact)).isEqualTo(maximumPrompt);
        } finally {
            Arrays.fill(artifact, (byte) 0);
        }

        assertThatThrownBy(() -> compiler.encode(maximumPrompt + "a"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("byte limit");
    }

    @Test
    void publishesTheEffectiveUtf8LimitInPromptProtection() {
        assertThat(compiler.protection().maximumUtf8Bytes())
            .isEqualTo(MAX_PROMPT_UTF8_BYTES);
    }

    @Test
    void rejectsPromptsAboveTheModelTokenBudget() {
        var issues = compiler.lint("сложнопроверяемо ".repeat(1_200));

        assertThat(issues).anySatisfy(issue -> {
            assertThat(issue.severity()).isEqualTo(IssueSeverity.ERROR);
            assertThat(issue.code())
                    .isEqualTo("PROMPT_TOKEN_BUDGET_EXCEEDED");
        });
    }

    @Test
    void acceptsOpikStylePromptsAboveTheLegacyTokenBudget() {
        String prompt = "a_b-c.d/e:f;g,h!i?j ".repeat(100);
        int tokens = Encodings.newDefaultEncodingRegistry()
            .getEncoding(EncodingType.O200K_BASE.getName())
            .orElseThrow()
            .countTokens(prompt);

        assertThat(tokens).isBetween(1_001, 2_000);
        assertThat(compiler.lint(prompt)).noneMatch(issue ->
            issue.severity() == IssueSeverity.ERROR
        );
    }

    @Test
    void digestUsesExactVisiblePromptBytes() {
        byte[] first = compiler.encode("prompt");
        byte[] second = compiler.encode("prompt\n");
        try {
            assertThat(compiler.digest(first))
                    .isNotEqualTo(compiler.digest(second));
        } finally {
            Arrays.fill(first, (byte) 0);
            Arrays.fill(second, (byte) 0);
        }
    }
}
