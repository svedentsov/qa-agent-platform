import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../../../../api';
import { agentOpsGovernanceApi } from './agentOpsGovernanceApi';

vi.mock('../../../../api', () => ({
  api: {
    get: vi.fn(),
  },
}));

describe('API панели соответствия требованиям безопасности AgentOps', () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it('загружает панель соответствия через фасад и убирает пустые параметры', async () => {
    vi.mocked(api.get).mockResolvedValue({
      data: {
        headerMeta: {},
        kpis: [],
        trendSeries: [],
        frameworkScores: [],
        policyMatrix: { agentTypes: [], rows: [] },
        activeBlockers: [],
        failedControls: [],
        checkStatus: {
          total: 0,
          completed: 0,
          inProgress: 0,
          pendingAction: 0,
          overdue: 0,
          segments: [],
        },
        recommendations: [],
        auditEvidence: [],
        dataQuality: {
          status: 'ok',
          warnings: [],
          missingMetrics: [],
        },
      },
    });

    const response = await agentOpsGovernanceApi.getSecurityComplianceDashboard({
      projectId: 'project-1',
      modelVersionId: '',
      start: '2026-06-01',
      end: '2026-06-30',
      agentLevel: undefined,
      limit: 25,
    });

    expect(api.get).toHaveBeenCalledWith('/agentops/compliance/dashboard', {
      params: {
        projectId: 'project-1',
        start: '2026-06-01',
        end: '2026-06-30',
        limit: 25,
      },
    });
    expect(response.dataQuality.status).toBe('ok');
  });
});
