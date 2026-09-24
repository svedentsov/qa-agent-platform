import { afterEach, describe, expect, it, vi } from 'vitest';
import { uploadPushEvaluationCsv } from './api';
import { uploadPushEvaluationCsvV1 } from './pushQualityAuditApi';

describe.each([uploadPushEvaluationCsv, uploadPushEvaluationCsvV1])('upload filename transport', upload => {
  afterEach(() => vi.unstubAllGlobals());

  it.each(['pushes.csv', 'Пуши для Игоря.xlsx', 'Тест + 50% %2F.csv', '数据 🚀.xlsx'])(
    'preserves Unicode and reserved characters through a browser-safe header (%#)', async name => {
      const file = new File([new Uint8Array([1])], name, { type: 'application/octet-stream' });
      const fetchMock = vi.fn(async (_url: unknown, init?: RequestInit) => {
        // Exercise the real browser Headers constraint, not just a fetch mock.
        const headers = new Headers(init?.headers);
        const encoded = headers.get('X-Push-Filename')!;
        expect(encoded).toBe(encodeURIComponent(name));
        expect(decodeURIComponent(encoded)).toBe(name);
        expect(init?.body).toBe(file);
        return new Response(JSON.stringify({ status: 'UPLOADED', evaluationStarted: false }), {
          status: 201, headers: { 'Content-Type': 'application/json' },
        });
      });
      vi.stubGlobal('fetch', fetchMock);

      await expect(upload('project-1', file)).resolves.toMatchObject({
        status: 'UPLOADED', evaluationStarted: false, apiVersion: 'v1',
      });
      expect(fetchMock).toHaveBeenCalledTimes(1);
    },
  );
});
