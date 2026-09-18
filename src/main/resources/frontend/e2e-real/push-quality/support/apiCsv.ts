import type { Page } from '@playwright/test';
import { createHash } from 'node:crypto';

export type InMemoryCsvFile = {
  name: string;
  mimeType: 'text/csv';
  buffer: Buffer;
};

export const createInMemoryCsvFile = (
  name: string,
  header: readonly string[],
  rows: readonly (readonly string[])[],
): InMemoryCsvFile => {
  const escapeCell = (value: string): string => {
    if (!/[",\r\n]/u.test(value)) return value;
    return `"${value.replace(/"/gu, '""')}"`;
  };
  const csv = [header, ...rows]
    .map(row => row.map(value => escapeCell(value)).join(','))
    .join('\n') + '\n';
  return {
    name,
    mimeType: 'text/csv',
    buffer: Buffer.from(csv, 'utf8'),
  };
};

export const createInMemoryCsvFileFromBase64 = (
  name: string,
  base64: string,
): InMemoryCsvFile => ({
  name,
  mimeType: 'text/csv',
  buffer: Buffer.from(base64, 'base64'),
});

export const sha256 = (value: Buffer | string): string => (
  createHash('sha256').update(value).digest('hex')
);

export type ApiUploadedPushRun = {
  runId: string;
  projectId: string;
  status: string;
  sourceSha256: string;
  evaluationStarted: boolean;
  totalRows: number;
  processedRows: number;
};

/**
 * Uploads an in-memory CSV through the public v1 raw-body API. No filesystem,
 * browser file chooser or local-state injection participates in this helper.
 */
export const uploadPushCsvViaV1Api = async (
  page: Page,
  projectId: string,
  fixture: InMemoryCsvFile,
): Promise<ApiUploadedPushRun> => {
  const endpoint = `/api/v1/projects/${projectId}/push-evaluations`;
  const fixtureBase64 = fixture.buffer.toString('base64');
  const response = await page.evaluate(async ({
    path,
    filename,
    base64,
  }) => {
    const binary = atob(base64);
    const bytes = Uint8Array.from(binary, character => character.charCodeAt(0));
    const result = await fetch(path, {
      method: 'POST',
      body: bytes,
      credentials: 'same-origin',
      headers: {
        Accept: 'application/json',
        'Content-Type': 'text/csv; charset=utf-8',
        'X-Push-Filename': filename,
      },
    });
    return { status: result.status, body: await result.text() };
  }, {
    path: endpoint,
    filename: fixture.name,
    base64: fixtureBase64,
  });
  if (response.status !== 201) {
    throw new Error(
      `v1 CSV API upload failed: ${response.status} ${response.body}`,
    );
  }
  const result = JSON.parse(response.body) as ApiUploadedPushRun;
  if (result.projectId !== projectId
      || result.status !== 'UPLOADED'
      || result.evaluationStarted
      || !/^[0-9a-f-]{36}$/i.test(result.runId)) {
    throw new Error(`v1 CSV API returned an invalid draft: ${JSON.stringify(result)}`);
  }
  return result;
};
