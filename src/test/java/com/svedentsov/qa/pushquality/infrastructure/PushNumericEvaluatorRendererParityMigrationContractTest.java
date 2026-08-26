package com.svedentsov.qa.pushquality.infrastructure;

import com.knuddels.jtokkit.Encodings;
import com.knuddels.jtokkit.api.EncodingType;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptLintValidator;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorRenderer;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.IssueSeverity;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorContent;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static com.svedentsov.qa.pushquality.infrastructure.PushMigrationContractJson.withoutRetiredLaunchInputs;

@Tag("push-quality-migration-contract")
class PushNumericEvaluatorRendererParityMigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V599__Create_lint_clean_numeric_evaluator_templates.sql"
    );
    private static final String START = "$pcqg_e11_v599$\n";
    private static final String END = "\n$pcqg_e11_v599$::jsonb";

    @Test
    void storesExactlyWhatTheProductionRendererBuildsForEveryTemplate()
        throws Exception {
        String migration = Files.readString(MIGRATION);
        int start = migration.indexOf(START);
        int end = migration.indexOf(END, start + START.length());
        assertThat(start).isGreaterThanOrEqualTo(0);
        assertThat(end).isGreaterThan(start);
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        JsonNode rows = mapper.readTree(
            migration.substring(start + START.length(), end)
        );
        PushGlobalEvaluatorRenderer renderer =
            new PushGlobalEvaluatorRenderer();
        PushEvaluatorPromptLintValidator lint =
            new PushEvaluatorPromptLintValidator();
        var encoding = Encodings.newDefaultEncodingRegistry()
            .getEncoding(EncodingType.O200K_BASE.getName())
            .orElseThrow();
        Set<String> codes = new HashSet<>();
        Set<String> digests = new HashSet<>();

        assertThat(rows.size()).isEqualTo(51);
        for (JsonNode row : rows) {
            String code = row.required("evaluatorCode").asText();
            GlobalEvaluatorContent content = mapper.treeToValue(
                row.required("content"),
                GlobalEvaluatorContent.class
            );
            RuntimeConfiguration runtime = mapper.treeToValue(
                withoutRetiredLaunchInputs(row.required("runtimeConfiguration")),
                RuntimeConfiguration.class
            );
            String rendered = renderer.render(code, content, runtime);
            String digest = artifactDigest(rendered);

            assertThat(codes.add(code)).as(code).isTrue();
            assertThat(rendered).as(code)
                .isEqualTo(row.required("compiledPrompt").asText())
                .doesNotContain(
                    "COMPLIANT",
                    "VIOLATION",
                    "REVIEW",
                    "ABSTAIN",
                    "SOURCE_EXCEPTION",
                    "TOVSRC-",
                    "evidenceIndex."
                );
            assertThat(rendered.getBytes(StandardCharsets.UTF_8).length)
                .as(code)
                .isLessThanOrEqualTo(16_384);
            assertThat(rendered.length()).as(code).isLessThanOrEqualTo(4_000);
            assertThat(encoding.countTokens(rendered)).as(code)
                .isLessThanOrEqualTo(1_000);
            assertThat(lint.lint(rendered)).as(code)
                .noneMatch(issue ->
                    issue.severity() == IssueSeverity.ERROR
                        && !"PROMPT_INTERNAL_EVALUATOR_CODE_FORBIDDEN".equals(
                            issue.code()
                        )
                );
            assertThat(row.required("promptDigest").asText())
                .isEqualTo(digest);
            assertThat(digests.add(digest)).as(code).isTrue();
        }
        assertThat(codes).hasSize(51);
        assertThat(digests).hasSize(51);
        assertThat(migration)
            .contains("definition.current_version_id=base.id")
            .contains("definition.production_version_id=base.id")
            .contains("version.compiled_prompt<>item->>'compiledPrompt'")
            .contains("convert_to('PQEV1','UTF8')")
            .doesNotContain("UPDATE push_evaluator_template_versions");
    }

    private static String artifactDigest(String value) throws Exception {
        byte[] prompt = value.getBytes(StandardCharsets.UTF_8);
        byte[] artifact = ByteBuffer.allocate(9 + prompt.length)
            .put(new byte[]{'P', 'Q', 'E', 'V', '1'})
            .putInt(prompt.length)
            .put(prompt)
            .array();
        return HexFormat.of().formatHex(
            MessageDigest.getInstance("SHA-256").digest(artifact)
        );
    }
}
