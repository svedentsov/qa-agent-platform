package com.svedentsov.qa.chat.api.dto;

import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.svedentsov.qa.assistant.contract.AssistantPromptUsage;
import com.svedentsov.qa.assistant.contract.AssistantInteractionMode;
import com.svedentsov.qa.assistant.contract.AssistantRuntimeStatus;
import com.svedentsov.qa.rag.domain.model.QueryFormationStep;
import com.svedentsov.qa.rag.domain.model.SourceCitation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChatMessageDtoTest {

    @Test
    void exposesOwnedAssistantMessageIdAsFeedbackTargetWhenLegacyAuditIdIsAbsent() {
        UUID assistantId = UUID.randomUUID();
        ChatMessage assistant = ChatMessage.builder()
                .id(assistantId)
                .sessionId(UUID.randomUUID())
                .role(MessageRole.ASSISTANT)
                .content("Answer.")
                .createdAt(OffsetDateTime.now())
                .build();
        ChatMessage user = ChatMessage.builder()
                .id(UUID.randomUUID())
                .sessionId(assistant.getSessionId())
                .role(MessageRole.USER)
                .content("Question.")
                .createdAt(OffsetDateTime.now())
                .build();

        assertThat(ChatMessageDto.fromEntity(assistant).requestId()).isEqualTo(assistantId.toString());
        assertThat(ChatMessageDto.fromEntity(user).requestId()).isNull();
    }

    @Test
    void reloadKeepsStoredFastAgentCitationsWithoutTrustingRuntimeFallbacks() {
        SourceCitation stored = new SourceCitation(
                "requirements.txt",
                "UNIQUE_TOKEN=FAST_AGENT",
                Map.of("file_id", UUID.randomUUID().toString()),
                "file-chunk",
                1.0f
        );
        ChatMessage fastAgent = ChatMessage.builder()
                .id(UUID.randomUUID())
                .sessionId(UUID.randomUUID())
                .role(MessageRole.ASSISTANT)
                .content("UNIQUE_TOKEN=FAST_AGENT")
                .createdAt(OffsetDateTime.now())
                .interactionMode(AssistantInteractionMode.AGENT)
                .sourceCitations(List.of(stored))
                .build();

        ChatMessageDto fastDto = ChatMessageDto.fromEntityWithResolvedCitations(
                fastAgent,
                null,
                List.of()
        );

        assertThat(fastDto.sourceCitations()).containsExactly(stored);

        fastAgent.setRuntimeStatus(AssistantRuntimeStatus.COMPLETED);
        ChatMessageDto runtimeDto = ChatMessageDto.fromEntityWithResolvedCitations(
                fastAgent,
                null,
                List.of()
        );

        assertThat(runtimeDto.sourceCitations()).isEmpty();
    }

    @Test
    void includesFastRouteModelAndDurationWithoutTokenMetrics() {
        ChatMessage message = ChatMessage.builder()
                .id(UUID.randomUUID())
                .sessionId(UUID.randomUUID())
                .role(MessageRole.ASSISTANT)
                .content("Exact token: RETRY-070.")
                .createdAt(OffsetDateTime.now())
                .modelName("fast-indexed-extractive")
                .totalTokens(0)
                .durationMs(8L)
                .build();

        ChatMessageDto dto = ChatMessageDto.fromEntity(message);

        assertThat(dto.generationStats()).isNotNull();
        assertThat(dto.generationStats().model()).isEqualTo("fast-indexed-extractive");
        assertThat(dto.generationStats().durationMs()).isEqualTo(8L);
        assertThat(dto.generationStats().totalTokens()).isNull();
        assertThat(dto.generationStats().tokensPerSecond()).isNull();
        assertThat(dto.generationStats().tokenMetricsApplicable()).isFalse();
    }

    @Test
    void omitsZeroDurationAndZeroTokenMetrics() {
        ChatMessage message = ChatMessage.builder()
                .id(UUID.randomUUID())
                .sessionId(UUID.randomUUID())
                .role(MessageRole.ASSISTANT)
                .content("Fast answer without measured duration.")
                .createdAt(OffsetDateTime.now())
                .modelName("fast-indexed-extractive")
                .totalTokens(0)
                .durationMs(0L)
                .build();

        ChatMessageDto dto = ChatMessageDto.fromEntity(message);

        assertThat(dto.generationStats()).isNotNull();
        assertThat(dto.generationStats().model()).isEqualTo("fast-indexed-extractive");
        assertThat(dto.generationStats().totalTokens()).isNull();
        assertThat(dto.generationStats().durationMs()).isNull();
        assertThat(dto.generationStats().tokensPerSecond()).isNull();
        assertThat(dto.generationStats().tokenMetricsApplicable()).isFalse();
    }

    @Test
    void keepsTokenSpeedWhenTokenMetricsAreAvailable() {
        ChatMessage message = ChatMessage.builder()
                .id(UUID.randomUUID())
                .sessionId(UUID.randomUUID())
                .role(MessageRole.ASSISTANT)
                .content("Generated answer.")
                .createdAt(OffsetDateTime.now())
                .modelName("llama3.2")
                .totalTokens(128)
                .durationMs(2000L)
                .build();

        ChatMessageDto dto = ChatMessageDto.fromEntity(message);

        assertThat(dto.generationStats()).isNotNull();
        assertThat(dto.generationStats().model()).isEqualTo("llama3.2");
        assertThat(dto.generationStats().totalTokens()).isEqualTo(128);
        assertThat(dto.generationStats().durationMs()).isEqualTo(2000L);
        assertThat(dto.generationStats().tokensPerSecond()).isEqualTo(64.0);
        assertThat(dto.generationStats().tokenMetricsApplicable()).isTrue();
    }

    @Test
    void decodesWorkflowTraceJson() {
        ChatMessage message = ChatMessage.builder()
                .id(UUID.randomUUID())
                .sessionId(UUID.randomUUID())
                .role(MessageRole.ASSISTANT)
                .content("Agent answer.")
                .createdAt(OffsetDateTime.now())
                .workflowTrace(Json.of("""
                        [{"event":"route_decided","message":"Request routed to AGENT_WORKFLOW","details":{"handler":"AGENT_WORKFLOW"}}]
                        """))
                .build();

        ChatMessageDto dto = ChatMessageDto.fromEntity(message);

        assertThat(dto.workflowTrace()).containsExactly(Map.of(
                "event", "route_decided",
                "title", "Request routed to AGENT_WORKFLOW",
                "message", "Request routed to AGENT_WORKFLOW",
                "details", Map.of("handler", "AGENT_WORKFLOW")
        ));
    }

    @Test
    @SuppressWarnings("unchecked")
    void snapshotsCollectionsAndTraceBeforeExposingApiResponse() {
        Map<String, String> attachment = new LinkedHashMap<>();
        attachment.put("name", "report.md");
        List<Map<String, String>> attachments = new ArrayList<>(List.of(attachment));
        AssistantPromptUsage usage = new AssistantPromptUsage(UUID.randomUUID(), "Helper", Map.of("target", "chat"), "abc123", "insert");
        List<AssistantPromptUsage> promptUsages = new ArrayList<>(List.of(usage));
        Map<String, Object> citationMetadata = new LinkedHashMap<>();
        citationMetadata.put("rank", 1);
        List<SourceCitation> citations = new ArrayList<>(List.of(
                new SourceCitation("kb", "snippet", citationMetadata, "chunk-1", 0.9f)
        ));
        Map<String, Object> stepResult = new LinkedHashMap<>();
        stepResult.put("terms", new ArrayList<>(List.of("release")));
        List<QueryFormationStep> history = new ArrayList<>(List.of(
                new QueryFormationStep("parse", "Разбор запроса", stepResult)
        ));
        ChatMessageDto directDto = new ChatMessageDto(
                UUID.randomUUID(),
                null,
                MessageRole.ASSISTANT,
                "Agent answer.",
                OffsetDateTime.now(),
                null,
                null,
                null,
                history,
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
                null
        );
        ChatMessage message = ChatMessage.builder()
                .id(UUID.randomUUID())
                .sessionId(UUID.randomUUID())
                .role(MessageRole.ASSISTANT)
                .content("Agent answer.")
                .createdAt(OffsetDateTime.now())
                .attachments(attachments)
                .promptUsages(promptUsages)
                .sourceCitations(citations)
                .runtimeStatus(AssistantRuntimeStatus.TIMEOUT)
                .workflowTrace(Json.of("""
                        [{"event":"route_decided","details":{"steps":["planner"]}}]
                        """))
                .build();

        ChatMessageDto dto = ChatMessageDto.fromEntity(message);
        assertThat(dto.runtimeStatus()).isEqualTo(AssistantRuntimeStatus.TIMEOUT);
        attachment.put("late", "mutation");
        attachments.add(Map.of("name", "late.md"));
        promptUsages.add(new AssistantPromptUsage(UUID.randomUUID(), "Late", Map.of(), "late", "insert"));
        citationMetadata.put("late", true);
        citations.add(new SourceCitation("late", "late", Map.of(), "chunk-2", 0.1f));
        ((List<Object>) stepResult.get("terms")).add("late");
        history.add(new QueryFormationStep("late", "late", Map.of()));

        assertThat(dto.attachments()).containsExactly(Map.of("name", "report.md"));
        assertThat(dto.promptUsages()).containsExactly(usage);
        assertThat(dto.sourceCitations()).hasSize(1);
        assertThat(dto.sourceCitations().get(0).metadata()).containsExactly(Map.entry("rank", 1));
        assertThat((List<Object>) ((Map<String, Object>) dto.workflowTrace().get(0).get("details")).get("steps"))
                .containsExactly("planner");

        assertThatThrownBy(() -> dto.attachments().add(Map.of("name", "mutation.md")))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> dto.attachments().get(0).put("name", "mutation.md"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> dto.promptUsages().add(usage))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> dto.sourceCitations().add(new SourceCitation("x", "x", Map.of(), "x", 0.1f)))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> dto.sourceCitations().get(0).metadata().put("mutation", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> dto.workflowTrace().add(Map.of("event", "mutation")))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> ((Map<String, Object>) dto.workflowTrace().get(0).get("details")).put("mutation", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> ((List<Object>) ((Map<String, Object>) dto.workflowTrace().get(0).get("details")).get("steps")).add("mutation"))
                .isInstanceOf(UnsupportedOperationException.class);

        assertThat((List<Object>) ((Map<String, Object>) directDto.queryFormationHistory().get(0).result()).get("terms"))
                .containsExactly("release");
        assertThatThrownBy(() -> directDto.queryFormationHistory().add(new QueryFormationStep("mutation", "mutation", Map.of())))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> ((List<Object>) ((Map<String, Object>) directDto.queryFormationHistory().get(0).result()).get("terms")).add("mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
