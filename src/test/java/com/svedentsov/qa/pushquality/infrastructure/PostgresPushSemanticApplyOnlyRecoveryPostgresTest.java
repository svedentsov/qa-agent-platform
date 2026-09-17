package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.pushquality.agent.PushMessageSemanticEvaluatorAgent;
import com.svedentsov.qa.pushquality.agent.PushSemanticAgentResultAdapter;
import com.svedentsov.qa.pushquality.agent.PushSemanticExecutionApprovalGuard;
import com.svedentsov.qa.pushquality.agent.SecuredPushSemanticAgentInvoker;
import com.svedentsov.qa.pushquality.application.*;
import com.svedentsov.qa.pushquality.integration.platform.identity.PlatformPushExecutionIdentityAdapter;
import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Full migrated PostgreSQL and encrypted artifacts; only provider/pipeline dispatch are offline doubles.
 */
@Tag("push-quality-postgres")
class PostgresPushSemanticApplyOnlyRecoveryPostgresTest {
    @BeforeAll
    static void migrate() throws Exception {
        PushQualityMigrationPostgresTest.migrate();
    }

    @AfterAll
    static void stop() {
        PushQualityMigrationPostgresTest.stopPostgres();
    }

    @Test
    void freshAgentAndExecutorApplyPersistedGuardedResponseWithOriginalIdentityAndSingleCharge(@TempDir Path artifacts) throws Exception {
        PostgreSQLContainer<?> postgres = PushQualityMigrationPostgresTest.postgres;
        var factory = ConnectionFactories.get("r2dbc:postgresql://" + postgres.getUsername() + ":" + postgres.getPassword()
            + "@" + postgres.getHost() + ":" + postgres.getMappedPort(5432) + "/" + postgres.getDatabaseName());
        try (var connection = postgres.createConnection(""); var statement = connection.createStatement()) {
            PushEvaluatorDiagnosticLlmFullSchemaFixture.verify(statement, factory, artifacts,
                PushEvaluatorDiagnosticLlmFullSchemaFixture.Scenario.APPLY_ONLY_GUARDED_RESPONSE);
        }
    }

    /**
     * Shared durable dependencies survive; every invocation creates a new agent and its in-memory cache.
     */
    static final class AgentFixture {
        final AtomicBoolean pauseWrites = new AtomicBoolean(true);
        final Sinks.One<ValidatedSemanticStageResultWrite> pendingWrite = Sinks.one();
        final AtomicInteger recoveryCalls = new AtomicInteger();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        private final PushSemanticBatchService batches;
        private final PushSemanticBatchReadPort inputs;
        private final PushSemanticExecutionApprovalGuard approvals;
        private final PushSemanticStageResultPort writes;
        private final SemanticBudgetLedgerPort ledger;
        private final PushSemanticLlmExchangePort exchanges;
        private final PushProfileRunPromptMaterialResolver prompts;
        private final PushSemanticTaskContractRegistry contracts;
        private final PushSemanticProviderPort provider;
        private final AtomicReference<PushSemanticBatchAccess> calledAccess;
        private final AtomicReference<UUID> calledAttempt;

        AgentFixture(DatabaseClient database, ObjectMapper mapper, PushGlobalEvaluatorPort globals,
                     PushSemanticBatchService batches, PushSemanticBatchReadPort inputs,
                     PushSemanticExecutionApprovalPort approval, PushSemanticStageResultPort writes,
                     SemanticBudgetLedgerPort ledger, PushSemanticLlmExchangePort exchanges,
                     PushSemanticTaskContractRegistry contracts, String providerName, String modelName,
                     PushSemanticTransportSnapshot transport, AtomicInteger calls,
                     AtomicReference<PushSemanticBatchAccess> calledAccess, AtomicReference<UUID> calledAttempt) {
            this.batches = batches;
            this.inputs = inputs;
            this.approvals = new PushSemanticExecutionApprovalGuard(approval, new PlatformPushExecutionIdentityAdapter());
            this.writes = write -> Mono.defer(() -> {
                if (!pauseWrites.get()) return writes.putIfAbsent(write);
                pendingWrite.tryEmitValue(write);
                return Mono.never();
            });
            this.ledger = ledger;
            this.exchanges = exchanges;
            this.contracts = contracts;
            this.calledAccess = calledAccess;
            this.calledAttempt = calledAttempt;
            var compiler = new PushEvaluatorPromptCompiler(new PushEvaluatorPromptLintValidator(), contracts);
            var materials = new PushGlobalEvaluatorPromptMaterialResolver(globals, compiler);
            this.prompts = new PushProfileRunPromptMaterialResolver(new PostgresPushProfileRunPromptRepository(database, mapper),
                new PushEvaluatorPromptLineageCompiler(materials), materials);
            this.provider = new PushSemanticProviderPort() {
                @Override
                public String providerName() {
                    return providerName;
                }

                @Override
                public PushSemanticTransportSnapshot transportSnapshot() {
                    return transport;
                }

                @Override
                public Mono<String> execute(PushSemanticLlmRequestSecurityGuard.SecuredRequest request) {
                    return Mono.fromCallable(() -> {
                        assertThat(calls.incrementAndGet()).as("apply-only must never reach physical provider again").isEqualTo(1);
                        String content = mapper.writeValueAsString(Map.of("results", List.of(Map.of(
                            "score", 1, "reason", "В тестовом примере требования проверки выполнены. Причин для снижения оценки в проверяемом тексте не обнаружено.", "evidence", List.of(Map.of(
                                "field", "title", "quote", "Title", "occurrence", 1))))));
                        return mapper.writeValueAsString(Map.ofEntries(
                            Map.entry("model", modelName), Map.entry("message", Map.of("role", "assistant", "content", content,
                                "thinking", "OFFLINE_PRIVATE_REASONING_NOT_IN_EXCHANGE")),
                            Map.entry("done", true), Map.entry("done_reason", "stop"),
                            Map.entry("prompt_eval_count", 111), Map.entry("eval_count", 22),
                            Map.entry("prompt_eval_duration", 1000000L), Map.entry("eval_duration", 2000000L),
                            Map.entry("total_duration", 4000000L), Map.entry("load_duration", 1000000L)));
                    });
                }
            };
        }

        PushSemanticAgentInvoker newInvoker() {
            return new PushSemanticAgentInvoker() {
                @Override
                public Mono<Result> invoke(Command command) {
                    calledAccess.set(command.batchAccess());
                    calledAttempt.set(command.semanticExecutionId());
                    return secured().invoke(command).doOnError(failure::set);
                }

                @Override
                public Mono<Result> recoverStoredResponse(Command command) {
                    assertThat(command.semanticExecutionId()).isEqualTo(calledAttempt.get());
                    assertThat(command.batchAccess()).usingRecursiveComparison().isEqualTo(calledAccess.get());
                    recoveryCalls.incrementAndGet();
                    return secured().recoverStoredResponse(command).flatMap(first -> {
                        assertThat(first.status()).isEqualTo(PushSemanticAgentInvoker.Status.SUCCESS);
                        // Repeat while approval is still active, with yet another fresh agent/cache.
                        return secured().recoverStoredResponse(command).map(replay -> {
                            assertThat(replay.status()).isEqualTo(PushSemanticAgentInvoker.Status.SUCCESS);
                            assertThat(replay.success().stageResultId()).isEqualTo(first.success().stageResultId());
                            assertThat(replay.success().outputFingerprint()).isEqualTo(first.success().outputFingerprint());
                            return first;
                        });
                    }).doOnError(failure::set);
                }
            };
        }

        private SecuredPushSemanticAgentInvoker secured() {
            var envelopes = new PushSemanticPromptEnvelopeFactory(contracts);
            var cache = mock(PushSemanticCachePort.class);
            when(cache.find(any(UUID.class), anyString())).thenReturn(java.util.Optional.empty());
            var execution = new PushSemanticAgentExecutionService(
                batches,
                inputs,
                new PushSemanticProviderRequestFactory(
                    envelopes,
                    new PushSemanticLlmRequestSecurityGuard(contracts, envelopes)
                ),
                provider,
                new PushSemanticProviderResponseGuard(),
                new PushSemanticTaskOutputDecoder(contracts),
                new PushSemanticOutputValidator(),
                writes,
                new PushSemanticCacheService(cache, Clock.systemUTC()),
                new PushSemanticEvaluationFingerprintFactory(contracts),
                ledger,
                prompts,
                exchanges,
                new PushEvidenceGroundingValidator()
            );
            var agent = new PushMessageSemanticEvaluatorAgent(
                batches,
                approvals,
                execution
            );
            var pipelines = mock(AgentPipelineExecutionService.class);
            when(pipelines.runSingleAgentApproved(eq(PushMessageSemanticEvaluatorAgent.AGENT_NAME), any(AgentContext.class), anyString()))
                .thenAnswer(call -> agent.execute(call.getArgument(1)));
            return new SecuredPushSemanticAgentInvoker(approvals, pipelines, agent, new PushSemanticAgentResultAdapter());
        }
    }
}
