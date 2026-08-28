import { api } from '../../api';
import {
  pushEvaluatorQualityV1OperationPath,
  type ApprovePushQualityGoldenRiskDecisionsRequestV1,
  type AssignPushQualityGoldenParticipantsRequestV1,
  type AttestPushQualityGoldenCorpusRequestV1,
  type PushQualityGoldenCorpusImportV1,
  type PushQualityGoldenCorpusAttestationV1,
  type PushQualityGoldenEligibleParticipantV1,
  type PushQualityGoldenFrozenCorpusV1,
  type PushQualityGoldenLabelingV1,
  type PushQualityGoldenOverlapCandidateV1,
  type PushQualityGoldenOverlapDecisionV1,
  type PushQualityGoldenParticipantConfigurationV1,
  type PushQualityGoldenPolicyPlanV1,
  type PushQualityGoldenPolicyPublicationV1,
  type PushQualityGoldenProgramDraftV1,
  type PushQualityGoldenPreflightV1,
  type PushQualityGoldenReadinessV1,
  type PushQualityGoldenRegistryV1,
  type PushQualityGoldenReleaseCandidateV1,
  type PushQualityGoldenReleaseDecisionCommandV1,
  type PushQualityGoldenReleaseDecisionV1,
  type PushQualityGoldenReleaseStatusV1,
  type PushQualityGoldenRiskConfigurationV1,
  type PushQualityGoldenWaveExpansionV1,
} from './pushEvaluatorQualityApiContract.generated';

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

export const importPushGoldenCorpus = async (
  projectId: string,
  programId: string,
  aggregateRevision: number,
  file: File,
  sourceCreatedAt: string,
  idempotencyKey: string,
): Promise<PushQualityGoldenCorpusImportV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'importPushQualityGoldenCorpusV1',
    { projectId, programId },
  ).replace(/^\/api\/v1/, '');
  const form = new FormData();
  form.append('file', file, file.name);
  const response = await api.post<PushQualityGoldenCorpusImportV1>(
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

export const attestPushGoldenCorpus = async (
  projectId: string,
  programId: string,
  aggregateRevision: number,
  command: AttestPushQualityGoldenCorpusRequestV1,
  idempotencyKey: string,
): Promise<PushQualityGoldenCorpusAttestationV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'attestPushQualityGoldenCorpusV1',
    { projectId, programId },
  ).replace(/^\/api\/v1/, '');
  const response = await api.post<PushQualityGoldenCorpusAttestationV1>(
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

export const freezePushGoldenCorpus = async (
  projectId: string,
  programId: string,
  aggregateRevision: number,
  idempotencyKey: string,
): Promise<PushQualityGoldenFrozenCorpusV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'freezePushQualityGoldenCorpusV1',
    { projectId, programId },
  ).replace(/^\/api\/v1/, '');
  const response = await api.post<PushQualityGoldenFrozenCorpusV1>(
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

export const startPushGoldenLabeling = async (
  projectId: string,
  programId: string,
  aggregateRevision: number,
  idempotencyKey: string,
): Promise<PushQualityGoldenLabelingV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'startPushQualityGoldenProgramLabelingV1',
    { projectId, programId },
  ).replace(/^\/api\/v1/, '');
  const response = await api.post<PushQualityGoldenLabelingV1>(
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

export const assessPushGoldenReadiness = async (
  projectId: string,
  programId: string,
  aggregateRevision: number,
  idempotencyKey: string,
): Promise<PushQualityGoldenReadinessV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'assessPushQualityGoldenReadinessV1',
    { projectId, programId },
  ).replace(/^\/api\/v1/, '');
  const response = await api.post<PushQualityGoldenReadinessV1>(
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

export const expandPushGoldenLabeling = async (
  projectId: string,
  programId: string,
  aggregateRevision: number,
  idempotencyKey: string,
): Promise<PushQualityGoldenWaveExpansionV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'expandPushQualityGoldenLabelingWaveV1',
    { projectId, programId },
  ).replace(/^\/api\/v1/, '');
  const response = await api.post<PushQualityGoldenWaveExpansionV1>(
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

export const listPushGoldenOverlapCandidates = async (
  projectId: string,
  programId: string,
  pendingOnly = true,
): Promise<PushQualityGoldenOverlapCandidateV1[]> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'listPushQualityGoldenOverlapCandidatesV1',
    { projectId, programId },
  ).replace(/^\/api\/v1/, '');
  const response = await api.get<PushQualityGoldenOverlapCandidateV1[]>(
    endpoint,
    { params: { pendingOnly } },
  );
  return response.data;
};

export const reviewPushGoldenOverlapCandidate = async (
  projectId: string,
  programId: string,
  candidateId: string,
  candidateRevision: number,
  decision: 'ACCEPT_NOT_DUPLICATE' | 'EXCLUDE_DUPLICATE',
  rationale: string,
  idempotencyKey: string,
): Promise<PushQualityGoldenOverlapDecisionV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'reviewPushQualityGoldenOverlapCandidateV1',
    { projectId, programId, candidateId },
  ).replace(/^\/api\/v1/, '');
  const response = await api.post<PushQualityGoldenOverlapDecisionV1>(
    endpoint,
    { decision, rationale },
    {
      headers: {
        'If-Match': `"${candidateRevision}"`,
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

export const getPushGoldenReleaseStatus = async (
  projectId: string,
  programId: string,
): Promise<PushQualityGoldenReleaseStatusV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'getPushQualityGoldenReleaseStatusV1',
    { projectId, programId },
  ).replace(/^\/api\/v1/, '');
  const response = await api.get<PushQualityGoldenReleaseStatusV1>(endpoint);
  return response.data;
};

export const materializePushGoldenReleaseCandidate = async (
  projectId: string,
  programId: string,
  aggregateRevision: number,
  idempotencyKey: string,
): Promise<PushQualityGoldenReleaseCandidateV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'materializePushQualityGoldenReleaseCandidateV1',
    { projectId, programId },
  ).replace(/^\/api\/v1/, '');
  const response = await api.post<PushQualityGoldenReleaseCandidateV1>(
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

export const decidePushGoldenReleaseCandidate = async (
  projectId: string,
  programId: string,
  candidateId: string,
  aggregateRevision: number,
  command: PushQualityGoldenReleaseDecisionCommandV1,
  idempotencyKey: string,
): Promise<PushQualityGoldenReleaseDecisionV1> => {
  const endpoint = pushEvaluatorQualityV1OperationPath(
    'decidePushQualityGoldenReleaseCandidateV1',
    { projectId, programId, candidateId },
  ).replace(/^\/api\/v1/, '');
  const response = await api.post<PushQualityGoldenReleaseDecisionV1>(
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
