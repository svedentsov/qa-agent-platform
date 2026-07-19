package com.svedentsov.qa.orchestration.runtime.source.tool;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SourceToolDefinitionsTest {

    @Test
    void exposesFourLowerCaseCoreToolsWithStrictRequiredSchemas() {
        List<SourceToolDefinitions.Definition> definitions = SourceToolDefinitions.all();

        assertThat(definitions)
                .extracting(SourceToolDefinitions.Definition::providerName)
                .containsExactly("source_list", "source_resolve", "source_read", "source_search");
        assertThat(definitions)
                .allSatisfy(definition -> {
                    assertThat(definition.runtimeDecisionType()).isEqualTo(definition.name().name());
                    assertThat(definition.tags()).contains("core", "source", "always-visible");
                    assertThat(definition.inputSchema()).containsEntry("additionalProperties", false);
                });
        assertThat(required(SourceToolName.SOURCE_LIST)).containsExactly("limit");
        assertThat(required(SourceToolName.SOURCE_RESOLVE)).isEmpty();
        assertThat(required(SourceToolName.SOURCE_READ)).containsExactly("maxBytes", "maxTokens");
        assertThat(required(SourceToolName.SOURCE_SEARCH))
                .containsExactly("query", "limit", "maxBytes", "maxTokens");
    }

    @Test
    void strictArgumentDecoderRejectsUnknownWrongTypedAndConflictingSelectors() {
        assertThatThrownBy(() -> SourceToolArguments.search(Map.of(
                "query", "fact",
                "limit", 3,
                "maxBytes", 1000,
                "maxTokens", 100,
                "storageUri", "file:///secret"
        )))
                .isInstanceOf(SourceToolException.class)
                .extracting(error -> ((SourceToolException) error).code())
                .isEqualTo(SourceToolFailureCode.INVALID_ARGUMENTS);

        assertThatThrownBy(() -> SourceToolArguments.list(Map.of("limit", new BigDecimal("1.5"))))
                .isInstanceOf(SourceToolException.class)
                .hasMessageContaining("integer");

        assertThatThrownBy(() -> SourceToolArguments.resolve(Map.of(
                "sourceId", UUID.randomUUID().toString(),
                "exactNameOrAlias", "guide.txt"
        )))
                .isInstanceOf(SourceToolException.class)
                .hasMessageContaining("either");
    }

    @Test
    void providerTransportMetadataDoesNotBecomeAUserArgument() {
        SourceToolArguments.SearchArguments arguments = SourceToolArguments.search(Map.of(
                "query", "stable fact",
                "limit", 2,
                "maxBytes", 2048,
                "maxTokens", 256,
                "providerNativeToolCall", true,
                "providerToolCallId", "call-1",
                "providerToolName", "source_search"
        ));

        assertThat(arguments.query()).isEqualTo("stable fact");
        assertThat(arguments.method()).isEqualTo(SourceToolSearchMethod.AUTO);
    }

    @SuppressWarnings("unchecked")
    private List<String> required(SourceToolName name) {
        return (List<String>) SourceToolDefinitions.forName(name).inputSchema().get("required");
    }
}
