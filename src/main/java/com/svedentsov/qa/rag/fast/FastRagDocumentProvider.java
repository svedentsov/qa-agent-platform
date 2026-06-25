package com.svedentsov.qa.rag.fast;

import com.svedentsov.qa.knowledge.service.KnowledgeBaseService;
import com.svedentsov.qa.rag.api.dto.RagQueryRequest;
import com.svedentsov.qa.rag.domain.retrieval.DocumentFtsRepository;
import com.svedentsov.qa.web.application.service.FileContentService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Arrays;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class FastRagDocumentProvider {

    private final FastRagEligibilityPolicy eligibilityPolicy;
    private final KnowledgeBaseService knowledgeBaseService;
    private final FileContentService fileContentService;
    private final DocumentFtsRepository ftsRepository;
    private final boolean indexedSearchEnabled;
    private final int maxIndexedDocuments;
    private final List<String> indexedDocTypes;

    public FastRagDocumentProvider(
            FastRagEligibilityPolicy eligibilityPolicy,
            KnowledgeBaseService knowledgeBaseService,
            FileContentService fileContentService,
            DocumentFtsRepository ftsRepository,
            @Value("${app.rag.fast-path.indexed-search.enabled:true}") boolean indexedSearchEnabled,
            @Value("${app.rag.fast-path.indexed-search.max-documents:4}") int maxIndexedDocuments,
            @Value("${app.rag.fast-path.indexed-search.allowed-doc-types:knowledge_page,confluence_page,external_research}") String indexedDocTypes
    ) {
        this.eligibilityPolicy = eligibilityPolicy;
        this.knowledgeBaseService = knowledgeBaseService;
        this.fileContentService = fileContentService;
        this.ftsRepository = ftsRepository;
        this.indexedSearchEnabled = indexedSearchEnabled;
        this.maxIndexedDocuments = maxIndexedDocuments;
        this.indexedDocTypes = parseDocTypes(indexedDocTypes);
    }

    public Mono<FastRagDocumentSet> resolve(RagQueryRequest request) {
        if (eligibilityPolicy.isExplicitSourceEligible(request)) {
            return explicitDocuments(request)
                    .collectList()
                    .filter(documents -> !documents.isEmpty())
                    .map(documents -> new FastRagDocumentSet(documents, FastRagDocumentSet.Mode.EXPLICIT));
        }
        if (indexedSearchEnabled && eligibilityPolicy.isIndexedLookupEligible(request)) {
            int limit = Math.max(1, Math.min(request.topK(), maxIndexedDocuments));
            return ftsRepository.searchByKeywords(request.query(), limit, indexedDocTypes)
                    .map(this::markIndexedDocuments)
                    .filter(documents -> !documents.isEmpty())
                    .map(documents -> new FastRagDocumentSet(documents, FastRagDocumentSet.Mode.INDEXED));
        }
        return Mono.empty();
    }

    public int maxIndexedDocuments() {
        return maxIndexedDocuments;
    }

    public List<String> indexedDocTypes() {
        return indexedDocTypes;
    }

    private Flux<org.springframework.ai.document.Document> explicitDocuments(RagQueryRequest request) {
        return Flux.concat(
                knowledgeBaseService.getDocuments(request.knowledgePageIds()),
                fileContentService.getDocuments(request.fileIds())
        );
    }

    private List<String> parseDocTypes(String rawDocTypes) {
        if (rawDocTypes == null || rawDocTypes.isBlank()) {
            return List.of("knowledge_page");
        }
        return Arrays.stream(rawDocTypes.split(","))
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .distinct()
                .toList();
    }

    private List<org.springframework.ai.document.Document> markIndexedDocuments(List<org.springframework.ai.document.Document> documents) {
        if (documents == null || documents.isEmpty()) {
            return List.of();
        }
        List<org.springframework.ai.document.Document> marked = new ArrayList<>(documents.size());
        for (org.springframework.ai.document.Document document : documents) {
            Map<String, Object> metadata = new LinkedHashMap<>();
            if (document.getMetadata() != null) {
                metadata.putAll(document.getMetadata());
            }
            metadata.put("fast_mode", "INDEXED");
            metadata.putIfAbsent("rag_index_freshness", "INDEXED");
            marked.add(new org.springframework.ai.document.Document(document.getId(), document.getText(), metadata));
        }
        return marked;
    }
}
