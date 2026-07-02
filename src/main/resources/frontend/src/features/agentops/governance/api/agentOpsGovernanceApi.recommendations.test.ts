import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../../../../api';
import { agentOpsGovernanceApi } from './agentOpsGovernanceApi';

vi.mock('../../../../api', () => ({
  api: {
    get: vi.fn(),
    patch: vi.fn(),
    post: vi.fn(),
  },
}));

describe('API рекомендаций, заметок и ввода ревьюера AgentOps', () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it('записывает ввод ревьюера и управляет рекомендациями через прежний фасад', async () => {
    vi.mocked(api.get).mockResolvedValue({ data: [] });
    vi.mocked(api.post).mockResolvedValue({ data: {} });
    vi.mocked(api.patch).mockResolvedValue({ data: {} });

    await agentOpsGovernanceApi.recordReviewerInput('run-1', {
      decision: 'accepted',
      comment: ' Проверено ',
      score: 0,
    });
    await agentOpsGovernanceApi.getRecommendations({
      projectId: 'project-1',
      agentName: '',
      status: 'open',
      limit: 10,
    });
    await agentOpsGovernanceApi.createRecommendation({
      title: 'Добавить hard gate',
      description: 'Закрепить источник сигнала',
      priority: 'high',
    });
    await agentOpsGovernanceApi.updateRecommendationStatus('recommendation-1', {
      status: 'in_progress',
      assignedTo: 'qa-owner',
      comment: 'взято в работу',
    });

    expect(api.post).toHaveBeenNthCalledWith(1, '/agentops/runs/run-1/reviewer-input', {
      decision: 'accepted',
      comment: ' Проверено ',
      score: 0,
    });
    expect(api.get).toHaveBeenCalledWith('/agentops/recommendations', {
      params: {
        projectId: 'project-1',
        status: 'open',
        limit: 10,
      },
    });
    expect(api.post).toHaveBeenNthCalledWith(2, '/agentops/recommendations', {
      title: 'Добавить hard gate',
      description: 'Закрепить источник сигнала',
      priority: 'high',
    });
    expect(api.patch).toHaveBeenCalledWith('/agentops/recommendations/recommendation-1/status', {
      status: 'in_progress',
      assignedTo: 'qa-owner',
      comment: 'взято в работу',
    });
  });

  it('загружает и обновляет заметки метрик без смены endpoints', async () => {
    vi.mocked(api.get).mockResolvedValue({ data: [] });
    vi.mocked(api.post).mockResolvedValue({ data: {} });
    vi.mocked(api.patch).mockResolvedValue({ data: {} });

    await agentOpsGovernanceApi.getMetricNotes({
      projectId: 'project-1',
      metricCode: 'hallucination_risk',
      status: '',
      limit: 5,
    });
    await agentOpsGovernanceApi.createMetricNote({
      metricCode: 'hallucination_risk',
      body: 'Требуется повторная проверка',
      status: 'open',
    });
    await agentOpsGovernanceApi.updateMetricNoteStatus('note-1', {
      status: 'resolved',
      updatedBy: 'qa-owner',
    });

    expect(api.get).toHaveBeenCalledWith('/agentops/metric-notes', {
      params: {
        projectId: 'project-1',
        metricCode: 'hallucination_risk',
        limit: 5,
      },
    });
    expect(api.post).toHaveBeenCalledWith('/agentops/metric-notes', {
      metricCode: 'hallucination_risk',
      body: 'Требуется повторная проверка',
      status: 'open',
    });
    expect(api.patch).toHaveBeenCalledWith('/agentops/metric-notes/note-1/status', {
      status: 'resolved',
      updatedBy: 'qa-owner',
    });
  });
});
