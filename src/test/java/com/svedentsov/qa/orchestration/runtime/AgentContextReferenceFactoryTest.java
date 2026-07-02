package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentContextReferenceFactoryTest {

    private final AgentContextReferenceFactory factory = new AgentContextReferenceFactory();

    @Test
    void deniesAbsolutePathOutsideWorkspaceAndKeepsWorkspacePathReferenceOnly() {
        Path workspaceRoot = Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize();
        Path outsideWorkspace = workspaceRoot.getRoot().resolve("outside-context-reference.txt").toAbsolutePath().normalize();
        Path insideWorkspace = workspaceRoot.resolve("docs/refactoring/context-reference.md").toAbsolutePath().normalize();

        assertThat(factory.securityDecision(
                AgentContextReferenceType.FILE,
                factory.sourceUri(AgentContextReferenceType.FILE, outsideWorkspace.toString()),
                outsideWorkspace.toString()
        )).isEqualTo(AgentContextReferenceFactory.SECURITY_DENIED_OUTSIDE_ROOT);

        assertThat(factory.securityDecision(
                AgentContextReferenceType.FILE,
                factory.sourceUri(AgentContextReferenceType.FILE, insideWorkspace.toString()),
                insideWorkspace.toString()
        )).isEqualTo(AgentContextReferenceFactory.SECURITY_ALLOWED_REFERENCE_ONLY);

        assertThat(factory.securityDecision(
                AgentContextReferenceType.FILE,
                "file:" + outsideWorkspace,
                "opaque-file-id"
        )).isEqualTo(AgentContextReferenceFactory.SECURITY_DENIED_OUTSIDE_ROOT);
    }

    @Test
    void buildsStableReferenceSetHashAndDeduplicatesBySourceAndRetrievalMethod() {
        AgentContextReference first = reference("source-a", "rag");
        AgentContextReference duplicateFirst = reference("source-a", "rag");
        AgentContextReference second = reference("source-b", "session-search");

        AgentContextReferences firstOrder = factory.references(List.of(second, first, duplicateFirst));
        AgentContextReferences secondOrder = factory.references(List.of(first, second));

        assertThat(firstOrder.referenceCount()).isEqualTo(2);
        assertThat(firstOrder.referenceSetHash()).isEqualTo(secondOrder.referenceSetHash());
        assertThat(firstOrder.rawContentIncluded()).isFalse();
        assertThat(firstOrder.references())
                .extracting(AgentContextReference::referenceId)
                .isSorted();
    }

    @Test
    void stringValueKeepsNullableContractForResolverFallbacks() {
        assertThat(factory.stringValue(null)).isNull();
        assertThat(factory.stringValue(42)).isEqualTo("42");
    }

    private AgentContextReference reference(String sourceId, String retrievalMethod) {
        return factory.reference(
                AgentContextReferenceType.KNOWLEDGE_PAGE,
                sourceId,
                factory.sourceUri(AgentContextReferenceType.KNOWLEDGE_PAGE, sourceId),
                "tenant:t|project:p|session:s",
                retrievalMethod,
                AgentContextReferenceFactory.SECURITY_ALLOWED_EXPLICIT_ID,
                Map.of("source", sourceId)
        );
    }
}
