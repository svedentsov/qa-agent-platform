package com.svedentsov.qa.rag.fast;

import com.svedentsov.qa.knowledge.service.KnowledgeBaseService;
import com.svedentsov.qa.assistant.contract.AssistantSourceFailureCode;
import com.svedentsov.qa.assistant.contract.AssistantSourceFailureFactory;
import com.svedentsov.qa.rag.api.dto.RagQueryRequest;
import com.svedentsov.qa.rag.domain.retrieval.DocumentFtsRepository;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.web.application.service.FileContentService;
import com.svedentsov.qa.web.domain.model.FileMetadata;
import com.svedentsov.qa.web.domain.repository.FileMetadataRepository;
import org.springframework.ai.document.Document;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class FastRagDocumentProvider {

    private static final String USER_FILE_DOC_TYPE = "user_file";
    private static final int MAX_FILE_INVENTORY_SIZE = 100;
    private static final Pattern IDENTIFIER_TOKEN_PATTERN = Pattern.compile("\\b[A-Za-z][A-Za-z0-9]+(?:[-_][A-Za-z0-9]+)+\\b");
    private static final Pattern USER_LABEL_PATTERN = Pattern.compile("(?i)\\buser\\s+([A-Za-z0-9_-]+)\\b");

    private final FastRagEligibilityPolicy eligibilityPolicy;
    private final KnowledgeBaseService knowledgeBaseService;
    private final FileContentService fileContentService;
    private final DocumentFtsRepository ftsRepository;
    private final SecurityContextAccessor securityContextAccessor;
    private final FileMetadataRepository fileMetadataRepository;
    private final AssistantSourceFailureFactory sourceFailures;
    private final boolean indexedSearchEnabled;
    private final int maxIndexedDocuments;
    private final List<String> indexedDocTypes;

    public FastRagDocumentProvider(
        FastRagEligibilityPolicy eligibilityPolicy,
        KnowledgeBaseService knowledgeBaseService,
        FileContentService fileContentService,
        DocumentFtsRepository ftsRepository,
        SecurityContextAccessor securityContextAccessor,
        @Value("${app.rag.fast-path.indexed-search.enabled:true}") boolean indexedSearchEnabled,
        @Value("${app.rag.fast-path.indexed-search.max-documents:4}") int maxIndexedDocuments,
        @Value("${app.rag.fast-path.indexed-search.allowed-doc-types:knowledge_page,confluence_page,external_research}") String indexedDocTypes
    ) {
        this(
                eligibilityPolicy,
                knowledgeBaseService,
                fileContentService,
                ftsRepository,
                securityContextAccessor,
                AssistantSourceFailureFactory.standalone(),
                null,
                indexedSearchEnabled,
                maxIndexedDocuments,
                indexedDocTypes
        );
    }

    public FastRagDocumentProvider(
        FastRagEligibilityPolicy eligibilityPolicy,
        KnowledgeBaseService knowledgeBaseService,
        FileContentService fileContentService,
        DocumentFtsRepository ftsRepository,
        SecurityContextAccessor securityContextAccessor,
        AssistantSourceFailureFactory sourceFailures,
        @Value("${app.rag.fast-path.indexed-search.enabled:true}") boolean indexedSearchEnabled,
        @Value("${app.rag.fast-path.indexed-search.max-documents:4}") int maxIndexedDocuments,
        @Value("${app.rag.fast-path.indexed-search.allowed-doc-types:knowledge_page,confluence_page,external_research}") String indexedDocTypes
    ) {
        this(
                eligibilityPolicy,
                knowledgeBaseService,
                fileContentService,
                ftsRepository,
                securityContextAccessor,
                sourceFailures,
                null,
                indexedSearchEnabled,
                maxIndexedDocuments,
                indexedDocTypes
        );
    }

    @Autowired
    public FastRagDocumentProvider(
        FastRagEligibilityPolicy eligibilityPolicy,
        KnowledgeBaseService knowledgeBaseService,
        FileContentService fileContentService,
        DocumentFtsRepository ftsRepository,
        SecurityContextAccessor securityContextAccessor,
        AssistantSourceFailureFactory sourceFailures,
        FileMetadataRepository fileMetadataRepository,
        @Value("${app.rag.fast-path.indexed-search.enabled:true}") boolean indexedSearchEnabled,
        @Value("${app.rag.fast-path.indexed-search.max-documents:4}") int maxIndexedDocuments,
        @Value("${app.rag.fast-path.indexed-search.allowed-doc-types:knowledge_page,confluence_page,external_research}") String indexedDocTypes
    ) {
        this.eligibilityPolicy = eligibilityPolicy;
        this.knowledgeBaseService = knowledgeBaseService;
        this.fileContentService = fileContentService;
        this.ftsRepository = ftsRepository;
        this.securityContextAccessor = securityContextAccessor;
        this.sourceFailures = sourceFailures;
        this.fileMetadataRepository = fileMetadataRepository;
        this.indexedSearchEnabled = indexedSearchEnabled;
        this.maxIndexedDocuments = maxIndexedDocuments;
        this.indexedDocTypes = parseDocTypes(indexedDocTypes);
    }

    public Mono<FastRagDocumentSet> resolve(RagQueryRequest request) {
        if (request != null && FastRagFileInventoryIntent.matches(request.query())) {
            return resolveFileInventory(request);
        }
        if (eligibilityPolicy.isExplicitSourceEligible(request)) {
            List<UUID> knowledgePageIds = safeIds(request.knowledgePageIds());
            if (knowledgePageIds.stream().anyMatch(Objects::isNull)) {
                return Mono.error(sourceFailures.failure(AssistantSourceFailureCode.SOURCE_NOT_FOUND, null));
            }
            List<UUID> requestedFileIds = safeIds(request.fileIds());
            Mono<KnowledgeBaseService.AuthorizedKnowledgePages> authorizedPages =
                knowledgeBaseService.authorizeExplicitPages(knowledgePageIds);
            Mono<FileContentService.AuthorizedFiles> authorizedFiles = requestedFileIds.isEmpty()
                ? Mono.just(new FileContentService.AuthorizedFiles(null, List.of()))
                : fileContentService.authorizeExplicitFiles(requestedFileIds);
            return Mono.zip(authorizedPages, authorizedFiles)
                .flatMap(tuple -> mergeAuthorizedSources(tuple.getT1(), tuple.getT2()))
                .flatMap(selection -> {
                    List<UUID> authorizedPageIds = selection.pages().pageIds();
                    List<UUID> fileIds = selection.files().fileIds();
                    if (knowledgePageIds.isEmpty() && fileIds.isEmpty()) {
                        return Mono.just(new FastRagDocumentSet(List.of(), FastRagDocumentSet.Mode.EXPLICIT_INDEXED));
                    }
                    int explicitLimit = Math.max(maxIndexedDocuments, maxIndexedDocuments * Math.max(1, authorizedPageIds.size() + fileIds.size()));
                    Mono<List<Document>> indexedDocuments = selection.owner() == null
                        ? ftsRepository.findIndexedByExplicitSources(
                            authorizedPageIds, fileIds, explicitLimit, request.query()
                        )
                        : ftsRepository.findIndexedByExplicitSources(
                            authorizedPageIds,
                            fileIds,
                            explicitLimit,
                            request.query(),
                            selection.owner()
                        );
                    Mono<List<Document>> authorizedKnowledgeDocuments = authorizedPageIds.isEmpty()
                        ? Mono.just(List.of())
                        : knowledgeBaseService.getDocuments(authorizedPageIds).collectList();
                    return Mono.zip(indexedDocuments.map(this::markIndexedDocuments), authorizedKnowledgeDocuments)
                        .flatMap(tuple -> explicitDocumentsWithFallback(
                            authorizedPageIds, fileIds, tuple.getT1(), tuple.getT2(), explicitLimit
                        ))
                        .map(result -> new FastRagDocumentSet(
                            filterBySourceScope(request.query(), result.documents()),
                            result.indexedOnly() ? FastRagDocumentSet.Mode.EXPLICIT_INDEXED : FastRagDocumentSet.Mode.EXPLICIT
                        ));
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
                .flatMap(documents -> documents.isEmpty()
                    ? fallbackKnowledgeTitleDocuments(request.query(), limit)
                    : Mono.just(documents))
                .map(this::markIndexedDocuments)
                .map(documents -> new FastRagDocumentSet(documents, FastRagDocumentSet.Mode.INDEXED));
        }
        return Mono.empty();
    }

    private Mono<FastRagDocumentSet> resolveFileInventory(RagQueryRequest request) {
        if (fileMetadataRepository == null) {
            return Mono.empty();
        }
        int resultLimit = Math.min(
            MAX_FILE_INVENTORY_SIZE,
            FastRagFileInventoryIntent.requestedLimit(request.query())
                .orElse(MAX_FILE_INVENTORY_SIZE)
        );
        Mono<String> currentUsername = securityContextAccessor.getCurrentUsername();
        if (currentUsername == null) {
            currentUsername = Mono.empty();
        }

        return Mono.zip(currentUsername, inventoryExclusions(request))
            .flatMap(tuple -> fileMetadataRepository
                .findByUserNameOrderByCreatedAtDesc(tuple.getT1())
                .filter(file -> file != null && file.getId() != null && !tuple.getT2().contains(file.getId()))
                .take(resultLimit + 1L)
                .map(this::inventoryDocument)
                .collectList())
            .map(documents -> {
                boolean truncated = documents.size() > resultLimit;
                List<Document> visibleDocuments = truncated
                    ? List.copyOf(documents.subList(0, resultLimit))
                    : documents;
                return new FastRagDocumentSet(
                    visibleDocuments,
                    FastRagDocumentSet.Mode.FILE_INVENTORY,
                    truncated
                );
            });
    }

    private Mono<Set<UUID>> inventoryExclusions(RagQueryRequest request) {
        if (!FastRagFileInventoryIntent.excludesSelectedSources(request.query())) {
            return Mono.just(Set.of());
        }
        List<UUID> requestedPageIds = safeIds(request.knowledgePageIds());
        if (requestedPageIds.stream().anyMatch(Objects::isNull)) {
            return Mono.error(sourceFailures.failure(AssistantSourceFailureCode.SOURCE_NOT_FOUND, null));
        }
        List<UUID> requestedFileIds = safeIds(request.fileIds());
        Mono<KnowledgeBaseService.AuthorizedKnowledgePages> authorizedPages =
            knowledgeBaseService.authorizeExplicitPages(requestedPageIds);
        Mono<FileContentService.AuthorizedFiles> authorizedFiles = requestedFileIds.isEmpty()
            ? Mono.just(new FileContentService.AuthorizedFiles(null, List.of()))
            : fileContentService.authorizeExplicitFiles(requestedFileIds);
        return Mono.zip(authorizedPages, authorizedFiles)
            .flatMap(tuple -> mergeAuthorizedSources(tuple.getT1(), tuple.getT2()))
            .flatMap(selection -> excludedInventoryFileIds(request.query(), selection));
    }

    private Mono<Set<UUID>> excludedInventoryFileIds(
        String query,
        AuthorizedExplicitSources selection
    ) {
        if (!FastRagFileInventoryIntent.excludesSelectedSources(query)) {
            return Mono.just(Set.of());
        }
        LinkedHashSet<UUID> excluded = new LinkedHashSet<>(selection.files().fileIds());
        if (selection.pages().pageIds().isEmpty()) {
            return Mono.just(Set.copyOf(excluded));
        }
        return knowledgeBaseService.getDocuments(selection.pages().pageIds())
            .map(this::sourceFileId)
            .filter(Objects::nonNull)
            .collect(() -> excluded, Set::add)
            .map(Set::copyOf);
    }

    private UUID sourceFileId(Document document) {
        if (document == null || document.getMetadata() == null) {
            return null;
        }
        String value = firstNonBlankMetadata(document.getMetadata(), "source_file_id", "file_id", "fileId");
        try {
            return value == null ? null : UUID.fromString(value);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private String firstNonBlankMetadata(Map<String, Object> metadata, String... keys) {
        for (String key : keys) {
            String value = metadataValue(metadata, key);
            if (!value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private Document inventoryDocument(FileMetadata file) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("source", file.getFileName());
        metadata.put("source_file_id", file.getId().toString());
        metadata.put("chunkId", "file-inventory-" + file.getId());
        metadata.put("doc_type", "file_inventory");
        metadata.put("fast_mode", "FILE_INVENTORY");
        if (file.getMimeType() != null) {
            metadata.put("mime_type", file.getMimeType());
        }
        if (file.getFileSize() != null) {
            metadata.put("file_size", file.getFileSize());
        }
        if (file.getCreatedAt() != null) {
            metadata.put("created_at", file.getCreatedAt().toString());
        }
        return new Document(file.getId().toString(), "Доступный файл: " + file.getFileName(), metadata);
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

    private List<UUID> safeIds(List<UUID> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        return ids;
    }

    private Mono<AuthorizedExplicitSources> mergeAuthorizedSources(
        KnowledgeBaseService.AuthorizedKnowledgePages pages,
        FileContentService.AuthorizedFiles files
    ) {
        String pageOwner = normalizeOwner(pages.owner());
        String fileOwner = normalizeOwner(files.owner());
        if (pageOwner != null && fileOwner != null && !pageOwner.equals(fileOwner)) {
            UUID sourceId = !pages.pageIds().isEmpty()
                ? pages.pageIds().getFirst()
                : files.fileIds().isEmpty() ? null : files.fileIds().getFirst();
            return Mono.error(sourceFailures.failure(AssistantSourceFailureCode.SOURCE_FORBIDDEN, sourceId));
        }
        return Mono.just(new AuthorizedExplicitSources(
            pages,
            files,
            pageOwner != null ? pageOwner : fileOwner
        ));
    }

    private String normalizeOwner(String owner) {
        return owner == null || owner.isBlank() ? null : owner.trim();
    }

    private Mono<ExplicitDocuments> explicitDocumentsWithFallback(
        List<UUID> knowledgePageIds,
        List<UUID> fileIds,
        List<Document> indexedDocuments,
        List<Document> authorizedKnowledgeDocuments,
        int limit
    ) {
        List<Document> indexed = indexedDocuments == null ? List.of() : indexedDocuments;
        List<Document> currentKnowledgeDocuments = authorizedKnowledgeDocuments == null
            ? List.of()
            : authorizedKnowledgeDocuments;
        List<UUID> unresolvedKnowledgePageIds = missingIds(
            knowledgePageIds, currentKnowledgeDocuments, true
        );
        if (!unresolvedKnowledgePageIds.isEmpty()) {
            return Mono.error(sourceFailures.failure(
                AssistantSourceFailureCode.SOURCE_NOT_FOUND,
                unresolvedKnowledgePageIds.getFirst()
            ));
        }

        List<UUID> stalePageIds = staleKnowledgePageIds(currentKnowledgeDocuments);
        List<Document> freshIndexed = indexed.stream()
            .filter(document -> stalePageIds.stream()
                .noneMatch(pageId -> documentMatchesId(document, pageId.toString(), "kb::" + pageId, true)))
            .toList();
        List<UUID> missingPageIds = missingIds(knowledgePageIds, freshIndexed, true);
        List<UUID> fallbackPageIds = mergeIds(missingPageIds, stalePageIds);
        List<UUID> missingFileIds = missingIds(fileIds, freshIndexed, false);
        if (fallbackPageIds.isEmpty() && missingFileIds.isEmpty()) {
            return Mono.just(new ExplicitDocuments(freshIndexed, true));
        }

        List<Document> pageFallbackDocuments = currentKnowledgeDocuments.stream()
            .filter(document -> fallbackPageIds.stream()
                .anyMatch(pageId -> documentMatchesId(document, pageId.toString(), "kb::" + pageId, true)))
            .map(this::markFallbackDocument)
            .toList();

        return fallbackFileDocuments(missingFileIds)
            .map(this::markFallbackDocument)
            .collectList()
            .map(fileFallbackDocuments -> {
                List<UUID> unresolvedFileIds = missingIds(missingFileIds, fileFallbackDocuments, false);
                if (!unresolvedFileIds.isEmpty()) {
                    throw sourceFailures.failure(
                        AssistantSourceFailureCode.SOURCE_NOT_FOUND,
                        unresolvedFileIds.getFirst()
                    );
                }
                List<Document> combined = new ArrayList<>(freshIndexed.size()
                    + pageFallbackDocuments.size()
                    + fileFallbackDocuments.size());
                combined.addAll(freshIndexed);
                combined.addAll(pageFallbackDocuments);
                combined.addAll(fileFallbackDocuments);
                if (combined.size() > limit) {
                    combined = combined.subList(0, limit);
                }
                return new ExplicitDocuments(
                    combined,
                    pageFallbackDocuments.isEmpty() && fileFallbackDocuments.isEmpty()
                );
            });
    }

    private List<UUID> staleKnowledgePageIds(List<Document> currentKnowledgeDocuments) {
        if (currentKnowledgeDocuments == null || currentKnowledgeDocuments.isEmpty()) {
            return List.of();
        }
        return currentKnowledgeDocuments.stream()
            .filter(this::isStaleKnowledgeDocument)
            .map(document -> metadataValue(document.getMetadata(), "page_id"))
            .filter(value -> value != null && !value.isBlank())
            .map(UUID::fromString)
            .distinct()
            .toList();
    }

    private boolean isStaleKnowledgeDocument(Document document) {
        if (document == null || document.getMetadata() == null) {
            return false;
        }
        String status = metadataValue(document.getMetadata(), "index_status");
        if (status == null || status.isBlank()) {
            return false;
        }
        String normalized = status.toUpperCase(Locale.ROOT);
        return !"SUCCESS".equals(normalized) && !"INDEXED".equals(normalized);
    }

    private List<UUID> mergeIds(List<UUID> first, List<UUID> second) {
        java.util.LinkedHashSet<UUID> ids = new java.util.LinkedHashSet<>();
        if (first != null) {
            ids.addAll(first);
        }
        if (second != null) {
            ids.addAll(second);
        }
        return new ArrayList<>(ids);
    }

    private Flux<Document> fallbackFileDocuments(List<UUID> fileIds) {
        if (fileIds == null || fileIds.isEmpty()) {
            return Flux.empty();
        }
        return Flux.defer(() -> {
                Flux<Document> documents = fileContentService.getDocuments(fileIds);
                return documents == null
                    ? Flux.error(sourceFailures.failure(AssistantSourceFailureCode.EXTRACTION_FAILED, fileIds.getFirst()))
                    : documents;
            })
            .switchIfEmpty(Flux.error(sourceFailures.failure(
                AssistantSourceFailureCode.SOURCE_NOT_FOUND,
                fileIds.getFirst()
            )));
    }

    private List<UUID> missingIds(List<UUID> requestedIds, List<Document> documents, boolean knowledgePage) {
        if (requestedIds == null || requestedIds.isEmpty()) {
            return List.of();
        }
        return requestedIds.stream()
            .filter(id -> id != null && !documentMatchesId(documents, id, knowledgePage))
            .distinct()
            .toList();
    }

    private boolean documentMatchesId(List<Document> documents, UUID id, boolean knowledgePage) {
        if (documents == null || documents.isEmpty() || id == null) {
            return false;
        }
        String plainId = id.toString();
        String documentId = knowledgePage ? "kb::" + plainId : plainId;
        return documents.stream().anyMatch(document -> documentMatchesId(document, plainId, documentId, knowledgePage));
    }

    private boolean documentMatchesId(Document document, String plainId, String documentId, boolean knowledgePage) {
        if (document == null || document.getMetadata() == null) {
            return false;
        }
        Map<String, Object> metadata = document.getMetadata();
        if (metadataValueEquals(metadata, "documentId", documentId)
            || metadataValueEquals(metadata, "document_id", documentId)
            || metadataValueContains(metadata, "chunkId", plainId)
            || metadataValueContains(metadata, "chunk_id", plainId)) {
            return true;
        }
        if (knowledgePage) {
            return metadataValueEquals(metadata, "page_id", plainId)
                || metadataValueEquals(metadata, "pageId", plainId);
        }
        return metadataValueEquals(metadata, "source_file_id", plainId)
            || metadataValueEquals(metadata, "file_id", plainId)
            || metadataValueEquals(metadata, "fileId", plainId);
    }

    private boolean metadataValueEquals(Map<String, Object> metadata, String key, String expected) {
        Object value = metadata.get(key);
        return value != null && expected.equals(String.valueOf(value));
    }

    private String metadataValue(Map<String, Object> metadata, String key) {
        if (metadata == null || key == null) {
            return "";
        }
        Object value = metadata.get(key);
        return value == null ? "" : String.valueOf(value);
    }

    private boolean metadataValueContains(Map<String, Object> metadata, String key, String expected) {
        Object value = metadata.get(key);
        return value != null && String.valueOf(value).contains(expected);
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
                String source = sourceName(document).toLowerCase(Locale.ROOT);
                return identifiers.stream()
                    .allMatch(identifier -> text.contains(identifier) || source.contains(identifier));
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

    private Mono<List<Document>> fallbackKnowledgeTitleDocuments(String query, int limit) {
        if (!isSourceContentLookup(query)) {
            return Mono.just(List.of());
        }
        String identifier = mostSpecificIdentifier(query);
        if (identifier.isBlank()) {
            return Mono.just(List.of());
        }
        return knowledgeBaseService.searchDocumentsByTitle("%" + identifier + "%", limit)
            .map(this::markFallbackDocument)
            .collectList();
    }

    private String mostSpecificIdentifier(String query) {
        List<String> identifiers = identifierTokens(query);
        String best = "";
        for (String identifier : identifiers) {
            if (identifier != null && identifier.length() > best.length()) {
                best = identifier;
            }
        }
        return best;
    }

    private boolean isSourceContentLookup(String query) {
        if (query == null || query.isBlank()) {
            return false;
        }
        String lower = query.toLowerCase(Locale.ROOT);
        return lower.contains("what is in")
            || lower.contains("content of")
            || lower.contains("file content")
            || lower.contains("document content")
            || lower.contains("show file")
            || lower.contains("show document")
            || lower.contains("read file")
            || lower.contains("read document")
            || lower.contains("что содержит")
            || lower.contains("что в файле")
            || lower.contains("что в документ")
            || lower.contains("содержимое")
            || lower.contains("покажи файл")
            || lower.contains("покажи документ")
            || lower.contains("прочитай файл")
            || lower.contains("прочитай документ")
            || lower.contains("выведи файл")
            || lower.contains("выведи документ");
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

    private Document markFallbackDocument(Document document) {
        if (document == null) {
            return null;
        }
        Map<String, Object> metadata = new LinkedHashMap<>();
        if (document.getMetadata() != null) {
            metadata.putAll(document.getMetadata());
        }
        metadata.put("fast_mode", "EXPLICIT_FALLBACK");
        metadata.putIfAbsent("rag_index_freshness", "UNINDEXED_FALLBACK");
        return new Document(document.getId(), document.getText(), metadata);
    }

    private record ExplicitDocuments(List<Document> documents, boolean indexedOnly) {
    }

    private record AuthorizedExplicitSources(
        KnowledgeBaseService.AuthorizedKnowledgePages pages,
        FileContentService.AuthorizedFiles files,
        String owner
    ) {
    }

}
