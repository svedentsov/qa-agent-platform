// API-клиент мониторинга агентов
import { AgentExecutionEvent, AgentMetricsSummary, CostMetricsDto, AlertDto, AlertListResponse, AlertRuleDto, AlertStatsResponse } from '../types';
import { buildIdentityHeaders } from '../../../api';

const API_BASE = '/api/v1/agents';

// ==================== Типы ====================

export interface MetricsRequest {
  start: string;
  end: string;
  granularity?: string;
}

export interface AlertRequest {
  alertType: string;
  severity: 'INFO' | 'WARNING' | 'CRITICAL';
  agentId?: string;
  agentName?: string;
  title: string;
  message: string;
  details?: Record<string, unknown>;
  metricName?: string;
  metricValue?: number;
  thresholdValue?: number;
}

export interface AlertRuleRequest {
  name: string;
  description?: string;
  agentId?: string;
  metricName: string;
  operator: string;
  thresholdValue: number;
  durationSeconds?: number;
  severity: 'INFO' | 'WARNING' | 'CRITICAL';
  titleTemplate?: string;
  messageTemplate?: string;
  notifyWebsocket?: boolean;
  notifyEmail?: boolean;
  emailRecipients?: string[];
}

export interface AnomalyResult {
  isAnomaly: boolean;
  agentId: string;
  metricName: string;
  currentValue: number;
  zScore: number;
  expectedMin: number;
  expectedMax: number;
  deviationPercent: number;
  anomalyType: string;
  baselineMean: number;
  baselineStdDev: number;
  detectedAt: string;
}

// ==================== API-функции ====================

export const agentMetricsApi = {
  // Метрики
  getMetricsSummary: async (start: string, end: string, granularity = 'daily'): Promise<AgentMetricsSummary> => {
    const params = new URLSearchParams({ start, end, granularity });
    const response = await fetch(`${API_BASE}/metrics/summary?${params}`);
    if (!response.ok) throw new Error('Не удалось загрузить сводку метрик');
    return response.json();
  },

  getCostMetrics: async (start: string, end: string): Promise<CostMetricsDto> => {
    const params = new URLSearchParams({ start, end });
    const response = await fetch(`${API_BASE}/metrics/costs?${params}`);
    if (!response.ok) throw new Error('Не удалось загрузить метрики стоимости');
    return response.json();
  },

  getActiveExecutions: async (): Promise<AgentExecutionEvent[]> => {
    const response = await fetch(`${API_BASE}/active`);
    if (!response.ok) throw new Error('Не удалось загрузить активные выполнения');
    return response.json();
  },

  getAgentHistory: async (agentId: string, start: string, end: string): Promise<AgentMetricsSummary['agentMetrics']> => {
    const params = new URLSearchParams({ start, end });
    const response = await fetch(`${API_BASE}/metrics/${agentId}/history?${params}`);
    if (!response.ok) throw new Error('Не удалось загрузить историю агента');
    return response.json();
  },

  // SSE / реальное время
  createEventSource: (seconds = 60): EventSource => {
    return new EventSource(`${API_BASE}/events/stream?seconds=${seconds}`);
  },

  // Оповещения
  getAlerts: async (params?: {
    status?: string;
    severity?: string;
    agentId?: string;
    limit?: number;
  }): Promise<AlertListResponse> => {
    const searchParams = new URLSearchParams();
    if (params?.status) searchParams.set('status', params.status);
    if (params?.severity) searchParams.set('severity', params.severity);
    if (params?.agentId) searchParams.set('agentId', params.agentId);
    if (params?.limit) searchParams.set('limit', params.limit.toString());
    
    const response = await fetch(`${API_BASE}/alerts?${searchParams}`);
    if (!response.ok) throw new Error('Не удалось загрузить оповещения');
    return response.json();
  },

  createAlert: async (request: AlertRequest): Promise<AlertDto> => {
    const response = await fetch(`${API_BASE}/alerts`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(request),
    });
    if (!response.ok) throw new Error('Не удалось создать оповещение');
    return response.json();
  },

  acknowledgeAlert: async (alertId: string, acknowledgedBy?: string): Promise<AlertDto> => {
    const query = acknowledgedBy?.trim()
      ? `?acknowledgedBy=${encodeURIComponent(acknowledgedBy.trim())}`
      : '';
    const response = await fetch(`${API_BASE}/alerts/${alertId}/acknowledge${query}`, {
      method: 'POST',
      headers: buildIdentityHeaders('/agents/alerts'),
    });
    if (!response.ok) throw new Error('Не удалось подтвердить оповещение');
    return response.json();
  },

  resolveAlert: async (alertId: string): Promise<AlertDto> => {
    const response = await fetch(`${API_BASE}/alerts/${alertId}/resolve`, {
      method: 'POST',
    });
    if (!response.ok) throw new Error('Не удалось закрыть оповещение');
    return response.json();
  },

  getAlertStats: async (): Promise<AlertStatsResponse> => {
    const response = await fetch(`${API_BASE}/alerts/stats`);
    if (!response.ok) throw new Error('Не удалось загрузить статистику оповещений');
    return response.json();
  },

  // Правила оповещений
  getAlertRules: async (agentId?: string): Promise<AlertRuleDto[]> => {
    const params = agentId ? `?agentId=${agentId}` : '';
    const response = await fetch(`${API_BASE}/alerts/rules${params}`);
    if (!response.ok) throw new Error('Не удалось загрузить правила оповещений');
    return response.json();
  },

  createAlertRule: async (request: AlertRuleRequest): Promise<AlertRuleDto> => {
    const response = await fetch(`${API_BASE}/alerts/rules`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(request),
    });
    if (!response.ok) throw new Error('Не удалось создать правило оповещений');
    return response.json();
  },

  updateAlertRule: async (ruleId: string, request: AlertRuleRequest): Promise<AlertRuleDto> => {
    const response = await fetch(`${API_BASE}/alerts/rules/${ruleId}`, {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(request),
    });
    if (!response.ok) throw new Error('Не удалось обновить правило оповещений');
    return response.json();
  },

  deleteAlertRule: async (ruleId: string): Promise<void> => {
    const response = await fetch(`${API_BASE}/alerts/rules/${ruleId}`, {
      method: 'DELETE',
    });
    if (!response.ok) throw new Error('Не удалось удалить правило оповещений');
  },

  // Аномалии
  getAnomalies: async (agentId?: string): Promise<AnomalyResult[]> => {
    const params = agentId ? `?agentId=${agentId}` : '';
    const response = await fetch(`${API_BASE}/anomalies${params}`);
    if (!response.ok) throw new Error('Не удалось загрузить аномалии');
    return response.json();
  },

  checkAnomaly: async (agentId: string, metricName: string, value: number): Promise<AnomalyResult> => {
    const params = new URLSearchParams({ agentId, metricName, value: value.toString() });
    const response = await fetch(`${API_BASE}/anomalies/check?${params}`, {
      method: 'POST',
    });
    if (!response.ok) throw new Error('Не удалось проверить аномалию');
    return response.json();
  },

  resetBaseline: async (agentId: string): Promise<void> => {
    const response = await fetch(`${API_BASE}/anomalies/${agentId}/reset-baseline`, {
      method: 'POST',
    });
    if (!response.ok) throw new Error('Не удалось сбросить базовую линию');
  },
};

export default agentMetricsApi;
