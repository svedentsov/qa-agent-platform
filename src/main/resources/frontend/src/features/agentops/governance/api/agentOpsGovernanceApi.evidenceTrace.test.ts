import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../../../../api';
import { agentOpsGovernanceApi } from './agentOpsGovernanceApi';

vi.mock('../../../../api', () => ({
  api: {
    get: vi.fn(),
    patch: vi.fn(),
  },
}));

describe('API трассировки доказательств AgentOps', () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it('загружает трассировку доказательств через фасад и убирает пустые параметры', async () => {
    vi.mocked(api.get).mockResolvedValue({
      data: {
        header: {},
        tabs: [],
        graph: { stages: [], edges: [] },
        relatedObjects: [],
        inspector: { evidence: [], missing: [], ambiguous: [], actions: [] },
        auditStatus: { reviewerInputAvailable: false },
        reviewHistory: [],
        deepLinks: [],
        pageMeta: {
          offset: 0,
          limit: 20,
          returned: 0,
          total: 0,
          supportedCount: 0,
          partialCount: 0,
          missingCount: 0,
          ambiguousCount: 0,
          unverifiedCount: 0,
          artifactCount: 0,
          metricCount: 0,
          traceEventCount: 0,
        },
      },
    });

    await agentOpsGovernanceApi.getEvidenceTrace('run-1', {
      selectedMetricCode: 'traceability',
      selectedEvidenceId: '',
      relationStatus: 'missing',
      offset: 0,
      limit: 20,
    });

    expect(api.get).toHaveBeenCalledWith('/agentops/runs/run-1/evidence-trace', {
      params: {
        selectedMetricCode: 'traceability',
        relationStatus: 'missing',
        offset: 0,
        limit: 20,
      },
    });
  });

  it('сохраняет одиночное и массовое ревью связей без export/import endpoint-ов', async () => {
    vi.mocked(api.patch).mockResolvedValue({
      data: {
        linkId: 'link-1',
        required: true,
        verified: true,
      },
    });

    await agentOpsGovernanceApi.updateEvidenceLinkReview('run-1', 'link-1', {
      relationStatus: 'supports',
      verified: true,
      reviewerNote: 'Проверено',
    });
    await agentOpsGovernanceApi.bulkUpdateEvidenceLinkReview('run-1', {
      linkIds: ['link-1', 'link-2'],
      relationStatus: 'missing',
      verified: false,
    });

    expect(api.patch).toHaveBeenNthCalledWith(1, '/agentops/runs/run-1/evidence-links/link-1', {
      relationStatus: 'supports',
      verified: true,
      reviewerNote: 'Проверено',
    });
    expect(api.patch).toHaveBeenNthCalledWith(2, '/agentops/runs/run-1/evidence-links', {
      linkIds: ['link-1', 'link-2'],
      relationStatus: 'missing',
      verified: false,
    });
    expect(JSON.stringify(vi.mocked(api.patch).mock.calls)).not.toMatch(/export|import|download|upload/i);
  });
});
