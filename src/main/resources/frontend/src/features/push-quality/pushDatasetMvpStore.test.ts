import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  createPushDatasetRevision,
  createPushDatasetItemMvp,
  launchPushDatasetTestRun,
  listPushDatasetsMvp,
} from './pushDatasetMvpStore';

const json = (value: unknown, status = 200): Response => new Response(
  JSON.stringify(value),
  { status, headers: { 'Content-Type': 'application/json' } },
);

afterEach(() => {
  vi.unstubAllGlobals();
});

describe('push dataset API', () => {
  it('loads project datasets and keeps held-out oracle redacted', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(json([{
        id: 'dataset-1',
        projectId: 'project-1',
        name: 'Held-out',
        description: '',
        purpose: 'HELD_OUT',
        status: 'ACTIVE',
        revision: 2,
        itemCount: 1,
        updatedAt: '2026-08-16T09:00:00Z',
      }]))
      .mockResolvedValueOnce(json([{
        id: 'item-1',
        datasetId: 'dataset-1',
        input: {
          title: 'Title', body: 'Body', locale: 'ru-RU',
          platform: 'IOS', campaignType: 'SERVICE',
        },
        oracle: null,
        oracleVisible: false,
        labelStatus: 'REVIEWED',
        revision: 1,
        updatedAt: '2026-08-16T09:00:00Z',
      }]));
    vi.stubGlobal('fetch', fetchMock);

    const datasets = await listPushDatasetsMvp('project-1');

    expect(datasets[0].items[0].oracleVisible).toBe(false);
    expect(datasets[0].items[0].evaluatorExpectations).toEqual([]);
    expect(fetchMock).toHaveBeenNthCalledWith(
      1,
      '/api/v1/projects/project-1/push-quality/datasets',
      expect.objectContaining({ credentials: 'same-origin' }),
    );
    expect(fetchMock).toHaveBeenNthCalledWith(
      2,
      '/api/v1/projects/project-1/push-quality/datasets/dataset-1/items',
      expect.any(Object),
    );
  });

  it('creates a labeled item through the backend contract', async () => {
    const fetchMock = vi.fn().mockResolvedValue(json({
      id: 'item-1',
      datasetId: 'dataset-1',
      input: {
        title: 'Title', body: 'Body', locale: 'ru-RU',
        platform: 'ANDROID', campaignType: 'PROMO',
      },
      oracle: {
        overallVerdict: 'WARN',
        evaluatorExpectations: {
          TOV_AGE_RATING: {
            decision: 'BLOCK',
            minimumScore: 0.7,
            maximumScore: 1,
            findingCodes: ['AGE_RESTRICTED'],
          },
        },
      },
      oracleVisible: true,
      labelStatus: 'LABELED',
      revision: 1,
      updatedAt: '2026-08-16T09:00:00Z',
    }));
    vi.stubGlobal('fetch', fetchMock);

    const created = await createPushDatasetItemMvp('project-1', 'dataset-1', {
      title: 'Title',
      description: 'Body',
      locale: 'ru-RU',
      platform: 'ANDROID',
      campaignType: 'PROMO',
      expectedVerdict: 'WARN',
    });

    const [, init] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(init.method).toBe('POST');
    expect(JSON.parse(String(init.body))).toEqual(expect.objectContaining({
      labelStatus: 'LABELED',
      oracle: expect.objectContaining({ overallVerdict: 'WARN' }),
    }));
    expect(created.evaluatorExpectations).toEqual([{
      code: 'TOV_AGE_RATING',
      decision: 'BLOCK',
      minimumScore: 0.7,
      maximumScore: 1,
      findingCodes: ['AGE_RESTRICTED'],
    }]);
  });

  it('freezes the dataset revision and launches an exact reproducible run', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(json({ id: 'revision-1' }, 201))
      .mockResolvedValueOnce(json({ id: 'run-1', status: 'PREPARING' }, 202));
    vi.stubGlobal('fetch', fetchMock);

    await createPushDatasetRevision('project-1', 'dataset-1', 7);
    await launchPushDatasetTestRun('project-1', 'dataset-1', {
      datasetRevisionId: 'revision-1',
      profilePublicationId: 'publication-1',
      evaluatorVersions: [{
        evaluatorCode: 'READABILITY',
        evaluatorVersionId: 'version-4',
      }],
    });

    const [, revisionInit] = fetchMock.mock.calls[0] as [string, RequestInit];
    const [, runInit] = fetchMock.mock.calls[1] as [string, RequestInit];
    expect(revisionInit.headers).toEqual(expect.objectContaining({
      'If-Match': '"push-dataset-7"',
    }));
    expect(runInit.headers).toEqual(expect.objectContaining({
      'Idempotency-Key': expect.stringContaining('push-dataset-run-'),
    }));
    expect(JSON.parse(String(runInit.body))).toEqual({
      datasetRevisionId: 'revision-1',
      profilePublicationId: 'publication-1',
      evaluatorVersions: [{
        evaluatorCode: 'READABILITY', evaluatorVersionId: 'version-4',
      }],
    });
  });
});
