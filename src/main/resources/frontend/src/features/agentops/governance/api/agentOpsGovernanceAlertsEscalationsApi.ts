import { api } from '../../../../api';
import {
  AlertsEscalationsAlertActionPayload,
  AlertsEscalationsChainDto,
  AlertsEscalationsChainPayload,
  AlertsEscalationsDryRunRequest,
  AlertsEscalationsDryRunResponse,
  AlertsEscalationsRecentAlertDto,
  AlertsEscalationsRuleEnabledPayload,
  AlertsEscalationsRulePayload,
  AlertsEscalationsRuleRowDto,
  AlertsEscalationsWorkspaceQuery,
  AlertsEscalationsWorkspaceResponse,
  EvaluationAlertsDashboardQuery,
  EvaluationAlertsDashboardResponse,
  EvaluationAlertsIncidentDto,
} from '../types';
import { stripEmpty, withCanonicalDomainParams } from './agentOpsGovernanceApi.shared';

export const agentOpsGovernanceAlertsEscalationsApi = {
  async getAlertsEscalationsWorkspace(
    query: AlertsEscalationsWorkspaceQuery = {}
  ): Promise<AlertsEscalationsWorkspaceResponse> {
    const response = await api.get<AlertsEscalationsWorkspaceResponse>('/agentops/alerts-escalations/workspace', {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async getEvaluationAlertsDashboard(
    query: EvaluationAlertsDashboardQuery = {}
  ): Promise<EvaluationAlertsDashboardResponse> {
    const response = await api.get<EvaluationAlertsDashboardResponse>('/agentops/evaluation-alerts/dashboard', {
      params: stripEmpty(withCanonicalDomainParams(query)),
    });
    return response.data;
  },

  async createEvaluationAlertIncident(
    alertId: string,
    payload: AlertsEscalationsAlertActionPayload = {}
  ): Promise<EvaluationAlertsIncidentDto> {
    const response = await api.post<EvaluationAlertsIncidentDto>(
      `/agentops/evaluation-alerts/alerts/${alertId}/incident`,
      payload
    );
    return response.data;
  },

  async createAlertsEscalationsRule(payload: AlertsEscalationsRulePayload): Promise<AlertsEscalationsRuleRowDto> {
    const response = await api.post<AlertsEscalationsRuleRowDto>('/agentops/alerts-escalations/rules', payload);
    return response.data;
  },

  async updateAlertsEscalationsRule(
    ruleId: string,
    payload: AlertsEscalationsRulePayload
  ): Promise<AlertsEscalationsRuleRowDto> {
    const response = await api.put<AlertsEscalationsRuleRowDto>(`/agentops/alerts-escalations/rules/${ruleId}`, payload);
    return response.data;
  },

  async updateAlertsEscalationsRuleEnabled(
    ruleId: string,
    payload: AlertsEscalationsRuleEnabledPayload
  ): Promise<AlertsEscalationsRuleRowDto> {
    const response = await api.patch<AlertsEscalationsRuleRowDto>(
      `/agentops/alerts-escalations/rules/${ruleId}/enabled`,
      payload
    );
    return response.data;
  },

  async dryRunAlertsEscalationsRules(
    payload: AlertsEscalationsDryRunRequest
  ): Promise<AlertsEscalationsDryRunResponse> {
    const response = await api.post<AlertsEscalationsDryRunResponse>(
      '/agentops/alerts-escalations/rules/dry-run',
      payload
    );
    return response.data;
  },

  async acknowledgeAlert(
    alertId: string,
    payload: AlertsEscalationsAlertActionPayload = {}
  ): Promise<AlertsEscalationsRecentAlertDto> {
    const response = await api.post<AlertsEscalationsRecentAlertDto>(
      `/agentops/alerts-escalations/alerts/${alertId}/acknowledge`,
      payload
    );
    return response.data;
  },

  async resolveAlert(
    alertId: string,
    payload: AlertsEscalationsAlertActionPayload = {}
  ): Promise<AlertsEscalationsRecentAlertDto> {
    const response = await api.post<AlertsEscalationsRecentAlertDto>(
      `/agentops/alerts-escalations/alerts/${alertId}/resolve`,
      payload
    );
    return response.data;
  },

  async assignAlert(
    alertId: string,
    payload: AlertsEscalationsAlertActionPayload
  ): Promise<AlertsEscalationsRecentAlertDto> {
    const response = await api.post<AlertsEscalationsRecentAlertDto>(
      `/agentops/alerts-escalations/alerts/${alertId}/assign`,
      payload
    );
    return response.data;
  },

  async snoozeAlert(
    alertId: string,
    payload: AlertsEscalationsAlertActionPayload
  ): Promise<AlertsEscalationsRecentAlertDto> {
    const response = await api.post<AlertsEscalationsRecentAlertDto>(
      `/agentops/alerts-escalations/alerts/${alertId}/snooze`,
      payload
    );
    return response.data;
  },

  async commentAlert(
    alertId: string,
    payload: AlertsEscalationsAlertActionPayload
  ): Promise<AlertsEscalationsRecentAlertDto> {
    const response = await api.post<AlertsEscalationsRecentAlertDto>(
      `/agentops/alerts-escalations/alerts/${alertId}/comments`,
      payload
    );
    return response.data;
  },

  async createEscalationChain(
    payload: AlertsEscalationsChainPayload
  ): Promise<AlertsEscalationsChainDto> {
    const response = await api.post<AlertsEscalationsChainDto>(
      '/agentops/alerts-escalations/escalation-chains',
      payload
    );
    return response.data;
  },

  async updateEscalationChain(
    chainId: string,
    payload: AlertsEscalationsChainPayload
  ): Promise<AlertsEscalationsChainDto> {
    const response = await api.put<AlertsEscalationsChainDto>(
      `/agentops/alerts-escalations/escalation-chains/${chainId}`,
      payload
    );
    return response.data;
  },
};
