import {afterEach, describe, expect, it, vi} from 'vitest';
import {requestApiResponse} from './api';
import {
  createPushQualityApi,
} from './features/push-quality/api';
import {
  createPushEvaluatorHistoryApi,
} from './features/push-quality/pushEvaluatorHistoryApi';
import {
  createPushProfileApi,
  type PushProfileForm,
} from './features/push-quality/pushProfileApi';
import {
  createPushQualityPlatformTransport,
} from './features/push-quality/platform/pushQualityPlatformTransport';
import type {
  PushQualityJsonResponse,
  PushQualityTransport,
} from './features/push-quality/platform/PushQualityHost';

const createStubTransport = (
  jsonData: unknown = {},
  rawResponse: Response = new Response(null, {status: 204}),
  jsonStatus = 200,
) => {
  const json = vi.fn(async <T,>(
    _path: string,
    _init?: RequestInit,
  ): Promise<PushQualityJsonResponse<T>> => ({
    data: jsonData as T,
    status: jsonStatus,
    headers: new Headers(),
  }));
  const raw = vi.fn(async (
    _path: string,
    _init?: RequestInit,
  ): Promise<Response> => rawResponse);
  const transport: PushQualityTransport = {json, raw};
  return {transport, json, raw};
};

const readBlobBytes = (blob: Blob): Promise<number[]> => new Promise((resolve, reject) => {
  const reader = new FileReader();
  reader.onload = () => {
    if (reader.result instanceof ArrayBuffer) {
      resolve([...new Uint8Array(reader.result)]);
    } else {
      reject(new Error('Expected an ArrayBuffer from the binary response.'));
    }
  };
  reader.onerror = () => reject(reader.error);
  reader.readAsArrayBuffer(blob);
});

describe('platform response transport', () => {
  afterEach(() => vi.unstubAllGlobals());

  it('preserves host request options and same-origin session credentials once', async () => {
    const response = new Response(null, {status: 204});
    const fetcher = vi.fn().mockResolvedValue(response);
    vi.stubGlobal('fetch', fetcher);
    const controller = new AbortController();

    await expect(requestApiResponse('/api/v1/push-quality/commands', {
      method: 'POST',
      signal: controller.signal,
      headers: {'Idempotency-Key': 'command-once'},
      body: '{}',
    })).resolves.toBe(response);

    expect(fetcher).toHaveBeenCalledOnce();
    const [endpoint, options] = fetcher.mock.calls[0] as [string, RequestInit];
    expect(endpoint).toBe('/api/v1/push-quality/commands');
    expect(options).toMatchObject({
      method: 'POST',
      signal: controller.signal,
      credentials: 'same-origin',
      body: '{}',
    });
    expect(new Headers(options.headers).get('idempotency-key')).toBe('command-once');
  });

  it('merges HeadersInit through the platform JSON transport', async () => {
    const response = new Response(JSON.stringify({accepted: true}), {status: 200});
    const fetcher = vi.fn().mockResolvedValue(response);
    vi.stubGlobal('fetch', fetcher);
    const transport = createPushQualityPlatformTransport(requestApiResponse);

    await transport.json('/push-quality/commands', {
      method: 'POST',
      headers: new Headers([['X-Host-Context', 'stable']]),
      body: '{}',
    });

    expect(fetcher).toHaveBeenCalledOnce();
    const [, options] = fetcher.mock.calls[0] as [string, RequestInit];
    const headers = new Headers(options.headers);
    expect(headers.get('x-host-context')).toBe('stable');
    expect(headers.get('accept')).toBe('application/json');
    expect(headers.get('content-type')).toBe('application/json');
  });

  it('routes the composed audit client through its injected transport exactly once', async () => {
    const fetcher = vi.fn();
    vi.stubGlobal('fetch', fetcher);
    const injected = createStubTransport({runId: 'run-1'});
    const client = createPushQualityApi(injected.transport);

    await expect(client.getPushEvaluationStatus('run-1'))
      .resolves.toMatchObject({runId: 'run-1', apiVersion: 'v1'});

    expect(injected.json).toHaveBeenCalledOnce();
    expect(injected.json.mock.calls[0][0]).toContain('/push-evaluations/run-1');
    expect(injected.raw).not.toHaveBeenCalled();
    expect(fetcher).not.toHaveBeenCalled();
  });

  it('preserves cancellation and status errors through an injected evaluator client', async () => {
    const injected = createStubTransport(
      {},
      new Response(null, {status: 403}),
    );
    const client = createPushEvaluatorHistoryApi(injected.transport);
    const controller = new AbortController();

    await expect(client.listPushEvaluatorHistory(
      '10000000-0000-4000-8000-000000000001',
      'TITLE_LENGTH',
      {},
      controller.signal,
    )).rejects.toMatchObject({status: 403});

    expect(injected.raw).toHaveBeenCalledOnce();
    expect(injected.raw.mock.calls[0][1]?.signal).toBe(controller.signal);
    expect(injected.json).not.toHaveBeenCalled();
  });

  it('keeps profile conditional headers and response ETag on the injected transport', async () => {
    const injected = createStubTransport(
      {revision: 4},
      new Response(JSON.stringify({revision: 4}), {
        status: 200,
        headers: {ETag: 'profile-revision-4'},
      }),
    );
    const client = createPushProfileApi(injected.transport);

    await expect(client.updatePushProfileDraft(
      'project-1',
      'draft-1',
      'profile-revision-3',
      {} as PushProfileForm,
    )).resolves.toMatchObject({etag: 'profile-revision-4', resource: {revision: 4}});

    expect(injected.raw).toHaveBeenCalledOnce();
    const init = injected.raw.mock.calls[0][1];
    expect(new Headers(init?.headers).get('if-match')).toBe('profile-revision-3');
    expect(new Headers(init?.headers).get('content-type')).toBe('application/json');
  });

  it('keeps binary source downloads on the injected raw transport', async () => {
    const bytes = new Uint8Array([0, 2, 255]);
    const injected = createStubTransport(
      {},
      new Response(bytes, {
        status: 200,
        headers: {
          'Content-Disposition': 'attachment; filename="source.csv"',
          'Content-Type': 'text/csv',
        },
      }),
    );
    const client = createPushQualityApi(injected.transport);

    const download = await client.downloadPushSourceCsv('run-1');

    expect(injected.raw).toHaveBeenCalledOnce();
    expect(injected.json).not.toHaveBeenCalled();
    expect(download.filename).toBe('source.csv');
    expect(await readBlobBytes(download.blob)).toEqual([...bytes]);
  });
});
