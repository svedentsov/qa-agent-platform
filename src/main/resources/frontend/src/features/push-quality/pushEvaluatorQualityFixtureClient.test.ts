import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  PUSH_EVALUATOR_QUALITY_FIXTURE_COMPARISON_ID,
  PUSH_EVALUATOR_QUALITY_FIXTURE_EVALUATOR_CODE,
  PUSH_EVALUATOR_QUALITY_FIXTURE_PROJECT_ID,
} from './pushEvaluatorQualityContractFixtures';
import {
  ContractFixtureClient,
  PushEvaluatorQualityFixtureError,
} from './pushEvaluatorQualityFixtureClient';

const evaluatorQuery = {
  projectId: PUSH_EVALUATOR_QUALITY_FIXTURE_PROJECT_ID,
  evaluatorCode: PUSH_EVALUATOR_QUALITY_FIXTURE_EVALUATOR_CODE,
};
const comparisonQuery = {
  ...evaluatorQuery,
  comparisonId: PUSH_EVALUATOR_QUALITY_FIXTURE_COMPARISON_ID,
};

afterEach(() => {
  vi.unstubAllGlobals();
});

describe('ContractFixtureClient', () => {
  it('covers the main recommendation states with deterministic contract data', async () => {
    const normal = await new ContractFixtureClient('normal-pair')
      .getComparison(comparisonQuery);
    const regression = await new ContractFixtureClient('regression')
      .getComparison(comparisonQuery);
    const blocked = await new ContractFixtureClient('technical-blocked')
      .getComparison(comparisonQuery);
    const initial = await new ContractFixtureClient('initial-baseline')
      .getComparison(comparisonQuery);

    expect(normal.summary.recommendation).toBe('NO_MATERIAL_CHANGE');
    expect(regression.summary.recommendation).toBe('REGRESSION_LIKELY');
    expect(blocked.summary.recommendation).toBe('TECHNICAL_BLOCKED');
    expect(blocked.evidence.flatMap(item => item.technicalGates))
      .toContainEqual(expect.objectContaining({ status: 'BLOCK' }));
    expect(initial.summary.type).toBe('INITIAL_BASELINE');
    expect(initial.summary.baseline).toBeNull();
    expect(initial.evidence.every(item => item.baselineMetrics.length === 0))
      .toBe(true);
  });

  it('keeps all fixture actions in memory and never calls fetch', async () => {
    const fetchSpy = vi.fn();
    vi.stubGlobal('fetch', fetchSpy);
    const client = new ContractFixtureClient('normal-pair');
    const detail = await client.getEvaluatorQuality(evaluatorQuery);
    const truth = detail.timeline.find(point => point.pointKind === 'TRUTH_BASED_QUALITY');
    if (!truth || truth.pointKind !== 'TRUTH_BASED_QUALITY') {
      throw new Error('Fixture truth point missing');
    }
    const golden = truth.sourceRevisions.find(item => item.source === 'GOLDEN')!;
    const production = truth.sourceRevisions.find(item => item.source === 'PRODUCTION')!;
    const preflight = await client.preflightComparison(evaluatorQuery, {
      type: 'PAIR',
      purpose: 'APPROVAL',
      baselineMode: 'PREVIOUS_APPROVED',
      baselineId: detail.approvedVersion!.versionId,
      candidateVersionId: detail.currentVersion.versionId,
      policyVersionId: detail.policyOptions[0].policyVersionId,
      goldenRevisionId: golden.revisionId,
      productionRevisionId: production.revisionId,
    });
    const accepted = await client.createComparison(
      evaluatorQuery,
      { preflightId: preflight.preflightId },
      { idempotencyKey: 'fixture-create-0000000001' },
    );
    expect(accepted.status).toBe('RUN_SLOTS_RESERVED');

    const freshClient = new ContractFixtureClient('normal-pair');
    const comparison = await freshClient.getComparison(comparisonQuery);
    await freshClient.submitDecision(comparisonQuery, {
      verdict: 'APPROVE',
      rationale: 'Fixture evidence is sufficient.',
      recommendationSnapshot: comparison.summary.recommendation,
      contentHash: comparison.summary.contentHash,
    }, {
      idempotencyKey: 'fixture-decision-00000001',
      ifMatch: comparison.summary.contentHash,
    });
    expect((await freshClient.getComparison(comparisonQuery)).summary)
      .toMatchObject({ projectionPending: true });

    const assignment = await freshClient.getMyAnnotationAssignment(
      evaluatorQuery.projectId,
      'batch-1',
    );
    await freshClient.submitAnnotationVote(
      evaluatorQuery.projectId,
       assignment.units[0].annotationUnitId,
       { label: 'PASS', rationale: 'Fixture fact.' },
       {
         idempotencyKey: 'fixture-vote-000000000001',
         ifMatch: String(assignment.assignmentRevision),
         leaseToken: assignment.leaseToken,
       },
    );
    expect((await freshClient.getMyAnnotationAssignment(
      evaluatorQuery.projectId,
      'batch-1',
    )).units[0].state).toBe('VOTED');
    expect(fetchSpy).not.toHaveBeenCalled();
  });

  it('returns safe permission and partial-evidence failures', async () => {
    await expect(new ContractFixtureClient('permission-denied')
      .getEvaluatorQuality(evaluatorQuery))
      .rejects.toMatchObject<Partial<PushEvaluatorQualityFixtureError>>({
        status: 403,
        code: 'PUSH_QUALITY_EVALUATOR_QUALITY_READ_REQUIRED',
      });
    await expect(new ContractFixtureClient('safe-not-found')
      .getComparison(comparisonQuery))
      .rejects.toMatchObject<Partial<PushEvaluatorQualityFixtureError>>({
        status: 404,
      });
    const partial = new ContractFixtureClient('partial-error');
    await expect(partial.getComparison(comparisonQuery)).resolves.toBeDefined();
    await expect(partial.listComparisonItems(comparisonQuery))
      .rejects.toMatchObject<Partial<PushEvaluatorQualityFixtureError>>({
        status: 503,
        code: 'EVIDENCE_PROJECTION_UNAVAILABLE',
      });
  });
});
