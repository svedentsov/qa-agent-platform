import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../../../../api';
import { agentOpsGovernanceApi } from './agentOpsGovernanceApi';

vi.mock('../../../../api', () => ({
  api: {
    get: vi.fn(),
    post: vi.fn(),
  },
}));

describe('API схем и контрактов сигналов', () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it('загружает каталог контрактов без import/export параметров', async () => {
    vi.mocked(api.get).mockResolvedValue({ data: { items: [], sources: [], counts: {}, facets: {}, pageMeta: {} } });

    await agentOpsGovernanceApi.getSignalContracts({
      query: 'llm',
      sourceId: '',
      validationStatus: 'valid',
      limit: 100,
    });

    expect(api.get).toHaveBeenCalledWith('/agentops/signal-contracts', {
      params: {
        query: 'llm',
        validationStatus: 'valid',
        limit: 100,
      },
    });
  });

  it('загружает детали, сравнение и запускает validation payload', async () => {
    vi.mocked(api.get).mockResolvedValue({ data: {} });
    vi.mocked(api.post).mockResolvedValue({ data: { status: 'passed', results: [] } });

    await agentOpsGovernanceApi.getSignalContractDetail('contract-1');
    await agentOpsGovernanceApi.compareSignalContractVersions('contract-1', 'v1', 'v2');
    await agentOpsGovernanceApi.validateSignalContractPayload('version-1', {
      payload: { event_id: 'evt-1' },
      context: { source: 'test' },
    });

    expect(api.get).toHaveBeenCalledWith('/agentops/signal-contracts/contract-1');
    expect(api.get).toHaveBeenCalledWith('/agentops/signal-contracts/contract-1/versions/compare', {
      params: { fromVersionId: 'v1', toVersionId: 'v2' },
    });
    expect(api.post).toHaveBeenCalledWith('/agentops/signal-contracts/versions/version-1/validate', {
      payload: { event_id: 'evt-1' },
      context: { source: 'test' },
    });
  });
});
