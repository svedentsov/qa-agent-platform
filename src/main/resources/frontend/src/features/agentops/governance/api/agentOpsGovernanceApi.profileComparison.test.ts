import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../../../../api';
import { agentOpsGovernanceApi } from './agentOpsGovernanceApi';

vi.mock('../../../../api', () => ({
  api: {
    get: vi.fn(),
  },
}));

describe('API сравнения профилей оценивания AgentOps', () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it('передает modelVersionIds повторяющимися query-параметрами без export/import', async () => {
    vi.mocked(api.get).mockResolvedValue({
      data: {
        generatedAt: '2026-05-14T09:00:00Z',
        baselineModelVersionId: '93000000-0000-0000-0000-000000000002',
        differencesOnly: true,
        profiles: [],
        sections: [],
        keyDifferences: [],
        scores: [],
        warnings: [],
      },
    });

    await agentOpsGovernanceApi.compareEvaluationProfiles({
      projectId: '95000000-0000-0000-0000-000000000001',
      modelVersionIds: [
        '93000000-0000-0000-0000-000000000002',
        '93000000-0000-0000-0000-000000000004',
      ],
      baselineModelVersionId: '93000000-0000-0000-0000-000000000002',
      runId: '95000000-0000-0000-0000-000000000002',
      environment: 'prod',
      differencesOnly: true,
    });

    const endpoint = vi.mocked(api.get).mock.calls[0][0];
    expect(endpoint).toContain('/agentops/evaluation-profiles/compare?');
    expect(endpoint).toContain('modelVersionIds=93000000-0000-0000-0000-000000000002');
    expect(endpoint).toContain('modelVersionIds=93000000-0000-0000-0000-000000000004');
    expect(endpoint).toContain('baselineModelVersionId=93000000-0000-0000-0000-000000000002');
    expect(endpoint).toContain('runId=95000000-0000-0000-0000-000000000002');
    expect(endpoint).toContain('environment=prod');
    expect(endpoint).toContain('differencesOnly=true');
    expect(endpoint).not.toMatch(/export|import/i);
  });
});
