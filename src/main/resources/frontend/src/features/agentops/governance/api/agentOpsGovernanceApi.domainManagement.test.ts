import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../../../../api';
import { agentOpsGovernanceApi } from './agentOpsGovernanceApi';

vi.mock('../../../../api', () => ({
  api: {
    get: vi.fn(),
    put: vi.fn(),
  },
}));

describe('вызовы API управления доменами AgentOps', () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it('getDomainManagementMatrix передает очищенные query-параметры без export/import', async () => {
    vi.mocked(api.get).mockResolvedValue({
      data: {
        metricGroups: [],
        domains: [],
        environments: ['stage'],
        summary: {
          domainCount: 0,
          groupCount: 0,
          assignedCount: 0,
          partialCount: 0,
          notAssignedCount: 0,
          conflictCount: 0,
          domainsWithConflictsCount: 0,
          partialDomainsCount: 0,
          domainsWithoutProfileCount: 0,
        },
      },
    });

    await agentOpsGovernanceApi.getDomainManagementMatrix({
      domainCode: ' customer-support ',
      profileId: '',
      environment: ' stage ',
      query: undefined,
      status: 'assigned',
      conflictsOnly: false,
    });

    expect(api.get).toHaveBeenCalledWith('/agentops/domain-management/matrix', {
      params: {
        domainCode: 'customer-support',
        environment: 'stage',
        status: 'assigned',
        conflictsOnly: false,
      },
    });
    expect(JSON.stringify(vi.mocked(api.get).mock.calls)).not.toMatch(/export|import/i);
  });

  it('вызывает реальные command endpoints для metric rules, agent types и environment override', async () => {
    vi.mocked(api.put).mockResolvedValue({ data: { domains: [], metricGroups: [], environments: [], summary: {} } });

    await agentOpsGovernanceApi.updateDomainManagementMetricRules('profile-1', {
      environment: 'stage',
      updatedBy: ' qa-owner ',
      rules: [],
    });
    await agentOpsGovernanceApi.updateDomainManagementAgentTypes('profile-1', {
      agentTypes: ['Support Copilot'],
      updatedBy: ' qa-owner ',
    });
    await agentOpsGovernanceApi.upsertDomainManagementEnvironmentOverride('version-1', {
      ruleId: 'rule-1',
      ruleKind: 'group',
      environment: 'stage',
      weightPercent: 70,
      updatedBy: ' qa-owner ',
    });
    await agentOpsGovernanceApi.updateDomainManagementFormulaSettings('version-1', {
      formula: 'weighted_score',
      verdictPassThreshold: 95,
      verdictWarnThreshold: 85,
      verdictFailThreshold: 70,
      updatedBy: ' qa-owner ',
    });

    expect(api.put).toHaveBeenNthCalledWith(1, '/agentops/domain-management/profiles/profile-1/metrics', {
      environment: 'stage',
      updatedBy: 'qa-owner',
      rules: [],
    });
    expect(api.put).toHaveBeenNthCalledWith(2, '/agentops/domain-management/profiles/profile-1/agent-types', {
      agentTypes: ['Support Copilot'],
      updatedBy: 'qa-owner',
    });
    expect(api.put).toHaveBeenNthCalledWith(3, '/agentops/domain-management/versions/version-1/environment-overrides', {
      ruleId: 'rule-1',
      ruleKind: 'group',
      environment: 'stage',
      weightPercent: 70,
      updatedBy: 'qa-owner',
    });
    expect(api.put).toHaveBeenNthCalledWith(4, '/agentops/domain-management/versions/version-1/formula-settings', {
      formula: 'weighted_score',
      verdictPassThreshold: 95,
      verdictWarnThreshold: 85,
      verdictFailThreshold: 70,
      updatedBy: 'qa-owner',
    });
  });
});
