package com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local.ExploratoryBrowserReceiptLedger.AppendCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local.ExploratoryBrowserReceiptLedger.Operation;
import com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local.ExploratoryBrowserReceiptLedger.StoredReceipt;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.ActionEffect;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.ActionIntent;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.BrowserActionClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.BrowserActionKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.BrowserArtifactClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.EvidenceKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.InputDataClass;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.InputDescriptor;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.PerformActionRequest;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.Scope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryHashing;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.EMPTY_SHA256;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.ZERO_SHA256;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SourceBackedExploratoryBrowserReceiptVerifierTest {

    private static final Instant NOW = Instant.parse("2026-07-13T10:00:00Z");
    private static final Scope SCOPE = new Scope(
            UUID.fromString("81000000-0000-0000-0000-000000000001"),
            UUID.fromString("81000000-0000-0000-0000-000000000002"),
            UUID.fromString("81000000-0000-0000-0000-000000000003"));

    @TempDir Path temporary;

    @Test
    void verifiesOnlyAfterExactLedgerAndArtifactSourceReread() throws Exception {
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        ExploratoryHashing hashing = new ExploratoryHashing(mapper);
        LocalBrowserReceiptCodec codec = new LocalBrowserReceiptCodec(mapper);
        InMemoryLedger ledger = new InMemoryLedger();
        SanitizedExploratoryArtifactStore artifacts = new SanitizedExploratoryArtifactStore(
                properties(), mapper);
        SourceBackedExploratoryBrowserReceiptVerifier verifier =
                new SourceBackedExploratoryBrowserReceiptVerifier(
                        ledger, codec, artifacts, hashing, () -> NOW.plusSeconds(5));

        BrowserArtifactClaim artifact = artifacts.persist(
                UUID.fromString("82000000-0000-0000-0000-000000000001"),
                EvidenceKind.CONSOLE,
                "{\"schemaVersion\":\"j4-sanitized-console-v1\",\"entries\":[]}".getBytes(
                        StandardCharsets.UTF_8),
                NOW.plusSeconds(1));
        PerformActionRequest request = request(hashing);
        BrowserActionClaim claim = claim(codec, request, artifact);
        ledger.append(codec.encode(Operation.ACTION, request, claim, claim.finishedAt())).block();

        var verified = verifier.verifyAction(request, claim).block();
        assertEquals(SourceBackedExploratoryBrowserReceiptVerifier.VERIFIER_ID, verified.verifierId());
        assertEquals(hashing.actionReceiptHash(verified), verified.receiptHash());

        Files.write(temporary.resolve("sanitized").resolve(artifact.artifactId() + ".artifact"),
                "tampered".getBytes(StandardCharsets.UTF_8));
        assertThrows(IllegalArgumentException.class, () -> verifier.verifyAction(request, claim).block());
    }

    @Test
    void rejectsAReceiptThatCannotBeFoundByTheSameExactKey() {
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        ExploratoryHashing hashing = new ExploratoryHashing(mapper);
        LocalBrowserReceiptCodec codec = new LocalBrowserReceiptCodec(mapper);
        InMemoryLedger ledger = new InMemoryLedger();
        SanitizedExploratoryArtifactStore artifacts = new SanitizedExploratoryArtifactStore(
                properties(), mapper);
        SourceBackedExploratoryBrowserReceiptVerifier verifier =
                new SourceBackedExploratoryBrowserReceiptVerifier(
                        ledger, codec, artifacts, hashing, () -> NOW.plusSeconds(5));
        BrowserArtifactClaim artifact = artifacts.persist(
                UUID.fromString("82000000-0000-0000-0000-000000000002"),
                EvidenceKind.CONSOLE,
                "{\"schemaVersion\":\"j4-sanitized-console-v1\",\"entries\":[]}".getBytes(
                        StandardCharsets.UTF_8),
                NOW.plusSeconds(1));
        PerformActionRequest request = request(hashing);
        BrowserActionClaim claim = claim(codec, request, artifact);
        StoredReceipt stored = ledger.append(
                codec.encode(Operation.ACTION, request, claim, claim.finishedAt())).block();
        ledger.removeKey(stored);

        assertThrows(IllegalStateException.class, () -> verifier.verifyAction(request, claim).block());
    }

    private PerformActionRequest request(ExploratoryHashing hashing) {
        ActionIntent intent = new ActionIntent(
                UUID.fromString("83000000-0000-0000-0000-000000000001"),
                1, BrowserActionKind.READ_CONSOLE, ActionEffect.READ_ONLY,
                "http://127.0.0.1:8080/", EMPTY_SHA256,
                new InputDescriptor(InputDataClass.NONE, 0, EMPTY_SHA256), NOW);
        PerformActionRequest draft = new PerformActionRequest(
                SCOPE,
                UUID.fromString("84000000-0000-0000-0000-000000000001"),
                UUID.fromString("84000000-0000-0000-0000-000000000002"),
                UUID.fromString("84000000-0000-0000-0000-000000000003"),
                sha("plan"), sha("action-plan"), intent, sha("policy"), ZERO_SHA256,
                "j4-action-test-key", ZERO_SHA256);
        return new PerformActionRequest(
                draft.scope(), draft.journeyId(), draft.runId(), draft.sessionId(),
                draft.planHash(), draft.actionPlanHash(), draft.intent(),
                draft.policyDecisionHash(), draft.previousEntryHash(), draft.idempotencyKey(),
                hashing.actionRequestHash(draft));
    }

    private BrowserActionClaim claim(
            LocalBrowserReceiptCodec codec,
            PerformActionRequest request,
            BrowserArtifactClaim artifact
    ) {
        UUID receiptId = LocalBrowserReceiptCodec.stableReceiptId(
                Operation.ACTION, SCOPE.workspaceId(), request.idempotencyKey());
        BrowserActionClaim draft = new BrowserActionClaim(
                request.sessionId(), request.intent().actionId(), 1, request.requestHash(),
                request.policyDecisionHash(), request.intent().targetUri(), ActionEffect.READ_ONLY,
                false, false, false, false, List.of(artifact), NOW.plusSeconds(1),
                NOW.plusSeconds(2), receiptId.toString(), sha("placeholder"));
        return new BrowserActionClaim(
                draft.sessionId(), draft.actionId(), draft.sequence(), draft.requestHash(),
                draft.policyDecisionHash(), draft.resultingUri(), draft.observedEffect(),
                draft.externalNavigationAttempted(), draft.externalNavigationBlocked(),
                draft.networkMutationAttempted(), draft.networkMutationBlocked(), draft.artifacts(),
                draft.startedAt(), draft.finishedAt(), draft.serverReceiptId(),
                codec.claimHash(Operation.ACTION, receiptId, request.requestHash(), draft));
    }

    private LocalExploratoryBrowserProperties properties() {
        return new LocalExploratoryBrowserProperties(
                true, temporary, null, null, null, 0, true,
                "http://127.0.0.1:8080/", Duration.ofMinutes(5));
    }

    private static String sha(String value) {
        return LocalBrowserReceiptCodec.sha256(value);
    }

    private static final class InMemoryLedger implements ExploratoryBrowserReceiptLedger {
        private final Map<UUID, StoredReceipt> byId = new LinkedHashMap<>();
        private final Map<String, StoredReceipt> byKey = new LinkedHashMap<>();

        @Override public Mono<StoredReceipt> append(AppendCommand command) {
            StoredReceipt value = new StoredReceipt(
                    command.operation(), command.receiptId(), command.workspaceId(),
                    command.journeyId(), command.runId(), command.sessionId(),
                    command.idempotencyKey(), command.requestHash(), command.requestJson(),
                    command.claimHash(), command.claimJson(), command.documentHash(),
                    command.createdAt());
            String key = key(command.operation(), command.workspaceId(), command.idempotencyKey());
            StoredReceipt existing = byKey.putIfAbsent(key, value);
            if (existing != null && !existing.equals(value)) {
                return Mono.error(new IllegalStateException("conflict"));
            }
            byId.putIfAbsent(value.receiptId(), value);
            return Mono.just(existing == null ? value : existing);
        }

        @Override public Mono<StoredReceipt> findById(Operation operation, UUID receiptId) {
            StoredReceipt value = byId.get(receiptId);
            return value != null && value.operation() == operation ? Mono.just(value) : Mono.empty();
        }

        @Override public Mono<StoredReceipt> findByKey(
                Operation operation,
                UUID workspaceId,
                String idempotencyKey
        ) {
            return Mono.justOrEmpty(byKey.get(key(operation, workspaceId, idempotencyKey)));
        }

        void removeKey(StoredReceipt receipt) {
            byKey.remove(key(receipt.operation(), receipt.workspaceId(), receipt.idempotencyKey()));
        }

        private String key(Operation operation, UUID workspaceId, String idempotencyKey) {
            return operation + ":" + workspaceId + ":" + idempotencyKey;
        }
    }
}
