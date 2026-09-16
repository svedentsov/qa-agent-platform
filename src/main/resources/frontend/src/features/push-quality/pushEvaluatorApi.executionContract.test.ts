import { afterEach, describe, expect, it, vi } from 'vitest';
import { ApiError } from '../../api';
import { getPushEvaluatorExecutionContract } from './pushEvaluatorApi';

describe('exact execution contract read endpoint', () => {
  afterEach(() => vi.unstubAllGlobals());

  it('encodes all identities and keeps profile ordinal distinct from evaluator UUID', async () => {
    const fetcher = vi.fn().mockResolvedValue(new Response('{}', { status: 200 }));
    vi.stubGlobal('fetch', fetcher);
    await getPushEvaluatorExecutionContract('project / A', 'CHECK/A', 'version / 2', 'profile & B', 17);
    expect(fetcher).toHaveBeenCalledOnce();
    expect(fetcher.mock.calls[0][0]).toBe('/api/v1/projects/project%20%2F%20A/push-evaluators/CHECK%2FA'
      + '/versions/version%20%2F%202/execution-contract?profileId=profile+%26+B&profileVersion=17');
  });

  it('surfaces an unbound version without retrying current or default', async () => {
    const fetcher = vi.fn().mockResolvedValue(new Response(JSON.stringify({ detail: 'VERSION_NOT_BOUND' }), { status: 422 }));
    vi.stubGlobal('fetch', fetcher);
    await expect(getPushEvaluatorExecutionContract('P', 'C', 'V', 'F', 17)).rejects.toBeInstanceOf(ApiError);
    expect(fetcher).toHaveBeenCalledOnce();
  });
});
