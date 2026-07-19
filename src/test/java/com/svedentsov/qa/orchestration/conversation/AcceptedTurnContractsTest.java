package com.svedentsov.qa.orchestration.conversation;

import com.svedentsov.qa.assistant.contract.AssistantInteractionMode;
import com.svedentsov.qa.assistant.contract.AssistantTurnRequest;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.PromptUsageDto;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.source.AcceptedTurnSourceContext;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AcceptedTurnContractsTest {

    @Test
    void acceptedTurnRequiresDurableUserMessageToBeTheTurnIdentity() {
        UUID sessionId = UUID.randomUUID();
        UUID userMessageId = UUID.randomUUID();

        assertThatThrownBy(() -> new AcceptedUserTurn(
                sessionId,
                userMessageId,
                UUID.randomUUID(),
                UUID.randomUUID(),
                "question",
                InteractionMode.AGENT
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("turnId must equal");
    }

    @Test
    void acceptedTurnNormalizesOptionalContentAndSourceContext() {
        UUID sessionId = UUID.randomUUID();
        UUID userMessageId = UUID.randomUUID();
        AcceptedUserTurn turn = new AcceptedUserTurn(
                sessionId,
                userMessageId,
                UUID.randomUUID(),
                userMessageId,
                null,
                InteractionMode.CHAT,
                null
        );

        assertThat(turn.userContent()).isEmpty();
        assertThat(turn.commandId()).isEqualTo(userMessageId);
        assertThat(turn.sourceContext()).isEqualTo(AcceptedTurnSourceContext.empty(false));
    }

    @Test
    void acceptedTurnConvenienceConstructorUsesStableSessionBranch() {
        UUID sessionId = UUID.randomUUID();
        UUID userMessageId = UUID.randomUUID();

        AcceptedUserTurn turn = new AcceptedUserTurn(
                sessionId,
                userMessageId,
                "question",
                InteractionMode.AGENT
        );

        assertThat(turn.branchId())
                .isEqualTo(AgentRuntimeCorrelationIds.defaultBranchIdForSession(sessionId));
        assertThat(turn.turnId()).isEqualTo(userMessageId);
        assertThat(turn.commandId()).isEqualTo(userMessageId);
    }

    @Test
    void replacingSourceContextReturnsASeparateAcceptedTurn() {
        UUID fileId = UUID.randomUUID();
        AcceptedUserTurn original = acceptedTurn();
        AcceptedTurnSourceContext sourceContext = AcceptedTurnSourceContext.disabled(
                List.of(fileId),
                List.of()
        );

        AcceptedUserTurn updated = original.withSourceContext(sourceContext);

        assertThat(updated).isNotSameAs(original);
        assertThat(updated.sourceContext()).isEqualTo(sourceContext);
        assertThat(original.sourceContext()).isEqualTo(AcceptedTurnSourceContext.empty(false));
    }

    @Test
    void effectiveRequestPreservesClientTurnIdentityWhenBindingSources() {
        UUID fileId = UUID.randomUUID();
        UUID clientTurnId = UUID.randomUUID();
        AcceptedUserTurn turn = acceptedTurn().withSourceContext(new AcceptedTurnSourceContext(
                List.of(fileId),
                List.of(),
                List.of(),
                true
        ));
        UniversalRequest request = new UniversalRequest(
                "question",
                turn.sessionId(),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                InteractionMode.AGENT,
                clientTurnId
        );

        UniversalRequest effective = turn.effectiveRequest(request);

        assertThat(effective.fileIds()).containsExactly(fileId);
        assertThat(effective.clientTurnId()).isEqualTo(clientTurnId);
    }

    @Test
    void neutralEffectiveRequestBindsAuthorizedSourcesWithoutTransportMapping() {
        UUID fileId = UUID.randomUUID();
        UUID clientTurnId = UUID.randomUUID();
        AcceptedUserTurn turn = acceptedTurn().withSourceContext(new AcceptedTurnSourceContext(
            List.of(fileId), List.of(), List.of(), true));
        AssistantTurnRequest request = new AssistantTurnRequest(
            "question", turn.sessionId(), null, null, List.of(), null, null,
            List.of(), List.of(), List.of(), List.of(), null,
            AssistantInteractionMode.AGENT, clientTurnId);

        AssistantTurnRequest effective = turn.effectiveRequest(request);

        assertThat(effective.fileIds()).containsExactly(fileId);
        assertThat(effective.clientTurnId()).isEqualTo(clientTurnId);
        assertThat(effective.mode()).isEqualTo(AssistantInteractionMode.AGENT);
    }

    @Test
    void acceptedTurnRejectsNullAndNilCoordinates() {
        AcceptedUserTurn valid = acceptedTurn();
        UUID nil = new UUID(0L, 0L);

        assertThatThrownBy(() -> new AcceptedUserTurn(
                null,
                valid.userMessageId(),
                valid.branchId(),
                valid.turnId(),
                valid.userContent(),
                valid.interactionMode()
        )).isInstanceOf(NullPointerException.class).hasMessage("sessionId");
        assertThatThrownBy(() -> new AcceptedUserTurn(
                valid.sessionId(),
                nil,
                valid.branchId(),
                nil,
                valid.userContent(),
                valid.interactionMode()
        )).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("userMessageId");
    }

    @Test
    void acceptCommandSnapshotsEveryCollection() {
        UUID fileId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        List<UUID> files = new ArrayList<>(List.of(fileId));
        List<UUID> pages = new ArrayList<>(List.of(pageId));
        Map<String, Object> variables = new HashMap<>();
        variables.put("suite", "smoke");
        List<PromptUsageDto> usages = new ArrayList<>(List.of(new PromptUsageDto(
                UUID.randomUUID(),
                "QA prompt",
                variables,
                "hash",
                "insert"
        )));

        AcceptTurnCommand command = new AcceptTurnCommand(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "question",
                files,
                pages,
                usages,
                InteractionMode.AGENT
        );
        files.clear();
        pages.clear();
        usages.clear();
        variables.put("suite", "regression");

        assertThat(command.fileIds()).containsExactly(fileId);
        assertThat(command.knowledgePageIds()).containsExactly(pageId);
        assertThat(command.promptUsages()).hasSize(1);
        assertThat(command.promptUsages().getFirst().variables())
                .containsEntry("suite", "smoke");
        assertThatThrownBy(() -> command.fileIds().add(UUID.randomUUID()))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void acceptCommandNormalizesOptionalListsAndContent() {
        AcceptTurnCommand command = new AcceptTurnCommand(
                UUID.randomUUID(),
                UUID.randomUUID(),
                null,
                null,
                null,
                null,
                null,
                (InteractionMode) null
        );

        assertThat(command.userContent()).isEmpty();
        assertThat(command.fileIds()).isEmpty();
        assertThat(command.knowledgePageIds()).isEmpty();
        assertThat(command.promptUsages()).isEmpty();
    }

    @Test
    void acceptCommandRejectsNullCollectionElementsAndNilIds() {
        UUID nil = new UUID(0L, 0L);

        assertThatThrownBy(() -> new AcceptTurnCommand(
                nil, null, null, "question", List.of(), List.of(), List.of(), InteractionMode.CHAT
        )).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("sessionId");

        assertThatThrownBy(() -> new AcceptTurnCommand(
                UUID.randomUUID(),
                UUID.randomUUID(),
                null,
                "question",
                java.util.Arrays.asList(UUID.randomUUID(), null),
                List.of(),
                List.of(),
                InteractionMode.CHAT
        )).isInstanceOf(NullPointerException.class).hasMessageContaining("fileIds");

        assertThatThrownBy(() -> new AcceptTurnCommand(
                UUID.randomUUID(), null, null, "question", List.of(), List.of(), List.of(), InteractionMode.CHAT
        )).isInstanceOf(NullPointerException.class).hasMessageContaining("clientTurnId");

        assertThatThrownBy(() -> new AcceptTurnCommand(
                UUID.randomUUID(), nil, null, "question", List.of(), List.of(), List.of(), InteractionMode.CHAT
        )).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("clientTurnId");
    }

    private AcceptedUserTurn acceptedTurn() {
        UUID turnId = UUID.randomUUID();
        return new AcceptedUserTurn(
                UUID.randomUUID(),
                turnId,
                UUID.randomUUID(),
                turnId,
                "question",
                InteractionMode.AGENT
        );
    }
}
