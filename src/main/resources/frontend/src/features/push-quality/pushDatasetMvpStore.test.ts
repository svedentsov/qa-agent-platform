import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  createPushDatasetRevision,
  createPushDatasetItemMvp,
  deletePushDatasetMvp,
  getPushDatasetMvp,
  launchPushDatasetTestRun,
  listPushDatasetsMvp,
  pushDatasetRunPollInterval,
  updatePushDatasetMvp,
  type PushDatasetTestRun,
} from './pushDatasetMvpStore';

const json = (value: unknown, status = 200): Response => new Response(
  JSON.stringify(value),
  { status, headers: { 'Content-Type': 'application/json' } },
);

afterEach(() => {
  vi.unstubAllGlobals();
});

describe('push dataset API', () => {
  it('polls only while at least one test run is active', () => {
    const run = (status: PushDatasetTestRun['status']): PushDatasetTestRun => ({
      status,
    } as PushDatasetTestRun);

    expect(pushDatasetRunPollInterval(undefined)).toBe(false);
    expect(pushDatasetRunPollInterval([run('COMPLETED'), run('FAILED')]))
      .toBe(false);
    expect(pushDatasetRunPollInterval([run('COMPLETED'), run('PREPARING')]))
      .toBe(2_000);
    expect(pushDatasetRunPollInterval([run('RUNNING')])).toBe(2_000);
  });

  it('loads project dataset summaries with one request', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(json([{
      id: 'dataset-1',
      projectId: 'project-1',
      name: 'Held-out',
      description: '',
      purpose: 'HELD_OUT',
      status: 'ACTIVE',
      revision: 2,
      itemCount: 1,
      labeledItemCount: 1,
      updatedAt: '2026-08-16T09:00:00Z',
    }, {
      id: 'dataset-2',
      projectId: 'project-1',
      name: 'Regression',
      description: '',
      purpose: 'REGRESSION',
      status: 'ACTIVE',
      revision: 1,
      itemCount: 30,
      labeledItemCount: 28,
      updatedAt: '2026-08-15T09:00:00Z',
    }]));
    vi.stubGlobal('fetch', fetchMock);

    const datasets = await listPushDatasetsMvp('project-1');

    expect(datasets).toHaveLength(2);
    expect(datasets[1]).toEqual(expect.objectContaining({
      itemCount: 30,
      labeledItemCount: 28,
      readyRevision: null,
    }));
    expect(fetchMock).toHaveBeenCalledOnce();
    expect(fetchMock).toHaveBeenCalledWith(
      '/api/v1/projects/project-1/push-quality/datasets',
      expect.objectContaining({ credentials: 'same-origin' }),
    );
  });

  it('keeps labeled counts correct during a rolling backend update', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(json([{
        id: 'dataset-legacy',
        projectId: 'project-1',
        name: 'Legacy response',
        description: '',
        purpose: 'REGRESSION',
        status: 'ACTIVE',
        revision: 1,
        itemCount: 2,
        updatedAt: '2026-08-16T09:00:00Z',
      }]))
      .mockResolvedValueOnce(json([{
        id: 'item-1',
        datasetId: 'dataset-legacy',
        input: {
          title: 'Labeled', body: 'Body', locale: 'ru-RU',
          platform: 'ANDROID', campaignType: 'PROMO',
        },
        oracle: null,
        oracleVisible: false,
        labelStatus: 'REVIEWED',
        revision: 1,
        updatedAt: '2026-08-16T09:00:00Z',
      }, {
        id: 'item-2',
        datasetId: 'dataset-legacy',
        input: {
          title: 'Unlabeled', body: 'Body', locale: 'ru-RU',
          platform: 'IOS', campaignType: 'SERVICE',
        },
        oracle: null,
        oracleVisible: false,
        labelStatus: 'UNLABELED',
        revision: 1,
        updatedAt: '2026-08-16T09:00:00Z',
      }]));
    vi.stubGlobal('fetch', fetchMock);

    const datasets = await listPushDatasetsMvp('project-1');

    expect(datasets[0].labeledItemCount).toBe(1);
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });

  it('loads one dataset detail and keeps held-out oracle redacted', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(json({
        id: 'dataset-1',
        projectId: 'project-1',
        name: 'Held-out',
        description: '',
        purpose: 'HELD_OUT',
        status: 'ACTIVE',
        revision: 2,
        itemCount: 1,
        labeledItemCount: 1,
        updatedAt: '2026-08-16T09:00:00Z',
      }))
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

    const dataset = await getPushDatasetMvp('project-1', 'dataset-1');

    expect(dataset?.items[0].oracleVisible).toBe(false);
    expect(dataset?.items[0].evaluatorExpectations).toEqual([]);
    expect(fetchMock).toHaveBeenNthCalledWith(
      1,
      '/api/v1/projects/project-1/push-quality/datasets/dataset-1',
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
        id: 'customer-42',
        insightTitle: 'Интерес к кофе',
        insightDescription: 'Покупал кофе дважды за месяц',
        subjectGroupKey: 'coffee-cohort',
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
      userId: 'customer-42',
      insightTitle: 'Интерес к кофе',
      insightDescription: 'Покупал кофе дважды за месяц',
      subjectGroupKey: 'coffee-cohort',
      expectedVerdict: 'WARN',
    });

    const [, init] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(init.method).toBe('POST');
    expect(JSON.parse(String(init.body))).toEqual(expect.objectContaining({
      labelStatus: 'LABELED',
      oracle: expect.objectContaining({ overallVerdict: 'WARN' }),
      input: expect.objectContaining({
        id: 'customer-42',
        insightTitle: 'Интерес к кофе',
        insightDescription: 'Покупал кофе дважды за месяц',
        subjectGroupKey: 'coffee-cohort',
      }),
    }));
    expect(created.userId).toBe('customer-42');
    expect(created.evaluatorExpectations).toEqual([{
      code: 'TOV_AGE_RATING',
      decision: 'BLOCK',
      minimumScore: 0.7,
      maximumScore: 1,
      findingCodes: ['AGE_RESTRICTED'],
    }]);
  });

  it('updates and deletes a dataset with optimistic revision headers', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(json({
        id: 'dataset-1',
        projectId: 'project-1',
        name: 'Updated regression',
        description: 'Updated description',
        purpose: 'REGRESSION',
        status: 'ACTIVE',
        revision: 3,
        itemCount: 4,
        labeledItemCount: 3,
        updatedAt: '2026-08-16T10:00:00Z',
      }))
      .mockResolvedValueOnce(new Response(null, { status: 204 }));
    vi.stubGlobal('fetch', fetchMock);

    const updated = await updatePushDatasetMvp(
      'project-1',
      'dataset-1',
      2,
      { name: 'Updated regression', description: 'Updated description' },
    );
    await deletePushDatasetMvp('project-1', 'dataset-1', updated.revision);

    expect(updated).toEqual(expect.objectContaining({
      name: 'Updated regression',
      revision: 3,
      labeledItemCount: 3,
    }));
    const [updateUrl, updateInit] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(updateUrl).toBe('/api/v1/projects/project-1/push-quality/datasets/dataset-1');
    expect(updateInit).toEqual(expect.objectContaining({
      method: 'PATCH',
      headers: expect.objectContaining({ 'If-Match': '"push-dataset-2"' }),
    }));
    expect(JSON.parse(String(updateInit.body))).toEqual({
      name: 'Updated regression',
      description: 'Updated description',
    });
    const [deleteUrl, deleteInit] = fetchMock.mock.calls[1] as [string, RequestInit];
    expect(deleteUrl).toBe(updateUrl);
    expect(deleteInit).toEqual(expect.objectContaining({
      method: 'DELETE',
      headers: expect.objectContaining({ 'If-Match': '"push-dataset-3"' }),
    }));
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
