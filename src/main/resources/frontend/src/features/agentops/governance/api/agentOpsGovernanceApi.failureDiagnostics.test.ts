import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../../../../api';
import { agentOpsGovernanceApi } from './agentOpsGovernanceApi';

vi.mock('../../../../api', () => ({
  api: {
    get: vi.fn(),
    post: vi.fn(),
  },
}));

describe('API диагностики падений', () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it('сериализует параметры запроса диагностики и убирает пустые значения', async () => {
    vi.mocked(api.get).mockResolvedValue({
      data: {
        header: { runId: 'run-1', status: 'failed' },
        relatedFailures: [],
      },
    });

    const response = await agentOpsGovernanceApi.getFailureDiagnostics('run-1', {
      projectId: ' project-1 ',
      modelVersionId: '',
      selectedSignalCode: undefined,
      selectedStepCode: ' step-8 ',
      includeTracePayload: false,
    });

    expect(api.get).toHaveBeenCalledWith('/agentops/runs/run-1/failure-diagnostics', {
      params: {
        projectId: 'project-1',
        selectedStepCode: 'step-8',
        includeTracePayload: false,
      },
    });
    expect(response.header.status).toBe('failed');
  });

  it('отправляет payload повтора без эффектов экспорта или скачивания', async () => {
    vi.mocked(api.post).mockResolvedValue({
      data: {
        runId: 'retry-run-1',
        status: 'queued',
        diagnosticsPath: '/agentops/failure-diagnostics?runId=retry-run-1',
      },
    });

    const response = await agentOpsGovernanceApi.retryFailureDiagnosticsRun('run-1', {
      retryFrom: 'failed_scenario',
      mode: 'same_configuration',
      createdBy: 'qa-engineer',
    });

    expect(api.post).toHaveBeenCalledWith('/agentops/runs/run-1/retry', {
      retryFrom: 'failed_scenario',
      mode: 'same_configuration',
      createdBy: 'qa-engineer',
    });
    expect(response.runId).toBe('retry-run-1');
  });
});
