package com.svedentsov.qa.rag.fast;

import com.svedentsov.qa.knowledge.service.KnowledgeBaseService;
import com.svedentsov.qa.rag.api.dto.RagQueryRequest;
import com.svedentsov.qa.rag.domain.retrieval.DocumentFtsRepository;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.web.application.service.FileContentService;
import com.svedentsov.qa.web.domain.model.FileMetadata;
import com.svedentsov.qa.web.domain.repository.FileMetadataRepository;
import org.springframework.ai.document.Document;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Arrays;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class FastRagDocumentProvider {

    private static final String USER_FILE_DOC_TYPE = "user_file";
    private static final Pattern IDENTIFIER_TOKEN_PATTERN = Pattern.compile("\\b[A-Za-z][A-Za-z0-9]+(?:[-_][A-Za-z0-9]+)+\\b");
    private static final Pattern USER_LABEL_PATTERN = Pattern.compile("(?i)\\buser\\s+([A-Za-z0-9_-]+)\\b");

    private final FastRagEligibilityPolicy eligibilityPolicy;
    private final KnowledgeBaseService knowledgeBaseService;
    private final FileContentService fileContentService;
    private final DocumentFtsRepository ftsRepository;
    private final FileMetadataRepository fileMetadataRepository;
    private final SecurityContextAccessor securityContextAccessor;
    private final boolean indexedSearchEnabled;
    private final int maxIndexedDocuments;
    private final List<String> indexedDocTypes;

    public FastRagDocumentProvider(
            FastRagEligibilityPolicy eligibilityPolicy,
            KnowledgeBaseService knowledgeBaseService,
            FileContentService fileContentService,
            DocumentFtsRepository ftsRepository,
            FileMetadataRepository fileMetadataRepository,
            SecurityContextAccessor securityContextAccessor,
            @Value("${app.rag.fast-path.indexed-search.enabled:true}") boolean indexedSearchEnabled,
            @Value("${app.rag.fast-path.indexed-search.max-documents:4}") int maxIndexedDocuments,
            @Value("${app.rag.fast-path.indexed-search.allowed-doc-types:knowledge_page,confluence_page,external_research}") String indexedDocTypes
    ) {
        this.eligibilityPolicy = eligibilityPolicy;
        this.knowledgeBaseService = knowledgeBaseService;
        this.fileContentService = fileContentService;
        this.ftsRepository = ftsRepository;
        this.fileMetadataRepository = fileMetadataRepository;
        this.securityContextAccessor = securityContextAccessor;
        this.indexedSearchEnabled = indexedSearchEnabled;
        this.maxIndexedDocuments = maxIndexedDocuments;
        this.indexedDocTypes = parseDocTypes(indexedDocTypes);
    }

    public Mono<FastRagDocumentSet> resolve(RagQueryRequest request) {
        if (eligibilityPolicy.isExplicitSourceEligible(request)) {
            List<UUID> knowledgePageIds = safeIds(request.knowledgePageIds());
            return authorizedFileIds(request.fileIds())
                    .flatMap(fileIds -> {
                        if (knowledgePageIds.isEmpty() && fileIds.isEmpty()) {
                            return Mono.just(new FastRagDocumentSet(List.of(), FastRagDocumentSet.Mode.EXPLICIT_INDEXED));
                        }
                        int explicitLimit = Math.max(maxIndexedDocuments, maxIndexedDocuments * Math.max(1, knowledgePageIds.size() + fileIds.size()));
                        return ftsRepository.findIndexedByExplicitSources(knowledgePageIds, fileIds, explicitLimit, request.query())
                                .map(documents -> filterBySourceScope(request.query(), documents))
                                .map(this::markIndexedDocuments)
                                .map(documents -> new FastRagDocumentSet(documents, FastRagDocumentSet.Mode.EXPLICIT_INDEXED));
                    });
        }
        if (indexedSearchEnabled && eligibilityPolicy.isIndexedLookupEligible(request)) {
            int limit = Math.max(1, Math.min(request.topK(), maxIndexedDocuments));
            List<String> sourceNames = FastRagSourceScopeExtractor.sourceNames(request.query());
            boolean sourceScoped = !sourceNames.isEmpty();
            Mono<String> currentUsername = securityContextAccessor.getCurrentUsername();
            if (currentUsername == null) {
                currentUsername = Mono.empty();
            }
            Mono<List<Document>> documentLookup = currentUsername
                    .flatMap(owner -> indexedLookup(request.query(), limit, sourceNames, owner))
                    .switchIfEmpty(Mono.defer(() -> indexedLookup(request.query(), limit, sourceNames, null)))
                    .onErrorResume(IllegalStateException.class, ignored -> indexedLookup(request.query(), limit, sourceNames, null));
            return documentLookup
                    .map(documents -> filterByRequestedIdentifiers(request.query(), documents))
                    .map(documents -> filterByRequestedUserLabel(request.query(), documents))
                    .map(this::markIndexedDocuments)
                    .map(documents -> new FastRagDocumentSet(documents, FastRagDocumentSet.Mode.INDEXED));
        }
        return Mono.empty();
    }

    public int maxIndexedDocuments() {
        return maxIndexedDocuments;
    }

    public List<String> indexedDocTypes() {
        return indexedDocTypes.stream()
                .filter(type -> !USER_FILE_DOC_TYPE.equals(type))
                .toList();
    }

    private Mono<List<Document>> indexedLookup(String query, int limit, List<String> sourceNames, String userFileOwner) {
        if (userFileOwner == null || userFileOwner.isBlank()) {
            return sourceNames.isEmpty()
                    ? ftsRepository.searchByKeywords(query, limit, indexedDocTypes())
                    : ftsRepository.searchByKeywords(query, limit, indexedDocTypes(), sourceNames);
        }
        List<String> docTypes = indexedSearchDocTypes();
        return ftsRepository.searchByKeywords(query, limit, docTypes, sourceNames, userFileOwner);
    }

    private List<String> indexedSearchDocTypes() {
        if (indexedDocTypes.contains(USER_FILE_DOC_TYPE)) {
            return indexedDocTypes;
        }
        List<String> docTypes = new ArrayList<>(indexedDocTypes);
        docTypes.add(USER_FILE_DOC_TYPE);
        return docTypes;
    }

    private Mono<List<UUID>> authorizedFileIds(List<UUID> fileIds) {
        List<UUID> requestedIds = safeIds(fileIds);
        if (requestedIds.isEmpty()) {
            return Mono.just(List.of());
        }
        return securityContextAccessor.getCurrentUsername()
                .flatMapMany(username -> fileMetadataRepository.findAllById(requestedIds)
                        .filter(metadata -> username.equals(metadata.getUserName()))
                        .map(FileMetadata::getId))
                .collectList();
    }

    private List<UUID> safeIds(List<UUID> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        return ids;
    }

    private List<Document> filterBySourceScope(String query, List<Document> documents) {
        List<String> sourceNames = FastRagSourceScopeExtractor.sourceNames(query);
        if (sourceNames.isEmpty() || documents == null || documents.isEmpty()) {
            return documents;
        }
        Set<String> requestedSources = sourceNames.stream()
                .map(source -> source.toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
        return documents.stream()
                .filter(document -> requestedSources.contains(sourceName(document).toLowerCase(Locale.ROOT)))
                .toList();
    }

    private List<Document> filterByRequestedIdentifiers(String query, List<Document> documents) {
        List<String> identifiers = identifierTokens(query);
        if (identifiers.isEmpty() || documents == null || documents.isEmpty()) {
            return documents == null ? List.of() : documents;
        }
        return documents.stream()
                .filter(document -> {
                    String text = document == null || document.getText() == null ? "" : document.getText().toLowerCase(Locale.ROOT);
                    return identifiers.stream().allMatch(text::contains);
                })
                .toList();
    }

    private List<String> identifierTokens(String query) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        List<String> identifiers = new ArrayList<>();
        Matcher matcher = IDENTIFIER_TOKEN_PATTERN.matcher(query);
        while (matcher.find()) {
            String identifier = matcher.group().toLowerCase(Locale.ROOT);
            if (!identifiers.contains(identifier)) {
                identifiers.add(identifier);
            }
        }
        return identifiers;
    }

    private List<Document> filterByRequestedUserLabel(String query, List<Document> documents) {
        List<String> userLabels = requestedUserLabels(query);
        if (userLabels.isEmpty() || documents == null || documents.isEmpty()) {
            return documents == null ? List.of() : documents;
        }
        return documents.stream()
                .filter(document -> {
                    String text = document == null || document.getText() == null ? "" : document.getText().toLowerCase(Locale.ROOT);
                    return userLabels.stream().allMatch(text::contains);
                })
                .toList();
    }

    private List<String> requestedUserLabels(String query) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        List<String> labels = new ArrayList<>();
        Matcher matcher = USER_LABEL_PATTERN.matcher(query);
        while (matcher.find()) {
            String label = ("user " + matcher.group(1)).toLowerCase(Locale.ROOT);
            if (!labels.contains(label)) {
                labels.add(label);
            }
        }
        return labels;
    }

    private String sourceName(Document document) {
        if (document == null || document.getMetadata() == null) {
            return "";
        }
        Object source = document.getMetadata().get("source");
        return source == null ? "" : String.valueOf(source);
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

    private List<Document> markIndexedDocuments(List<Document> documents) {
        if (documents == null || documents.isEmpty()) {
            return List.of();
        }
        List<Document> marked = new ArrayList<>(documents.size());
        for (Document document : documents) {
            Map<String, Object> metadata = new LinkedHashMap<>();
            if (document.getMetadata() != null) {
                metadata.putAll(document.getMetadata());
            }
            metadata.put("fast_mode", "INDEXED");
            metadata.putIfAbsent("rag_index_freshness", "INDEXED");
            marked.add(new Document(document.getId(), document.getText(), metadata));
        }
        return marked;
    }
}
