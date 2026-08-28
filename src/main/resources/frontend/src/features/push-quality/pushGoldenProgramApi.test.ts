import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../../api';
import {
  approvePushGoldenRiskDecisions,
  assessPushGoldenReadiness,
  assignPushGoldenParticipants,
  attestPushGoldenCorpus,
  createPushGoldenProgramDraft,
  decidePushGoldenReleaseCandidate,
  expandPushGoldenLabeling,
  freezePushGoldenCorpus,
  freezePushGoldenRegistry,
  getPushGoldenProgramPreflight,
  getPushGoldenQualityPolicyPlan,
  getPushGoldenReleaseStatus,
  importPushGoldenCorpus,
  listPushGoldenEligibleParticipants,
  listPushGoldenOverlapCandidates,
  materializePushGoldenReleaseCandidate,
  publishPushGoldenQualityPolicies,
  reviewPushGoldenOverlapCandidate,
  startPushGoldenLabeling,
} from './pushGoldenProgramApi';
import type {
  PushQualityGoldenPreflightV1,
  PushQualityGoldenPolicyPlanV1,
  PushQualityGoldenReleaseStatusV1,
} from './pushEvaluatorQualityApiContract.generated';

vi.mock('../../api', () => ({
  api: { get: vi.fn(), post: vi.fn() },
}));

const projectId = '75720000-0000-4000-8000-000000000001';
const publicationId = '75720000-0000-4000-8000-000000000002';
const programId = '75720000-0000-4000-8000-000000000003';

describe('Golden program read-only API', () => {
  afterEach(() => vi.clearAllMocks());

  it('uses the generated project route and exact profile publication', async () => {
    const preflight = { status: 'BLOCKED' } as PushQualityGoldenPreflightV1;
    vi.mocked(api.get).mockResolvedValue({ data: preflight });

    await expect(getPushGoldenProgramPreflight(projectId, publicationId))
      .resolves.toBe(preflight);

    expect(api.get).toHaveBeenCalledWith(
      `/projects/${projectId}/push-quality/golden-programs/preflight`,
      { params: { profilePublicationId: publicationId } },
    );
  });

  it('creates a draft for the exact published profile with one durable key', async () => {
    const draft = { id: programId };
    vi.mocked(api.post).mockResolvedValue({ data: draft });

    await expect(createPushGoldenProgramDraft(
      projectId,
      publicationId,
      'golden-program-create-key-0001',
    )).resolves.toBe(draft);

    expect(api.post).toHaveBeenCalledWith(
      `/projects/${projectId}/push-quality/golden-programs`,
      { profilePublicationId: publicationId },
      { headers: { 'Idempotency-Key': 'golden-program-create-key-0001' } },
    );
  });

  it('loads only server-authoritative eligible participants', async () => {
    const participants = [{
      membershipId: '75720000-0000-4000-8000-000000000011',
      userId: '75720000-0000-4000-8000-000000000012',
      username: 'reviewer-a',
      displayName: 'Reviewer A',
      canAnnotate: true,
      canAdjudicate: false,
      canApprove: false,
    }];
    vi.mocked(api.get).mockResolvedValue({ data: participants });

    await expect(listPushGoldenEligibleParticipants(projectId))
      .resolves.toBe(participants);

    expect(api.get).toHaveBeenCalledWith(
      `/projects/${projectId}/push-quality/golden-programs/eligible-participants`,
    );
  });

  it('sends participant and QA risk decisions against the exact aggregate revision', async () => {
    const assignments = {
      participants: [
        ['11', '21', 'REVIEWER_A'],
        ['12', '22', 'REVIEWER_B'],
        ['13', '23', 'ADJUDICATOR'],
        ['14', '24', 'QA_LEAD'],
      ].map(([membershipSuffix, userSuffix, role]) => ({
        membershipId: `75720000-0000-4000-8000-0000000000${membershipSuffix}`,
        userId: `75720000-0000-4000-8000-0000000000${userSuffix}`,
        role: role as 'REVIEWER_A' | 'REVIEWER_B' | 'ADJUDICATOR' | 'QA_LEAD',
        assignmentReason: `Подтверждена независимая роль ${role}`,
      })),
    };
    const riskDecisions = {
      decisions: [{
        evaluatorCode: 'TOV_TITLE_LENGTH',
        qaRiskMode: 'BALANCED' as const,
        rationale: 'QA-лид подтвердил системную рекомендацию.',
      }],
    };
    vi.mocked(api.post)
      .mockResolvedValueOnce({ data: { participantCount: 4 } })
      .mockResolvedValueOnce({ data: { riskDecisionCount: 56 } });

    await assignPushGoldenParticipants(
      projectId,
      programId,
      2,
      assignments,
      'golden-participants-key-0001',
    );
    await approvePushGoldenRiskDecisions(
      projectId,
      programId,
      3,
      riskDecisions,
      'golden-risk-key-0001',
    );

    expect(api.post).toHaveBeenNthCalledWith(
      1,
      `/projects/${projectId}/push-quality/golden-programs/${programId}/participants`,
      assignments,
      { headers: {
        'If-Match': '"2"',
        'Idempotency-Key': 'golden-participants-key-0001',
      } },
    );
    expect(api.post).toHaveBeenNthCalledWith(
      2,
      `/projects/${projectId}/push-quality/golden-programs/${programId}/risk-decisions`,
      riskDecisions,
      { headers: {
        'If-Match': '"3"',
        'Idempotency-Key': 'golden-risk-key-0001',
      } },
    );
  });

  it('keeps every protected workflow transition revision-bound and idempotent', async () => {
    vi.mocked(api.post).mockResolvedValue({ data: {} });
    const attestation = {
      targetStatus: 'CLEAN' as const,
      rationale: 'Новый корпус не использовался при разработке проверок.',
      evidence: { register: 'golden-source-register-2026-09-01' },
    };

    await freezePushGoldenRegistry(projectId, programId, 4, 'registry-key-0001');
    await attestPushGoldenCorpus(projectId, programId, 5, attestation, 'attest-key-0001');
    await freezePushGoldenCorpus(projectId, programId, 6, 'corpus-key-0001');
    await startPushGoldenLabeling(projectId, programId, 7, 'labeling-key-0001');
    await assessPushGoldenReadiness(projectId, programId, 8, 'readiness-key-0001');
    await expandPushGoldenLabeling(projectId, programId, 9, 'expand-key-0001');

    const expected = [
      ['registry/freeze', 4, undefined, 'registry-key-0001'],
      ['corpus-attestations', 5, attestation, 'attest-key-0001'],
      ['corpus/freeze', 6, undefined, 'corpus-key-0001'],
      ['labeling/start', 7, undefined, 'labeling-key-0001'],
      ['readiness/assess', 8, undefined, 'readiness-key-0001'],
      ['labeling/expand', 9, undefined, 'expand-key-0001'],
    ] as const;
    expected.forEach(([suffix, revision, body, key], index) => {
      expect(api.post).toHaveBeenNthCalledWith(
        index + 1,
        `/projects/${projectId}/push-quality/golden-programs/${programId}/${suffix}`,
        body,
        { headers: {
          'If-Match': `"${revision}"`,
          'Idempotency-Key': key,
        } },
      );
    });
  });

  it('reads the exact all-LLM policy recommendation set', async () => {
    const plan = {
      status: 'READY_TO_PUBLISH',
      policySetHash: 'a'.repeat(64),
    } as PushQualityGoldenPolicyPlanV1;
    vi.mocked(api.get).mockResolvedValue({ data: plan });

    await expect(getPushGoldenQualityPolicyPlan(projectId, publicationId))
      .resolves.toBe(plan);

    expect(api.get).toHaveBeenCalledWith(
      `/projects/${projectId}/push-quality/golden-programs/quality-policies/plan`,
      { params: { profilePublicationId: publicationId } },
    );
  });

  it('publishes only an exact confirmed recommendation set', async () => {
    const result = { publishedNowCount: 56 };
    const policySetHash = 'b'.repeat(64);
    vi.mocked(api.post).mockResolvedValue({ data: result });

    await expect(publishPushGoldenQualityPolicies(
      projectId,
      publicationId,
      policySetHash,
      'golden-policy-publish-key-0001',
    )).resolves.toBe(result);

    expect(api.post).toHaveBeenCalledWith(
      `/projects/${projectId}/push-quality/golden-programs/quality-policies/publish`,
      {
        profilePublicationId: publicationId,
        confirmation: 'PUBLISH_RECOMMENDED_QUALITY_POLICIES',
      },
      { headers: {
        'If-Match': `"${policySetHash}"`,
        'Idempotency-Key': 'golden-policy-publish-key-0001',
      } },
    );
  });

  it('imports the exact CSV revision with source time and durable key', async () => {
    const receipt = { id: 'import-1' };
    const file = new File(['id,insight_title,insight_description,push_title,push_text\n'], 'new-corpus.csv', {
      type: 'text/csv',
    });
    vi.mocked(api.post).mockResolvedValue({ data: receipt });

    await expect(importPushGoldenCorpus(
      projectId,
      programId,
      4,
      file,
      '2026-09-01T02:00:00.000Z',
      'golden-corpus-import-key-0001',
    )).resolves.toBe(receipt);

    const [, body, config] = vi.mocked(api.post).mock.calls[0];
    expect(api.post).toHaveBeenCalledWith(
      `/projects/${projectId}/push-quality/golden-programs/${programId}/corpus-imports`,
      expect.any(FormData),
      { headers: {
        'If-Match': '"4"',
        'Idempotency-Key': 'golden-corpus-import-key-0001',
        'X-Golden-Source-Created-At': '2026-09-01T02:00:00.000Z',
      } },
    );
    expect((body as FormData).get('file')).toBeTruthy();
    expect(config).toBeTruthy();
  });

  it('reads only the pending hash-only overlap queue by default', async () => {
    const candidates = [{ id: 'candidate-1' }];
    vi.mocked(api.get).mockResolvedValue({ data: candidates });

    await expect(listPushGoldenOverlapCandidates(projectId, programId))
      .resolves.toBe(candidates);

    expect(api.get).toHaveBeenCalledWith(
      `/projects/${projectId}/push-quality/golden-programs/${programId}/overlap-candidates`,
      { params: { pendingOnly: true } },
    );
  });

  it('records an overlap decision against the exact candidate revision', async () => {
    const candidateId = '75720000-0000-4000-8000-000000000005';
    const receipt = { candidateId, decision: 'EXCLUDE_DUPLICATE' };
    vi.mocked(api.post).mockResolvedValue({ data: receipt });

    await expect(reviewPushGoldenOverlapCandidate(
      projectId,
      programId,
      candidateId,
      1,
      'EXCLUDE_DUPLICATE',
      'Это повтор ранее использованного сообщения.',
      'golden-overlap-review-key-0001',
    )).resolves.toBe(receipt);

    expect(api.post).toHaveBeenCalledWith(
      `/projects/${projectId}/push-quality/golden-programs/${programId}`
        + `/overlap-candidates/${candidateId}/decision`,
      {
        decision: 'EXCLUDE_DUPLICATE',
        rationale: 'Это повтор ранее использованного сообщения.',
      },
      { headers: {
        'If-Match': '"1"',
        'Idempotency-Key': 'golden-overlap-review-key-0001',
      } },
    );
  });

  it('reads the server-authoritative release status for the exact program', async () => {
    const status = {
      programId,
      projectId,
      status: 'READY_TO_PUBLISH',
      aggregateRevision: 12,
      evaluatorCount: 56,
      participantCount: 4,
      riskDecisionCount: 56,
      sourceItemCount: 120,
      pendingNearDuplicateCount: 0,
      overlapStatus: 'PASS',
      contaminationStatus: 'CLEAN',
      selectedItemCount: 120,
      systemRecommendation: 'READY_TO_PUBLISH',
    } as PushQualityGoldenReleaseStatusV1;
    vi.mocked(api.get).mockResolvedValue({ data: status });

    await expect(getPushGoldenReleaseStatus(projectId, programId))
      .resolves.toBe(status);

    expect(api.get).toHaveBeenCalledWith(
      `/projects/${projectId}/push-quality/golden-programs/${programId}/release-status`,
    );
  });

  it('materializes the exact revision with one durable idempotency key', async () => {
    const candidate = { candidateId: 'candidate-1' };
    vi.mocked(api.post).mockResolvedValue({ data: candidate });

    await expect(materializePushGoldenReleaseCandidate(
      projectId,
      programId,
      12,
      'golden-release-materialize-key-0001',
    )).resolves.toBe(candidate);

    expect(api.post).toHaveBeenCalledWith(
      `/projects/${projectId}/push-quality/golden-programs/${programId}/release-candidates`,
      undefined,
      { headers: {
        'If-Match': '"12"',
        'Idempotency-Key': 'golden-release-materialize-key-0001',
      } },
    );
  });

  it('submits a separate QA-lead decision against the exact candidate', async () => {
    const candidateId = '75720000-0000-4000-8000-000000000004';
    const decision = { decisionId: 'decision-1' };
    vi.mocked(api.post).mockResolvedValue({ data: decision });

    await expect(decidePushGoldenReleaseCandidate(
      projectId,
      programId,
      candidateId,
      13,
      { verdict: 'APPROVED', rationale: 'Проверено QA-лидом' },
      'golden-release-decision-key-0001',
    )).resolves.toBe(decision);

    expect(api.post).toHaveBeenCalledWith(
      `/projects/${projectId}/push-quality/golden-programs/${programId}`
        + `/release-candidates/${candidateId}/decision`,
      { verdict: 'APPROVED', rationale: 'Проверено QA-лидом' },
      { headers: {
        'If-Match': '"13"',
        'Idempotency-Key': 'golden-release-decision-key-0001',
      } },
    );
  });
});
