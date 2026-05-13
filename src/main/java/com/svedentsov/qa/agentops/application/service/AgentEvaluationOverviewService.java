package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.AgentEvaluationOverviewResponse;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AgentEvaluationOverviewService {

    private final AgentOpsScorecardRepository scorecardRepository;

    public Mono<AgentEvaluationOverviewResponse> getOverview(
            UUID projectId,
            UUID modelVersionId,
            Instant start,
            Instant end,
            int limit
    ) {
        return getOverview(projectId, modelVersionId, start, end, null, null, 0, limit);
    }

    public Mono<AgentEvaluationOverviewResponse> getOverview(
            UUID projectId,
            UUID modelVersionId,
            Instant start,
            Instant end,
            String verdict,
            String agentLevel,
            int offset,
            int limit
    ) {
        int resolvedLimit = Math.max(limit, 1);
        int resolvedOffset = Math.max(offset, 0);
        return scorecardRepository.findLatestPerAgent(projectId, modelVersionId, toOffset(start), toOffset(end), resolvedLimit + resolvedOffset + 1)
                .map(scorecard -> AgentEvaluationOverviewResponse.AgentRowDto.builder()
                        .scorecardId(scorecard.getId())
                        .runId(scorecard.getRunId())
                        .projectId(scorecard.getProjectId())
                        .agentName(scorecard.getAgentName())
                        .agentLevel(scorecard.getAgentLevel())
                        .score(scorecard.getTotalScore())
                        .verdict(scorecard.getVerdict())
                        .lastCalculatedAt(scorecard.getCalculatedAt())
                        .build())
                .collectList()
                .map(rows -> rows.stream()
                        .filter(row -> matches(verdict, row.verdict()))
                        .filter(row -> matches(agentLevel, row.agentLevel()))
                        .toList())
                .map(rows -> {
                    List<AgentEvaluationOverviewResponse.AgentRowDto> pageRows = rows.stream()
                            .skip(resolvedOffset)
                            .limit(resolvedLimit)
                            .toList();
                    return AgentEvaluationOverviewResponse.builder()
                            .summary(summary(rows))
                            .agents(pageRows)
                            .pageMeta(AgentEvaluationOverviewResponse.PageMetaDto.builder()
                                    .offset(resolvedOffset)
                                    .limit(resolvedLimit)
                                    .returned(pageRows.size())
                                    .hasMore(rows.size() > resolvedOffset + resolvedLimit)
                                    .build())
                            .build();
                });
    }

    private AgentEvaluationOverviewResponse.SummaryDto summary(List<AgentEvaluationOverviewResponse.AgentRowDto> rows) {
        return AgentEvaluationOverviewResponse.SummaryDto.builder()
                .totalAgents(rows.size())
                .passCount(count(rows, "pass"))
                .warnCount(count(rows, "warn"))
                .failCount(count(rows, "fail"))
                .blockedCount(count(rows, "blocked"))
                .build();
    }

    private int count(List<AgentEvaluationOverviewResponse.AgentRowDto> rows, String verdict) {
        return (int) rows.stream()
                .filter(row -> verdict.equalsIgnoreCase(row.verdict()))
                .count();
    }

    private OffsetDateTime toOffset(Instant instant) {
        return instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private boolean matches(String filter, String value) {
        return filter == null || filter.isBlank() || (value != null && filter.equalsIgnoreCase(value));
    }
}
