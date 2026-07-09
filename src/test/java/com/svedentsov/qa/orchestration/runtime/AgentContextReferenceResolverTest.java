package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.openapi.api.dto.OpenApiSourceRequest;
import com.svedentsov.qa.orchestration.context.AgentWorkflowContextEnricher;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AgentContextReferenceResolverTest {

    private final AgentContextReferenceResolver resolver = new AgentContextReferenceResolver();

    @Test
    void buildsStructuredReferencesWithoutRawContextContent() {
        UUID sessionId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        UniversalRequest request = request(
                sessionId,
                "SECRET_INLINE_CONTEXT",
                List.of(fileId),
                List.of(pageId),
                new OpenApiSourceRequest.ByUrl("https://example.test/openapi.json")
        );
        AgentRuntimeIsolationEnvelope envelope = new AgentRuntimeIsolationEnvelope(
                sessionId,
                "qa@example.test",
                "user-1",
                List.of("ROLE_QA"),
                List.of("AGENT_WORKFLOW_RUN"),
                "tenant-1",
                "project-1",
                List.of("tenant-1"),
                List.of("project-1"),
                InteractionMode.AGENT,
                CapabilityProfile.AGENT,
                "test"
        );

        AgentContextReferences references = resolver.resolve(request, new AgentContext(Map.of()), envelope);

        assertThat(references.rawContentIncluded()).isFalse();
        assertThat(references.referenceSetHash()).hasSize(64);
        assertThat(references.references())
                .extracting(AgentContextReference::type)
                .contains(
                        AgentContextReferenceType.SESSION,
                        AgentContextReferenceType.FILE,
                        AgentContextReferenceType.KNOWLEDGE_PAGE,
                        AgentContextReferenceType.URL,
                        AgentContextReferenceType.INLINE_CONTEXT
                );
        assertThat(references.references().toString())
                .contains(fileId.toString(), pageId.toString(), "https://example.test/openapi.json")
                .doesNotContain("SECRET_INLINE_CONTEXT");
        assertThat(references.references())
                .allSatisfy(reference -> {
                    assertThat(reference.referenceId()).startsWith("ctxref-");
                    assertThat(reference.contentHash()).hasSize(64);
                    assertThat(reference.ownerScope()).contains("tenant:tenant-1", "project:project-1", sessionId.toString());
                });
    }

    @Test
    void marksAbsoluteKnowledgeSourceOutsideAllowedRootAsDenied() {
        String outsidePath = "C:\\Windows\\System32\\drivers\\etc\\hosts";
        Map<String, Object> knowledgeContext = Map.of(
                "sources", List.of(Map.of(
                        "ordinal", 1,
                        "docType", "file",
                        "source", outsidePath
                ))
        );
        AgentContext context = new AgentContext(Map.of(
                AgentWorkflowContextEnricher.KNOWLEDGE_CONTEXT_KEY, knowledgeContext
        ));

        AgentContextReferences references = resolver.resolve(null, context, null);

        assertThat(references.references()).hasSize(1);
        AgentContextReference reference = references.references().getFirst();
        assertThat(reference.type()).isEqualTo(AgentContextReferenceType.FILE);
        assertThat(reference.securityDecision()).isEqualTo("DENIED_OUTSIDE_ALLOWED_ROOT");
        assertThat(reference.toTraceDetails()).containsEntry("securityDecision", "DENIED_OUTSIDE_ALLOWED_ROOT");
    }

    @Test
    void keepsWorkspacePathReferenceAllowedButHashOnly() {
        String workspaceFile = Path.of(System.getProperty("user.dir"), "README.md").toString();
        Map<String, Object> knowledgeContext = Map.of(
                "sources", List.of(Map.of(
                        "ordinal", 1,
                        "docType", "file",
                        "source", workspaceFile
                ))
        );
        AgentContext context = new AgentContext(Map.of(
                AgentWorkflowContextEnricher.KNOWLEDGE_CONTEXT_KEY, knowledgeContext
        ));

        AgentContextReferences references = resolver.resolve(null, context, null);

        assertThat(references.references()).hasSize(1);
        assertThat(references.references().getFirst().securityDecision()).isEqualTo("ALLOWED_REFERENCE_ONLY");
        assertThat(references.rawContentIncluded()).isFalse();
    }

    @Test
    void includesTaskResultAndArtifactPayloadReferences() {
        UUID taskId = UUID.randomUUID();
        AgentContext context = new AgentContext(Map.of(
                "agentTaskId", taskId.toString(),
                "artifactId", "runtime-artifact-123",
                "trajectoryId", 42
        ));

        AgentContextReferences references = resolver.resolve(null, context, null);

        assertThat(references.references())
                .extracting(AgentContextReference::type)
                .contains(AgentContextReferenceType.TASK_RESULT, AgentContextReferenceType.ARTIFACT);
        assertThat(references.references())
                .anySatisfy(reference -> assertThat(reference.metadata()).containsEntry("payloadKey", "agentTaskId"))
                .anySatisfy(reference -> assertThat(reference.metadata()).containsEntry("payloadKey", "artifactId"))
                .anySatisfy(reference -> {
                    assertThat(reference.metadata()).containsEntry("payloadKey", "trajectoryId");
                    assertThat(reference.sourceId()).isEqualTo("42");
                });
        assertThat(references.references().toString())
                .contains(taskId.toString(), "runtime-artifact-123", "42");
    }

    @Test
    void extractsLinkedTmsTestCaseAsTypedContextReference() {
        UUID sessionId = UUID.randomUUID();
        UUID testCaseId = UUID.fromString("114830ce-6bb5-43db-811a-01d9cc0c4db0");
        UniversalRequest request = new UniversalRequest(
                "какое содержимое теста http://localhost:8080/tms/" + testCaseId + "/edit ?",
                sessionId,
                null,
                null,
                null,
                null,
                null,
                List.of(),
                List.of(),
                null,
                null,
                null,
                InteractionMode.AGENT
        );

        AgentContextReferences references = resolver.resolve(request, new AgentContext(Map.of()), null);

        assertThat(references.references())
                .anySatisfy(reference -> {
                    assertThat(reference.type()).isEqualTo(AgentContextReferenceType.TMS_TEST_CASE);
                    assertThat(reference.sourceId()).isEqualTo(testCaseId.toString());
                    assertThat(reference.sourceUri()).isEqualTo("tms:test-case:" + testCaseId);
                    assertThat(reference.metadata()).containsEntry("linkType", "tms_test_case");
                });
        assertThat(references.rawContentIncluded()).isFalse();
    }

    @Test
    void resolvesTaskBoardResultHandlesThroughTypedPayloadMapping() {
        UUID sessionId = UUID.randomUUID();
        UUID boardId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();

        AgentContextReferences references = resolver.resolveTaskBoardResult(
                sessionId,
                boardId,
                taskId,
                "worker-1",
                Map.of(
                        "runtimeArtifactId", "runtime-artifact-456",
                        "trajectoryId", "trajectory-789",
                        "url", "https://example.test/evidence"
                )
        );

        assertThat(references.references())
                .extracting(AgentContextReference::type)
                .contains(
                        AgentContextReferenceType.SESSION,
                        AgentContextReferenceType.TASK_RESULT,
                        AgentContextReferenceType.ARTIFACT,
                        AgentContextReferenceType.TRAJECTORY,
                        AgentContextReferenceType.URL
                );
        assertThat(references.references())
                .anySatisfy(reference -> assertThat(reference.metadata()).containsEntry("payloadKey", "runtimeArtifactId"))
                .anySatisfy(reference -> assertThat(reference.metadata()).containsEntry("payloadKey", "trajectoryId"))
                .anySatisfy(reference -> assertThat(reference.metadata()).containsEntry("payloadKey", "url"));
    }

    @Test
    void resolvesExistingTraceContextReferencesThroughPayloadViewAliases() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();

        AgentContextReferences references = resolver.resolveTraceReferences(
                sessionId,
                taskId,
                List.of(Map.of(
                        "event", "agent_runtime_observation",
                        "details", Map.of(
                                "contextReferences", Map.of(
                                        "references", List.of(Map.of(
                                                "type", "URL",
                                                "sourceId", " ",
                                                "sourceUri", "https://example.test/evidence",
                                                "retrievalMethod", "existing-trace-reference",
                                                "metadata", Map.of("sourceLine", 17)
                                        ))
                                )
                        )
                ))
        );

        assertThat(references.references())
                .anySatisfy(reference -> {
                    assertThat(reference.type()).isEqualTo(AgentContextReferenceType.URL);
                    assertThat(reference.sourceId()).isEqualTo("https://example.test/evidence");
                    assertThat(reference.sourceUri()).isEqualTo("https://example.test/evidence");
                    assertThat(reference.retrievalMethod()).isEqualTo("existing-trace-reference");
                    assertThat(reference.metadata()).containsEntry("sourceLine", 17);
                });
    }

    private UniversalRequest request(
            UUID sessionId,
            String context,
            List<UUID> fileIds,
            List<UUID> pageIds,
            OpenApiSourceRequest openApiSource
    ) {
        return new UniversalRequest(
                "Build regression tests",
                sessionId,
                null,
                context,
                null,
                null,
                openApiSource,
                fileIds,
                pageIds,
                null,
                null,
                null,
                InteractionMode.AGENT
        );
    }
}
