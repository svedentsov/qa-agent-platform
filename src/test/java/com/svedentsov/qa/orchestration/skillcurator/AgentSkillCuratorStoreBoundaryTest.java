package com.svedentsov.qa.orchestration.skillcurator;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import org.junit.jupiter.api.Test;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Clock;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentSkillCuratorStoreBoundaryTest {
    private final AgentSkillCandidateRepository candidates = mock(AgentSkillCandidateRepository.class);
    private final AgentSkillProposalRepository proposals = mock(AgentSkillProposalRepository.class);
    private final AgentSkillCuratorStore store = new AgentSkillCuratorStore(
        candidates, proposals, mock(AgentSkillCuratorAuditRepository.class),
        mock(R2dbcEntityTemplate.class), new ObjectMapper().findAndRegisterModules(),
        Clock.systemUTC(), mock(OrchestrationIdSource.class));

    @Test
    void listQueriesSelectNullableFiltersAndClampBothLimitBoundaries() {
        CandidateStatus candidateStatus = CandidateStatus.values()[0];
        ProposalStatus proposalStatus = ProposalStatus.values()[0];
        ProposalAction action = ProposalAction.values()[0];
        when(candidates.findAllByOrderByCreatedAtDesc()).thenReturn(Flux.empty());
        when(candidates.findByStatusOrderByCreatedAtDesc(candidateStatus.name())).thenReturn(Flux.empty());
        when(proposals.search(nullable(String.class), nullable(String.class), anyInt())).thenReturn(Flux.empty());

        store.listCandidates(null, -10).collectList().block();
        store.listCandidates(candidateStatus, 500).collectList().block();
        store.listProposals(null, null, -10).collectList().block();
        store.listProposals(proposalStatus, action, 500).collectList().block();

        verify(candidates).findAllByOrderByCreatedAtDesc();
        verify(candidates).findByStatusOrderByCreatedAtDesc(candidateStatus.name());
        verify(proposals).search(isNull(), isNull(), org.mockito.ArgumentMatchers.eq(1));
        verify(proposals).search(proposalStatus.name(), action.name(), 200);
    }

    @Test
    void openProposalAndAggregateCountsHandleNullZeroPositiveAndNullRows() {
        UUID none = UUID.randomUUID();
        UUID present = UUID.randomUUID();
        when(proposals.countOpenForTarget(none)).thenReturn(Mono.just(0L));
        when(proposals.countOpenForTarget(present)).thenReturn(Mono.just(2L));
        assertThat(store.hasOpenProposalForTarget(null).block()).isFalse();
        assertThat(store.hasOpenProposalForTarget(none).block()).isFalse();
        assertThat(store.hasOpenProposalForTarget(present).block()).isTrue();

        when(candidates.countByStatus()).thenReturn(Flux.just(
            new StatusCountRow("EMPTY", null), new StatusCountRow("READY", 4L)));
        when(proposals.countByStatus()).thenReturn(Flux.just(
            new StatusCountRow("DRAFT", null), new StatusCountRow("APPROVED", 3L)));
        assertThat(store.candidateCountsByStatus().block())
            .containsEntry("EMPTY", 0L).containsEntry("READY", 4L);
        assertThat(store.proposalCountsByStatus().block())
            .containsEntry("DRAFT", 0L).containsEntry("APPROVED", 3L);
        assertThat(ordered(null)).isEmpty();
        assertThat(ordered(Map.of("READY", 1L))).containsEntry("READY", 1L);
    }

    @Test
    void enumParsingUsesFallbackForMissingAndUnknownValues() {
        CandidateStatus fallback = CandidateStatus.values()[0];
        CandidateStatus other = CandidateStatus.values()[CandidateStatus.values().length - 1];
        assertThat(enumValue(CandidateStatus.class, null, fallback)).isEqualTo(fallback);
        assertThat(enumValue(CandidateStatus.class, " ", fallback)).isEqualTo(fallback);
        assertThat(enumValue(CandidateStatus.class, " " + other.name().toLowerCase() + " ", fallback))
            .isEqualTo(other);
        assertThat(enumValue(CandidateStatus.class, "unknown", fallback)).isEqualTo(fallback);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Long> ordered(Map<String, Long> value) {
        return (Map<String, Long>) invoke("orderedCounts", new Class<?>[]{Map.class}, value);
    }

    private <T extends Enum<T>> T enumValue(Class<T> type, String value, T fallback) {
        @SuppressWarnings("unchecked")
        T result = (T) invoke("enumValue", new Class<?>[]{Class.class, String.class, Enum.class},
            type, value, fallback);
        return result;
    }

    private Object invoke(String name, Class<?>[] types, Object... arguments) {
        try {
            Method method = AgentSkillCuratorStore.class.getDeclaredMethod(name, types);
            method.setAccessible(true);
            return method.invoke(store, arguments);
        } catch (InvocationTargetException error) {
            if (error.getCause() instanceof RuntimeException runtime) throw runtime;
            throw new AssertionError(error.getCause());
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }
}
