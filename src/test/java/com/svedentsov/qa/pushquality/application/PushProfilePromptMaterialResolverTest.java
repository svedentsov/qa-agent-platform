package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .PromptBinding;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptSource;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .BUILT_IN_PROMPT_VERSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class PushProfilePromptMaterialResolverTest {

    @Test
    void resolvesHistoricalBuiltInMaterialForImmutableProfile() {
        PushProfilePromptCompiler compiler =
                PushProfilePromptCompilerTest.compiler();
        String legacyLanguage = """
                Оцени, можно ли однозначно понять заголовок и основной текст.
                Проверь, что заголовок не противоречит описанию.
                Опирайся только на переданный текст сообщения.
                """.strip();
        var binding = new PromptBinding(
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
                PromptSource.BUILT_IN,
                null,
                null,
                BUILT_IN_PROMPT_VERSION,
                compiler.digest(legacyLanguage),
                compiler.protection(
                        SemanticTaskType.LANGUAGE_RELATION_EVALUATE
                )
        );
        var resolver = new PushProfilePromptMaterialResolver(
                mock(PushProfilePromptPort.class),
                mock(PushProfilePromptArtifactPort.class),
                compiler
        );

        var material = resolver.resolve(UUID.randomUUID(), binding).block();

        assertThat(material).isNotNull();
        assertThat(material.rawInstruction()).isEqualTo(legacyLanguage);
        assertThat(material.versionBinding())
                .isEqualTo("built-in:" + BUILT_IN_PROMPT_VERSION);
    }
}
