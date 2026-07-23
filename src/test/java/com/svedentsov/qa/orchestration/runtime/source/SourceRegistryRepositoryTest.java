package com.svedentsov.qa.orchestration.runtime.source;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;

class SourceRegistryRepositoryTest {

    @Test
    void remainsProxyableForSpringRepositoryExceptionTranslation() {
        SourceRegistryRepository target = new SourceRegistryRepository(
                mock(DatabaseClient.class),
                new ObjectMapper()
        );
        ProxyFactory proxyFactory = new ProxyFactory(target);
        proxyFactory.setProxyTargetClass(true);

        assertThat(proxyFactory.getProxy()).isInstanceOf(SourceRegistryRepository.class);
    }

    @Test
    void activeSnapshotQueriesAreSessionScopedAndNeverAuthorizeFromBindingSnapshot() {
        assertThat(SourceRegistryRepository.ACTIVE_SESSION_SOURCES_SQL)
                .contains("binding.session_id = :sessionId", "binding.active = TRUE")
                .contains("active_branch.active = TRUE")
                .contains("agent_source_effective_reader_ids(source.source_id)")
                .doesNotContain("binding.owner_id =", "binding.tenant_id =", "binding.project_id =");
        assertThat(SourceRegistryRepository.ACTIVE_SESSION_VERSIONS_SQL)
                .contains("binding.session_id = :sessionId", "binding.active = TRUE")
                .contains("active_branch.active = TRUE")
                .contains("binding.version_id = version.version_id");
        assertThat(SourceRegistryRepository.ACTIVE_SESSION_BINDINGS_SQL)
                .contains("binding.session_id = :sessionId", "binding.active = TRUE")
                .contains("active_branch.active = TRUE")
                .contains("NULLS LAST", "binding.binding_id ASC");
    }

    @Test
    void acceptedRunSnapshotUsesExactRegisteredBranchAndTurnEvenAfterBranchSwitch() {
        assertThat(SourceRegistryRepository.ACCEPTED_TURN_SOURCES_SQL)
                .contains(
                        "binding.session_id = :sessionId",
                        "binding.branch_id = :branchId",
                        "binding.turn_id = :turnId",
                        "registered_branch.branch_id = binding.branch_id",
                        "agent_source_effective_reader_ids(source.source_id)"
                )
                .doesNotContain("registered_branch.active = TRUE", "binding.active = TRUE");
        assertThat(SourceRegistryRepository.ACCEPTED_TURN_VERSIONS_SQL)
                .contains("binding.version_id = version.version_id", "binding.turn_id = :turnId")
                .doesNotContain("registered_branch.active = TRUE", "binding.active = TRUE");
        assertThat(SourceRegistryRepository.ACCEPTED_TURN_BINDINGS_SQL)
                .contains("binding.branch_id = :branchId", "binding.turn_id = :turnId")
                .doesNotContain("registered_branch.active = TRUE", "binding.active = TRUE");
        assertThat(SourceRegistryRepository.REGISTERED_BRANCH_READ_ONLY_SQL)
                .contains("branch.session_id = :sessionId", "branch.branch_id = :branchId")
                .doesNotContain("branch.active = TRUE");
    }

    @Test
    void bindLocksCurrentLogicalRowsAndWritesTheirScalarAuditSnapshotIdempotently() {
        assertThat(SourceRegistryRepository.LOCK_SOURCE_SQL)
                .contains("agent_sources", "source.source_id = :sourceId", "FOR SHARE OF source");
        assertThat(SourceRegistryRepository.LOCK_VERSION_SQL)
                .contains("agent_source_versions", "version.version_id = :versionId")
                .contains("version.source_id = :sourceId", "FOR SHARE OF version");
        assertThat(SourceRegistryRepository.UPSERT_BINDING_SQL)
                .contains("owner_id", "tenant_id", "project_id", "space_id", "access_scope")
                .contains("ON CONFLICT ON CONSTRAINT uq_agent_session_artifact_binding_dedup")
                .contains("active = TRUE", "deactivated_at = NULL")
                .doesNotContain("storage_uri");
    }

    @Test
    void durableTurnIntegrityQueryRequiresUserMessageAndSession() {
        assertThat(SourceRegistryRepository.USER_MESSAGE_BELONGS_TO_SESSION_SQL)
                .contains("FROM chat_messages")
                .contains("message.session_id = :sessionId")
                .contains("message.id = :messageId")
                .contains("message.role = 'USER'")
                .contains("FOR KEY SHARE OF message");
    }

    @Test
    void branchAndOriginQueriesUsePersistedCoordinatesAndPinnedProvenance() {
        assertThat(SourceRegistryRepository.ENSURE_DEFAULT_BRANCH_SQL)
                .contains("agent_chat_branches", ":branchId", ":sessionId", "'DEFAULT'");
        assertThat(SourceRegistryRepository.REGISTERED_ACTIVE_BRANCH_SQL)
                .contains("branch.session_id = :sessionId", "branch.branch_id = :branchId")
                .contains("branch.active = TRUE", "FOR UPDATE OF branch");
        assertThat(SourceRegistryRepository.LOCK_ACTIVE_BRANCH_BINDINGS_SQL)
                .contains("binding.session_id = :sessionId", "binding.branch_id = :branchId")
                .contains("binding.active = TRUE", "FOR UPDATE OF binding");
        assertThat(SourceRegistryRepository.LOCK_BRANCH_BINDINGS_FOR_TURN_SQL)
                .contains("binding.turn_id = :turnId")
                .doesNotContain("binding.active = TRUE");
        assertThat(SourceRegistryRepository.FIND_SOURCE_ORIGINS_SQL)
                .contains("agent_source_legacy_version_lineage", "agent_source_file_upload_receipts")
                .contains("lineage.version_id = :versionId", "receipt.version_id = :versionId")
                .doesNotContain("origin.last_version_id = :versionId");
    }

    @Test
    void loadsSnapshotQueriesSequentiallyInsteadOfSubscribingConcurrently() {
        SourceRegistryRepository repository = spy(new SourceRegistryRepository(
                mock(DatabaseClient.class),
                new ObjectMapper()
        ));
        UUID sessionId = UUID.randomUUID();
        List<String> subscriptions = new ArrayList<>();
        doReturn(Flux.defer(() -> {
            subscriptions.add("sources");
            return Flux.empty();
        })).when(repository).findActiveSessionSources(sessionId);
        doReturn(Flux.defer(() -> {
            subscriptions.add("versions");
            return Flux.empty();
        })).when(repository).findActiveSessionVersions(sessionId);
        doReturn(Flux.defer(() -> {
            subscriptions.add("bindings");
            return Flux.empty();
        })).when(repository).findActiveSessionBindings(sessionId);

        StepVerifier.create(repository.loadActiveSessionSnapshot(sessionId))
                .assertNext(snapshot -> {
                    assertThat(snapshot.sources()).isEmpty();
                    assertThat(snapshot.versions()).isEmpty();
                    assertThat(snapshot.bindings()).isEmpty();
                })
                .verifyComplete();

        assertThat(subscriptions).containsExactly("sources", "versions", "bindings");
    }
}
