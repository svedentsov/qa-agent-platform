import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../../../../api';
import { agentOpsGovernanceApi } from './agentOpsGovernanceApi';

vi.mock('../../../../api', () => ({
  api: {
    get: vi.fn(),
    patch: vi.fn(),
  },
}));

describe('API аудита цитирований', () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it('загружает аудит с фильтром проблемных утверждений и убирает пустые параметры', async () => {
    vi.mocked(api.get).mockResolvedValue({
      data: {
        claimTable: { rows: [] },
        pageMeta: { problemCount: 0 },
      },
    });

    await agentOpsGovernanceApi.getCitationAudit({
      scenarioPackageCode: 'policy_lookup',
      status: 'problem',
      reviewerId: '',
      query: 'MFA',
      offset: 0,
      limit: 20,
    });

    expect(api.get).toHaveBeenCalledWith('/agentops/citation-audit', {
      params: {
        scenarioPackageCode: 'policy_lookup',
        status: 'problem',
        query: 'MFA',
        offset: 0,
        limit: 20,
      },
    });
  });

  it('сохраняет решение ревьюера с комментарием и причиной без export/import endpoints', async () => {
    vi.mocked(api.patch).mockResolvedValue({
      data: {
        linkId: 'link-1',
        relationStatus: 'missing',
      },
    });

    await agentOpsGovernanceApi.reviewCitationClaim('link-1', {
      relationStatus: 'missing',
      verified: false,
      coveragePercent: 35,
      reviewerNote: 'Проверить политику',
      reviewerReason: 'Источник не подтверждает числовое ограничение',
      metadata: {
        reviewerDecision: 'unsupported',
        riskLevel: 'high',
      },
    });

    expect(api.patch).toHaveBeenCalledWith('/agentops/citation-audit/claims/link-1/review', {
      relationStatus: 'missing',
      verified: false,
      coveragePercent: 35,
      reviewerNote: 'Проверить политику',
      reviewerReason: 'Источник не подтверждает числовое ограничение',
      metadata: {
        reviewerDecision: 'unsupported',
        riskLevel: 'high',
      },
    });
    expect(JSON.stringify(vi.mocked(api.get).mock.calls)).not.toMatch(/export|import|download|upload/i);
    expect(JSON.stringify(vi.mocked(api.patch).mock.calls)).not.toMatch(/export|import|download|upload/i);
  });
});
