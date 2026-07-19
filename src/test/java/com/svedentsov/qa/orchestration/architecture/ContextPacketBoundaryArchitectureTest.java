package com.svedentsov.qa.orchestration.architecture;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ContextPacketBoundaryArchitectureTest {

    private static final Path ROOT = Path.of("src/main/java/com/svedentsov/qa/orchestration");
    private static final Path PACKETS = ROOT.resolve("runtime/contextpacket");

    @Test
    void facadeIsSmallAndResponsibilitiesArePackagePrivateComponents() throws IOException {
        String facade = source(PACKETS.resolve("AgentContextPacketService.java"));
        assertThat(facade.lines().count()).isLessThanOrEqualTo(400);
        assertThat(facade)
                .doesNotContain("javax.crypto")
                .doesNotContain("DatabaseClient")
                .doesNotContain("evidenceForSelection");

        for (String component : List.of(
                "ContextPacketAssembler.java",
                "ContextPacketSigner.java",
                "ContextPacketVerifier.java",
                "ContextScopePolicy.java",
                "ContextPacketCodec.java",
                "ContextPacketLimitPolicy.java",
                "ContextPacketCompatibilityMapper.java"
        )) {
            String text = source(PACKETS.resolve(component));
            assertThat(text).contains("final class").doesNotContain("public final class");
        }
    }

    @Test
    void everyDurableConsumerUsesAnAtomicReceiptAndNoModelOrApprovalApiGetsTheSignature() throws IOException {
        assertThat(source(PACKETS.resolve("AgentContextPacketService.java")))
                .contains("ContextPacketConsumptionPort consumptionPort")
                .contains("this.consumptionPort = Objects.requireNonNull(consumptionPort")
                .doesNotContain("@Autowired(required = false)");
        assertThat(source(ROOT.resolve(
                "runtime/delegation/AgentDurableDelegationInvocationMapper.java")))
                .contains("claimDurableDelegation(")
                .contains("commandFingerprint()");
        assertThat(source(ROOT.resolve(
                "runtime/approval/AgentRuntimeApprovalResumeService.java")))
                .contains("claimApproval(")
                .contains("decisionDigest()");
        assertThat(source(ROOT.resolve(
                "runtime/transcript/AgentRuntimeRecoveryCoordinator.java")))
                .contains("claimRecovery(")
                .contains("revalidateCurrentAcl(")
                .contains("AgentContextPacketService contextPacketService")
                .contains("WorkflowAclGrantResolver workflowAclGrantResolver")
                .doesNotContain("configureContextPacketBoundary");
        assertThat(source(ROOT.resolve(
                "runtime/transcript/AgentRuntimeTranscriptService.java")))
                .contains("Native transcript persistence requires signed ContextPacket support.")
                .doesNotContain("configureContextPacketService");
        assertThat(source(ROOT.resolve(
                "runtime/approval/AgentRuntimeApprovalContextFactory.java")))
                .contains("Persisted approval requires signed ContextPacket support");
        assertThat(source(ROOT.resolve(
                "runtime/planning/AgentRuntimePlannerPromptFactory.java")))
                .doesNotContain("signedContextPacket")
                .doesNotContain("AgentContextPacketService.CONTEXT_KEY");
        assertThat(source(ROOT.resolve(
                "runtime/api/AgentRuntimeApprovalController.java")))
                .contains("Public projection intentionally excludes")
                .doesNotContain("String context,");
    }

    private String source(Path path) throws IOException {
        assertThat(path).exists();
        return Files.readString(path);
    }
}
