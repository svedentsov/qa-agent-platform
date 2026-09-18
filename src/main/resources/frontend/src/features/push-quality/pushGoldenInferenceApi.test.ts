import { afterEach, describe, expect, it, vi } from 'vitest';
import { listPushGoldenInferences, readPushGoldenInferencePayload } from './pushGoldenInferenceApi';

afterEach(() => vi.unstubAllGlobals());

describe('read-only inference HTTP client', () => {
  it.each(['text/plain;charset=UTF-8', 'application/json'])('preserves exact UTF-8 text for %s', async contentType => {
    const payload = ` { "${crypto.randomUUID()}": "${String.fromCodePoint(0x451)}" }\r\n`;
    const fetch = vi.fn().mockResolvedValue(new Response(payload, { headers: { 'Content-Type': contentType } }));
    vi.stubGlobal('fetch', fetch);
    const actual = await readPushGoldenInferencePayload('project', 'operation', 'response');
    expect(actual === payload).toBe(true);
    expect(fetch).toHaveBeenCalledWith('/api/v1/projects/project/push-quality/golden-inferences/operation/response',
      expect.objectContaining({ cache: 'no-store', credentials: 'same-origin' }));
  });
  it('sends the server cursor unchanged and does not place payloads in URLs', async () => {
    const before = crypto.randomUUID();
    const fetch = vi.fn().mockResolvedValue(new Response('[]', { headers: { 'Content-Type': 'application/json' } }));
    vi.stubGlobal('fetch', fetch);
    await listPushGoldenInferences('project', 'dataset', before);
    expect(fetch.mock.calls[0][0]).toBe(`/api/v1/projects/project/push-quality/golden-inferences?goldenDatasetId=dataset&limit=50&before=${before}`);
  });
});
