package com.svedentsov.qa.tms.agent.api.dto;

import com.svedentsov.qa.tms.agent.domain.entity.AgentActivityLog;
import com.svedentsov.qa.tms.domain.integration.entity.CollaborationTimeline;

import java.util.List;

/**
 * Сводка dashboard-а совместной работы агентов и тест-кейсов.
 *
 * @param activeMappings количество активных привязок агентов
 * @param pendingDelegations количество ожидающих делегирований
 * @param pendingApprovals количество ожидающих согласований
 * @param recentEvents последние события совместной работы
 * @param activeAgentsCount количество активных агентских сессий
 * @param activeAgents активные агентские сессии
 */
public record AgentCollaborationDashboardResponse(
        long activeMappings,
        long pendingDelegations,
        long pendingApprovals,
        List<CollaborationTimeline> recentEvents,
        long activeAgentsCount,
        List<AgentActivityLog> activeAgents
) {
}
