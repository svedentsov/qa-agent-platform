package com.svedentsov.qa.pushquality.application;

import com.knuddels.jtokkit.Encodings;
import com.knuddels.jtokkit.api.Encoding;
import com.knuddels.jtokkit.api.EncodingType;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptLintContracts.EvaluatorPromptSlotLintIssue;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.IssueSeverity;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.RawPromptSlot;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.PromptProtection;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import org.springframework.stereotype.Component;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.SAFETY_ENVELOPE_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.MAX_PROMPT_UTF8_BYTES;
import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.MODEL_BINDING_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.PROMPT_TOKEN_BUDGET;
import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;

/**
 * Codec, lint and supported contract metadata for one evaluator prompt.
 */
@Component
public final class PushEvaluatorPromptCompiler {

    public static final String VERSION = "push-evaluator-prompt-compiler-v1";
    private static final byte[] MAGIC = new byte[]{'P', 'Q', 'E', 'V', '1'};
    private static final int HEADER_BYTES = MAGIC.length + Integer.BYTES;
    private static final int MAX_ARTIFACT_BYTES =
        HEADER_BYTES + MAX_PROMPT_UTF8_BYTES;
    private static final List<String> ALLOWED_VARIABLES = List.of(
        "title",
        "description"
    );
    private static final Encoding MODEL_ENCODING = Encodings
        .newDefaultEncodingRegistry()
        .getEncoding(EncodingType.O200K_BASE.getName())
        .orElseThrow(() -> new IllegalStateException(
            "o200k_base encoding is unavailable"
        ));

    private final PushEvaluatorPromptLintValidator lint;
    private final PushSemanticTaskContractRegistry taskContracts;

    public PushEvaluatorPromptCompiler(
        PushEvaluatorPromptLintValidator lint,
        PushSemanticTaskContractRegistry taskContracts
    ) {
        this.lint = Objects.requireNonNull(lint, "lint");
        this.taskContracts = Objects.requireNonNull(
            taskContracts,
            "taskContracts"
        );
    }

    public List<EvaluatorPromptSlotLintIssue> lint(String promptTemplate) {
        return lint(promptTemplate, Set.of(), null);
    }

    public List<EvaluatorPromptSlotLintIssue> lint(
        String promptTemplate,
        Set<ReferenceType> requiredReferenceTypes,
        RuntimeConfiguration runtimeConfiguration
    ) {
        String prompt = Objects.requireNonNull(
            promptTemplate,
            "promptTemplate"
        );
        java.util.ArrayList<EvaluatorPromptSlotLintIssue> issues =
            new java.util.ArrayList<>(lint.lint(
                prompt,
                requiredReferenceTypes,
                runtimeConfiguration
            ).stream()
                .map(issue -> new EvaluatorPromptSlotLintIssue(
                    RawPromptSlot.SYSTEM_INSTRUCTION,
                    issue.severity(),
                    issue.code(),
                    issue.line(),
                    issue.column(),
                    issue.message(),
                    issue.correction()
                ))
                .toList());
        if (MODEL_ENCODING.countTokens(prompt) > PROMPT_TOKEN_BUDGET) {
            issues.add(new EvaluatorPromptSlotLintIssue(
                RawPromptSlot.SYSTEM_INSTRUCTION,
                IssueSeverity.ERROR,
                "PROMPT_TOKEN_BUDGET_EXCEEDED",
                1,
                1,
                "Промпт превышает допустимый размер для модели.",
                "Сократите текст промпта."
            ));
        }
        return List.copyOf(issues);
    }

    public byte[] encode(String promptTemplate) {
        byte[] prompt = Objects.requireNonNull(
            promptTemplate,
            "promptTemplate"
        ).getBytes(StandardCharsets.UTF_8);
        if (prompt.length > MAX_PROMPT_UTF8_BYTES) {
            Arrays.fill(prompt, (byte) 0);
            throw new IllegalArgumentException(
                "Evaluator prompt exceeds byte limit"
            );
        }
        try {
            return ByteBuffer.allocate(HEADER_BYTES + prompt.length)
                .put(MAGIC)
                .putInt(prompt.length)
                .put(prompt)
                .array();
        } finally {
            Arrays.fill(prompt, (byte) 0);
        }
    }

    public String decode(byte[] plaintext) {
        Objects.requireNonNull(plaintext, "plaintext");
        if (plaintext.length < HEADER_BYTES
            || plaintext.length > MAX_ARTIFACT_BYTES) {
            throw invalidArtifact();
        }
        ByteBuffer buffer = ByteBuffer.wrap(plaintext);
        byte[] magic = new byte[MAGIC.length];
        buffer.get(magic);
        int length = buffer.getInt();
        if (!Arrays.equals(magic, MAGIC)
            || length < 1
            || length != buffer.remaining()) {
            throw invalidArtifact();
        }
        byte[] prompt = new byte[length];
        buffer.get(prompt);
        try {
            return StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(prompt))
                .toString();
        } catch (CharacterCodingException error) {
            throw invalidArtifact();
        } finally {
            Arrays.fill(prompt, (byte) 0);
        }
    }

    public String digest(byte[] plaintext) {
        Objects.requireNonNull(plaintext, "plaintext");
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(plaintext)
            );
        } catch (Exception error) {
            throw new IllegalStateException(
                "Could not hash evaluator prompt",
                error
            );
        }
    }

    public PromptProtection protection(SemanticTaskType taskType) {
        var contract = taskContracts.require(taskType);
        return new PromptProtection(
            SAFETY_ENVELOPE_VERSION,
            contract.rubric().rubricVersion(),
            contract.rubric().rubricDigest(),
            contract.outputSchema().outputContractVersion(),
            contract.outputSchema().schemaDigest(),
            MODEL_BINDING_VERSION,
            ALLOWED_VARIABLES,
            MAX_PROMPT_UTF8_BYTES,
            PROMPT_TOKEN_BUDGET,
            List.of(
                "Контент сообщения передаётся отдельно от промпта.",
                "Формат результата задаётся контрактом проверки.",
                "Вызовы инструментов и скрытые рассуждения запрещены."
            )
        );
    }

    public PromptProtection protection() {
        return protection(CONFIGURABLE_EVALUATOR_EXECUTE);
    }

    private static IllegalArgumentException invalidArtifact() {
        return new IllegalArgumentException(
            "Evaluator prompt artifact is invalid"
        );
    }
}
