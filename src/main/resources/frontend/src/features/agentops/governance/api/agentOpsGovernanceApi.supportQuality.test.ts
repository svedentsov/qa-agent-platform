import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../../../../api';
import { agentOpsGovernanceApi } from './agentOpsGovernanceApi';

vi.mock('../../../../api', () => ({
  api: {
    get: vi.fn(),
    patch: vi.fn(),
    post: vi.fn(),
    put: vi.fn(),
  },
}));

describe('API качества поддержки и RAG-оценки AgentOps', () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it('загружает support-quality, rag-evaluation и запускает evaluation run через общий фасад', async () => {
    vi.mocked(api.get).mockResolvedValue({ data: {} });
    vi.mocked(api.post).mockResolvedValue({ data: { runId: 'run-1', status: 'started' } });

    await agentOpsGovernanceApi.getSupportQuality({
      projectId: 'project-1',
      packageCode: '',
      environment: 'stage',
      compareModelVersionId: 'baseline-1',
    });
    await agentOpsGovernanceApi.getRagEvaluationDashboard({
      projectId: 'project-1',
      agentName: 'RAG QA Agent',
      environment: '',
      selectedRunId: 'run-1',
    });
    await agentOpsGovernanceApi.startSupportQualityRun({
      projectId: 'project-1',
      packageCode: 'support-quality',
      modelVersionId: 'model-1',
      environment: 'stage',
      agentName: 'SupportAgent',
      metricValues: { citation_coverage: 0.82 },
      createdBy: 'qa-owner',
    });

    expect(api.get).toHaveBeenNthCalledWith(1, '/agentops/support-quality', {
      params: {
        projectId: 'project-1',
        environment: 'stage',
        compareModelVersionId: 'baseline-1',
      },
    });
    expect(api.get).toHaveBeenNthCalledWith(2, '/agentops/rag-evaluation', {
      params: {
        projectId: 'project-1',
        agentName: 'RAG QA Agent',
        selectedRunId: 'run-1',
      },
    });
    expect(api.post).toHaveBeenCalledWith('/agentops/evaluation-runs', {
      projectId: 'project-1',
      packageCode: 'support-quality',
      modelVersionId: 'model-1',
      environment: 'stage',
      agentName: 'SupportAgent',
      metricValues: { citation_coverage: 0.82 },
      createdBy: 'qa-owner',
    });
    expect(JSON.stringify([...vi.mocked(api.get).mock.calls, ...vi.mocked(api.post).mock.calls])).not.toMatch(/export|import|download|upload/i);
  });
});
