package com.svedentsov.qa.orchestration.dto;

import com.svedentsov.qa.assistant.contract.AssistantInteractionMode;
import com.svedentsov.qa.assistant.contract.AssistantTurnRequest;
import com.svedentsov.qa.chat.api.dto.ChatRequest;
import com.svedentsov.qa.rag.api.dto.RagQueryRequest;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ClientTurnIdentityContractTest {

    @Test
    void everyPublicTurnRequestRequiresAClientTurnIdentity() {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();

            UniversalRequest universal = new UniversalRequest(
                    "question", UUID.randomUUID(), null, null, null, null, null,
                    List.of(), List.of(), null, null, null, InteractionMode.AGENT, null
            );
            ChatRequest chat = new ChatRequest(
                    "question", UUID.randomUUID(), null, null, null, null, AssistantInteractionMode.CHAT
            );
            RagQueryRequest rag = new RagQueryRequest(
                    "question", UUID.randomUUID(), null, null, null,
                    List.of(), List.of(), null, null
            );

            assertThat(validator.validate(universal))
                    .anySatisfy(violation -> assertThat(violation.getPropertyPath().toString())
                            .isEqualTo("clientTurnId"));
            assertThat(validator.validate(chat))
                    .anySatisfy(violation -> assertThat(violation.getPropertyPath().toString())
                            .isEqualTo("clientTurnId"));
            assertThat(validator.validate(rag))
                    .anySatisfy(violation -> assertThat(violation.getPropertyPath().toString())
                            .isEqualTo("clientTurnId"));
        }
    }

    @Test
    void frameworkNeutralTurnRequestRejectsMissingOrNilIdentity() {
        assertThatThrownBy(() -> assistantRequest(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("clientTurnId");
        assertThatThrownBy(() -> assistantRequest(new UUID(0L, 0L)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("clientTurnId");
        assertThat(assistantRequest(UUID.randomUUID()).clientTurnId()).isNotNull();
    }

    private AssistantTurnRequest assistantRequest(UUID clientTurnId) {
        return new AssistantTurnRequest(
                "question", UUID.randomUUID(), null, null, null, null,
                null, List.of(), List.of(), null, null, null, AssistantInteractionMode.CHAT, clientTurnId
        );
    }
}
