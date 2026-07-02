import { api } from '../../../../api';
import {
  SignalQualityCheckPayload,
  SignalQualityCheckResponse,
  SignalQualityHistoryResponse,
  SignalQualityProfileDto,
  SignalQualityRuleGroupDto,
  SignalQualityRuleListResponse,
  SignalQualityRulePayload,
  SignalQualityRuleQuery,
  SignalQualityRuleResponse,
} from '../types';
import {
  stripEmpty,
  withCanonicalDomainPayload,
} from './agentOpsGovernanceApi.shared';

export const agentOpsGovernanceSignalQualityApi = {
  async getSignalQualityRules(query: SignalQualityRuleQuery = {}): Promise<SignalQualityRuleListResponse> {
    const response = await api.get<SignalQualityRuleListResponse>('/agentops/signal-quality-rules', {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async getSignalQualityRule(ruleId: string): Promise<SignalQualityRuleResponse> {
    const response = await api.get<SignalQualityRuleResponse>(`/agentops/signal-quality-rules/${ruleId}`);
    return response.data;
  },

  async createSignalQualityRule(payload: SignalQualityRulePayload): Promise<SignalQualityRuleResponse> {
    const response = await api.post<SignalQualityRuleResponse>('/agentops/signal-quality-rules', withCanonicalDomainPayload(payload));
    return response.data;
  },

  async updateSignalQualityRule(ruleId: string, payload: SignalQualityRulePayload): Promise<SignalQualityRuleResponse> {
    const response = await api.put<SignalQualityRuleResponse>(`/agentops/signal-quality-rules/${ruleId}`, withCanonicalDomainPayload(payload));
    return response.data;
  },

  async updateSignalQualityRuleEnabled(
    ruleId: string,
    payload: { enabled: boolean; changedBy?: string }
  ): Promise<SignalQualityRuleResponse> {
    const response = await api.patch<SignalQualityRuleResponse>(`/agentops/signal-quality-rules/${ruleId}/enabled`, payload);
    return response.data;
  },

  async getSignalQualityRuleGroups(): Promise<SignalQualityRuleGroupDto[]> {
    const response = await api.get<SignalQualityRuleGroupDto[]>('/agentops/signal-quality-rules/groups');
    return response.data;
  },

  async getSignalQualityProfiles(): Promise<SignalQualityProfileDto[]> {
    const response = await api.get<SignalQualityProfileDto[]>('/agentops/signal-quality-rules/profiles');
    return response.data;
  },

  async getSignalQualityHistory(limit = 50): Promise<SignalQualityHistoryResponse[]> {
    const response = await api.get<SignalQualityHistoryResponse[]>('/agentops/signal-quality-rules/history', {
      params: { limit },
    });
    return response.data;
  },

  async runSignalQualityCheck(
    runId: string,
    payload: SignalQualityCheckPayload = {}
  ): Promise<SignalQualityCheckResponse> {
    const response = await api.post<SignalQualityCheckResponse>(`/agentops/runs/${runId}/signal-quality-check`, payload);
    return response.data;
  },

  async getSignalQualityCheck(checkId: string): Promise<SignalQualityCheckResponse> {
    const response = await api.get<SignalQualityCheckResponse>(`/agentops/signal-quality-checks/${checkId}`);
    return response.data;
  },
};
