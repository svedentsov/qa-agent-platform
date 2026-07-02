import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../../../../api';
import type { SignalQualityRulePayload } from '../types';
import { agentOpsGovernanceApi } from './agentOpsGovernanceApi';

vi.mock('../../../../api', () => ({
  api: {
    get: vi.fn(),
    patch: vi.fn(),
    post: vi.fn(),
    put: vi.fn(),
  },
}));

const rulePayload: SignalQualityRulePayload = {
  code: 'freshness_guard',
  name: 'Freshness guard',
  signalCode: 'prompt_tokens',
  conditionType: 'max_age',
  severity: 'critical',
  action: 'block_metric_calculation',
  domain: 'Quality',
  metricCodes: ['accuracy'],
};

describe('API правил качества сигналов AgentOps', () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it('загружает правила, справочники, историю и результат проверки через фасад', async () => {
    vi.mocked(api.get).mockResolvedValue({ data: [] });

    await agentOpsGovernanceApi.getSignalQualityRules({
      query: 'freshness',
      domain: '',
      severity: 'critical',
      enabled: '',
      offset: 0,
      limit: 20,
    });
    await agentOpsGovernanceApi.getSignalQualityRule('rule-1');
    await agentOpsGovernanceApi.getSignalQualityRuleGroups();
    await agentOpsGovernanceApi.getSignalQualityProfiles();
    await agentOpsGovernanceApi.getSignalQualityHistory(10);
    await agentOpsGovernanceApi.getSignalQualityCheck('check-1');

    expect(api.get).toHaveBeenNthCalledWith(1, '/agentops/signal-quality-rules', {
      params: {
        query: 'freshness',
        severity: 'critical',
        offset: 0,
        limit: 20,
      },
    });
    expect(api.get).toHaveBeenNthCalledWith(2, '/agentops/signal-quality-rules/rule-1');
    expect(api.get).toHaveBeenNthCalledWith(3, '/agentops/signal-quality-rules/groups');
    expect(api.get).toHaveBeenNthCalledWith(4, '/agentops/signal-quality-rules/profiles');
    expect(api.get).toHaveBeenNthCalledWith(5, '/agentops/signal-quality-rules/history', {
      params: { limit: 10 },
    });
    expect(api.get).toHaveBeenNthCalledWith(6, '/agentops/signal-quality-checks/check-1');
  });

  it('создает, обновляет, включает правило и запускает проверку без export/import endpoint-ов', async () => {
    vi.mocked(api.post).mockResolvedValue({ data: { id: 'rule-1' } });
    vi.mocked(api.put).mockResolvedValue({ data: { id: 'rule-1' } });
    vi.mocked(api.patch).mockResolvedValue({ data: { id: 'rule-1' } });

    await agentOpsGovernanceApi.createSignalQualityRule(rulePayload);
    await agentOpsGovernanceApi.updateSignalQualityRule('rule-1', rulePayload);
    await agentOpsGovernanceApi.updateSignalQualityRuleEnabled('rule-1', {
      enabled: false,
      changedBy: 'qa-owner',
    });
    await agentOpsGovernanceApi.runSignalQualityCheck('run-1', {
      profileCode: 'default',
      createdBy: 'qa-owner',
    });

    expect(api.post).toHaveBeenNthCalledWith(1, '/agentops/signal-quality-rules', {
      ...rulePayload,
      domain: 'quality',
    });
    expect(api.put).toHaveBeenCalledWith('/agentops/signal-quality-rules/rule-1', {
      ...rulePayload,
      domain: 'quality',
    });
    expect(api.patch).toHaveBeenCalledWith('/agentops/signal-quality-rules/rule-1/enabled', {
      enabled: false,
      changedBy: 'qa-owner',
    });
    expect(api.post).toHaveBeenNthCalledWith(2, '/agentops/runs/run-1/signal-quality-check', {
      profileCode: 'default',
      createdBy: 'qa-owner',
    });
    expect(JSON.stringify([...vi.mocked(api.get).mock.calls, ...vi.mocked(api.post).mock.calls, ...vi.mocked(api.put).mock.calls, ...vi.mocked(api.patch).mock.calls])).not.toMatch(/export|import|download|upload/i);
  });
});
