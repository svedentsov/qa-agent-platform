import { afterEach, describe, expect, it, vi } from 'vitest';
import { ApiError } from '../../api';
import { listProjectPushEvaluatorDefinitions } from './pushGlobalEvaluatorApi';

describe('project evaluator definition catalog client', () => {
  afterEach(() => vi.unstubAllGlobals());

  it('requests only the URL-encoded project summary endpoint', async () => {
    const catalog = { contractVersion: 'push-global-evaluator-contract-v1', evaluators: [] };
    const fetcher = vi.fn().mockResolvedValue(new Response(JSON.stringify(catalog), { status: 200 }));
    vi.stubGlobal('fetch', fetcher);

    expect(await listProjectPushEvaluatorDefinitions('project/with space')).toEqual(catalog);
    expect(fetcher).toHaveBeenCalledOnce();
    expect(fetcher.mock.calls[0][0]).toBe('/api/v1/projects/project%2Fwith%20space/push-evaluator-definitions');
  });

  it('surfaces denied access without falling back to the global admin catalog', async () => {
    const fetcher = vi.fn().mockResolvedValue(new Response(JSON.stringify({ detail: 'read denied' }), { status: 403 }));
    vi.stubGlobal('fetch', fetcher);

    await expect(listProjectPushEvaluatorDefinitions('project-1')).rejects.toBeInstanceOf(ApiError);
    expect(fetcher).toHaveBeenCalledOnce();
    expect(fetcher.mock.calls[0][0]).toBe('/api/v1/projects/project-1/push-evaluator-definitions');
  });
});
