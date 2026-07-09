package com.svedentsov.qa.orchestration;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.chat.domain.ChatHistoryService;
import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.chat.domain.ChatSessionService;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.chat.mappers.ChatHistoryMapper;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.MessageDto;
import com.svedentsov.qa.orchestration.dto.PromptUsageDto;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentSessionMemoryVectorService;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryService;
import com.svedentsov.qa.prompt.application.service.PromptUserResolver;
import com.svedentsov.qa.prompt.application.service.UserPromptService;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import com.svedentsov.qa.shared.config.properties.AppProperties;
import com.svedentsov.qa.web.domain.repository.FileMetadataRepository;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/**
 * Описывает вложенный компонент Dialog Manager, используемый в контуре универсального агентского workflow.
 */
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
    private final UserPromptService userPromptService;
    private final PromptUserResolver promptUserResolver;
    private final ObjectMapper objectMapper;
    private final ObjectProvider<AgentSessionMemoryVectorService> sessionMemoryVectorServiceProvider;
    private final ObjectProvider<AgentRuntimeTrajectoryService> runtimeTrajectoryServiceProvider;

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
    public Mono<Void> saveTurn(ChatSession session, String userContent, String assistantContent, UUID taskId, String finalPrompt, UUID parentMessageId, List<UUID> fileIds, List<UUID> pageIds, List<PromptUsageDto> promptUsages) {
        return saveTurn(session, userContent, assistantContent, taskId, finalPrompt, parentMessageId, fileIds, pageIds, promptUsages, null);
    }

    @Transactional
    public Mono<Void> saveTurnWithCitations(ChatSession session, String userContent, String assistantContent, UUID taskId, String finalPrompt, UUID parentMessageId, List<UUID> fileIds, List<UUID> pageIds, List<PromptUsageDto> promptUsages, List<SourceCitation> sourceCitations) {
        return saveTurnWithWorkflowTrace(session, userContent, assistantContent, taskId, finalPrompt, parentMessageId, fileIds, pageIds, promptUsages, null, null, sourceCitations);
    }

    @Transactional
    public Mono<Void> saveTurn(ChatSession session, String userContent, String assistantContent, UUID taskId, String finalPrompt, UUID parentMessageId, List<UUID> fileIds, List<UUID> pageIds, List<PromptUsageDto> promptUsages, InteractionMode interactionMode) {
        return saveTurnWithWorkflowTrace(
                session,
                userContent,
                assistantContent,
                taskId,
                finalPrompt,
                parentMessageId,
                fileIds,
                pageIds,
                promptUsages,
                interactionMode,
                null
        );
    }

    @Transactional
    public Mono<Void> saveTurnWithWorkflowTrace(ChatSession session, String userContent, String assistantContent, UUID taskId, String finalPrompt, UUID parentMessageId, List<UUID> fileIds, List<UUID> pageIds, List<PromptUsageDto> promptUsages, InteractionMode interactionMode, List<Map<String, Object>> workflowTrace) {
        return saveTurnWithWorkflowTrace(session, userContent, assistantContent, taskId, finalPrompt, parentMessageId, fileIds, pageIds, promptUsages, interactionMode, workflowTrace, null);
    }

    @Transactional
    public Mono<Void> saveTurnWithWorkflowTrace(ChatSession session, String userContent, String assistantContent, UUID taskId, String finalPrompt, UUID parentMessageId, List<UUID> fileIds, List<UUID> pageIds, List<PromptUsageDto> promptUsages, InteractionMode interactionMode, List<Map<String, Object>> workflowTrace, List<SourceCitation> sourceCitations) {
        return Mono.zip(resolveFileAttachments(fileIds), resolvePageAttachments(pageIds))
                .flatMap(tuple -> {
                    List<Map<String, String>> attachments = new ArrayList<>();
                    attachments.addAll(tuple.getT1());
                    attachments.addAll(tuple.getT2());

                    return chatSessionService.findAndVerifyOwnership(session.getSessionId())
                            .flatMap(managedSession -> {
                                AtomicReference<ChatMessage> savedUserMessage = new AtomicReference<>();
                                Mono<UUID> userMessageIdMono = resolveTurnUserMessageId(
                                        managedSession,
                                        userContent,
                                        parentMessageId,
                                        attachments,
                                        promptUsages,
                                        interactionMode,
                                        savedUserMessage
                                );

                                return userMessageIdMono.flatMap(userId -> {
                                    if (assistantContent == null || assistantContent.isBlank()) {
                                        return Mono.fromRunnable(() -> indexSavedMessages(savedUserMessage.get())).then();
                                    }
                                    return chatMessageRepository.save(createMessage(
                                                    managedSession.getSessionId(),
                                                    MessageRole.ASSISTANT,
                                                    assistantContent,
                                                    userId,
                                                    taskId,
                                                    finalPrompt,
                                                    null,
                                                    null,
                                                    null,
                                                    workflowTrace,
                                                    sourceCitations
                                            ))
                                            .flatMap(saved -> chatSessionService.setActiveBranch(session.getSessionId(), userId, saved.getId())
                                                    .then(recordRuntimeTrajectory(
                                                            managedSession.getSessionId(),
                                                            userId,
                                                            saved.getId(),
                                                            taskId,
                                                            interactionMode,
                                                            userContent,
                                                            assistantContent,
                                                            workflowTrace
                                                    ))
                                                    .doOnSuccess(ignored -> indexSavedMessages(savedUserMessage.get(), saved)));
                                });
                            });
                }).then();
    }

    @Transactional
    public Mono<Void> saveTurnWithMetrics(ChatSession session, String userContent, String assistantContent, UUID taskId, String finalPrompt, String modelName, Integer tokens, Long duration, UUID parentMessageId, List<UUID> fileIds, List<UUID> pageIds, List<PromptUsageDto> promptUsages) {
        return saveTurnWithMetrics(session, userContent, assistantContent, taskId, finalPrompt, modelName, tokens, duration, parentMessageId, fileIds, pageIds, promptUsages, null);
    }

    @Transactional
    public Mono<Void> saveTurnWithMetricsAndCitations(ChatSession session, String userContent, String assistantContent, UUID taskId, String finalPrompt, String modelName, Integer tokens, Long duration, UUID parentMessageId, List<UUID> fileIds, List<UUID> pageIds, List<PromptUsageDto> promptUsages, List<SourceCitation> sourceCitations) {
        return saveTurnWithMetrics(session, userContent, assistantContent, taskId, finalPrompt, modelName, tokens, duration, parentMessageId, fileIds, pageIds, promptUsages, null, sourceCitations);
    }

    @Transactional
    public Mono<Void> saveTurnWithMetrics(ChatSession session, String userContent, String assistantContent, UUID taskId, String finalPrompt, String modelName, Integer tokens, Long duration, UUID parentMessageId, List<UUID> fileIds, List<UUID> pageIds, List<PromptUsageDto> promptUsages, InteractionMode interactionMode) {
        return saveTurnWithMetrics(session, userContent, assistantContent, taskId, finalPrompt, modelName, tokens, duration, parentMessageId, fileIds, pageIds, promptUsages, interactionMode, null);
    }

    @Transactional
    public Mono<Void> saveTurnWithMetrics(ChatSession session, String userContent, String assistantContent, UUID taskId, String finalPrompt, String modelName, Integer tokens, Long duration, UUID parentMessageId, List<UUID> fileIds, List<UUID> pageIds, List<PromptUsageDto> promptUsages, InteractionMode interactionMode, List<SourceCitation> sourceCitations) {
        return Mono.zip(resolveFileAttachments(fileIds), resolvePageAttachments(pageIds))
                .flatMap(tuple -> {
                    List<Map<String, String>> attachments = new ArrayList<>();
                    attachments.addAll(tuple.getT1());
                    attachments.addAll(tuple.getT2());

                    return chatSessionService.findAndVerifyOwnership(session.getSessionId())
                            .flatMap(managedSession -> {
                                AtomicReference<ChatMessage> savedUserMessage = new AtomicReference<>();
                                Mono<UUID> userMsgId = resolveTurnUserMessageId(
                                        managedSession,
                                        userContent,
                                        parentMessageId,
                                        attachments,
                                        promptUsages,
                                        interactionMode,
                                        savedUserMessage
                                );

                                return userMsgId.flatMap(userId -> {
                                    if (assistantContent == null || assistantContent.isBlank()) {
                                        return Mono.fromRunnable(() -> indexSavedMessages(savedUserMessage.get())).then();
                                    }
                                    ChatMessage assistant = createMessage(managedSession.getSessionId(), MessageRole.ASSISTANT, assistantContent, userId, taskId, finalPrompt, null, null, null);
                                    assistant.setModelName(modelName);
                                    assistant.setTotalTokens(tokens);
                                    assistant.setDurationMs(duration);
                                    assistant.setSourceCitations(sourceCitations);
                                    return chatMessageRepository.save(assistant)
                                            .flatMap(saved -> chatSessionService.setActiveBranch(session.getSessionId(), userId, saved.getId())
                                                    .doOnSuccess(ignored -> indexSavedMessages(savedUserMessage.get(), saved)));
                                });
                            });
                }).then();
    }

    private ChatMessage createMessage(UUID sessionId, MessageRole role, String content, UUID parentId, UUID taskId, String prompt, List<Map<String, String>> att, List<PromptUsageDto> promptUsages) {
        return createMessage(sessionId, role, content, parentId, taskId, prompt, att, promptUsages, null);
    }

    private ChatMessage createMessage(UUID sessionId, MessageRole role, String content, UUID parentId, UUID taskId, String prompt, List<Map<String, String>> att, List<PromptUsageDto> promptUsages, InteractionMode interactionMode) {
        return createMessage(sessionId, role, content, parentId, taskId, prompt, att, promptUsages, interactionMode, null);
    }

    private ChatMessage createMessage(UUID sessionId, MessageRole role, String content, UUID parentId, UUID taskId, String prompt, List<Map<String, String>> att, List<PromptUsageDto> promptUsages, InteractionMode interactionMode, List<Map<String, Object>> workflowTrace) {
        return createMessage(sessionId, role, content, parentId, taskId, prompt, att, promptUsages, interactionMode, workflowTrace, null);
    }

    private ChatMessage createMessage(UUID sessionId, MessageRole role, String content, UUID parentId, UUID taskId, String prompt, List<Map<String, String>> att, List<PromptUsageDto> promptUsages, InteractionMode interactionMode, List<Map<String, Object>> workflowTrace, List<SourceCitation> sourceCitations) {
        ChatMessage msg = chatHistoryMapper.toChatMessageEntity(sessionId, role, content, parentId, taskId, prompt);
        msg.setAttachments(att);
        msg.setPromptUsages(promptUsages);
        msg.setInteractionMode(interactionMode);
        msg.setWorkflowTrace(toJson(workflowTrace));
        msg.setSourceCitations(sourceCitations);
        return msg;
    }

    private Mono<UUID> resolveTurnUserMessageId(
            ChatSession managedSession,
            String userContent,
            UUID parentMessageId,
            List<Map<String, String>> attachments,
            List<PromptUsageDto> promptUsages,
            InteractionMode interactionMode,
            AtomicReference<ChatMessage> savedUserMessage
    ) {
        Mono<UUID> createUserMessage = Mono.defer(() -> saveNewUserMessage(
                managedSession,
                userContent,
                attachments,
                promptUsages,
                interactionMode,
                savedUserMessage
        ));
        if (parentMessageId == null) {
            return createUserMessage;
        }
        return chatMessageRepository.findById(parentMessageId)
                .filter(parent -> managedSession.getSessionId().equals(parent.getSessionId()))
                .map(ChatMessage::getId)
                .switchIfEmpty(Mono.defer(() -> {
                    log.warn(
                            "Родительское сообщение {} не найдено в сессии {}; сохраняю новое пользовательское сообщение для этого хода.",
                            parentMessageId,
                            managedSession.getSessionId()
                    );
                    return resolveReplacementUserMessageId(managedSession, userContent, createUserMessage);
                }));
    }

    private Mono<UUID> resolveReplacementUserMessageId(
            ChatSession managedSession,
            String userContent,
            Mono<UUID> createUserMessage
    ) {
        return chatMessageRepository.findTopBySessionIdAndRoleAndContentOrderByCreatedAtDesc(
                        managedSession.getSessionId(),
                        MessageRole.USER,
                        userContent
                )
                .map(ChatMessage::getId)
                .switchIfEmpty(createUserMessage);
    }

    private Mono<UUID> saveNewUserMessage(
            ChatSession managedSession,
            String userContent,
            List<Map<String, String>> attachments,
            List<PromptUsageDto> promptUsages,
            InteractionMode interactionMode,
            AtomicReference<ChatMessage> savedUserMessage
    ) {
        return chatMessageRepository.save(createMessage(
                        managedSession.getSessionId(),
                        MessageRole.USER,
                        userContent,
                        null,
                        null,
                        null,
                        attachments,
                        promptUsages,
                        interactionMode
                ))
                .flatMap(saved -> {
                    savedUserMessage.set(saved);
                    return incrementPromptUsage(promptUsages).thenReturn(saved.getId());
                });
    }

    private Json toJson(List<Map<String, Object>> value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        try {
            List<Map<String, Object>> redacted = value.stream()
                    .map(AgentRuntimeRedactor::redactMap)
                    .toList();
            return Json.of(objectMapper.writeValueAsString(redacted));
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Не удалось сериализовать трассу сценария", e);
        }
    }

    private void indexSavedMessages(ChatMessage... messages) {
        AgentSessionMemoryVectorService service = sessionMemoryVectorServiceProvider.getIfAvailable();
        if (service == null || messages == null || messages.length == 0) {
            return;
        }
        List<ChatMessage> indexable = java.util.Arrays.stream(messages)
                .filter(Objects::nonNull)
                .toList();
        if (!indexable.isEmpty()) {
            service.indexMessagesAsync(indexable);
        }
    }

    private Mono<Void> recordRuntimeTrajectory(
            UUID sessionId,
            UUID userMessageId,
            UUID assistantMessageId,
            UUID taskId,
            InteractionMode interactionMode,
            String userContent,
            String assistantContent,
            List<Map<String, Object>> workflowTrace
    ) {
        AgentRuntimeTrajectoryService service = runtimeTrajectoryServiceProvider.getIfAvailable();
        if (service == null || workflowTrace == null || workflowTrace.isEmpty()) {
            return Mono.empty();
        }
        return service.recordTurnBestEffort(
                sessionId,
                userMessageId,
                assistantMessageId,
                taskId,
                interactionMode,
                userContent,
                assistantContent,
                workflowTrace
        );
    }

    private Mono<Void> incrementPromptUsage(List<PromptUsageDto> promptUsages) {
        if (promptUsages == null || promptUsages.isEmpty()) {
            return Mono.empty();
        }
        List<UUID> promptIds = promptUsages.stream()
                .map(PromptUsageDto::promptId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (promptIds.isEmpty()) {
            return Mono.empty();
        }
        return promptUserResolver.resolve()
                .flatMapMany(userId -> Flux.fromIterable(promptIds)
                        .flatMap(promptId -> userPromptService.incrementUsage(promptId, userId)))
                .then();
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
