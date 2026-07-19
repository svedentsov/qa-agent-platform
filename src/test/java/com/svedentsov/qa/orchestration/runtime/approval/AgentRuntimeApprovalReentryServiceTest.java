package com.svedentsov.qa.orchestration.runtime.approval;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.orchestration.model.ApprovalStatus;
import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.orchestration.conversation.SaveTurnCommand;
import com.svedentsov.qa.orchestration.conversation.TurnCommitMode;
import com.svedentsov.qa.orchestration.conversation.TurnWriteResult;
import com.svedentsov.qa.orchestration.conversation.TurnWriter;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.TurnOutcome;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeTranscriptService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AgentRuntimeApprovalReentryServiceTest {

    @Test
    void approvedResultUsesTheSingleWriterWithExactCorrelationAndEvidence() {
        Dependencies dependencies = dependencies();
        Coordinates coordinates = coordinates();
        UUID firstEvidence = UUID.randomUUID();
        UUID secondEvidence = UUID.randomUUID();
        PendingApproval approval = approval(
                coordinates,
                List.of(firstEvidence, secondEvidence),
                ApprovalStatus.APPROVED
        );
        stubAcceptedTurnAndWriter(dependencies, coordinates);

        StepVerifier.create(dependencies.service().publishApprovedResult(
                        approval,
                        new AgentRuntimeObservation(
                                "gated-agent",
                                AgentRuntimeObservation.Status.SUCCESS,
                                "Approved action completed.",
                                Map.of("approvalSatisfied", true)
                        )
                ))
                .verifyComplete();

        SaveTurnCommand command = capture(dependencies.writer());
        assertThat(command.acceptedTurn().sessionId()).isEqualTo(coordinates.sessionId());
        assertThat(command.acceptedTurn().branchId()).isEqualTo(coordinates.branchId());
        assertThat(command.acceptedTurn().turnId()).isEqualTo(coordinates.turnId());
        assertThat(command.acceptedTurn().commandId()).isEqualTo(coordinates.turnId());
        assertThat(command.taskId()).isEqualTo(coordinates.taskId());
        assertThat(command.assistant().content()).contains("Approved action completed.");
        assertThat(command.assistant().workflowTrace())
                .extracting(event -> event.get("event"))
                .contains("agent_runtime_approval_result_reentered");
        TurnCommitMode.Runtime runtime = (TurnCommitMode.Runtime) command.commitMode();
        assertThat(runtime.runtimeStatus()).isEqualTo(AgentRuntimeStatus.COMPLETED);
        assertThat(runtime.evidenceIds()).containsExactly(firstEvidence, secondEvidence);
        assertThat(runtime.correlation().toTraceMap()).containsAllEntriesOf(coordinates.asTraceMap());
    }

    @Test
    void rejectedApprovalCommitsControlledStopWithoutExecutingSideEffect() {
        Dependencies dependencies = dependencies();
        Coordinates coordinates = coordinates();
        UUID evidenceId = UUID.randomUUID();
        PendingApproval approval = approval(coordinates, List.of(evidenceId), ApprovalStatus.REJECTED);
        stubAcceptedTurnAndWriter(dependencies, coordinates);

        StepVerifier.create(dependencies.service().publishRejected(approval))
                .verifyComplete();

        SaveTurnCommand command = capture(dependencies.writer());
        TurnCommitMode.Runtime runtime = (TurnCommitMode.Runtime) command.commitMode();
        assertThat(runtime.runtimeStatus()).isEqualTo(AgentRuntimeStatus.CONTROLLED_STOP);
        assertThat(runtime.evidenceIds()).containsExactly(evidenceId);
        assertThat(command.assistant().content())
                .contains("отклонено")
                .contains("не выполнялось");
    }

    @Test
    void rejectedApprovalKeepsRuntimeCommitWhenNativeTranscriptIsDisabled() {
        Dependencies dependencies = dependencies(false);
        Coordinates coordinates = coordinates();
        PendingApproval approval = approval(coordinates, List.of(), ApprovalStatus.REJECTED);
        stubAcceptedTurnAndWriter(dependencies, coordinates);

        StepVerifier.create(dependencies.service().publishRejected(approval))
                .verifyComplete();

        SaveTurnCommand command = capture(dependencies.writer());
        assertThat(command.commitMode()).isInstanceOf(TurnCommitMode.Runtime.class);
        assertThat(((TurnCommitMode.Runtime) command.commitMode()).nativeTranscriptBacked())
                .isFalse();
        assertThat(command.outcome()).isEqualTo(TurnOutcome.CONTROLLED_STOP);
    }

    @Test
    void approvedResultKeepsEvidenceRuntimeCommitWhenNativeTranscriptIsDisabled() {
        Dependencies dependencies = dependencies(false);
        Coordinates coordinates = coordinates();
        UUID evidenceId = UUID.randomUUID();
        PendingApproval approval = approval(
                coordinates,
                List.of(evidenceId),
                ApprovalStatus.APPROVED
        );
        stubAcceptedTurnAndWriter(dependencies, coordinates);

        StepVerifier.create(dependencies.service().publishApprovedResult(
                        approval,
                        new AgentRuntimeObservation(
                                "gated-agent",
                                AgentRuntimeObservation.Status.SUCCESS,
                                "Approved action completed.",
                                Map.of("approvalSatisfied", true)
                        )
                ))
                .verifyComplete();

        SaveTurnCommand command = capture(dependencies.writer());
        assertThat(command.commitMode()).isInstanceOf(TurnCommitMode.Runtime.class);
        TurnCommitMode.Runtime runtime = (TurnCommitMode.Runtime) command.commitMode();
        assertThat(runtime.evidenceIds()).containsExactly(evidenceId);
        assertThat(runtime.nativeTranscriptBacked()).isFalse();
        assertThat(command.outcome()).isEqualTo(TurnOutcome.SUCCEEDED);
        assertThat(command.assistant().content()).contains("Approved action completed.");
    }

    @Test
    void secretsAreRedactedBeforeTheWriterBoundary() {
        Dependencies dependencies = dependencies();
        Coordinates coordinates = coordinates();
        String secret = "TOKEN_SECRET_APPROVAL_REENTRY";
        PendingApproval approval = approval(coordinates, List.of(), ApprovalStatus.APPROVED);
        approval.setActionToApprove("DELEGATE_TASK token=" + secret);
        stubAcceptedTurnAndWriter(dependencies, coordinates);

        StepVerifier.create(dependencies.service().publishApprovedResult(
                        approval,
                        new AgentRuntimeObservation(
                                "gated-agent",
                                AgentRuntimeObservation.Status.SUCCESS,
                                "completed token=" + secret,
                                Map.of("authorization", "Bearer " + secret)
                        )
                ))
                .verifyComplete();

        SaveTurnCommand command = capture(dependencies.writer());
        assertThat(command.assistant().content())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(command.assistant().workflowTrace().toString()).doesNotContain(secret);
    }

    @Test
    void legacyApprovalWithoutAuthoritativeCorrelationFailsClosed() {
        Dependencies dependencies = dependencies();
        PendingApproval legacy = PendingApproval.builder()
                .id(UUID.randomUUID().toString())
                .actionToApprove("legacy")
                .status(ApprovalStatus.APPROVED)
                .createdAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60))
                .context("{\"source\":\"agent-runtime\",\"resume\":{}}")
                .build();

        StepVerifier.create(dependencies.service().publishApprovedResult(
                        legacy,
                        new AgentRuntimeObservation(
                                "legacy", AgentRuntimeObservation.Status.SUCCESS, "done", Map.of()
                        )
                ))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("runtimeCorrelation"))
                .verify();

        verifyNoInteractions(dependencies.messages(), dependencies.writer());
    }

    @Test
    void nonUserOrMismatchedTurnIsRejectedBeforeTheWriter() {
        Dependencies dependencies = dependencies();
        Coordinates coordinates = coordinates();
        ChatMessage wrongRole = userTurn(coordinates);
        wrongRole.setRole(MessageRole.ASSISTANT);
        when(dependencies.messages().findById(coordinates.turnId())).thenReturn(Mono.just(wrongRole));

        StepVerifier.create(dependencies.service().publishRejected(
                        approval(coordinates, List.of(), ApprovalStatus.REJECTED)
                ))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("exact accepted USER turn"))
                .verify();

        verify(dependencies.writer(), never()).save(any());
    }

    @Test
    void writerFailureIsPropagatedToTheApprovalLifecycle() {
        Dependencies dependencies = dependencies();
        Coordinates coordinates = coordinates();
        when(dependencies.messages().findById(coordinates.turnId()))
                .thenReturn(Mono.just(userTurn(coordinates)));
        when(dependencies.writer().save(any()))
                .thenReturn(Mono.error(new IllegalStateException("journal commit failed")));

        StepVerifier.create(dependencies.service().publishApprovedResult(
                        approval(coordinates, List.of(), ApprovalStatus.APPROVED),
                        new AgentRuntimeObservation(
                                "gated-agent", AgentRuntimeObservation.Status.SUCCESS, "done", Map.of()
                        )
                ))
                .expectErrorMatches(error -> error instanceof IllegalStateException
                        && error.getMessage().contains("journal commit failed"))
                .verify();
    }

    @Test
    void nullApprovalsAreNoOpForBothPublicationPaths() {
        Dependencies dependencies = dependencies();

        StepVerifier.create(dependencies.service().publishApprovedResult(null, null)).verifyComplete();
        StepVerifier.create(dependencies.service().publishRejected(null)).verifyComplete();

        verifyNoInteractions(dependencies.messages(), dependencies.writer());
    }

    @Test
    void malformedContextAndMissingToolCallFailClosed() throws Exception {
        Dependencies dependencies = dependencies();
        PendingApproval malformed = approval(coordinates(), List.of(), ApprovalStatus.APPROVED);
        malformed.setContext("{not-json");

        StepVerifier.create(dependencies.service().publishApprovedResult(malformed, null))
                .expectErrorMatches(error -> error instanceof IllegalArgumentException
                        && error.getMessage().contains("runtimeCorrelation"))
                .verify();

        PendingApproval missingTool = approval(coordinates(), List.of(), ApprovalStatus.APPROVED);
        Map<String, Object> root = new ObjectMapper().readValue(missingTool.getContext(), Map.class);
        Map<String, Object> resume = new LinkedHashMap<>((Map<String, Object>) root.get("resume"));
        Map<String, Object> correlation = new LinkedHashMap<>((Map<String, Object>) resume.get("runtimeCorrelation"));
        correlation.remove("toolCallId");
        resume.put("runtimeCorrelation", correlation);
        root.put("resume", resume);
        missingTool.setContext(new ObjectMapper().writeValueAsString(root));

        StepVerifier.create(dependencies.service().publishApprovedResult(missingTool, null))
                .expectErrorMatches(error -> error instanceof IllegalArgumentException
                        && error.getMessage().contains("toolCallId"))
                .verify();
    }

    @Test
    void missingAcceptedTurnFailsBeforeWriter() {
        Dependencies dependencies = dependencies();
        Coordinates coordinates = coordinates();
        when(dependencies.messages().findById(coordinates.turnId())).thenReturn(Mono.empty());

        StepVerifier.create(dependencies.service().publishRejected(
                        approval(coordinates, List.of(), ApprovalStatus.REJECTED)))
                .expectErrorMatches(error -> error instanceof IllegalArgumentException
                        && error.getMessage().contains("missing accepted USER turn"))
                .verify();

        verify(dependencies.writer(), never()).save(any());
    }

    @Test
    void everyAcceptedTurnCoordinateMustMatch() {
        Coordinates coordinates = coordinates();
        for (String mismatch : List.of("id", "sessionId", "branchId", "turnId")) {
            Dependencies dependencies = dependencies();
            ChatMessage candidate = userTurn(coordinates);
            switch (mismatch) {
                case "id" -> candidate.setId(UUID.randomUUID());
                case "sessionId" -> candidate.setSessionId(UUID.randomUUID());
                case "branchId" -> candidate.setBranchId(UUID.randomUUID());
                case "turnId" -> candidate.setTurnId(UUID.randomUUID());
                default -> throw new IllegalStateException(mismatch);
            }
            when(dependencies.messages().findById(coordinates.turnId())).thenReturn(Mono.just(candidate));

            StepVerifier.create(dependencies.service().publishRejected(
                            approval(coordinates, List.of(), ApprovalStatus.REJECTED)))
                    .expectErrorMatches(error -> error instanceof IllegalArgumentException
                            && error.getMessage().contains("exact accepted USER turn"))
                    .verify();
            verify(dependencies.writer(), never()).save(any());
        }
    }

    @Test
    void absentAndFailedExecutionCommitFailedRuntimeStatusWithSafeSummary() {
        Coordinates first = coordinates();
        Dependencies absent = dependencies();
        stubAcceptedTurnAndWriter(absent, first);
        PendingApproval blankAction = approval(first, List.of(), ApprovalStatus.APPROVED);
        blankAction.setActionToApprove(" ");

        StepVerifier.create(absent.service().publishApprovedResult(blankAction, null)).verifyComplete();
        SaveTurnCommand absentCommand = capture(absent.writer());
        assertThat(((TurnCommitMode.Runtime) absentCommand.commitMode()).runtimeStatus())
                .isEqualTo(AgentRuntimeStatus.FAILED);
        assertThat(absentCommand.assistant().workflowTrace().toString()).contains("FAILURE");

        Coordinates second = coordinates();
        Dependencies failed = dependencies();
        stubAcceptedTurnAndWriter(failed, second);
        StepVerifier.create(failed.service().publishApprovedResult(
                        approval(second, List.of(), ApprovalStatus.APPROVED),
                        new AgentRuntimeObservation(
                                "gated-agent", AgentRuntimeObservation.Status.FAILURE, " ", Map.of())))
                .verifyComplete();
        assertThat(((TurnCommitMode.Runtime) capture(failed.writer()).commitMode()).runtimeStatus())
                .isEqualTo(AgentRuntimeStatus.FAILED);
    }

    @Test
    void childApprovalUsesChildSpecificApprovedAndRejectedMessages() throws Exception {
        Coordinates approvedCoordinates = coordinates();
        Dependencies approved = dependencies();
        PendingApproval childApproved = childApproval(approvedCoordinates, ApprovalStatus.APPROVED);
        stubAcceptedTurnAndWriter(approved, approvedCoordinates);
        StepVerifier.create(approved.service().publishApprovedResult(
                        childApproved,
                        new AgentRuntimeObservation(
                                "child", AgentRuntimeObservation.Status.SUCCESS, "child done", Map.of())))
                .verifyComplete();
        assertThat(capture(approved.writer()).assistant().content()).contains("child done");

        Coordinates rejectedCoordinates = coordinates();
        Dependencies rejected = dependencies();
        PendingApproval childRejected = childApproval(rejectedCoordinates, ApprovalStatus.REJECTED);
        stubAcceptedTurnAndWriter(rejected, rejectedCoordinates);
        StepVerifier.create(rejected.service().publishRejected(childRejected)).verifyComplete();
        assertThat(capture(rejected.writer()).assistant().content()).contains("DELEGATE_TASK gated-agent");
    }

    @SuppressWarnings("unchecked")
    private PendingApproval childApproval(Coordinates coordinates, ApprovalStatus status) throws Exception {
        PendingApproval approval = approval(coordinates, List.of(), status);
        ObjectMapper mapper = new ObjectMapper();
        Map<String, Object> root = mapper.readValue(approval.getContext(), Map.class);
        Map<String, Object> resume = new LinkedHashMap<>((Map<String, Object>) root.get("resume"));
        resume.put("runtimeContext", Map.of("childExecutionId", UUID.randomUUID().toString()));
        root.put("resume", resume);
        approval.setContext(mapper.writeValueAsString(root));
        return approval;
    }

    private SaveTurnCommand capture(TurnWriter writer) {
        ArgumentCaptor<SaveTurnCommand> captor = ArgumentCaptor.forClass(SaveTurnCommand.class);
        verify(writer).save(captor.capture());
        return captor.getValue();
    }

    private void stubAcceptedTurnAndWriter(Dependencies dependencies, Coordinates coordinates) {
        when(dependencies.messages().findById(coordinates.turnId()))
                .thenReturn(Mono.just(userTurn(coordinates)));
        when(dependencies.writer().save(any())).thenAnswer(invocation -> {
            SaveTurnCommand command = invocation.getArgument(0);
            return Mono.just(TurnWriteResult.from(command, UUID.randomUUID()));
        });
    }

    private ChatMessage userTurn(Coordinates coordinates) {
        return ChatMessage.builder()
                .id(coordinates.turnId())
                .sessionId(coordinates.sessionId())
                .branchId(coordinates.branchId())
                .turnId(coordinates.turnId())
                .role(MessageRole.USER)
                .content("Run approved action")
                .createdAt(OffsetDateTime.now())
                .build();
    }

    private PendingApproval approval(
            Coordinates coordinates,
            List<UUID> evidenceIds,
            ApprovalStatus status
    ) {
        Instant now = Instant.now();
        String evidence = evidenceIds.stream()
                .map(id -> "{\"evidenceId\":\"" + id + "\"}")
                .collect(java.util.stream.Collectors.joining(","));
        return PendingApproval.builder()
                .id(UUID.randomUUID().toString())
                .actionToApprove("DELEGATE_TASK gated-agent")
                .status(status)
                .createdAt(now)
                .expiresAt(now.plusSeconds(3600))
                .context("""
                        {
                          "source": "agent-runtime",
                          "resume": {
                            "query": "Run approved action",
                            "runtimeCorrelation": {
                              "sessionId": "%s",
                              "branchId": "%s",
                              "turnId": "%s",
                              "taskId": "%s",
                              "runId": "%s",
                              "executionId": "%s",
                              "toolCallId": "%s"
                            }
                          },
                          "agentRuntimeContextPacket": {
                            "sessionId": "%s",
                            "branchId": "%s",
                            "turnId": "%s",
                            "taskId": "%s",
                            "parentRunId": "%s",
                            "parentToolCallId": "%s",
                            "evidence": [%s]
                          }
                        }
                        """.formatted(
                        coordinates.sessionId(),
                        coordinates.branchId(),
                        coordinates.turnId(),
                        coordinates.taskId(),
                        coordinates.runId(),
                        coordinates.executionId(),
                        coordinates.toolCallId(),
                        coordinates.sessionId(),
                        coordinates.branchId(),
                        coordinates.turnId(),
                        coordinates.taskId(),
                        coordinates.runId(),
                        coordinates.toolCallId(),
                        evidence
                ))
                .build();
    }

    private Coordinates coordinates() {
        return new Coordinates(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()
        );
    }

    private Dependencies dependencies() {
        return dependencies(true);
    }

    private Dependencies dependencies(boolean transcriptEnabled) {
        ChatMessageRepository messages = mock(ChatMessageRepository.class);
        TurnWriter writer = mock(TurnWriter.class);
        AgentRuntimeTranscriptService transcriptService = mock(AgentRuntimeTranscriptService.class);
        when(transcriptService.enabled()).thenReturn(transcriptEnabled);
        return new Dependencies(
                messages,
                writer,
                new AgentRuntimeApprovalReentryService(
                        messages,
                        writer,
                        new ObjectMapper(),
                        transcriptService
                )
        );
    }

    private record Dependencies(
            ChatMessageRepository messages,
            TurnWriter writer,
            AgentRuntimeApprovalReentryService service
    ) {
    }

    private record Coordinates(
            UUID sessionId,
            UUID branchId,
            UUID turnId,
            UUID taskId,
            UUID runId,
            UUID executionId,
            UUID toolCallId
    ) {
        Map<String, Object> asTraceMap() {
            return Map.of(
                    "sessionId", sessionId.toString(),
                    "branchId", branchId.toString(),
                    "turnId", turnId.toString(),
                    "taskId", taskId.toString(),
                    "runId", runId.toString(),
                    "executionId", executionId.toString(),
                    "toolCallId", toolCallId.toString()
            );
        }
    }
}
