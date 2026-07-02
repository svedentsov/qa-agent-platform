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

describe('API lineage и inspector запусков AgentOps', () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it('загружает lineage и inspector через общий фасад без пустых параметров', async () => {
    vi.mocked(api.get).mockResolvedValue({ data: {} });

    await agentOpsGovernanceApi.getRunLineage('run-1', {
      projectId: 'project-1',
      modelVersionId: '',
      selectedSignalCode: 'citation_coverage',
      selectedMetricCode: '',
    });
    await agentOpsGovernanceApi.getRunInspector('run-1', {
      projectId: 'project-1',
      selectedMetricCode: 'hallucination_risk',
      includeTracePayload: false,
    });

    expect(api.get).toHaveBeenNthCalledWith(1, '/agentops/runs/run-1/lineage', {
      params: {
        projectId: 'project-1',
        selectedSignalCode: 'citation_coverage',
      },
    });
    expect(api.get).toHaveBeenNthCalledWith(2, '/agentops/runs/run-1/inspector', {
      params: {
        projectId: 'project-1',
        selectedMetricCode: 'hallucination_risk',
        includeTracePayload: false,
      },
    });
    expect(JSON.stringify(vi.mocked(api.get).mock.calls)).not.toMatch(/export|import|download|upload/i);
  });
});
