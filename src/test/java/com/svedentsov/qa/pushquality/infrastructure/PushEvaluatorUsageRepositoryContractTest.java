package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluatorUsagePort;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.RuleMechanism;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.*;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.EvaluatorVersionBinding;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.ResolvedEvaluator;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.core.RowsFetchSpec;
import org.springframework.test.util.ReflectionTestUtils;
import reactor.core.publisher.Flux;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.function.BiFunction;

import static com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.PROFILE_SCHEMA_VERSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** SQL/mapping contracts against mocks, not a PostgreSQL integration test. */
class PushEvaluatorUsageRepositoryContractTest {
    private static final UUID VERSION = UUID.randomUUID();
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private final DatabaseClient database = mock(DatabaseClient.class);
    private final PostgresPushEvaluatorUsageRepository repository =
        new PostgresPushEvaluatorUsageRepository(database, mapper);

    @Test
    void loadsBothSourcesUsingOneProjectBoundedQueryAndImmutableSnapshotCoordinates() {
        DatabaseClient.GenericExecuteSpec statement = mock(DatabaseClient.GenericExecuteSpec.class, RETURNS_SELF);
        RowsFetchSpec fetch = mock(RowsFetchSpec.class);
        when(database.sql(anyString())).thenReturn(statement);
        when(statement.map(any(BiFunction.class))).thenReturn(fetch);
        when(fetch.all()).thenReturn(Flux.empty());
        UUID project = UUID.randomUUID();

        assertThat(repository.load(project).collectList().block()).isEmpty();

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(database).sql(sql.capture());
        assertThat(sql.getValue()).contains(
            "WHERE draft.project_id = :projectId",
            "WHERE binding.project_id = :projectId",
            "snapshot.project_id = binding.project_id",
            "draft.revision AS draft_revision",
            "-> 'resolvedEvaluators' AS resolved_evaluators_json",
            "->> 'snapshotFingerprint' AS profile_fingerprint",
            "AND NOT EXISTS (",
            "current.project_id = binding.project_id",
            "current.profile_id = binding.profile_id",
            "current.profile_version = profile.version",
            "publication.evaluator_bindings_json",
            "WHERE publication.project_id = :projectId",
            "publication.profile_version AS profile_version",
            "candidate_binding.profile_family_id = publication.profile_id",
            "LIMIT :limit"
        ).doesNotContain("production_version_id", "current_version_id");
        verify(statement).bind("projectId", project);
        verify(statement).bind("limit", PushEvaluatorUsagePort.MAX_DOCUMENTS + 1);
    }

    @Test
    void readsFrozenPublicationLineageSeparatelyFromProfileOrdinal() throws Exception {
        Row row = row("PUBLISHED");
        var frozen = new ResolvedEvaluator("CLARITY_CHECK", "policy-v1", "d".repeat(64),
            "CONTENT_QUALITY", List.of(RuleMechanism.DETERMINISTIC), StrictnessCode.REVIEW,
            "result-v1", "implementation-v1", new EvaluatorVersionBinding(VERSION, 7, null, null));
        when(row.get("resolved_evaluators_json")).thenReturn(Json.of(mapper.writeValueAsString(List.of(frozen))));
        when(row.get("profile_fingerprint", String.class)).thenReturn("f".repeat(64));

        PushEvaluatorUsagePort.UsageDocument result = ReflectionTestUtils.invokeMethod(repository, "document", row);

        assertThat(result.version()).isEqualTo(41);
        assertThat(result.profileFingerprint()).isEqualTo("f".repeat(64));
        assertThat(result.draftRevision()).isNull();
        assertThat(result.resolvedEvaluators()).containsExactly(frozen);
        assertThat(result.form().evaluatorBindings()).singleElement().satisfies(selection ->
            assertThat(selection.evaluatorVersionId()).isEqualTo(VERSION));
    }

    @Test
    void standalonePublicationIsReadableWithoutAnOldFormOrSnapshot() throws Exception {
        Row row = row("PUBLISHED");
        when(row.get("form_json")).thenReturn(null);
        var exact = new EvaluatorBinding("CLARITY_CHECK", "CONTENT_QUALITY",
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE, VERSION, 7, "d".repeat(64),
            (String) null, null, RuntimeConfiguration.DEFAULT_DETERMINISTIC);
        when(row.get("evaluator_bindings_json")).thenReturn(Json.of(mapper.writeValueAsString(List.of(exact))));
        PushEvaluatorUsagePort.UsageDocument result = ReflectionTestUtils.invokeMethod(repository, "document", row);

        assertThat(result.form()).isNull();
        assertThat(result.resolvedEvaluators()).isEmpty();
        assertThat(result.executionBindings()).containsExactly(exact);
        assertThat(result.selections()).containsExactly(new EvaluatorSelection("CLARITY_CHECK", VERSION));
    }

    @Test
    void draftCarriesRevisionButNeverInventsPublishedLineage() throws Exception {
        Row row = row("ACTIVE_DRAFT");
        when(row.get("profile_version")).thenReturn(null);
        when(row.get("profile_id", UUID.class)).thenReturn(null);
        when(row.get("draft_id", UUID.class)).thenReturn(UUID.randomUUID());
        when(row.get("draft_revision")).thenReturn(12L);

        PushEvaluatorUsagePort.UsageDocument result = ReflectionTestUtils.invokeMethod(repository, "document", row);

        assertThat(result.version()).isNull();
        assertThat(result.draftRevision()).isEqualTo(12L);
        assertThat(result.resolvedEvaluators()).isEmpty();
        assertThat(result.profileFingerprint()).isNull();
    }

    @Test
    void malformedStoredLineageFailsClosedInsteadOfUsingCurrentEvaluator() throws Exception {
        Row row = row("HISTORICAL");
        when(row.get("resolved_evaluators_json")).thenReturn("[{\"evaluatorCode\":\"CLARITY_CHECK\"}]");
        assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(repository, "document", row))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("Cannot read evaluator usage publication lineage");
    }

    private Row row(String kind) throws Exception {
        Row row = mock(Row.class);
        when(row.get("usage_kind", String.class)).thenReturn(kind);
        when(row.get("profile_family_id", UUID.class)).thenReturn(UUID.randomUUID());
        when(row.get("profile_id", UUID.class)).thenReturn(UUID.randomUUID());
        when(row.get("profile_version")).thenReturn(41);
        when(row.get("profile_name", String.class)).thenReturn("Saved profile");
        when(row.get("is_default", Boolean.class)).thenReturn(false);
        ConfigurableProfileForm form = new ConfigurableProfileForm(PROFILE_SCHEMA_VERSION, "Saved profile", "Description",
            ConfigurablePresetCode.RECOMMENDED, List.of(new EvaluatorSelection("CLARITY_CHECK", VERSION)));
        when(row.get("form_json")).thenReturn(mapper.writeValueAsString(form).getBytes(StandardCharsets.UTF_8));
        return row;
    }
}
