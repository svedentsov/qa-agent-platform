package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .IssueSeverity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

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
                new PushProfilePromptCompiler(contracts),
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
    void rejectsPromptsAboveTheModelTokenBudget() {
        var issues = compiler.lint("сложнопроверяемо ".repeat(1_200));

        assertThat(issues).anySatisfy(issue -> {
            assertThat(issue.severity()).isEqualTo(IssueSeverity.ERROR);
            assertThat(issue.code())
                    .isEqualTo("PROMPT_TOKEN_BUDGET_EXCEEDED");
        });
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
