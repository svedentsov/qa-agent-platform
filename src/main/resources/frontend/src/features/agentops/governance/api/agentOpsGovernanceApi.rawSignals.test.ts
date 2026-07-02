import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../../../../api';
import type { SignalUpsertPayload } from '../types';
import { agentOpsGovernanceApi } from './agentOpsGovernanceApi';

vi.mock('../../../../api', () => ({
  api: {
    get: vi.fn(),
    patch: vi.fn(),
    post: vi.fn(),
    put: vi.fn(),
  },
}));

const signalPayload: SignalUpsertPayload = {
  code: 'prompt_tokens',
  displayName: 'Prompt tokens',
  category: 'tokens',
  signalType: 'raw',
  sourceId: 'source-1',
  dataType: 'integer',
  frequency: 'per_run',
  domains: ['Quality'],
};

describe('API реестра сырых сигналов AgentOps', () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it('загружает список, карточку, фильтры, запуски и историю через фасад', async () => {
    vi.mocked(api.get).mockResolvedValue({ data: [] });

    await agentOpsGovernanceApi.getRawSignals({
      query: 'tokens',
      domain: 'Quality',
      status: '',
      required: '',
      offset: 0,
      limit: 25,
    });
    await agentOpsGovernanceApi.getRawSignalDetail('signal-1');
    await agentOpsGovernanceApi.getRawSignalFilters();
    await agentOpsGovernanceApi.getSignalRuns('signal-1', 10);
    await agentOpsGovernanceApi.getSignalHistory('signal-1', 5);

    expect(api.get).toHaveBeenNthCalledWith(1, '/agentops/signals', {
      params: {
        query: 'tokens',
        domain: 'quality',
        offset: 0,
        limit: 25,
      },
    });
    expect(api.get).toHaveBeenNthCalledWith(2, '/agentops/signals/signal-1');
    expect(api.get).toHaveBeenNthCalledWith(3, '/agentops/signals/filters');
    expect(api.get).toHaveBeenNthCalledWith(4, '/agentops/signals/signal-1/runs', {
      params: { limit: 10 },
    });
    expect(api.get).toHaveBeenNthCalledWith(5, '/agentops/signals/signal-1/history', {
      params: { limit: 5 },
    });
  });

  it('создает, обновляет, архивирует сигнал и сохраняет связи с метриками без export/import endpoint-ов', async () => {
    vi.mocked(api.post).mockResolvedValue({ data: { signal: { id: 'signal-1' } } });
    vi.mocked(api.put).mockResolvedValue({ data: { signal: { id: 'signal-1' } } });
    vi.mocked(api.patch).mockResolvedValue({ data: { signal: { id: 'signal-1' } } });

    await agentOpsGovernanceApi.createSignal(signalPayload);
    await agentOpsGovernanceApi.updateSignal('signal-1', signalPayload);
    await agentOpsGovernanceApi.updateSignalStatus('signal-1', {
      status: 'archived',
      changedBy: 'qa-owner',
    });
    await agentOpsGovernanceApi.updateSignalMetricLinks('signal-1', {
      links: [{ metricCode: 'accuracy', role: 'source', confidence: 0.8 }],
      changedBy: 'qa-owner',
    });

    expect(api.post).toHaveBeenCalledWith('/agentops/signals', {
      ...signalPayload,
      code: 'prompt_tokens',
      domains: ['quality'],
    });
    expect(api.put).toHaveBeenNthCalledWith(1, '/agentops/signals/signal-1', {
      ...signalPayload,
      code: 'prompt_tokens',
      domains: ['quality'],
    });
    expect(api.patch).toHaveBeenCalledWith('/agentops/signals/signal-1/status', {
      status: 'archived',
      changedBy: 'qa-owner',
    });
    expect(api.put).toHaveBeenNthCalledWith(2, '/agentops/signals/signal-1/metric-links', {
      links: [{ metricCode: 'accuracy', role: 'source', confidence: 0.8 }],
      changedBy: 'qa-owner',
    });
    expect(JSON.stringify([...vi.mocked(api.get).mock.calls, ...vi.mocked(api.post).mock.calls, ...vi.mocked(api.put).mock.calls, ...vi.mocked(api.patch).mock.calls])).not.toMatch(/export|import|download|upload/i);
  });
});
