package com.svedentsov.qa.orchestration.conversation.projection;

import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryRepository;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

@Component
class TrajectoryListener implements ConversationProjectionListener {

    static final String CONSUMER_NAME = "conversation-trajectory-v1";

    private final ChatMessageRepository chatMessageRepository;
    private final AgentRuntimeTrajectoryRepository trajectoryRepository;
    private final AgentRuntimeTrajectoryService trajectoryService;
    private final CanonicalTrajectoryJournalReader journalReader;

    public TrajectoryListener(
            ChatMessageRepository chatMessageRepository,
            AgentRuntimeTrajectoryRepository trajectoryRepository,
            AgentRuntimeTrajectoryService trajectoryService,
            CanonicalTrajectoryJournalReader journalReader
    ) {
        this.chatMessageRepository = chatMessageRepository;
        this.trajectoryRepository = trajectoryRepository;
        this.trajectoryService = trajectoryService;
        this.journalReader = journalReader;
    }

    @Override
    public String consumerName() {
        return CONSUMER_NAME;
    }

    @Override
    public boolean supports(ConversationProjectionEventType eventType) {
        return eventType == ConversationProjectionEventType.ASSISTANT_TURN_COMMITTED_V1;
    }

    @Override
    public Mono<Void> project(ConversationProjectionEvent event) {
        ConversationProjectionEvent projection = Objects.requireNonNull(event, "event");
        if (!supports(projection.eventType())) {
            return Mono.error(new IllegalArgumentException("Trajectory listener received an unsupported event"));
        }
        return journalReader.read(projection)
                .flatMap(canonical -> trajectoryRepository
                        .findByAssistantMessageId(projection.assistantMessageId())
                        .hasElement()
                        .flatMap(exists -> exists ? Mono.empty() : createTrajectory(canonical)));
    }

    private Mono<Void> createTrajectory(
            CanonicalTrajectoryJournalReader.CanonicalAssistantTurn canonical
    ) {
        if (canonical.workflowTrace().isEmpty()) {
            return Mono.empty();
        }
        return chatMessageRepository.findById(canonical.userMessageId())
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Trajectory projection references a missing USER message")))
                .flatMap(accepted -> {
                    validateAcceptedMessage(accepted, canonical);
                    return trajectoryService.recordTurn(
                            canonical.sessionId(),
                            canonical.userMessageId(),
                            canonical.assistantMessageId(),
                            canonical.taskId(),
                            canonical.interactionMode(),
                            accepted.getContent(),
                            canonical.assistantContent(),
                            canonical.workflowTrace()).then();
                })
                .onErrorResume(DataIntegrityViolationException.class, error ->
                        trajectoryRepository.findByAssistantMessageId(canonical.assistantMessageId())
                                .hasElement()
                                .flatMap(exists -> exists ? Mono.empty() : Mono.error(error)));
    }

    private void validateAcceptedMessage(
            ChatMessage user,
            CanonicalTrajectoryJournalReader.CanonicalAssistantTurn canonical
    ) {
        boolean valid = user.getRole() == MessageRole.USER
                && Objects.equals(user.getId(), canonical.userMessageId())
                && Objects.equals(user.getSessionId(), canonical.sessionId())
                && Objects.equals(user.getBranchId(), canonical.branchId())
                && Objects.equals(user.getTurnId(), canonical.turnId())
                && sha256(user.getContent()).equals(canonical.userContentHash());
        if (!valid) {
            throw new IllegalStateException(
                    "Trajectory USER message does not match the hash-bound canonical turn");
        }
    }

    private String sha256(String value) {
        try {
            byte[] bytes = (value == null ? "" : value).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }
}
