import { afterEach, describe, expect, it, vi } from 'vitest';
import type {
  PushEvaluatorQualityComparisonAcceptedV1,
  PushEvaluatorQualityComparisonLifecycleAcceptedV1,
  PushEvaluatorQualityPreflightRequestV1,
} from './pushEvaluatorQualityApiContract.generated';
import {
  PUSH_EVALUATOR_QUALITY_FIXTURE_COMPARISON_ID,
  PUSH_EVALUATOR_QUALITY_FIXTURE_EVALUATOR_CODE,
  PUSH_EVALUATOR_QUALITY_FIXTURE_BATCH_ID,
  PUSH_EVALUATOR_QUALITY_FIXTURE_PROJECT_ID,
} from './pushEvaluatorQualityContractFixtures';
import { ContractFixtureClient } from './pushEvaluatorQualityFixtureClient';
import { HttpPushEvaluatorQualityClient } from './pushEvaluatorQualityHttpClient';
import type { PushEvaluatorQualityClient } from './pushEvaluatorQualityClient';

const query = {
  projectId: PUSH_EVALUATOR_QUALITY_FIXTURE_PROJECT_ID,
  evaluatorCode: PUSH_EVALUATOR_QUALITY_FIXTURE_EVALUATOR_CODE,
  comparisonId: PUSH_EVALUATOR_QUALITY_FIXTURE_COMPARISON_ID,
};

const preflightRequest: PushEvaluatorQualityPreflightRequestV1 = {
  type: 'PAIR',
  purpose: 'APPROVAL',
  baselineMode: 'PREVIOUS_APPROVED',
  candidateVersionId: '22222222-2222-4222-8222-222222222202',
  policyVersionId: '66666666-6666-4666-8666-666666666601',
  goldenRevisionId: '44444444-4444-4444-8444-444444444401',
  productionRevisionId: '44444444-4444-4444-8444-444444444402',
};

const expectCoreReadContract = async (client: PushEvaluatorQualityClient) => {
  const matrix = await client.getMatrix({
    projectId: query.projectId,
    limit: 10,
  });
  expect(matrix).toEqual(expect.objectContaining({
    snapshotToken: expect.any(String),
    readModelVersion: expect.any(Number),
    columns: expect.any(Array),
    rows: expect.any(Array),
    hasMore: expect.any(Boolean),
  }));
  expect(matrix.rows[0]).toEqual(expect.objectContaining({
    evaluatorCode: expect.any(String),
    cells: expect.any(Array),
  }));

  const evaluator = await client.getEvaluatorQuality(query);
  expect(evaluator.operationalTimeline.length).toBeGreaterThan(0);
  expect(evaluator.truthTimeline.length).toBeGreaterThan(0);
  for (const point of [
    ...evaluator.operationalTimeline,
    ...evaluator.truthTimeline,
  ]) {
    expect(point).toEqual(expect.objectContaining({
      comparable: expect.any(Boolean),
      comparabilitySegmentId: expect.any(String),
    }));
  }

  const comparisonPage = await client.listComparisons({
    projectId: query.projectId,
    evaluatorCode: query.evaluatorCode,
    limit: 10,
  });
  expect(comparisonPage).toEqual(expect.objectContaining({
    items: expect.any(Array),
    hasMore: expect.any(Boolean),
    totalItems: expect.any(Number),
    readModelVersion: expect.any(Number),
  }));

  const comparison = await client.getComparison(query);
  expect(comparison.summary.comparisonId).toBe(query.comparisonId);
  expect(comparison.readModelVersion).toEqual(expect.any(Number));

  const evidence = await client.listComparisonItems({
    ...query,
    limit: 5,
  });
  expect(evidence).toEqual(expect.objectContaining({
    items: expect.any(Array),
    hasMore: expect.any(Boolean),
    totalItems: expect.any(Number),
  }));
  expect(evidence.items[0]).toEqual(expect.objectContaining({
    sourceRunId: expect.any(String),
    sourceRowId: expect.any(String),
    rowEvaluationId: expect.any(String),
    sourceRunHref: expect.any(String),
    evidenceHref: expect.any(String),
  }));
};

const expectCreateContract = async (
  client: PushEvaluatorQualityClient,
  idempotencyKey: string,
): Promise<PushEvaluatorQualityComparisonAcceptedV1> => {
  const preflight = await client.preflightComparison(query, preflightRequest);
  expect(preflight).toEqual(expect.objectContaining({
    preflightId: expect.any(String),
    eligible: expect.any(Boolean),
    type: preflightRequest.type,
    purpose: preflightRequest.purpose,
  }));
  const accepted = await client.createComparison(
    query,
    { preflightId: preflight.preflightId },
    { idempotencyKey },
  );
  expect(accepted).toEqual(expect.objectContaining({
    comparisonId: expect.any(String),
    status: expect.any(String),
    location: expect.any(String),
    readModelVersion: expect.any(Number),
  }));
  return accepted;
};

const expectLifecycleReceipt = (
  value: PushEvaluatorQualityComparisonLifecycleAcceptedV1,
) => {
  expect(value).toEqual(expect.objectContaining({
    comparisonId: expect.any(String),
    status: expect.any(String),
    readModelVersion: expect.any(Number),
    completedSlotsReused: expect.any(Number),
    slotsChanged: expect.any(Number),
    idempotentReplay: expect.any(Boolean),
  }));
};

afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe('PushEvaluatorQualityClient lifecycle conformance', () => {
  it('keeps core reads identical across fixture and HTTP adapters', async () => {
    const payloadClient = new ContractFixtureClient('normal-pair');
    const payloads = {
      matrix: await payloadClient.getMatrix({
        projectId: query.projectId,
        limit: 10,
      }),
      evaluator: await payloadClient.getEvaluatorQuality(query),
      comparisons: await payloadClient.listComparisons({
        projectId: query.projectId,
        evaluatorCode: query.evaluatorCode,
        limit: 10,
      }),
      comparison: await payloadClient.getComparison(query),
      evidence: await payloadClient.listComparisonItems({ ...query, limit: 5 }),
    };
    const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
      const url = new URL(String(input), 'http://fixture.local');
      let payload: unknown;
      if (url.pathname.endsWith('/items')) payload = payloads.evidence;
      else if (url.pathname.includes(`/quality-comparisons/${query.comparisonId}`)) {
        payload = payloads.comparison;
      } else if (url.pathname.endsWith('/quality-comparisons')) {
        payload = payloads.comparisons;
      } else if (url.pathname.endsWith('/quality')) payload = payloads.evaluator;
      else if (url.pathname.endsWith('/matrix')) payload = payloads.matrix;
      else return new Response(null, { status: 404 });
      return new Response(JSON.stringify(payload), {
        status: 200,
        headers: { 'Content-Type': 'application/json' },
      });
    });
    vi.stubGlobal('fetch', fetchMock);

    await expectCoreReadContract(new ContractFixtureClient('normal-pair'));
    await expectCoreReadContract(new HttpPushEvaluatorQualityClient());
    expect(fetchMock).toHaveBeenCalledTimes(5);
  });

  it('keeps preflight/create receipts identical across fixture and HTTP adapters', async () => {
    const payloadClient = new ContractFixtureClient('normal-pair');
    const preflight = await payloadClient.preflightComparison(query, preflightRequest);
    const accepted = await payloadClient.createComparison(
      query,
      { preflightId: preflight.preflightId },
      { idempotencyKey: 'payload-create-conformance-01' },
    );
    const fetchMock = vi.fn(async (input: RequestInfo | URL, _init?: RequestInit) => {
      const url = new URL(String(input), 'http://fixture.local');
      const payload = url.pathname.endsWith('/preflight') ? preflight : accepted;
      return new Response(JSON.stringify(payload), {
        status: url.pathname.endsWith('/preflight') ? 200 : 202,
        headers: { 'Content-Type': 'application/json' },
      });
    });
    vi.stubGlobal('fetch', fetchMock);

    await expectCreateContract(
      new ContractFixtureClient('normal-pair'),
      'fixture-shared-create-conformance-01',
    );
    await expectCreateContract(
      new HttpPushEvaluatorQualityClient(),
      'http-shared-create-conformance-01',
    );
    expect(fetchMock).toHaveBeenCalledTimes(2);
    const createCall = fetchMock.mock.calls.find(([, init]) => (
      init?.method === 'POST'
      && !String(init.body).includes('baselineMode')
    ));
    expect(createCall).toBeDefined();
    expect(new Headers(createCall?.[1]?.headers).get('Idempotency-Key'))
      .toBe('http-shared-create-conformance-01');
  });

  it('keeps fixture cancel/retry receipts contract-compatible and in memory', async () => {
    const active = new ContractFixtureClient('normal-pair');
    const preflight = await active.preflightComparison(query, preflightRequest);
    await active.createComparison(
      query,
      { preflightId: preflight.preflightId },
      { idempotencyKey: 'fixture-create-conformance-01' },
    );
    const cancelled = await active.cancelComparison(
      query,
      { idempotencyKey: 'fixture-cancel-conformance-01' },
    );
    expectLifecycleReceipt(cancelled);
    expect(cancelled.status).toBe('CANCELLED');

    const failed = new ContractFixtureClient('failed-retry');
    const retried = await failed.retryComparison(
      query,
      { idempotencyKey: 'fixture-retry-conformance-01' },
    );
    expectLifecycleReceipt(retried);
    expect(retried).toMatchObject({
      status: 'VALIDATING',
      completedSlotsReused: 3,
      slotsChanged: 1,
    });
  });

  it('uses the same receipts and command headers over HTTP', async () => {
    const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
      const path = String(input);
      const retry = path.endsWith('/retry');
      return new Response(JSON.stringify({
        comparisonId: query.comparisonId,
        status: retry ? 'VALIDATING' : 'CANCELLED',
        readModelVersion: 18,
        completedSlotsReused: retry ? 3 : 0,
        slotsChanged: retry ? 1 : 4,
        idempotentReplay: false,
      }), {
        status: 202,
        headers: { 'Content-Type': 'application/json' },
      });
    });
    vi.stubGlobal('fetch', fetchMock);
    const client = new HttpPushEvaluatorQualityClient();
    const context = {
      idempotencyKey: 'http-lifecycle-conformance-01',
      correlationId: '99999999-9999-4999-8999-999999999999',
    };

    expectLifecycleReceipt(await client.cancelComparison(query, context));
    expectLifecycleReceipt(await client.retryComparison(query, context));
    expect(fetchMock).toHaveBeenCalledTimes(2);
    for (const [, init] of fetchMock.mock.calls) {
      const headers = new Headers(init?.headers);
      expect(headers.get('Idempotency-Key')).toBe(context.idempotencyKey);
      expect(headers.get('X-Correlation-Id')).toBe(context.correlationId);
    }
  });

  it('uses the assignment revision and fenced lease in fixture and HTTP clients', async () => {
    const fixture = new ContractFixtureClient('normal-pair');
    const assignment = await fixture.getMyAnnotationAssignment(
      query.projectId,
      PUSH_EVALUATOR_QUALITY_FIXTURE_BATCH_ID,
      'REVIEWER',
    );
    const assignmentContext = {
      idempotencyKey: 'annotation-conformance-01',
      correlationId: '88888888-8888-4888-8888-888888888888',
      ifMatch: String(assignment.assignmentRevision),
      leaseToken: assignment.leaseToken,
    };
    await fixture.submitAnnotationVote(
      query.projectId,
      assignment.units[0].annotationUnitId,
      { label: 'PASS', rationale: 'Observable fixture fact.' },
      assignmentContext,
    );
    expect((await fixture.getMyAnnotationAssignment(
      query.projectId,
      PUSH_EVALUATOR_QUALITY_FIXTURE_BATCH_ID,
      'REVIEWER',
    )).assignmentRevision).toBe(assignment.assignmentRevision + 1);

    const adjudicatorAssignment = await new ContractFixtureClient('adjudicator')
      .getMyAnnotationAssignment(
        query.projectId,
        PUSH_EVALUATOR_QUALITY_FIXTURE_BATCH_ID,
        'ADJUDICATOR',
      );

    const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
      const path = String(input);
      if (path.includes('/assignments/me')) {
        return new Response(JSON.stringify(adjudicatorAssignment), {
          status: 200,
          headers: { 'Content-Type': 'application/json' },
        });
      }
      return new Response(null, { status: 201 });
    });
    vi.stubGlobal('fetch', fetchMock);
    const http = new HttpPushEvaluatorQualityClient();
    const httpAssignment = await http.getMyAnnotationAssignment(
      query.projectId,
      PUSH_EVALUATOR_QUALITY_FIXTURE_BATCH_ID,
      'ADJUDICATOR',
    );
    expect(httpAssignment.blind).toBe(false);
    expect(httpAssignment.units[0].primaryVotes.map(vote => vote.role))
      .toEqual(['REVIEWER_A', 'REVIEWER_B']);
    await http.submitAnnotationAdjudication(
      query.projectId,
      httpAssignment.units[0].annotationUnitId,
      { label: 'FAIL', rationale: 'Two primary votes disagree.' },
      assignmentContext,
    );

    expect(String(fetchMock.mock.calls[0][0]))
      .toContain('mode=ADJUDICATOR');
    const headers = new Headers(fetchMock.mock.calls[1][1]?.headers);
    expect(headers.get('Idempotency-Key')).toBe(assignmentContext.idempotencyKey);
    expect(headers.get('If-Match')).toBe(assignmentContext.ifMatch);
    expect(headers.get('X-Assignment-Lease')).toBe(assignmentContext.leaseToken);
    expect(headers.get('X-Correlation-Id')).toBe(assignmentContext.correlationId);
  });
});
