import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../../../../api';
import { agentOpsGovernanceApi } from './agentOpsGovernanceApi';

vi.mock('../../../../api', () => ({
  api: {
    get: vi.fn(),
  },
}));

describe('вызовы API универсальной панели оценки агента', () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it('запрашивает панель по runId и передает очищенные query-параметры', async () => {
    vi.mocked(api.get).mockResolvedValue({
      data: {
        header: { runId: 'run-1', agentName: 'workflow-orchestrator' },
        context: { includeTracePayload: true, baselineFound: true, dataQualityWarnings: [] },
        agentCatalog: [],
        kpis: [],
      },
    });

    const response = await agentOpsGovernanceApi.getAgentEvaluationPanel('run-1', {
      projectId: ' project-1 ',
      modelVersionId: '',
      selectedSignalCode: ' response_time ',
      selectedMetricCode: undefined,
      includeTracePayload: false,
    });

    expect(api.get).toHaveBeenCalledWith('/agentops/runs/run-1/evaluation-panel', {
      params: {
        projectId: 'project-1',
        selectedSignalCode: 'response_time',
        includeTracePayload: false,
      },
    });
    expect(response.header.agentName).toBe('workflow-orchestrator');
  });
});
