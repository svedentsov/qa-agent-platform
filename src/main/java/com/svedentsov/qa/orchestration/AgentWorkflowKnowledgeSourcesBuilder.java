package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.context.AgentWorkflowContextEnricher;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeTraceEvent;
import com.svedentsov.qa.rag.domain.model.QueryFormationStep;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Собирает служебное состояние Agent Workflow Knowledge Sources Builder для контура универсального агентского workflow.
 */
final class AgentWorkflowKnowledgeSourcesBuilder {

    private static final String WORKFLOW_CONTEXT_RETRIEVED = AgentRuntimeTraceEvent.WORKFLOW_CONTEXT_RETRIEVED;

    Flux<UniversalResponse> traceEvents(UniversalResponse.Sources sources) {
        if (sources == null || sources.sources().isEmpty()) {
            return Flux.empty();
        }
        return Flux.just(
                new UniversalResponse.StatusUpdate("Контекст агентского сценария загружен: "
                        + sourceCountLabel(sources.sources().size())),
                sources
        );
    }

    UniversalResponse.Sources fromContext(AgentContext context) {
        if (context == null || context.payload() == null) {
            return null;
        }
        Object raw = context.payload().get(AgentWorkflowContextEnricher.KNOWLEDGE_CONTEXT_KEY);
        if (!(raw instanceof Map<?, ?> knowledgeContext)) {
            return null;
        }

        List<SourceCitation> citations = sourceCitations(knowledgeContext);
        if (citations.isEmpty()) {
            return null;
        }

        Map<String, Object> trace = new LinkedHashMap<>();
        trace.put("event", WORKFLOW_CONTEXT_RETRIEVED);
        trace.put("sourceCount", knowledgeContext.get("sourceCount"));
        trace.put("truncated", knowledgeContext.get("truncated"));
        trace.put("policy", knowledgeContext.get("policy"));
        trace.put("sources", sourceDescriptors(knowledgeContext));

        List<QueryFormationStep> history = List.of(new QueryFormationStep(
                WORKFLOW_CONTEXT_RETRIEVED,
                "Загружен явный контекст базы знаний или файлов для планировщика агентского сценария.",
                trace
        ));
        return new UniversalResponse.Sources(citations, history, tracePrompt(trace));
    }

    private List<SourceCitation> sourceCitations(Map<?, ?> knowledgeContext) {
        Object rawSnippets = knowledgeContext.get("snippets");
        if (!(rawSnippets instanceof List<?> snippets)) {
            return List.of();
        }

        List<SourceCitation> citations = new ArrayList<>();
        for (Object rawSnippet : snippets) {
            if (rawSnippet instanceof Map<?, ?> snippet) {
                SourceCitation citation = sourceCitation(snippet, knowledgeContext);
                if (citation != null) {
                    citations.add(citation);
                }
            }
        }
        return citations;
    }

    private SourceCitation sourceCitation(Map<?, ?> snippet, Map<?, ?> knowledgeContext) {
        String text = stringValue(snippet.get("text"));
        if (text == null || text.isBlank()) {
            return null;
        }

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("event", WORKFLOW_CONTEXT_RETRIEVED);
        metadata.put("policy", knowledgeContext.get("policy"));
        copyIfPresent(snippet, metadata, "ordinal");
        copyIfPresent(snippet, metadata, "source");
        copyIfPresent(snippet, metadata, "docType");
        copyIfPresent(snippet, metadata, "pageId");
        copyIfPresent(snippet, metadata, "fileId");
        copyIfPresent(snippet, metadata, "truncated");

        return new SourceCitation(
                sourceName(snippet),
                text,
                metadata,
                stringValue(snippet.get("chunkId")),
                null
        );
    }

    private List<Map<String, Object>> sourceDescriptors(Map<?, ?> knowledgeContext) {
        Object rawSources = knowledgeContext.get("sources");
        if (!(rawSources instanceof List<?> sources)) {
            return List.of();
        }
        List<Map<String, Object>> descriptors = new ArrayList<>();
        for (Object rawSource : sources) {
            if (rawSource instanceof Map<?, ?> source) {
                Map<String, Object> descriptor = new LinkedHashMap<>();
                copyIfPresent(source, descriptor, "ordinal");
                copyIfPresent(source, descriptor, "source");
                copyIfPresent(source, descriptor, "docType");
                copyIfPresent(source, descriptor, "chunkId");
                copyIfPresent(source, descriptor, "pageId");
                copyIfPresent(source, descriptor, "fileId");
                descriptors.add(descriptor);
            }
        }
        return descriptors;
    }

    private String tracePrompt(Map<String, Object> trace) {
        return WORKFLOW_CONTEXT_RETRIEVED
                + "\nКоличество источников: " + Objects.toString(trace.get("sourceCount"), "0")
                + "\nОбрезано: " + booleanLabel(trace.get("truncated"))
                + "\nПолитика: " + policyLabel(trace.get("policy"));
    }

    private String sourceCountLabel(int count) {
        int mod100 = Math.abs(count) % 100;
        int mod10 = Math.abs(count) % 10;
        String suffix;
        if (mod100 >= 11 && mod100 <= 14) {
            suffix = "источников";
        } else if (mod10 == 1) {
            suffix = "источник";
        } else if (mod10 >= 2 && mod10 <= 4) {
            suffix = "источника";
        } else {
            suffix = "источников";
        }
        return count + " " + suffix;
    }

    private String booleanLabel(Object value) {
        if (value instanceof Boolean booleanValue) {
            return booleanValue ? "да" : "нет";
        }
        String raw = stringValue(value);
        if ("true".equalsIgnoreCase(raw)) {
            return "да";
        }
        if ("false".equalsIgnoreCase(raw)) {
            return "нет";
        }
        return raw == null || raw.isBlank() ? "неизвестно" : raw;
    }

    private String policyLabel(Object value) {
        String raw = stringValue(value);
        if ("UNTRUSTED_REFERENCE_ONLY".equals(raw)) {
            return "только справочный контекст без доверия";
        }
        return raw == null || raw.isBlank() ? "не указана" : raw;
    }

    private String sourceName(Map<?, ?> snippet) {
        String source = stringValue(snippet.get("source"));
        if (source != null && !source.isBlank()) {
            return source;
        }
        String docType = stringValue(snippet.get("docType"));
        return docType != null && !docType.isBlank() ? docType : "контекст агентского сценария";
    }

    private void copyIfPresent(Map<?, ?> source, Map<String, Object> target, String key) {
        if (source.containsKey(key)) {
            target.put(key, source.get(key));
        }
    }

    private String stringValue(Object value) {
        return value == null ? null : Objects.toString(value);
    }
}
