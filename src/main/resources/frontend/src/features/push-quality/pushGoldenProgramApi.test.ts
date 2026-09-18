import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../../api';
import {
  approvePushGoldenRiskDecisions,
  startPushGoldenRegressionWave,
  getPushGoldenRegressionWave,
  finalizePushGoldenRegressionWave,
  getPushGoldenRegressionRevision,
  assignPushGoldenParticipants,
  attestPushGoldenDatasetCorpus,
  assessPushGoldenDatasetReadiness,
  claimPushGoldenDatasetAssignment,
  createPushGoldenProgramDraft,
  freezePushGoldenDatasetRegistry,
  freezePushGoldenDatasetCorpus,
  freezePushGoldenRegistry,
  getPushGoldenProgramPreflight,
  getPushGoldenQualityPolicyPlan,
  getPushGoldenDataset,
  getCurrentPushGoldenDatasetWave,
  importPushGoldenDatasetCorpus,
  importPushGoldenDatasetTransportEnvelope,
  listPushGoldenDatasetOverlapCandidates,
  listPushGoldenEligibleParticipants,
  listPushGoldenDatasets,
  listPushGoldenPipelineRunHistory,
  publishPushGoldenQualityPolicies,
  reviewPushGoldenDatasetOverlapCandidate,
  startPushGoldenDatasetWave,
  submitPushGoldenDatasetVote,
} from './pushGoldenProgramApi';
import type {
  PushQualityGoldenPreflightV1,
  PushQualityGoldenDatasetRegistryV1,
  PushQualityGoldenDatasetV1,
  PushQualityGoldenPolicyPlanV1,
} from './pushEvaluatorQualityApiContract.generated';

vi.mock('../../api', () => ({
  api: { get: vi.fn(), post: vi.fn() },
}));

const projectId = '75720000-0000-4000-8000-000000000001';
const publicationId = '75720000-0000-4000-8000-000000000002';
const programId = '75720000-0000-4000-8000-000000000003';

describe('Golden program read-only API', () => {
  afterEach(() => vi.clearAllMocks());

  it('preserves scope, independent revision preconditions and keys across the regression lifecycle and reload', async () => {
    const datasetId = '76920000-0000-4000-8000-000000000001';
    const waveId = '76920000-0000-4000-8000-000000000002';
    const candidateId = '76920000-0000-4000-8000-000000000003';
    const root = `/projects/${projectId}/push-quality/golden-datasets/${datasetId}/regression-waves`;
    const wave = { id: waveId, datasetRevision: 7, waveRevision: 4, sourcePurpose: 'EXECUTION_REGRESSION' };
    const revision = { waveId, datasetId: '76920000-0000-4000-8000-000000000004',
      revisionId: '76920000-0000-4000-8000-000000000005', contentHash: 'a'.repeat(64), replay: false };
    vi.mocked(api.post).mockResolvedValueOnce({ data: wave }).mockResolvedValueOnce({ data: revision });
    vi.mocked(api.get).mockResolvedValueOnce({ data: wave }).mockResolvedValueOnce({ data: { ...revision, replay: true } });
    const command = { candidateIds: [candidateId] };
    await expect(startPushGoldenRegressionWave(projectId, datasetId, 7, command, 'regression-start-key'))
      .resolves.toEqual(wave);
    const loaded = await getPushGoldenRegressionWave(projectId, datasetId, waveId);
    await expect(finalizePushGoldenRegressionWave(projectId, datasetId, waveId, loaded.waveRevision,
      {}, 'regression-finalize-key')).resolves.toEqual(revision);
    await expect(getPushGoldenRegressionRevision(projectId, datasetId, waveId))
      .resolves.toEqual({ ...revision, replay: true });
    expect(api.post).toHaveBeenNthCalledWith(1, root, command,
      { headers: { 'If-Match': '"7"', 'Idempotency-Key': 'regression-start-key' } });
    expect(api.post).toHaveBeenNthCalledWith(2, `${root}/${waveId}:finalize`, {},
      { headers: { 'If-Match': '"4"', 'Idempotency-Key': 'regression-finalize-key' } });
    expect(api.get).toHaveBeenNthCalledWith(1, `${root}/${waveId}`);
    expect(api.get).toHaveBeenNthCalledWith(2, `${root}/${waveId}/revision`);
    expect(api.post).toHaveBeenCalledTimes(2);
  });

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

  it('loads the per-evaluator registry and one exact dataset', async () => {
    const registry = {
      progress: { total: 56, published: 1 },
      datasets: [],
    } as unknown as PushQualityGoldenDatasetRegistryV1;
    const dataset = {
      id: '76920000-0000-4000-8000-000000000001',
      evaluatorCode: 'TOV_MESSAGE_SPECIFICITY',
    } as PushQualityGoldenDatasetV1;
    vi.mocked(api.get)
      .mockResolvedValueOnce({ data: registry })
      .mockResolvedValueOnce({ data: dataset });

    await expect(listPushGoldenDatasets(projectId, programId))
      .resolves.toBe(registry);
    await expect(getPushGoldenDataset(projectId, dataset.id))
      .resolves.toBe(dataset);

    expect(api.get).toHaveBeenNthCalledWith(
      1,
      `/projects/${projectId}/push-quality/golden-datasets`,
      { params: { programId } },
    );
    expect(api.get).toHaveBeenNthCalledWith(
      2,
      `/projects/${projectId}/push-quality/golden-datasets/${dataset.id}`,
    );
  });

  it('loads token-free terminal pipeline history for one exact program', async () => {
    const history = { runs: [{
      id: '76920000-0000-4000-8000-000000000815',
      programId,
      status: 'COMPLETED_WITH_REJECTIONS',
    }] };
    vi.mocked(api.get).mockResolvedValue({ data: history });

    await expect(listPushGoldenPipelineRunHistory(
      projectId, programId, 25,
    )).resolves.toBe(history);

    expect(api.get).toHaveBeenCalledWith(
      `/projects/${projectId}/push-quality/golden-pipeline-runs/history`,
      { params: { programId, limit: 25 }, signal: undefined },
    );
  });

  it('freezes only the selected per-evaluator dataset registry', async () => {
    const goldenDatasetId = '76920000-0000-4000-8000-000000000001';
    const command = {
      participants: [
        ['11', '21', 'REVIEWER_A'],
        ['12', '22', 'REVIEWER_B'],
        ['13', '23', 'ADJUDICATOR'],
        ['14', '24', 'QA_LEAD'],
      ].map(([membershipSuffix, userSuffix, role]) => ({
        membershipId: `76920000-0000-4000-8000-0000000000${membershipSuffix}`,
        userId: `76920000-0000-4000-8000-0000000000${userSuffix}`,
        role: role as 'REVIEWER_A' | 'REVIEWER_B' | 'ADJUDICATOR' | 'QA_LEAD',
        assignmentReason: `Независимая роль ${role}`,
      })),
    };
    const frozen = { goldenDatasetId, aggregateRevision: 2 };
    vi.mocked(api.post).mockResolvedValue({ data: frozen });

    await expect(freezePushGoldenDatasetRegistry(
      projectId,
      goldenDatasetId,
      1,
      command,
      'golden-dataset-registry-key-0001',
    )).resolves.toBe(frozen);

    expect(api.post).toHaveBeenCalledWith(
      `/projects/${projectId}/push-quality/golden-datasets/${goldenDatasetId}/registry:freeze`,
      command,
      { headers: {
        'If-Match': '"1"',
        'Idempotency-Key': 'golden-dataset-registry-key-0001',
      } },
    );
  });

  it('imports a corpus only into the selected evaluator dataset', async () => {
    const goldenDatasetId = '76920000-0000-4000-8000-000000000001';
    const file = new File(['id,push_title,push_text\n'], 'specificity.csv', {
      type: 'text/csv',
    });
    const receipt = {
      goldenDatasetId,
      evaluatorCode: 'TOV_MESSAGE_SPECIFICITY',
      aggregateRevision: 3,
    };
    vi.mocked(api.post).mockResolvedValue({ data: receipt });

    await expect(importPushGoldenDatasetCorpus(
      projectId,
      goldenDatasetId,
      2,
      file,
      '2026-09-06T01:00:00.000Z',
      'golden-dataset-import-key-0001',
    )).resolves.toBe(receipt);

    expect(api.post).toHaveBeenCalledWith(
      `/projects/${projectId}/push-quality/golden-datasets/${goldenDatasetId}/corpus-imports`,
      expect.any(FormData),
      { headers: {
        'If-Match': '"2"',
        'Idempotency-Key': 'golden-dataset-import-key-0001',
        'X-Golden-Source-Created-At': '2026-09-06T01:00:00.000Z',
      } },
    );
  });

  it('sends 56 explicitly addressed files as a transport-only envelope', async () => {
    const entries = Array.from({ length: 56 }, (_, index) => ({
      goldenDatasetId: `76920000-0000-4000-8000-${String(index + 1).padStart(12, '0')}`,
      evaluatorCode: `TOV_TRANSPORT_CHECK_${index + 1}`,
      expectedRevision: 2,
      filename: `TOV_TRANSPORT_CHECK_${index + 1}.csv`,
      artifactSha256: `${(index % 10).toString()}`.repeat(64),
      sourceCreatedAt: '2026-09-06T01:00:00.000Z',
    }));
    const manifest = {
      schemaVersion: 'push-quality-golden-dataset-transport-v1' as const,
      entries,
    };
    const files = entries.map(entry => new File(
      [`id,push_title,push_text\n${entry.evaluatorCode},Title,Body\n`],
      entry.filename,
      { type: 'text/csv' },
    ));
    const result = { programId, entryCount: 56, importedCount: 56 };
    vi.mocked(api.post).mockResolvedValue({ data: result });

    await expect(importPushGoldenDatasetTransportEnvelope(
      projectId,
      programId,
      manifest,
      files,
      'golden-transport-envelope-key-0001',
    )).resolves.toBe(result);

    expect(api.post).toHaveBeenCalledWith(
      `/projects/${projectId}/push-quality/golden-programs/${programId}`
        + '/dataset-import-envelope',
      expect.any(FormData),
      { headers: {
        'Idempotency-Key': 'golden-transport-envelope-key-0001',
      } },
    );
    const form = vi.mocked(api.post).mock.calls[0]?.[1] as FormData;
    expect(form.getAll('files')).toHaveLength(56);
    expect(form.get('manifest')).toBeInstanceOf(Blob);
  });

  it('lists and reviews overlap only inside the selected evaluator dataset', async () => {
    const goldenDatasetId = '76920000-0000-4000-8000-000000000001';
    const candidateId = '76920000-0000-4000-8000-000000000002';
    const candidates = [{ id: candidateId, goldenDatasetId }];
    const decision = {
      candidateId,
      goldenDatasetId,
      candidateRevision: 2,
      datasetRevision: 4,
    };
    vi.mocked(api.get).mockResolvedValue({ data: candidates });
    vi.mocked(api.post).mockResolvedValue({ data: decision });

    await expect(listPushGoldenDatasetOverlapCandidates(
      projectId,
      goldenDatasetId,
    )).resolves.toBe(candidates);
    await expect(reviewPushGoldenDatasetOverlapCandidate(
      projectId,
      goldenDatasetId,
      candidateId,
      1,
      'ACCEPT_NOT_DUPLICATE',
      'Это самостоятельный пример после проверки.',
      'golden-dataset-overlap-key-0001',
    )).resolves.toBe(decision);

    expect(api.get).toHaveBeenCalledWith(
      `/projects/${projectId}/push-quality/golden-datasets/${goldenDatasetId}/overlap-candidates`,
      { params: { pendingOnly: true } },
    );
    expect(api.post).toHaveBeenCalledWith(
      `/projects/${projectId}/push-quality/golden-datasets/${goldenDatasetId}/overlap-candidates/${candidateId}/decision`,
      {
        decision: 'ACCEPT_NOT_DUPLICATE',
        rationale: 'Это самостоятельный пример после проверки.',
      },
      { headers: {
        'If-Match': '"1"',
        'Idempotency-Key': 'golden-dataset-overlap-key-0001',
      } },
    );
  });

  it('attests and freezes only the selected evaluator dataset corpus', async () => {
    const goldenDatasetId = '76920000-0000-4000-8000-000000000001';
    const attestation = {
      goldenDatasetId,
      targetStatus: 'CLEAN',
      aggregateRevision: 4,
    };
    const frozen = {
      goldenDatasetId,
      status: 'CORPUS_FROZEN',
      aggregateRevision: 5,
    };
    const command = {
      targetStatus: 'CLEAN' as const,
      reasonCode: 'NO_OVERLAP_DETECTED',
      rationale: 'Все проверки пересечений завершены независимо.',
      evidence: { ticket: 'QA-769' },
    };
    vi.mocked(api.post)
      .mockResolvedValueOnce({ data: attestation })
      .mockResolvedValueOnce({ data: frozen });

    await expect(attestPushGoldenDatasetCorpus(
      projectId,
      goldenDatasetId,
      3,
      command,
      'golden-dataset-attest-key-0001',
    )).resolves.toBe(attestation);
    await expect(freezePushGoldenDatasetCorpus(
      projectId,
      goldenDatasetId,
      4,
      'golden-dataset-freeze-key-0001',
    )).resolves.toBe(frozen);

    expect(api.post).toHaveBeenNthCalledWith(
      1,
      `/projects/${projectId}/push-quality/golden-datasets/${goldenDatasetId}/corpus-attestations`,
      command,
      { headers: {
        'If-Match': '"3"',
        'Idempotency-Key': 'golden-dataset-attest-key-0001',
      } },
    );
    expect(api.post).toHaveBeenNthCalledWith(
      2,
      `/projects/${projectId}/push-quality/golden-datasets/${goldenDatasetId}/corpus/freeze`,
      undefined,
      { headers: {
        'If-Match': '"4"',
        'Idempotency-Key': 'golden-dataset-freeze-key-0001',
      } },
    );
  });

  it('keeps wave, blind claim, vote and readiness in one exact dataset', async () => {
    const goldenDatasetId = '76920000-0000-4000-8000-000000000001';
    const waveId = '76920000-0000-4000-8000-000000000031';
    const unitId = '76920000-0000-4000-8000-000000000032';
    const wave = { id: waveId, goldenDatasetId, waveRevision: 4 };
    const assignment = {
      assignmentId: '76920000-0000-4000-8000-000000000033',
      unitId,
      waveId,
      goldenDatasetId,
      role: 'REVIEWER_A' as const,
      assignmentRevision: 2,
      leaseToken: 'lease-secret',
    };
    vi.mocked(api.get).mockResolvedValue({ data: wave });
    vi.mocked(api.post)
      .mockResolvedValueOnce({ data: wave })
      .mockResolvedValueOnce({ data: assignment })
      .mockResolvedValueOnce({ data: { voteId: 'vote-1' } })
      .mockResolvedValueOnce({ data: { status: 'READY' } });

    await expect(getCurrentPushGoldenDatasetWave(projectId, goldenDatasetId))
      .resolves.toBe(wave);
    await expect(startPushGoldenDatasetWave(
      projectId,
      goldenDatasetId,
      5,
      120,
      'golden-dataset-wave-key-0001',
    )).resolves.toBe(wave);
    await expect(claimPushGoldenDatasetAssignment(
      projectId,
      goldenDatasetId,
      'REVIEW',
    )).resolves.toBe(assignment);
    await submitPushGoldenDatasetVote(
      projectId,
      goldenDatasetId,
      assignment,
      'PASS',
      'Критерий выполнен по всем обязательным признакам.',
      'golden-dataset-vote-key-0001',
    );
    await assessPushGoldenDatasetReadiness(
      projectId,
      goldenDatasetId,
      waveId,
      6,
      4,
      'golden-dataset-readiness-key-0001',
    );

    expect(api.get).toHaveBeenCalledWith(
      `/projects/${projectId}/push-quality/golden-datasets/${goldenDatasetId}/labeling-waves/current`,
    );
    expect(api.post).toHaveBeenNthCalledWith(
      1,
      `/projects/${projectId}/push-quality/golden-datasets/${goldenDatasetId}/labeling-waves`,
      { targetSize: 120 },
      { headers: {
        'If-Match': '"5"',
        'Idempotency-Key': 'golden-dataset-wave-key-0001',
      } },
    );
    expect(api.post).toHaveBeenNthCalledWith(
      2,
      `/projects/${projectId}/push-quality/golden-datasets/${goldenDatasetId}/annotation-assignments:claim`,
      { stage: 'REVIEW' },
    );
    expect(api.post).toHaveBeenNthCalledWith(
      3,
      `/projects/${projectId}/push-quality/golden-datasets/${goldenDatasetId}/annotation-units/${unitId}/votes`,
      {
        label: 'PASS',
        rationale: 'Критерий выполнен по всем обязательным признакам.',
      },
      { headers: {
        'If-Match': '"2"',
        'X-Assignment-Lease': 'lease-secret',
        'Idempotency-Key': 'golden-dataset-vote-key-0001',
      } },
    );
    expect(api.post).toHaveBeenNthCalledWith(
      4,
      `/projects/${projectId}/push-quality/golden-datasets/${goldenDatasetId}/labeling-waves/${waveId}/readiness-assessments`,
      { waveRevision: 4 },
      { headers: {
        'If-Match': '"6"',
        'Idempotency-Key': 'golden-dataset-readiness-key-0001',
      } },
    );
  });

  it('uses the adjudication route for an exact adjudicator assignment', async () => {
    const goldenDatasetId = '76920000-0000-4000-8000-000000000001';
    const unitId = '76920000-0000-4000-8000-000000000041';
    vi.mocked(api.post).mockResolvedValue({ data: { voteId: 'vote-2' } });

    await submitPushGoldenDatasetVote(
      projectId,
      goldenDatasetId,
      {
        unitId,
        assignmentRevision: 3,
        leaseToken: 'adjudicator-lease',
        role: 'ADJUDICATOR',
      },
      'FAIL',
      'Первичные оценки расходятся; критерий фактически нарушен.',
      'golden-dataset-adjudication-key-0001',
    );

    expect(api.post).toHaveBeenCalledWith(
      `/projects/${projectId}/push-quality/golden-datasets/${goldenDatasetId}/annotation-units/${unitId}/adjudication`,
      {
        label: 'FAIL',
        rationale: 'Первичные оценки расходятся; критерий фактически нарушен.',
      },
      { headers: {
        'If-Match': '"3"',
        'X-Assignment-Lease': 'adjudicator-lease',
        'Idempotency-Key': 'golden-dataset-adjudication-key-0001',
      } },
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

  it('keeps the dataset-registry transition revision-bound and idempotent', async () => {
    vi.mocked(api.post).mockResolvedValue({ data: {} });

    await freezePushGoldenRegistry(projectId, programId, 4, 'registry-key-0001');
    expect(api.post).toHaveBeenCalledWith(
      `/projects/${projectId}/push-quality/golden-programs/${programId}/registry/freeze`,
      undefined,
      { headers: {
        'If-Match': '"4"',
        'Idempotency-Key': 'registry-key-0001',
      } },
    );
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

});
