package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import com.svedentsov.qa.shared.llm.LlmProvider;
import com.svedentsov.qa.shared.llm.OllamaRuntimeOptions;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PushSemanticProviderRequestFactoryTest {

    @Test
    void createsOnlyThePinnedNoToolsStrictOllamaRequest() {
        PushSemanticTaskContractRegistry contracts =
                new PushSemanticTaskContractRegistry(
                        new PushSemanticRubricRegistry(),
                        new PushSemanticOutputSchemaRegistry()
                );
        PushSemanticPromptEnvelopeFactory prompts =
                new PushSemanticPromptEnvelopeFactory(contracts);
        PushSemanticProviderRequestFactory factory =
                new PushSemanticProviderRequestFactory(
                        prompts,
                        new PushSemanticLlmRequestSecurityGuard(
                                contracts,
                                prompts
                        )
                );

        var secured = factory.create(
                UUID.fromString(
                        "10000000-0000-4000-8000-000000000001"
                ),
                input()
        );

        assertThat(secured.taskType())
                .isEqualTo(SemanticTaskType.CLAIM_EXTRACT);
        assertThat(secured.requestOptions().provider())
                .isEqualTo(LlmProvider.OLLAMA);
        assertThat(secured.requestOptions().modelName())
                .isEqualTo("gpt-oss:20b");
        assertThat(secured.requestOptions().maxOutputTokens())
                .isEqualTo(768);
        assertThat(secured.requestOptions().json()).isTrue();
        assertThat(secured.requestOptions().applySystemPrompt())
                .isFalse();
        assertThat(secured.requestOptions().store()).isFalse();
        assertThat(secured.requestOptions().tools()).isEmpty();
        assertThat(secured.requestOptions().toolChoice()).isNull();
        assertThat(secured.requestOptions().inputItems()).isEmpty();
        assertThat(secured.requestOptions().previousResponseId())
                .isNull();
        assertThat(secured.requestOptions().structuredOutputSchema())
                .isEqualTo(secured.taskContract()
                        .outputSchema()
                        .responseFormat());
        assertThat(secured.requestOptions().ollamaRuntimeOptions())
                .isEqualTo(OllamaRuntimeOptions.deterministic(
                        8192,
                        424242,
                        OllamaRuntimeOptions.ReasoningLevel.LOW
                ));
        assertThat(secured.toString())
                .doesNotContain(
                        "private-title-sentinel",
                        "private-description-sentinel"
                );
    }

    private static ContentTaskInput input() {
        return new ContentTaskInput(
                SemanticTaskType.CLAIM_EXTRACT,
                List.of(new SemanticContentItem(
                        "item-1",
                        "a".repeat(64),
                        "ru-RU",
                        "PROMO",
                        "platform-v1",
                        "private-title-sentinel",
                        "private-description-sentinel",
                        List.of()
                ))
        );
    }
}
