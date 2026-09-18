import { api, ApiError } from '../../api';
import {
  pushEvaluatorQualityV1OperationPath,
  type StartPushQualityGoldenRegressionWaveRequestV1,
  type FinalizePushQualityGoldenRegressionWaveRequestV1,
  type PushQualityGoldenRegressionRevisionV1,
  type PushQualityGoldenEvaluatorDatasetPageV1,
  type ApprovePushQualityGoldenRiskDecisionsRequestV1,
  type AssignPushQualityGoldenParticipantsRequestV1,
  type AttestPushQualityGoldenDatasetCorpusRequestV1,
  type PushQualityGoldenDatasetRegistryV1,
  type StartPushQualityGoldenPipelineRunRequestV1,
  type PushQualityGoldenPipelineRunV1,
  type PushQualityGoldenPipelineRunHistoryV1,
  type PushQualityGoldenDatasetValuePageV1,
  type PushQualityGoldenDatasetValueV1,
  type PushQualityGoldenDatasetV1,
  type PushQualityGoldenDatasetCorpusImportV1,
  type PushQualityGoldenDatasetCorpusAttestationV1,
  type PushQualityGoldenDatasetTransportManifestV1,
  type PushQualityGoldenDatasetTransportResultV1,
  type PushQualityGoldenDatasetFrozenCorpusV1,
  type PushQualityGoldenDatasetWaveV1,
  type PushQualityGoldenDatasetAssignmentV1,
  type PushQualityGoldenDatasetVoteV1,
  type PushQualityGoldenDatasetReadinessV1,
  type PushQualityGoldenAiExecutionV1,
  type PushQualityGoldenDatasetOverlapCandidateV1,
  type PushQualityGoldenDatasetOverlapDecisionV1,
  type PushQualityGoldenDatasetFreezeRegistryRequestV1,
  type PushQualityGoldenDatasetFrozenRegistryV1,
  type ConfigureAiOperatedPushQualityGoldenAuthorityRequestV1,
  type PushQualityGoldenAiAuthorityConfigurationV1,
  type PushQualityGoldenEligibleParticipantV1,
  type PushQualityGoldenParticipantConfigurationV1,
  type PushQualityGoldenPolicyPlanV1,
  type PushQualityGoldenPolicyPublicationV1,
  type PushQualityGoldenProgramDraftV1,
  type PushQualityGoldenPreflightV1,
  type PushQualityGoldenRegistryV1,
  type PushQualityGoldenRiskConfigurationV1,
} from './pushEvaluatorQualityApiContract.generated';

export type {
  PushQualityGoldenDatasetValuePageV1,
  PushQualityGoldenDatasetValueV1,
  PushQualityGoldenPipelineRunV1,
  PushQualityGoldenPipelineRunHistoryV1,
} from './pushEvaluatorQualityApiContract.generated';

export const getCurrentPushGoldenPipelineRun = async (
  projectId: string,
  programId: string,
  signal?: AbortSignal,
): Promise<PushQualityGoldenPipelineRunV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'getCurrentPushQualityGoldenPipelineRunV1',
    { projectId },
  ).replace(/^\/api\/v1/, '');
  return (await api.get<PushQualityGoldenPipelineRunV1>(
    endpoint,
    { params: { programId }, signal },
  )).data;
};

export const getCurrentPushGoldenPipelineRunOrNull = async (
  projectId: string,
  programId: string,
  signal?: AbortSignal,
): Promise<PushQualityGoldenPipelineRunV1 | null> => {
  try {
    return await getCurrentPushGoldenPipelineRun(
      projectId, programId, signal,
    );
  } catch (error) {
    if (error instanceof ApiError && error.status === 404) return null;
    throw error;
  }
};

export const listPushGoldenPipelineRunHistory = async (
  projectId: string,
  programId: string,
  limit = 25,
  signal?: AbortSignal,
): Promise<PushQualityGoldenPipelineRunHistoryV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'listPushQualityGoldenPipelineRunHistoryV1',
    { projectId },
  ).replace(/^\/api\/v1/, '');
  return (await api.get<PushQualityGoldenPipelineRunHistoryV1>(
    endpoint,
    { params: { programId, limit }, signal },
  )).data;
};

export const startPushGoldenPipelineRun = async (
  projectId: string,
  request: StartPushQualityGoldenPipelineRunRequestV1,
  idempotencyKey: string,
): Promise<PushQualityGoldenPipelineRunV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'startPushQualityGoldenPipelineRunV1',
    { projectId },
  ).replace(/^\/api\/v1/, '');
  return (await api.post<PushQualityGoldenPipelineRunV1>(
    endpoint,
    request,
    { headers: { 'Idempotency-Key': idempotencyKey } },
  )).data;
};

export const listPushGoldenEvaluatorDatasets = async (
  projectId: string, evaluatorCode: string, afterId?: string, limit = 25,
): Promise<PushQualityGoldenEvaluatorDatasetPageV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath('listPushQualityGoldenEvaluatorDatasetsV1',
    { projectId, evaluatorCode }).replace(/^\/api\/v1/, '');
  return (await api.get<PushQualityGoldenEvaluatorDatasetPageV1>(endpoint,
    { params: { ...(afterId ? { afterId } : {}), limit } })).data;
};

export const startPushGoldenRegressionWave = async (
  projectId: string, goldenDatasetId: string, datasetRevision: number,
  command: StartPushQualityGoldenRegressionWaveRequestV1, idempotencyKey: string,
): Promise<PushQualityGoldenDatasetWaveV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath('startPushQualityGoldenRegressionWaveV1',
    { projectId, goldenDatasetId }).replace(/^\/api\/v1/, '');
  const response = await api.post<PushQualityGoldenDatasetWaveV1>(endpoint, command, {
    headers: { 'If-Match': `"${datasetRevision}"`, 'Idempotency-Key': idempotencyKey },
  });
  return response.data;
};

export const getPushGoldenRegressionWave = async (
  projectId: string, goldenDatasetId: string, waveId: string,
): Promise<PushQualityGoldenDatasetWaveV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath('getPushQualityGoldenRegressionWaveV1',
    { projectId, goldenDatasetId, waveId }).replace(/^\/api\/v1/, '');
  return (await api.get<PushQualityGoldenDatasetWaveV1>(endpoint)).data;
};

export const getPushGoldenRegressionRevision = async (
  projectId: string, goldenDatasetId: string, waveId: string,
): Promise<PushQualityGoldenRegressionRevisionV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath('getPushQualityGoldenRegressionRevisionV1',
    { projectId, goldenDatasetId, waveId }).replace(/^\/api\/v1/, '');
  return (await api.get<PushQualityGoldenRegressionRevisionV1>(endpoint)).data;
};

export const finalizePushGoldenRegressionWave = async (
  projectId: string, goldenDatasetId: string, waveId: string, waveRevision: number,
  command: FinalizePushQualityGoldenRegressionWaveRequestV1, idempotencyKey: string,
): Promise<PushQualityGoldenRegressionRevisionV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath('finalizePushQualityGoldenRegressionWaveV1',
    { projectId, goldenDatasetId, waveId }).replace(/^\/api\/v1/, '');
  const response = await api.post<PushQualityGoldenRegressionRevisionV1>(endpoint, command, {
    headers: { 'If-Match': `"${waveRevision}"`, 'Idempotency-Key': idempotencyKey },
  });
  return response.data;
};

export const listPushGoldenDatasets = async (
  projectId: string,
  programId?: string,
): Promise<PushQualityGoldenDatasetRegistryV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'listPushQualityGoldenDatasetsV1',
    { projectId },
  ).replace(/^\/api\/v1/, '');
  const response = await api.get<PushQualityGoldenDatasetRegistryV1>(
    endpoint,
    programId ? { params: { programId } } : undefined,
  );
  return response.data;
};

export const listCurrentPushGoldenDatasets = async (
  projectId: string,
): Promise<PushQualityGoldenDatasetRegistryV1 | null> => {
  try {
    return await listPushGoldenDatasets(projectId);
  } catch (error) {
    if (error instanceof ApiError && error.status === 404) return null;
    throw error;
  }
};

export const getPushGoldenDataset = async (
  projectId: string,
  goldenDatasetId: string,
): Promise<PushQualityGoldenDatasetV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'getPushQualityGoldenDatasetV1',
    { projectId, goldenDatasetId },
  ).replace(/^\/api\/v1/, '');
  const response = await api.get<PushQualityGoldenDatasetV1>(endpoint);
  return response.data;
};

export const getPushGoldenDatasetOrNull = async (
  projectId: string,
  goldenDatasetId: string,
): Promise<PushQualityGoldenDatasetV1 | null> => {
  try {
    return await getPushGoldenDataset(projectId, goldenDatasetId);
  } catch (error) {
    if (error instanceof ApiError && error.status === 404) return null;
    throw error;
  }
};

export const listPushGoldenDatasetValues = async (
  projectId: string,
  goldenDatasetId: string,
  offset = 0,
  limit = 100,
  signal?: AbortSignal,
): Promise<PushQualityGoldenDatasetValuePageV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'listPushQualityGoldenDatasetValuesV1',
    { projectId, goldenDatasetId },
  ).replace(/^\/api\/v1/, '');
  const response = await api.get<PushQualityGoldenDatasetValuePageV1>(
    endpoint,
    { params: { offset, limit }, signal },
  );
  return response.data;
};

export const configureAiOperatedPushGoldenDataset = async (
  projectId: string,
  goldenDatasetId: string,
  aggregateRevision: number,
  command: ConfigureAiOperatedPushQualityGoldenAuthorityRequestV1,
  idempotencyKey: string,
): Promise<PushQualityGoldenAiAuthorityConfigurationV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'configureAiOperatedPushQualityGoldenDatasetV1',
    { projectId, goldenDatasetId },
  ).replace(/^\/api\/v1/, '');
  const response = await api.post<PushQualityGoldenAiAuthorityConfigurationV1>(
    endpoint,
    command,
    {
      headers: {
        'If-Match': `"${aggregateRevision}"`,
        'Idempotency-Key': idempotencyKey,
      },
    },
  );
  return response.data;
};

export const freezePushGoldenDatasetRegistry = async (
  projectId: string,
  goldenDatasetId: string,
  aggregateRevision: number,
  command: PushQualityGoldenDatasetFreezeRegistryRequestV1,
  idempotencyKey: string,
): Promise<PushQualityGoldenDatasetFrozenRegistryV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'freezePushQualityGoldenDatasetRegistryV1',
    { projectId, goldenDatasetId },
  ).replace(/^\/api\/v1/, '');
  const response = await api.post<PushQualityGoldenDatasetFrozenRegistryV1>(
    endpoint,
    command,
    {
      headers: {
        'If-Match': `"${aggregateRevision}"`,
        'Idempotency-Key': idempotencyKey,
      },
    },
  );
  return response.data;
};

export const importPushGoldenDatasetCorpus = async (
  projectId: string,
  goldenDatasetId: string,
  aggregateRevision: number,
  file: File,
  sourceCreatedAt: string,
  idempotencyKey: string,
  aiExecution?: PushQualityGoldenAiExecutionV1,
): Promise<PushQualityGoldenDatasetCorpusImportV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'importPushQualityGoldenDatasetCorpusV1',
    { projectId, goldenDatasetId },
  ).replace(/^\/api\/v1/, '');
  const form = new FormData();
  form.append('file', file, file.name);
  if (aiExecution) {
    form.append(
      'aiExecution',
      new Blob([JSON.stringify(aiExecution)], { type: 'application/json' }),
      'ai-execution.json',
    );
  }
  const response = await api.post<PushQualityGoldenDatasetCorpusImportV1>(
    endpoint,
    form,
    {
      headers: {
        'If-Match': `"${aggregateRevision}"`,
        'Idempotency-Key': idempotencyKey,
        'X-Golden-Source-Created-At': sourceCreatedAt,
      },
    },
  );
  return response.data;
};

export const importPushGoldenDatasetTransportEnvelope = async (
  projectId: string,
  programId: string,
  manifest: PushQualityGoldenDatasetTransportManifestV1,
  files: File[],
  idempotencyKey: string,
): Promise<PushQualityGoldenDatasetTransportResultV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'importPushQualityGoldenDatasetTransportEnvelopeV1',
    { projectId, programId },
  ).replace(/^\/api\/v1/, '');
  const form = new FormData();
  form.append(
    'manifest',
    new Blob([JSON.stringify(manifest)], { type: 'application/json' }),
    'manifest.json',
  );
  files.forEach(file => form.append('files', file, file.name));
  const response = await api.post<PushQualityGoldenDatasetTransportResultV1>(
    endpoint,
    form,
    { headers: { 'Idempotency-Key': idempotencyKey } },
  );
  return response.data;
};

export const listPushGoldenDatasetOverlapCandidates = async (
  projectId: string,
  goldenDatasetId: string,
  pendingOnly = true,
): Promise<PushQualityGoldenDatasetOverlapCandidateV1[]> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'listPushQualityGoldenDatasetOverlapCandidatesV1',
    { projectId, goldenDatasetId },
  ).replace(/^\/api\/v1/, '');
  const response = await api.get<PushQualityGoldenDatasetOverlapCandidateV1[]>(
    endpoint,
    { params: { pendingOnly } },
  );
  return response.data;
};

export const reviewPushGoldenDatasetOverlapCandidate = async (
  projectId: string,
  goldenDatasetId: string,
  candidateId: string,
  candidateRevision: number,
  decision: 'ACCEPT_NOT_DUPLICATE' | 'EXCLUDE_DUPLICATE',
  rationale: string,
  idempotencyKey: string,
  aiExecution?: PushQualityGoldenAiExecutionV1,
): Promise<PushQualityGoldenDatasetOverlapDecisionV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'reviewPushQualityGoldenDatasetOverlapCandidateV1',
    { projectId, goldenDatasetId, candidateId },
  ).replace(/^\/api\/v1/, '');
  const response = await api.post<PushQualityGoldenDatasetOverlapDecisionV1>(
    endpoint,
    { decision, rationale, ...(aiExecution ? { aiExecution } : {}) },
    {
      headers: {
        'If-Match': `"${candidateRevision}"`,
        'Idempotency-Key': idempotencyKey,
      },
    },
  );
  return response.data;
};

export const attestPushGoldenDatasetCorpus = async (
  projectId: string,
  goldenDatasetId: string,
  aggregateRevision: number,
  command: AttestPushQualityGoldenDatasetCorpusRequestV1,
  idempotencyKey: string,
): Promise<PushQualityGoldenDatasetCorpusAttestationV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'attestPushQualityGoldenDatasetCorpusV1',
    { projectId, goldenDatasetId },
  ).replace(/^\/api\/v1/, '');
  const response = await api.post<PushQualityGoldenDatasetCorpusAttestationV1>(
    endpoint,
    command,
    {
      headers: {
        'If-Match': `"${aggregateRevision}"`,
        'Idempotency-Key': idempotencyKey,
      },
    },
  );
  return response.data;
};

export const freezePushGoldenDatasetCorpus = async (
  projectId: string,
  goldenDatasetId: string,
  aggregateRevision: number,
  idempotencyKey: string,
  aiExecution?: PushQualityGoldenAiExecutionV1,
): Promise<PushQualityGoldenDatasetFrozenCorpusV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'freezePushQualityGoldenDatasetCorpusV1',
    { projectId, goldenDatasetId },
  ).replace(/^\/api\/v1/, '');
  const response = await api.post<PushQualityGoldenDatasetFrozenCorpusV1>(
    endpoint,
    aiExecution,
    {
      headers: {
        'If-Match': `"${aggregateRevision}"`,
        'Idempotency-Key': idempotencyKey,
      },
    },
  );
  return response.data;
};

export const getCurrentPushGoldenDatasetWave = async (
  projectId: string,
  goldenDatasetId: string,
): Promise<PushQualityGoldenDatasetWaveV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'getCurrentPushQualityGoldenDatasetWaveV1',
    { projectId, goldenDatasetId },
  ).replace(/^\/api\/v1/, '');
  const response = await api.get<PushQualityGoldenDatasetWaveV1>(endpoint);
  return response.data;
};

export const startPushGoldenDatasetWave = async (
  projectId: string,
  goldenDatasetId: string,
  aggregateRevision: number,
  targetSize: number,
  idempotencyKey: string,
  aiExecution?: PushQualityGoldenAiExecutionV1,
): Promise<PushQualityGoldenDatasetWaveV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'startPushQualityGoldenDatasetWaveV1',
    { projectId, goldenDatasetId },
  ).replace(/^\/api\/v1/, '');
  const response = await api.post<PushQualityGoldenDatasetWaveV1>(
    endpoint,
    { targetSize, ...(aiExecution ? { aiExecution } : {}) },
    {
      headers: {
        'If-Match': `"${aggregateRevision}"`,
        'Idempotency-Key': idempotencyKey,
      },
    },
  );
  return response.data;
};

export const claimPushGoldenDatasetAssignment = async (
  projectId: string,
  goldenDatasetId: string,
  stage: 'REVIEW' | 'ADJUDICATION',
  aiPrincipalGrantId?: string,
): Promise<PushQualityGoldenDatasetAssignmentV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'claimPushQualityGoldenDatasetAssignmentV1',
    { projectId, goldenDatasetId },
  ).replace(/^\/api\/v1/, '');
  const response = await api.post<PushQualityGoldenDatasetAssignmentV1>(
    endpoint,
    { stage, ...(aiPrincipalGrantId ? { aiPrincipalGrantId } : {}) },
  );
  return response.data;
};

export const submitPushGoldenDatasetVote = async (
  projectId: string,
  goldenDatasetId: string,
  assignment: Pick<
    PushQualityGoldenDatasetAssignmentV1,
    'unitId' | 'assignmentRevision' | 'leaseToken' | 'role'
  >,
  label: 'PASS' | 'FAIL',
  rationale: string,
  idempotencyKey: string,
  aiExecution?: PushQualityGoldenAiExecutionV1,
): Promise<PushQualityGoldenDatasetVoteV1> => {
  const operation = assignment.role === 'ADJUDICATOR'
    ? 'adjudicatePushQualityGoldenDatasetUnitV1'
    : 'submitPushQualityGoldenDatasetVoteV1';
  const endpoint = pushEvaluatorQualityV1OperationPath(operation, {
    projectId,
    goldenDatasetId,
    unitId: assignment.unitId,
  }).replace(/^\/api\/v1/, '');
  const response = await api.post<PushQualityGoldenDatasetVoteV1>(
    endpoint,
    { label, rationale, ...(aiExecution ? { aiExecution } : {}) },
    {
      headers: {
        'If-Match': `"${assignment.assignmentRevision}"`,
        'X-Assignment-Lease': assignment.leaseToken,
        'Idempotency-Key': idempotencyKey,
      },
    },
  );
  return response.data;
};

export const assessPushGoldenDatasetReadiness = async (
  projectId: string,
  goldenDatasetId: string,
  waveId: string,
  datasetRevision: number,
  waveRevision: number,
  idempotencyKey: string,
  aiExecution?: PushQualityGoldenAiExecutionV1,
): Promise<PushQualityGoldenDatasetReadinessV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'assessPushQualityGoldenDatasetReadinessV1',
    { projectId, goldenDatasetId, waveId },
  ).replace(/^\/api\/v1/, '');
  const response = await api.post<PushQualityGoldenDatasetReadinessV1>(
    endpoint,
    { waveRevision, ...(aiExecution ? { aiExecution } : {}) },
    {
      headers: {
        'If-Match': `"${datasetRevision}"`,
        'Idempotency-Key': idempotencyKey,
      },
    },
  );
  return response.data;
};

export const GOLDEN_POLICY_CONFIRMATION =
  'PUBLISH_RECOMMENDED_QUALITY_POLICIES' as const;

export const getPushGoldenQualityPolicyPlan = async (
  projectId: string,
  profilePublicationId: string,
): Promise<PushQualityGoldenPolicyPlanV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'getPushQualityGoldenPolicyPlanV1',
    { projectId },
  ).replace(/^\/api\/v1/, '');
  const response = await api.get<PushQualityGoldenPolicyPlanV1>(
    endpoint,
    { params: { profilePublicationId } },
  );
  return response.data;
};

export const publishPushGoldenQualityPolicies = async (
  projectId: string,
  profilePublicationId: string,
  policySetHash: string,
  idempotencyKey: string,
): Promise<PushQualityGoldenPolicyPublicationV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'publishPushQualityGoldenPoliciesV1',
    { projectId },
  ).replace(/^\/api\/v1/, '');
  const response = await api.post<PushQualityGoldenPolicyPublicationV1>(
    endpoint,
    {
      profilePublicationId,
      confirmation: GOLDEN_POLICY_CONFIRMATION,
    },
    {
      headers: {
        'If-Match': `"${policySetHash}"`,
        'Idempotency-Key': idempotencyKey,
      },
    },
  );
  return response.data;
};

export const createPushGoldenProgramDraft = async (
  projectId: string,
  profilePublicationId: string,
  idempotencyKey: string,
): Promise<PushQualityGoldenProgramDraftV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'createPushQualityGoldenProgramDraftV1',
    { projectId },
  ).replace(/^\/api\/v1/, '');
  const response = await api.post<PushQualityGoldenProgramDraftV1>(
    endpoint,
    { profilePublicationId },
    { headers: { 'Idempotency-Key': idempotencyKey } },
  );
  return response.data;
};

export const listPushGoldenEligibleParticipants = async (
  projectId: string,
): Promise<PushQualityGoldenEligibleParticipantV1[]> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'listPushQualityGoldenEligibleParticipantsV1',
    { projectId },
  ).replace(/^\/api\/v1/, '');
  const response = await api.get<PushQualityGoldenEligibleParticipantV1[]>(endpoint);
  return response.data;
};

export const assignPushGoldenParticipants = async (
  projectId: string,
  programId: string,
  aggregateRevision: number,
  command: AssignPushQualityGoldenParticipantsRequestV1,
  idempotencyKey: string,
): Promise<PushQualityGoldenParticipantConfigurationV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'assignPushQualityGoldenParticipantsV1',
    { projectId, programId },
  ).replace(/^\/api\/v1/, '');
  const response = await api.post<PushQualityGoldenParticipantConfigurationV1>(
    endpoint,
    command,
    {
      headers: {
        'If-Match': `"${aggregateRevision}"`,
        'Idempotency-Key': idempotencyKey,
      },
    },
  );
  return response.data;
};

export const approvePushGoldenRiskDecisions = async (
  projectId: string,
  programId: string,
  aggregateRevision: number,
  command: ApprovePushQualityGoldenRiskDecisionsRequestV1,
  idempotencyKey: string,
): Promise<PushQualityGoldenRiskConfigurationV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'approvePushQualityGoldenRiskDecisionsV1',
    { projectId, programId },
  ).replace(/^\/api\/v1/, '');
  const response = await api.post<PushQualityGoldenRiskConfigurationV1>(
    endpoint,
    command,
    {
      headers: {
        'If-Match': `"${aggregateRevision}"`,
        'Idempotency-Key': idempotencyKey,
      },
    },
  );
  return response.data;
};

export const freezePushGoldenRegistry = async (
  projectId: string,
  programId: string,
  aggregateRevision: number,
  idempotencyKey: string,
): Promise<PushQualityGoldenRegistryV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'freezePushQualityGoldenRegistryV1',
    { projectId, programId },
  ).replace(/^\/api\/v1/, '');
  const response = await api.post<PushQualityGoldenRegistryV1>(
    endpoint,
    undefined,
    {
      headers: {
        'If-Match': `"${aggregateRevision}"`,
        'Idempotency-Key': idempotencyKey,
      },
    },
  );
  return response.data;
};

export const getPushGoldenProgramPreflight = async (
  projectId: string,
  profilePublicationId: string,
): Promise<PushQualityGoldenPreflightV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'getPushQualityGoldenProgramPreflightV1',
    { projectId },
  ).replace(/^\/api\/v1/, '');
  const response = await api.get<PushQualityGoldenPreflightV1>(
    endpoint,
    { params: { profilePublicationId } },
  );
  return response.data;
};
