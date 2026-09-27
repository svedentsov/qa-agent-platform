import {describe, expect, it, vi} from 'vitest';
import {createPushQualityPlatformTransport} from './pushQualityPlatformTransport';

describe('Push Quality platform transport', () => {
  it('preserves JSON status, headers, cancellation and command headers in one request', async () => {
    const requestResponse = vi.fn().mockResolvedValue(new Response(
      JSON.stringify({code: 'REVISION_CONFLICT'}),
      {status: 412, headers: {'Content-Type': 'application/problem+json', ETag: 'revision-4'}},
    ));
    const transport = createPushQualityPlatformTransport(requestResponse);
    const controller = new AbortController();

    const response = await transport.json<Record<string, unknown>>('/push-quality/profile/draft', {
      method: 'PUT',
      signal: controller.signal,
      headers: {'If-Match': 'revision-3', 'Idempotency-Key': 'publish-once'},
      body: '{}',
    });

    expect(response).toMatchObject({
      data: {code: 'REVISION_CONFLICT'},
      status: 412,
    });
    expect(response.headers.get('etag')).toBe('revision-4');
    expect(requestResponse).toHaveBeenCalledOnce();
    expect(requestResponse).toHaveBeenCalledWith('/api/v1/push-quality/profile/draft', expect.objectContaining({
      method: 'PUT',
      signal: controller.signal,
      body: '{}',
    }));
    const init = requestResponse.mock.calls[0][1] as RequestInit;
    const headers = new Headers(init.headers);
    expect(headers.get('accept')).toBe('application/json');
    expect(headers.get('content-type')).toBe('application/json');
    expect(headers.get('if-match')).toBe('revision-3');
    expect(headers.get('idempotency-key')).toBe('publish-once');
  });

  it('returns the untouched binary response through one raw request', async () => {
    const binary = new Response(new Uint8Array([0, 2, 255]), {
      status: 200,
      headers: {'Content-Type': 'application/octet-stream', 'Content-Disposition': 'attachment; filename="export.csv"'},
    });
    const requestResponse = vi.fn().mockResolvedValue(binary);
    const transport = createPushQualityPlatformTransport(requestResponse);
    const controller = new AbortController();

    const response = await transport.raw('/api/v1/push-quality/exports/current', {
      signal: controller.signal,
      headers: {Accept: 'text/csv'},
    });

    expect(requestResponse).toHaveBeenCalledOnce();
    expect(response).toBe(binary);
    expect(response.headers.get('content-disposition')).toContain('export.csv');
    expect([...new Uint8Array(await response.arrayBuffer())]).toEqual([0, 2, 255]);
    const init = requestResponse.mock.calls[0][1] as RequestInit;
    expect(init.signal).toBe(controller.signal);
    expect(new Headers(init.headers).get('accept')).toBe('text/csv');
  });
});
