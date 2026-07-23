package com.svedentsov.qa.orchestration.conversation;

import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.chat.mappers.ChatHistoryMapper;
import com.svedentsov.qa.orchestration.runtime.branch.AgentChatBranchService;
import com.svedentsov.qa.orchestration.runtime.source.AcceptedTurnSourceBindingService;
import com.svedentsov.qa.orchestration.runtime.source.AcceptedTurnSourceContext;
import com.svedentsov.qa.orchestration.runtime.source.SourceResolutionException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Transactional boundary that durably accepts exactly one USER turn before provider or runtime
 * work starts. A client retry either resolves the exact same immutable fingerprint or fails
 * closed; it never creates a second logical turn or records prompt usage twice.
 */
@Service
public class TurnAcceptanceService {

    private final ConversationSessionService sessionService;
    private final ConversationAttachmentResolver attachmentResolver;
    private final ChatMessageRepository messageRepository;
    private final ChatHistoryMapper historyMapper;
    private final PromptUsageRecorder promptUsageRecorder;
    private final AgentChatBranchService branchService;
    private final AcceptedTurnSourceBindingService sourceBindingService;
    private final ConversationJournal conversationJournal;

    public TurnAcceptanceService(
            ConversationSessionService sessionService,
            ConversationAttachmentResolver attachmentResolver,
            ChatMessageRepository messageRepository,
            ChatHistoryMapper historyMapper,
            PromptUsageRecorder promptUsageRecorder,
            AgentChatBranchService branchService,
            AcceptedTurnSourceBindingService sourceBindingService,
            ConversationJournal conversationJournal
    ) {
        this.sessionService = Objects.requireNonNull(sessionService, "sessionService");
        this.attachmentResolver = Objects.requireNonNull(attachmentResolver, "attachmentResolver");
        this.messageRepository = Objects.requireNonNull(messageRepository, "messageRepository");
        this.historyMapper = Objects.requireNonNull(historyMapper, "historyMapper");
        this.promptUsageRecorder = Objects.requireNonNull(promptUsageRecorder, "promptUsageRecorder");
        this.branchService = Objects.requireNonNull(branchService, "branchService");
        this.sourceBindingService = Objects.requireNonNull(sourceBindingService, "sourceBindingService");
        this.conversationJournal = Objects.requireNonNull(conversationJournal, "conversationJournal");
    }

    @Transactional
    public Mono<AcceptedUserTurn> accept(AcceptTurnCommand command) {
        Objects.requireNonNull(command, "command");
        return sessionService.findOrCreateSession(command.sessionId())
                .flatMap(session -> resolveAttachments(command)
                        .flatMap(resolution -> acceptResolvedTurn(session, command, resolution))
                        .flatMap(turn -> conversationJournal.accepted(turn, session.getUserName())
                                .thenReturn(turn)));
    }

    private Mono<AttachmentResolution> resolveAttachments(AcceptTurnCommand command) {
        return attachmentResolver.resolve(command.fileIds(), command.knowledgePageIds())
                .map(AttachmentResolution::authorized)
                .onErrorResume(
                        SourceResolutionException.class,
                        failure -> Mono.just(AttachmentResolution.rejected(failure))
                );
    }

    private Mono<AcceptedUserTurn> acceptResolvedTurn(
            ChatSession session,
            AcceptTurnCommand command,
            AttachmentResolution resolution
    ) {
        if (resolution.failure() != null) {
            if (command.parentMessageId() != null) {
                return Mono.error(resolution.failure());
            }
            // Persist the user's request without an unauthorized attachment projection. Resolve
            // the same ids through Source Registry after the USER row exists: its tombstone,
            // stale-version and ACL classifications are canonical. Legacy failure remains the
            // fallback only while registry rollout is disabled.
            return acceptNewTurn(session, command, List.of())
                    .flatMap(turn -> sourceBindingService.bindAcceptedTurn(
                                    turn.sessionId(),
                                    turn.branchId(),
                                    turn.turnId(),
                                    command.fileIds(),
                                    command.knowledgePageIds(),
                                    command.userContent(),
                                    command.interactionMode()
                            )
                            .map(registryContext -> turn.withSourceContext(
                                    registryContext.registryApplied()
                                            ? registryContext
                                            : AcceptedTurnSourceContext.rejected(
                                                    command.fileIds(),
                                                    command.knowledgePageIds(),
                                                    resolution.failure()
                                            )
                            )));
        }
        Mono<AcceptedUserTurn> accepted = command.parentMessageId() == null
                ? acceptNewTurn(session, command, resolution.attachments())
                : acceptRegeneration(session, command, resolution.attachments());
        return accepted.flatMap(turn -> sourceBindingService.bindAcceptedTurn(
                        turn.sessionId(),
                        turn.branchId(),
                        turn.turnId(),
                        command.fileIds(),
                        command.knowledgePageIds(),
                        command.userContent(),
                        command.interactionMode()
                )
                .map(turn::withSourceContext));
    }

    private Mono<AcceptedUserTurn> acceptNewTurn(
            ChatSession session,
            AcceptTurnCommand command,
            List<Map<String, String>> attachments
    ) {
        return branchService.resolveActiveBranch(session.getSessionId(), session.getUserName())
                .flatMap(branchId -> insertOrLoadExact(session, branchId, command, attachments)
                        .map(result -> accepted(result.message(), command.clientTurnId())));
    }

    private Mono<AcceptedUserTurn> acceptRegeneration(
            ChatSession session,
            AcceptTurnCommand command,
            List<Map<String, String>> attachments
    ) {
        UUID parentId = command.parentMessageId();
        return messageRepository.findById(parentId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException(
                        "Regeneration USER turn was not found"
                )))
                .flatMap(parent -> {
                    if (!matchesFingerprint(
                            parent,
                            session,
                            parent.getBranchId(),
                            command,
                            attachments
                    )) {
                        return acceptEditedTurn(session, parent, command, attachments);
                    }
                    return branchService.forkForRegeneration(
                                    session.getSessionId(),
                                    parentId,
                                    session.getUserName()
                            )
                            .map(forkBranchId -> new AcceptedUserTurn(
                                    session.getSessionId(),
                                    parent.getId(),
                                    forkBranchId,
                                    parent.getId(),
                                    parent.getContent(),
                                    parent.getInteractionMode(),
                                    command.clientTurnId(),
                                    AcceptedTurnSourceContext.empty(false)
                            ));
                });
    }

    /**
     * A changed prompt/source fingerprint is a replacement branch, never an in-place mutation of
     * the accepted parent turn. Exact command retries recover the replacement USER row; otherwise
     * the server creates an exclusive fork and persists a new immutable USER turn.
     */
    private Mono<AcceptedUserTurn> acceptEditedTurn(
            ChatSession session,
            ChatMessage editedParent,
            AcceptTurnCommand command,
            List<Map<String, String>> attachments
    ) {
        Mono<AcceptedUserTurn> existing = messageRepository.findById(command.clientTurnId())
                .map(message -> {
                    validateFingerprint(
                            message,
                            session,
                            message.getBranchId(),
                            command,
                            attachments
                    );
                    return accepted(message, command.clientTurnId());
                });

        Mono<AcceptedUserTurn> inserted = Mono.defer(() -> branchService.forkForEditedTurn(
                        session.getSessionId(),
                        editedParent.getId(),
                        session.getUserName()
                )
                .flatMap(forkBranchId -> insertOrLoadExact(
                                session,
                                forkBranchId,
                                command,
                                attachments
                        )
                        .map(result -> accepted(result.message(), command.clientTurnId()))));
        return existing.switchIfEmpty(inserted);
    }

    private Mono<AcceptedMessage> insertOrLoadExact(
            ChatSession session,
            UUID branchId,
            AcceptTurnCommand command,
            List<Map<String, String>> attachments
    ) {
        UUID messageId = command.clientTurnId();
        Mono<AcceptedMessage> existing = messageRepository.findById(messageId)
                .map(message -> {
                    validateFingerprint(message, session, branchId, command, attachments);
                    return new AcceptedMessage(message);
                });

        Mono<AcceptedMessage> inserted = Mono.defer(() -> {
            ChatMessage message = historyMapper.toChatMessageEntity(
                    session.getSessionId(),
                    MessageRole.USER,
                    command.userContent(),
                    null,
                    null,
                    null
            );
            message.setId(messageId);
            message.setBranchId(branchId);
            message.setTurnId(messageId);
            message.setAttachments(attachments);
            message.setPromptUsages(command.promptUsages());
            message.setInteractionMode(command.interactionMode());
            return messageRepository.save(message)
                    .switchIfEmpty(Mono.error(new IllegalStateException(
                            "USER turn persistence returned no row"
                    )))
                    .flatMap(saved -> promptUsageRecorder.recordForNewTurn(command.promptUsages())
                            .thenReturn(new AcceptedMessage(saved)));
        });

        inserted = inserted.onErrorResume(
                DataIntegrityViolationException.class,
                failure -> messageRepository.findById(messageId)
                        .map(message -> {
                            validateFingerprint(message, session, branchId, command, attachments);
                            return new AcceptedMessage(message);
                        })
                        .switchIfEmpty(Mono.error(failure))
        );
        return existing.switchIfEmpty(inserted);
    }

    private void validateFingerprint(
            ChatMessage message,
            ChatSession session,
            UUID branchId,
            AcceptTurnCommand command,
            List<Map<String, String>> attachments
    ) {
        if (!matchesFingerprint(message, session, branchId, command, attachments)) {
            throw new IllegalStateException(
                    "Turn identifier is already bound to a different accepted USER fingerprint"
            );
        }
    }

    private boolean matchesFingerprint(
            ChatMessage message,
            ChatSession session,
            UUID branchId,
            AcceptTurnCommand command,
            List<Map<String, String>> attachments
    ) {
        return message.getRole() == MessageRole.USER
                && Objects.equals(message.getSessionId(), session.getSessionId())
                && Objects.equals(message.getBranchId(), branchId)
                && Objects.equals(message.getTurnId(), message.getId())
                && Objects.equals(message.getContent(), command.userContent())
                && Objects.equals(normalize(message.getAttachments()), normalize(attachments))
                && Objects.equals(normalize(message.getPromptUsages()), normalize(command.promptUsages()))
                && Objects.equals(message.getInteractionMode(), command.interactionMode());
    }

    private static <T> List<T> normalize(List<T> values) {
        return values == null ? List.of() : values;
    }

    private static AcceptedUserTurn accepted(ChatMessage message, UUID commandId) {
        return new AcceptedUserTurn(
                message.getSessionId(),
                message.getId(),
                message.getBranchId(),
                message.getTurnId(),
                message.getContent(),
                message.getInteractionMode(),
                Objects.requireNonNull(commandId, "commandId"),
                AcceptedTurnSourceContext.empty(false)
        );
    }

    private record AcceptedMessage(ChatMessage message) {
        private AcceptedMessage {
            Objects.requireNonNull(message, "message");
        }
    }

    private record AttachmentResolution(
            List<Map<String, String>> attachments,
            SourceResolutionException failure
    ) {
        private AttachmentResolution {
            attachments = List.copyOf(attachments == null ? List.of() : attachments);
        }

        private static AttachmentResolution authorized(List<Map<String, String>> attachments) {
            return new AttachmentResolution(attachments, null);
        }

        private static AttachmentResolution rejected(SourceResolutionException failure) {
            return new AttachmentResolution(List.of(), Objects.requireNonNull(failure, "failure"));
        }
    }
}
