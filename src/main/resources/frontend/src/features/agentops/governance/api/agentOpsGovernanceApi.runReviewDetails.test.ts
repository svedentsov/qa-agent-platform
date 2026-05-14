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

describe('Run review details API', () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it('loads review details and strips empty query params', async () => {
    vi.mocked(api.get).mockResolvedValue({
      data: {
        header: { runId: 'run-1' },
        metrics: [],
      },
    });

    await agentOpsGovernanceApi.getRunReviewDetails('run-1', {
      modelVersionId: 'version-1',
      projectId: undefined,
      selectedMetricCode: 'answer_accuracy',
      selectedSignalCode: '',
      includeTracePayload: false,
    });

    expect(api.get).toHaveBeenCalledWith('/agentops/runs/run-1/review-details', {
      params: {
        modelVersionId: 'version-1',
        selectedMetricCode: 'answer_accuracy',
        includeTracePayload: false,
      },
    });
  });
});
