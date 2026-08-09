import type { Page } from '@playwright/test';
import { readFileSync } from 'node:fs';
import { basename } from 'node:path';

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
 * Uploads a committed CSV through the public v1 multipart API. No browser file
 * input, chooser event or local-state injection participates in this helper.
 */
export const uploadPushCsvViaV1Api = async (
  page: Page,
  projectId: string,
  fixturePath: string,
): Promise<ApiUploadedPushRun> => {
  const endpoint = `/api/v1/projects/${projectId}/push-evaluations`;
  const fixtureBase64 = readFileSync(fixturePath).toString('base64');
  const response = await page.evaluate(async ({
    path,
    filename,
    base64,
  }) => {
    const binary = atob(base64);
    const bytes = Uint8Array.from(binary, character => character.charCodeAt(0));
    const multipart = new FormData();
    multipart.append('file', new File([bytes], filename, {
      type: 'text/csv; charset=utf-8',
    }));
    const result = await fetch(path, {
      method: 'POST',
      body: multipart,
      credentials: 'same-origin',
      headers: { Accept: 'application/json' },
    });
    return { status: result.status, body: await result.text() };
  }, {
    path: endpoint,
    filename: basename(fixturePath),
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
