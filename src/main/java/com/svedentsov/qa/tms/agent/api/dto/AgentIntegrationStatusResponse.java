package com.svedentsov.qa.tms.agent.api.dto;

/**
 * Ответ API со сводным состоянием агентских интеграций.
 *
 * @param totalConfigs общее количество настроенных интеграций
 * @param status человекочитаемый статус подсистемы интеграций
 */
public record AgentIntegrationStatusResponse(long totalConfigs, String status) {
}
