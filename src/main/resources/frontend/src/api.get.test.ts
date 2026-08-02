import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from './api';

describe('generic GET API transport', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('forwards caller headers to fetch', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response(
      JSON.stringify({ ok: true }),
      {
        status: 200,
        headers: { 'Content-Type': 'application/json' },
      },
    ));
    vi.stubGlobal('fetch', fetchMock);

    await expect(api.get('/resource', {
      headers: {
        'X-Push-Snapshot-Token': 'opaque-snapshot-token',
      },
    })).resolves.toEqual({ data: { ok: true } });

    expect(fetchMock).toHaveBeenCalledTimes(1);
    const [, request] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(new Headers(request.headers).get('X-Push-Snapshot-Token'))
      .toBe('opaque-snapshot-token');
  });
});
