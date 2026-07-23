package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.web.domain.repository.FileMetadataRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;
import reactor.core.publisher.Mono;

import java.util.*;
import java.util.regex.Pattern;

/**
 * Описывает вложенный компонент Agent Follow Up Context Resolver, используемый в контуре agent runtime.
 */
@Component
public class AgentFollowUpContextResolver {

    private static final int HISTORY_SCAN_LIMIT = 20;
    private static final AgentSourceUrlParser SOURCE_URL_PARSER = new AgentSourceUrlParser();
    private static final Pattern SOURCE_NAME_PATTERN = Pattern.compile(
        "(?<![\\p{L}\\p{N}_-])[\\p{L}\\p{N}._-]+\\.(?:txt|md|pdf|csv|json|docx?|xlsx?|ya?ml)(?![\\p{L}\\p{N}_-])",
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS
    );

    private final ChatMessageRepository chatMessageRepository;
    private final FileMetadataRepository fileMetadataRepository;
    private final SecurityContextAccessor securityContextAccessor;
    private AgentWorkflowProperties workflowProperties;

    @Autowired
    public AgentFollowUpContextResolver(
        ChatMessageRepository chatMessageRepository,
        FileMetadataRepository fileMetadataRepository,
        SecurityContextAccessor securityContextAccessor
    ) {
        this.chatMessageRepository = chatMessageRepository;
        this.fileMetadataRepository = fileMetadataRepository;
        this.securityContextAccessor = securityContextAccessor;
    }

    AgentFollowUpContextResolver(ChatMessageRepository chatMessageRepository) {
        this(chatMessageRepository, null, null);
    }

    @Autowired(required = false)
    void setWorkflowProperties(AgentWorkflowProperties workflowProperties) {
        this.workflowProperties = workflowProperties;
    }

    public Mono<UniversalRequest> resolve(UniversalRequest request) {
        if (request == null
            || hasExplicitContext(request)) {
            return Mono.just(request);
        }
        SourceUrlContext sourceUrlContext = explicitSourceUrlContext(request.query());
        if (sourceUrlContext != null) {
            return Mono.just(withContext(request, sourceUrlContext.fileIds(), sourceUrlContext.knowledgePageIds()));
        }
        boolean explicitContextFollowUp = looksLikeContextFollowUp(request.query());
        boolean implicitContextFollowUp = looksLikeImplicitContextFollowUp(request.query());
        if (request.sessionId() == null || (!explicitContextFollowUp && !implicitContextFollowUp)) {
            return Mono.just(request);
        }
        String mentionedSourceName = mentionedConcreteSourceName(request.query());
        if (mentionedSourceName != null) {
            return resolveNamedFileContext(request, mentionedSourceName)
                .switchIfEmpty(Mono.defer(() -> inheritContextFromHistory(request)));
        }
        // With Source Registry enabled, attachment-free continuity is reconstructed from durable
        // branch bindings after the USER message is accepted. Do not overwrite that authority with
        // lexical/history inference here. Exact URLs/names above and explicit ids remain
        // compatibility selection inputs during dual-read rollout.
        if (workflowProperties != null && workflowProperties.isSourceRegistryEnabled()) {
            return Mono.just(request);
        }
        return explicitContextFollowUp
            ? inheritContextFromHistory(request)
            : inheritContextFromLatestUserTurn(request);
    }

    private Mono<UniversalRequest> resolveNamedFileContext(UniversalRequest request, String fileName) {
        if (fileMetadataRepository == null || securityContextAccessor == null || fileName == null || fileName.isBlank()) {
            return Mono.empty();
        }
        return securityContextAccessor.getCurrentUsername()
            .flatMap(username -> fileMetadataRepository
                .findFirstByUserNameAndFileNameOrderByCreatedAtDesc(username, fileName))
            .map(metadata -> withContext(
                request,
                metadata.getId() == null ? List.of() : List.of(metadata.getId()),
                List.of()
            ));
    }

    private Mono<UniversalRequest> inheritContextFromHistory(UniversalRequest request) {
        return chatMessageRepository.findLatestBySessionId(request.sessionId(), HISTORY_SCAN_LIMIT)
            .collectList()
            .map(messages -> withInheritedContext(request, messages));
    }

    private Mono<UniversalRequest> inheritContextFromLatestUserTurn(UniversalRequest request) {
        return chatMessageRepository.findLatestBySessionId(request.sessionId(), HISTORY_SCAN_LIMIT)
            .collectList()
            .map(messages -> withLatestUserTurnContext(request, messages));
    }

    private UniversalRequest withInheritedContext(UniversalRequest request, List<ChatMessage> messages) {
        ContextAttachment attachment = nearestContextAttachment(request.query(), messages);
        if (attachment == null) {
            return request;
        }
        return withContext(request, attachment.fileIds(), attachment.knowledgePageIds());
    }

    private UniversalRequest withLatestUserTurnContext(UniversalRequest request, List<ChatMessage> messages) {
        if (messages == null) {
            return request;
        }
        for (ChatMessage message : messages) {
            if (message != null && message.getRole() == MessageRole.USER) {
                ContextAttachment attachment = attachment(message);
                return attachment == null
                    ? request
                    : withContext(request, attachment.fileIds(), attachment.knowledgePageIds());
            }
        }
        return request;
    }

    private SourceUrlContext explicitSourceUrlContext(String query) {
        AgentSourceUrlParser.ParsedSourceUrls parsed = SOURCE_URL_PARSER.parse(query);
        if (parsed.emptyResult()) {
            return null;
        }
        return new SourceUrlContext(parsed.fileIds(), parsed.knowledgePageIds());
    }

    private UniversalRequest withContext(UniversalRequest request, List<UUID> fileIds, List<UUID> knowledgePageIds) {
        return new UniversalRequest(
            request.query(),
            request.sessionId(),
            request.parentMessageId(),
            request.context(),
            request.history(),
            request.ragOptions(),
            request.openApiSource(),
            fileIds == null || fileIds.isEmpty() ? null : fileIds,
            knowledgePageIds == null || knowledgePageIds.isEmpty() ? null : knowledgePageIds,
            request.promptUsages(),
            request.agentMentions(),
            request.modelName(),
            request.mode(),
            request.clientTurnId()
        );
    }

    private ContextAttachment nearestContextAttachment(String query, List<ChatMessage> messages) {
        if (messages == null || messages.isEmpty()) {
            return null;
        }
        String normalizedQuery = normalize(query);
        List<ContextAttachment> candidates = new ArrayList<>();
        for (ChatMessage message : messages) {
            ContextAttachment attachment = attachment(message);
            if (attachment != null) {
                candidates.add(attachment);
            }
        }
        if (candidates.isEmpty()) {
            return null;
        }
        ContextAttachment namedMatch = candidates.stream()
            .filter(candidate -> mentionsAnyName(normalizedQuery, candidate.names()))
            .findFirst()
            .orElse(null);
        if (namedMatch != null) {
            return namedMatch;
        }
        if (mentionsConcreteSourceName(normalizedQuery)) {
            return null;
        }
        return candidates.size() == 1 ? candidates.getFirst() : null;
    }

    private ContextAttachment attachment(ChatMessage message) {
        if (message == null || CollectionUtils.isEmpty(message.getAttachments())) {
            return null;
        }
        Set<UUID> fileIds = new LinkedHashSet<>();
        Set<UUID> pageIds = new LinkedHashSet<>();
        List<String> names = new ArrayList<>();
        for (Map<String, String> rawAttachment : message.getAttachments()) {
            if (rawAttachment == null) {
                continue;
            }
            UUID id = parseUuid(rawAttachment.get("id"));
            if (id == null) {
                continue;
            }
            String type = normalize(rawAttachment.get("type"));
            if ("file".equals(type)) {
                fileIds.add(id);
            } else if ("knowledge".equals(type)) {
                pageIds.add(id);
            } else {
                continue;
            }
            String name = rawAttachment.get("name");
            if (name != null && !name.isBlank()) {
                names.add(name.trim());
            }
        }
        if (fileIds.isEmpty() && pageIds.isEmpty()) {
            return null;
        }
        return new ContextAttachment(List.copyOf(fileIds), List.copyOf(pageIds), List.copyOf(names));
    }

    private boolean looksLikeContextFollowUp(String query) {
        String normalized = normalize(query);
        if (normalized.isBlank()) {
            return false;
        }
        boolean refersToContext = containsAny(normalized,
            "файл", "файла", "файле", "документ", "документа", "источник", "источника",
            "страниц", "страница", "page", "file", "document", "source");
        boolean asksForContent = containsAny(normalized,
            "точн", "полност", "текст", "содерж", "вывед", "покаж", "напечат", "процит",
            "повтор", "токен", "значен", "информац", "данн", "ответ", "что в",
            "какой", "какая", "какие", "каков", "кто", "где", "когда", "сколько", "почему", "зачем", "как ",
            "what is in", "exact", "full text", "content", "show", "print", "quote", "repeat", "token", "value");
        return refersToContext && asksForContent;
    }

    private boolean looksLikeImplicitContextFollowUp(String query) {
        String normalized = normalize(query);
        if (normalized.isBlank()) {
            return false;
        }
        return normalized.contains("?") || containsAny(normalized,
            "какой", "какая", "какое", "какие", "каков", "кто ", "кто?", "где ", "где?",
            "когда ", "когда?", "сколько", "почему", "зачем", "что ", "что?", "чем ", "чем?", "как ", "как?",
            "what ", "which ", "who ", "where ", "when ", "how ", "why ");
    }

    private boolean mentionsAnyName(String normalizedQuery, List<String> names) {
        if (normalizedQuery == null || normalizedQuery.isBlank() || names == null) {
            return false;
        }
        return names.stream()
            .filter(Objects::nonNull)
            .map(this::normalize)
            .filter(name -> !name.isBlank())
            .anyMatch(normalizedQuery::contains);
    }

    private boolean mentionsConcreteSourceName(String query) {
        return query != null && SOURCE_NAME_PATTERN.matcher(query).find();
    }

    private String mentionedConcreteSourceName(String query) {
        if (query == null) {
            return null;
        }
        java.util.regex.Matcher matcher = SOURCE_NAME_PATTERN.matcher(query);
        return matcher.find() ? matcher.group() : null;
    }

    private boolean hasExplicitContext(UniversalRequest request) {
        return !CollectionUtils.isEmpty(request.fileIds()) || !CollectionUtils.isEmpty(request.knowledgePageIds());
    }

    private boolean containsAny(String value, String... needles) {
        for (String needle : needles) {
            if (value.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private String normalize(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).trim();
    }

    private UUID parseUuid(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    /**
     * Хранит компактный набор данных Context Attachment, передаваемый внутри контура agent runtime.
     */
    private record ContextAttachment(List<UUID> fileIds, List<UUID> knowledgePageIds, List<String> names) {
    }

    /**
     * Хранит компактный набор данных Source URL Context, передаваемый внутри контура agent runtime.
     */
    private record SourceUrlContext(List<UUID> fileIds, List<UUID> knowledgePageIds) {
    }
}
