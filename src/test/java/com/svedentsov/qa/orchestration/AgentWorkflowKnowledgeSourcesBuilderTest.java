package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.context.AgentWorkflowContextEnricher;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeTraceEvent;
import com.svedentsov.qa.rag.domain.model.QueryFormationStep;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentWorkflowKnowledgeSourcesBuilderTest {

    private final AgentWorkflowKnowledgeSourcesBuilder builder = new AgentWorkflowKnowledgeSourcesBuilder();

    @Test
    void fromContextBuildsCitationsHistoryAndFinalPrompt() {
        Map<String, Object> knowledgeContext = Map.of(
                "sourceCount", 2,
                "truncated", false,
                "policy", "UNTRUSTED_REFERENCE_ONLY",
                "snippets", List.of(
                        Map.of(
                                "ordinal", 1,
                                "source", "page:alpha",
                                "docType", "knowledge_page",
                                "pageId", "page-1",
                                "chunkId", "chunk-1",
                                "text", "Marker A"
                        ),
                        Map.of(
                                "ordinal", 2,
                                "source", "blank",
                                "text", "   "
                        )
                ),
                "sources", List.of(Map.of(
                        "ordinal", 1,
                        "source", "page:alpha",
                        "docType", "knowledge_page",
                        "pageId", "page-1",
                        "chunkId", "chunk-1"
                ))
        );

        UniversalResponse.Sources sources = builder.fromContext(context(knowledgeContext));

        assertThat(sources).isNotNull();
        assertThat(sources.sources()).hasSize(1);
        SourceCitation citation = sources.sources().getFirst();
        assertThat(citation.sourceName()).isEqualTo("page:alpha");
        assertThat(citation.textSnippet()).isEqualTo("Marker A");
        assertThat(citation.chunkId()).isEqualTo("chunk-1");
        assertThat(citation.metadata())
                .containsEntry("event", AgentRuntimeTraceEvent.WORKFLOW_CONTEXT_RETRIEVED)
                .containsEntry("policy", "UNTRUSTED_REFERENCE_ONLY")
                .containsEntry("ordinal", 1)
                .containsEntry("source", "page:alpha")
                .containsEntry("pageId", "page-1");
        assertThat(sources.finalPrompt())
                .contains("Количество источников: 2")
                .contains("Обрезано: нет")
                .contains("Политика: только справочный контекст без доверия");
        assertThat(sources.queryFormationHistory()).singleElement().satisfies(this::assertKnowledgeHistory);
    }

    @Test
    void fromContextUsesDocTypeFallbackAndReturnsNullWhenNoUsefulSnippet() {
        UniversalResponse.Sources sources = builder.fromContext(context(Map.of(
                "sourceCount", 1,
                "truncated", true,
                "policy", "UNTRUSTED_REFERENCE_ONLY",
                "snippets", List.of(Map.of(
                        "docType", "file",
                        "fileId", "file-1",
                        "text", "File marker"
                ))
        )));

        assertThat(sources).isNotNull();
        assertThat(sources.sources()).singleElement().satisfies(citation -> {
            assertThat(citation.sourceName()).isEqualTo("file");
            assertThat(citation.metadata())
                    .containsEntry("docType", "file")
                    .containsEntry("fileId", "file-1");
        });

        assertThat(builder.fromContext(context(Map.of(
                "snippets", List.of(Map.of("text", "\n\t "))
        )))).isNull();
        assertThat(builder.fromContext(new AgentContext(Map.of()))).isNull();
        assertThat(builder.fromContext(null)).isNull();
    }

    @Test
    void traceEventsEmitStatusAndSourcesOnlyWhenSourcesExist() {
        SourceCitation first = new SourceCitation("kb-1", "one", Map.of(), "chunk-1", null);
        SourceCitation second = new SourceCitation("kb-2", "two", Map.of(), "chunk-2", null);
        UniversalResponse.Sources sources = new UniversalResponse.Sources(List.of(first, second), List.of(), "prompt");

        StepVerifier.create(builder.traceEvents(sources))
                .assertNext(response -> {
                    UniversalResponse.StatusUpdate status = (UniversalResponse.StatusUpdate) response;
                    assertThat(status.text()).contains("2 источника");
                })
                .expectNext(sources)
                .verifyComplete();

        StepVerifier.create(builder.traceEvents(null)).verifyComplete();
        StepVerifier.create(builder.traceEvents(new UniversalResponse.Sources(List.of(), List.of(), null)))
                .verifyComplete();
    }

    @SuppressWarnings("unchecked")
    private void assertKnowledgeHistory(QueryFormationStep step) {
        assertThat(step.stepName()).isEqualTo(AgentRuntimeTraceEvent.WORKFLOW_CONTEXT_RETRIEVED);
        assertThat(step.description()).contains("контекст базы знаний");
        assertThat((Map<String, Object>) step.result())
                .containsEntry("event", AgentRuntimeTraceEvent.WORKFLOW_CONTEXT_RETRIEVED)
                .containsEntry("sourceCount", 2)
                .containsEntry("truncated", false)
                .containsEntry("policy", "UNTRUSTED_REFERENCE_ONLY");
        assertThat((List<?>) ((Map<String, Object>) step.result()).get("sources"))
                .singleElement()
                .satisfies(source -> {
                    Map<String, Object> sourceDescriptor = (Map<String, Object>) source;
                    assertThat(sourceDescriptor)
                            .containsEntry("source", "page:alpha")
                            .containsEntry("chunkId", "chunk-1");
                });
    }

    private AgentContext context(Map<String, Object> knowledgeContext) {
        return new AgentContext(Map.of(AgentWorkflowContextEnricher.KNOWLEDGE_CONTEXT_KEY, knowledgeContext));
    }
}
