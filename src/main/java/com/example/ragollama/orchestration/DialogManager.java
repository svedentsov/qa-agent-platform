package com.example.ragollama.orchestration;

import com.example.ragollama.chat.domain.ChatHistoryService;
import com.example.ragollama.chat.domain.ChatMessageRepository;
import com.example.ragollama.chat.domain.ChatSessionService;
import com.example.ragollama.chat.domain.model.ChatMessage;
import com.example.ragollama.chat.domain.model.ChatSession;
import com.example.ragollama.chat.domain.model.MessageRole;
import com.example.ragollama.chat.mappers.ChatHistoryMapper;
import com.example.ragollama.knowledge.repository.KnowledgePageRepository;
import com.example.ragollama.orchestration.dto.MessageDto;
import com.example.ragollama.orchestration.dto.UniversalRequest;
import com.example.ragollama.shared.config.properties.AppProperties;
import com.example.ragollama.web.domain.repository.FileMetadataRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@Slf4j
@RequiredArgsConstructor
public class DialogManager {

    private final ChatHistoryService chatHistoryService;
    private final ChatSessionService chatSessionService;
    private final ChatMessageRepository chatMessageRepository;
    private final AppProperties appProperties;
    private final ChatHistoryMapper chatHistoryMapper;
    private final FileMetadataRepository fileMetadataRepository;
    private final KnowledgePageRepository knowledgePageRepository;

    @Transactional
    public Mono<ChatSession> findOrCreateSession(UUID sessionId) {
        return chatSessionService.findOrCreateSession(sessionId);
    }

    public Mono<List<MessageDto>> getHistoryForRequest(UniversalRequest request) {
        if (request.history() != null && !request.history().isEmpty()) {
            return Mono.just(request.history());
        }
        if (request.sessionId() == null) {
            return Mono.just(List.of());
        }
        int maxHistory = appProperties.chat().history().maxMessages();
        return chatHistoryService.getLastNMessages(request.sessionId(), maxHistory)
                .map(messages -> messages.stream()
                        .map(m -> new MessageDto(m.getMessageType().name(), m.getText()))
                        .collect(Collectors.toList())
                );
    }

    @Transactional
    public Mono<Void> saveTurn(ChatSession session, String userContent, String assistantContent, UUID taskId, String finalPrompt, UUID parentMessageId, List<UUID> fileIds, List<UUID> pageIds) {
        return Mono.zip(resolveFileAttachments(fileIds), resolvePageAttachments(pageIds))
                .flatMap(tuple -> {
                    List<Map<String, String>> attachments = new ArrayList<>();
                    attachments.addAll(tuple.getT1());
                    attachments.addAll(tuple.getT2());

                    return chatSessionService.findAndVerifyOwnership(session.getSessionId())
                            .flatMap(managedSession -> {
                                Mono<UUID> userMessageIdMono = (parentMessageId != null) ? Mono.just(parentMessageId) :
                                        chatMessageRepository.save(createMessage(managedSession.getSessionId(), MessageRole.USER, userContent, null, null, null, attachments))
                                                .map(ChatMessage::getId);

                                return userMessageIdMono.flatMap(userId -> {
                                    if (assistantContent == null || assistantContent.isBlank()) return Mono.empty();
                                    return chatMessageRepository.save(createMessage(managedSession.getSessionId(), MessageRole.ASSISTANT, assistantContent, userId, taskId, finalPrompt, null))
                                            .flatMap(saved -> chatSessionService.setActiveBranch(session.getSessionId(), userId, saved.getId()));
                                });
                            });
                }).then();
    }

    @Transactional
    public Mono<Void> saveTurnWithMetrics(ChatSession session, String userContent, String assistantContent, UUID taskId, String finalPrompt, String modelName, Integer tokens, Long duration, UUID parentMessageId, List<UUID> fileIds, List<UUID> pageIds) {
        return Mono.zip(resolveFileAttachments(fileIds), resolvePageAttachments(pageIds))
                .flatMap(tuple -> {
                    List<Map<String, String>> attachments = new ArrayList<>();
                    attachments.addAll(tuple.getT1());
                    attachments.addAll(tuple.getT2());

                    return chatSessionService.findAndVerifyOwnership(session.getSessionId())
                            .flatMap(managedSession -> {
                                Mono<UUID> userMsgId = (parentMessageId != null) ? Mono.just(parentMessageId) :
                                        chatMessageRepository.save(createMessage(managedSession.getSessionId(), MessageRole.USER, userContent, null, null, null, attachments))
                                                .map(ChatMessage::getId);

                                return userMsgId.flatMap(userId -> {
                                    if (assistantContent == null || assistantContent.isBlank()) return Mono.empty();
                                    ChatMessage assistant = createMessage(managedSession.getSessionId(), MessageRole.ASSISTANT, assistantContent, userId, taskId, finalPrompt, null);
                                    assistant.setModelName(modelName);
                                    assistant.setTotalTokens(tokens);
                                    assistant.setDurationMs(duration);
                                    return chatMessageRepository.save(assistant)
                                            .flatMap(saved -> chatSessionService.setActiveBranch(session.getSessionId(), userId, saved.getId()));
                                });
                            });
                }).then();
    }

    private ChatMessage createMessage(UUID sessionId, MessageRole role, String content, UUID parentId, UUID taskId, String prompt, List<Map<String, String>> att) {
        ChatMessage msg = chatHistoryMapper.toChatMessageEntity(sessionId, role, content, parentId, taskId, prompt);
        msg.setAttachments(att);
        return msg;
    }

    private Mono<List<Map<String, String>>> resolveFileAttachments(List<UUID> ids) {
        if (ids == null || ids.isEmpty()) return Mono.just(List.of());
        return fileMetadataRepository.findAllById(ids)
                .map(f -> Map.of("id", f.getId().toString(), "name", f.getFileName(), "type", "FILE"))
                .collectList();
    }

    private Mono<List<Map<String, String>>> resolvePageAttachments(List<UUID> ids) {
        if (ids == null || ids.isEmpty()) return Mono.just(List.of());
        return knowledgePageRepository.findAllById(ids)
                .map(p -> Map.of("id", p.getId().toString(), "name", p.getTitle(), "type", "KNOWLEDGE"))
                .collectList();
    }
}
