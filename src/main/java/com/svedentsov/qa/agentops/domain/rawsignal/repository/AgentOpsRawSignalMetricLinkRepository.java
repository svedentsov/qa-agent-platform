package com.svedentsov.qa.agentops.domain.rawsignal.repository;

import com.svedentsov.qa.agentops.domain.rawsignal.entity.AgentOpsRawSignalMetricLink;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsRawSignalMetricLinkRepository extends ReactiveCrudRepository<AgentOpsRawSignalMetricLink, UUID> {

    Flux<AgentOpsRawSignalMetricLink> findBySignalId(UUID signalId);

    @Query("""
            SELECT *
            FROM agentops_raw_signal_metric_links
            WHERE signal_id = ANY(:signalIds)
            """)
    Flux<AgentOpsRawSignalMetricLink> findBySignalIds(UUID[] signalIds);

    @Query("""
            SELECT *
            FROM agentops_raw_signal_metric_links
            WHERE metric_id = ANY(:metricIds)
            """)
    Flux<AgentOpsRawSignalMetricLink> findByMetricIds(UUID[] metricIds);

    @Modifying
    @Query("""
            DELETE FROM agentops_raw_signal_metric_links
            WHERE signal_id = :signalId
            """)
    Mono<Void> deleteBySignalId(UUID signalId);
}
