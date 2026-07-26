package com.svedentsov.qa.orchestration.conversation;

import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import com.svedentsov.qa.chat.domain.model.MessageRole;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Exact immutable fingerprint rules shared by turn insert and retry recovery paths. */
final class TurnAcceptanceFingerprint {

    private TurnAcceptanceFingerprint() {
    }

    static void validate(
            ChatMessage message,
            ChatSession session,
            UUID branchId,
            AcceptTurnCommand command,
            List<Map<String, String>> attachments
    ) {
        if (!matches(message, session, branchId, command, attachments)) {
            throw new IllegalStateException(
                    "Turn identifier is already bound to a different accepted USER fingerprint"
            );
        }
    }

    static boolean matches(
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
}
