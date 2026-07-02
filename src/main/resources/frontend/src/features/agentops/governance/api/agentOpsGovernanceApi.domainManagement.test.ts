import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../../../../api';
import { agentOpsGovernanceApi } from './agentOpsGovernanceApi';

vi.mock('../../../../api', () => ({
  api: {
    get: vi.fn(),
    post: vi.fn(),
    put: vi.fn(),
  },
}));

describe('вызовы API управления доменами AgentOps', () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it('getDomainProfilesWorkspace очищает query-параметры доменного workspace', async () => {
    vi.mocked(api.get).mockResolvedValue({
      data: {
        domains: [],
        profiles: [],
        environments: [],
        matrix: { groups: [], totals: {}, conflicts: [] },
        inspector: { supportedAgentTypes: [], conflicts: [], environmentOverrides: [], auditHighlights: [] },
        preview: {},
      },
    });

    await agentOpsGovernanceApi.getDomainProfilesWorkspace({
      projectId: 'project-1',
      domainCode: ' Support ',
      profileId: '',
      environment: ' stage ',
    });

    expect(api.get).toHaveBeenCalledWith('/agentops/domain-profiles/workspace', {
      params: {
        projectId: 'project-1',
        domainCode: 'support',
        environment: 'stage',
      },
    });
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

  it('getMetricDomainsOverview запрашивает русскоязычный экран доменов без export/import параметров', async () => {
    vi.mocked(api.get).mockResolvedValue({
      data: {
        domains: [],
        selectedDomainCode: null,
        inspector: null,
        summary: {
          totalDomains: 0,
          activeDomains: 0,
          draftDomains: 0,
          businessDomains: 0,
          technicalDomains: 0,
          internalDomains: 0,
          totalActiveMetrics: 0,
          totalConflicts: 0,
        },
        filters: {
          domainTypes: ['business', 'technical', 'internal'],
          statuses: ['active'],
          environments: [],
          profileKinds: ['profile'],
        },
      },
    });

    await agentOpsGovernanceApi.getMetricDomainsOverview({
      domainCode: ' customer-support ',
      query: ' поддержка ',
      type: 'business',
      status: '',
      limit: 100,
    });

    expect(api.get).toHaveBeenCalledWith('/agentops/metric-domains', {
      params: {
        domainCode: 'customer-support',
        query: 'поддержка',
        type: 'business',
        limit: 100,
      },
    });
    expect(JSON.stringify(vi.mocked(api.get).mock.calls)).not.toMatch(/export|import/i);
  });

  it('не подменяет пользовательские коды доменов клиентскими алиасами', async () => {
    vi.mocked(api.get).mockResolvedValue({
      data: {
        items: [],
        groups: [],
        facets: { statuses: [], hardGate: [], domains: [], profiles: [] },
        pageMeta: { offset: 0, limit: 25, returned: 0, total: 0, hasMore: false },
      },
    });
    vi.mocked(api.post).mockResolvedValue({
      data: { domains: [], metricGroups: [], environments: [], summary: {} },
    });

    await agentOpsGovernanceApi.searchMetricCatalog({
      domain: ' support ',
      offset: 0,
      limit: 25,
    });
    await agentOpsGovernanceApi.createDomainManagementDomain({
      code: 'support',
      name: 'Поддержка',
    });

    expect(api.get).toHaveBeenCalledWith('/agentops/metric-catalog/metrics/search', {
      params: {
        domain: 'support',
        offset: 0,
        limit: 25,
      },
    });
    expect(api.post).toHaveBeenCalledWith('/agentops/domain-management/domains', {
      code: 'support',
      name: 'Поддержка',
      updatedBy: undefined,
    });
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

  it('обновляет домен, group rules и profile workspace endpoints без смены контрактов', async () => {
    vi.mocked(api.put).mockResolvedValue({ data: { domains: [], metricGroups: [], environments: [], summary: {} } });
    vi.mocked(api.post).mockResolvedValue({ data: { domains: [], profiles: [], environments: [], matrix: {}, inspector: {}, preview: {} } });

    await agentOpsGovernanceApi.updateDomainManagementDomain(' Support ', {
      code: ' Support ',
      parentCode: ' Root ',
      name: 'Поддержка',
      updatedBy: ' qa-owner ',
    });
    await agentOpsGovernanceApi.updateDomainManagementGroupRules('profile-1', {
      groupRules: [],
      updatedBy: ' qa-owner ',
    });
    await agentOpsGovernanceApi.createDomainProfile({
      domainCode: ' Support ',
      name: 'Профиль поддержки',
      createdBy: ' qa-owner ',
    });
    await agentOpsGovernanceApi.updateDomainProfileAgentTypes('model-1', {
      agentTypes: ['Support Copilot'],
      updatedBy: ' qa-owner ',
    });
    await agentOpsGovernanceApi.upsertDomainProfileEnvironmentOverride('version-1', {
      ruleId: 'rule-1',
      ruleKind: 'metric',
      environment: 'stage',
      updatedBy: ' qa-owner ',
    });

    expect(api.put).toHaveBeenNthCalledWith(1, '/agentops/domain-management/domains/support', {
      code: 'support',
      parentCode: 'root',
      name: 'Поддержка',
      updatedBy: 'qa-owner',
    });
    expect(api.put).toHaveBeenNthCalledWith(2, '/agentops/domain-management/profiles/profile-1/groups', {
      groupRules: [],
      updatedBy: 'qa-owner',
    });
    expect(api.post).toHaveBeenCalledWith('/agentops/domain-profiles', {
      domainCode: 'support',
      name: 'Профиль поддержки',
      createdBy: 'qa-owner',
    });
    expect(api.put).toHaveBeenNthCalledWith(3, '/agentops/domain-profiles/model-1/agent-types', {
      agentTypes: ['Support Copilot'],
      updatedBy: 'qa-owner',
    });
    expect(api.put).toHaveBeenNthCalledWith(4, '/agentops/domain-profiles/versions/version-1/environment-overrides', {
      ruleId: 'rule-1',
      ruleKind: 'metric',
      environment: 'stage',
      updatedBy: 'qa-owner',
    });
  });

  it('запускает симуляцию домена через отдельный backend endpoint без локальных metricValues', async () => {
    vi.mocked(api.post).mockResolvedValue({ data: { totalScore: 91, verdict: 'pass' } });

    await agentOpsGovernanceApi.simulateMetricDomain('customer-support', {
      projectId: 'project-1',
      includeDecisionSummary: true,
      includeFormulaExplanation: true,
      createdBy: 'qa-owner',
    });

    expect(api.post).toHaveBeenCalledWith('/agentops/metric-domains/customer-support/simulate', {
      projectId: 'project-1',
      includeDecisionSummary: true,
      includeFormulaExplanation: true,
      createdBy: 'qa-owner',
    });
  });
});
