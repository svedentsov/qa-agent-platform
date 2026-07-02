package com.svedentsov.qa.agent.dashboard.model;

/**
 * Статистика оповещений агентского мониторинга.
 *
 * @param total общее количество оповещений
 * @param active количество активных оповещений
 * @param acknowledged количество подтвержденных оповещений
 * @param resolved количество закрытых оповещений
 * @param critical количество активных критичных оповещений
 * @param warning количество активных предупреждений
 */
public record AlertStatsResponse(
        long total,
        long active,
        long acknowledged,
        long resolved,
        long critical,
        long warning
) {
}
