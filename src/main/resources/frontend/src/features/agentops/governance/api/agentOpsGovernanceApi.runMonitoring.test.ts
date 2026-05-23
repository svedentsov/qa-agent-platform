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

describe('API мониторинга прогона', () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it('загружает снимок мониторинга и убирает пустые параметры запроса', async () => {
    vi.mocked(api.get).mockResolvedValue({
      data: {
        header: { runId: 'run-1', status: 'running' },
      },
    });

    await agentOpsGovernanceApi.getRunMonitoring('run-1', {
      modelVersionId: 'version-1',
      projectId: '',
    });

    expect(api.get).toHaveBeenCalledWith('/agentops/runs/run-1/monitoring', {
      params: {
        modelVersionId: 'version-1',
      },
    });
  });

  it('отправляет решение мониторинга через фасадный endpoint', async () => {
    vi.mocked(api.post).mockResolvedValue({
      data: {
        runId: 'run-1',
        decision: 'accepted',
        status: 'recorded',
      },
    });

    await agentOpsGovernanceApi.submitRunMonitoringDecision('run-1', {
      decision: 'accepted',
      comment: 'Готово к приемке',
      createdBy: 'qa-user',
    });

    expect(api.post).toHaveBeenCalledWith('/agentops/runs/run-1/monitoring/decision', {
      decision: 'accepted',
      comment: 'Готово к приемке',
      createdBy: 'qa-user',
    });
  });

  it('загружает последние прогоны для стартового экрана мониторинга', async () => {
    vi.mocked(api.get).mockResolvedValue({
      data: {
        runs: [{ runId: 'run-1', status: 'running' }],
      },
    });

    await agentOpsGovernanceApi.getRecentRunMonitoringRuns({
      projectId: 'project-1',
      limit: 12,
    });

    expect(api.get).toHaveBeenCalledWith('/agentops/runs/monitoring/recent', {
      params: {
        projectId: 'project-1',
        limit: 12,
      },
    });
  });

  it('отправляет управляющее действие мониторинга через фасадный endpoint', async () => {
    vi.mocked(api.post).mockResolvedValue({
      data: {
        runId: 'run-1',
        action: 'pause',
        status: 'paused',
      },
    });

    await agentOpsGovernanceApi.submitRunMonitoringAction('run-1', {
      action: 'pause',
      comment: 'Остановить перед следующим шагом',
      createdBy: 'qa-user',
    });

    expect(api.post).toHaveBeenCalledWith('/agentops/runs/run-1/monitoring/actions', {
      action: 'pause',
      comment: 'Остановить перед следующим шагом',
      createdBy: 'qa-user',
    });
  });

  it('создает сценарный черновик из прогона через фасадный endpoint', async () => {
    vi.mocked(api.post).mockResolvedValue({
      data: {
        sourceRunId: 'run-1',
        draft: { draftId: 'draft-1' },
        failedMetrics: [],
        traceEventCount: 0,
        promotionContext: {},
      },
    });

    await agentOpsGovernanceApi.createRunScenarioDraft('run-1', {
      projectId: 'project-1',
      checkType: 'regression',
      createdBy: 'qa-user',
    });

    expect(api.post).toHaveBeenCalledWith('/agentops/runs/run-1/scenario-drafts', {
      projectId: 'project-1',
      checkType: 'regression',
      createdBy: 'qa-user',
    });
  });
});
