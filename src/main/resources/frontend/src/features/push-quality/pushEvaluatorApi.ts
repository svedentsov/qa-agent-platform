import { ApiError } from '../../api';
import {
  createPushQualityJsonRequest,
  isSuccessfulPushQualityStatus,
  pushQualityPlatformTransport,
} from './platform/pushQualityPlatformTransport';
import { parseEvaluatorAttemptLineage } from './pushEvaluatorAttemptLineage';
import { parseEvaluatorAttemptResult, type AttemptResultContext } from './pushEvaluatorAttemptResult';
import type {
  PushEvaluatorApplicabilityV1,
  PushEvaluatorAuthorityV1,
  PushEvaluatorCapabilitiesV1,
  PushEvaluatorCatalogV1,
  PushEvaluatorDetailV1,
  PushEvaluatorExecutionDetailV1,
  PushEvaluatorExecutionPageV1,
  PushEvaluatorExecutionResultsV1,
  PushEvaluatorExecutionContractV1,
  PushEvaluatorMechanismV1,
  PushEvaluatorUsageV1,
} from './pushQualityAuditApiContract.generated';
import type { PushQualityTransport } from './platform/PushQualityHost';

export type {
  PushEvaluatorCapabilitiesV1,
  PushEvaluatorCatalogV1,
  PushEvaluatorDetailV1,
  PushEvaluatorExecutionDetailV1,
  PushEvaluatorExecutionPageV1,
  PushEvaluatorExecutionResultsV1,
  PushEvaluatorExecutionContractV1,
  PushEvaluatorExecutionResultRowV1,
  PushEvaluatorExecutionAttemptLineageV1,
  PushEvaluatorExecutionSummaryV1,
  PushEvaluatorSummaryV1,
  PushEvaluatorUsageV1,
  PushEvaluatorUsageRowV1,
} from './pushQualityAuditApiContract.generated';

export interface PushEvaluatorFilters {
  q?: string;
  familyCode?: string;
  mechanism?: PushEvaluatorMechanismV1;
  authority?: PushEvaluatorAuthorityV1;
  applicability?: PushEvaluatorApplicabilityV1;
  referenceRequired?: boolean;
  lifecycle?: 'CURRENT' | 'ACTIVE' | 'DRAFT' | 'ARCHIVED' | 'ALL';
  sort?: 'POLICY_ORDER' | 'NAME' | 'FAMILY'
    | 'METHOD' | 'SEVERITY_AUTHORITY';
  limit?: number;
  offset?: number;
}

export interface PushEvaluatorExecutionFilters {
  version?: number;
  status?: 'VALIDATING' | 'EVALUATING' | 'AGGREGATING' | 'COMPLETED'
    | 'FAILED' | 'CANCELLED';
  profileId?: string;
  runId?: string;
  from?: string;
  to?: string;
  cursor?: string;
  limit?: number;
}

const base = (projectId: string) => (
  `/api/v1/projects/${encodeURIComponent(projectId)}`
);

const errorMessage = (payload: unknown, status: number): string => {
  if (payload && typeof payload === 'object') {
    const value = payload as Record<string, unknown>;
    for (const key of ['detail', 'message', 'error', 'title']) {
      const candidate = value[key];
      if (typeof candidate === 'string' && candidate) return candidate;
    }
  }
  return `Не удалось загрузить каталог проверок: HTTP ${status}`;
};

export const createPushEvaluatorApi = (transport: PushQualityTransport) => {
  const jsonRequest = createPushQualityJsonRequest(transport);

  const request = async <T>(path: string): Promise<T> => {
    const response = await jsonRequest<unknown>(path, { method: 'GET' });
    if (!isSuccessfulPushQualityStatus(response.status)) {
      const payload = response.data;
      throw new ApiError(
        response.status,
        payload,
        errorMessage(payload, response.status),
      );
    }
    return response.data as T;
  };

  const queryString = (filters: PushEvaluatorFilters): string => {
    const query = new URLSearchParams();
    Object.entries(filters).forEach(([key, value]) => {
      if (value !== undefined && value !== '') query.set(key, String(value));
    });
    return query.toString();
  };

  const listPushEvaluators = (
    projectId: string,
    filters: PushEvaluatorFilters = {},
  ): Promise<PushEvaluatorCatalogV1> => request(
    `${base(projectId)}/push-evaluators?${queryString(filters)}`,
  );

  const getPushEvaluator = (
    projectId: string,
    evaluatorCode: string,
  ): Promise<PushEvaluatorDetailV1> => request(
    `${base(projectId)}/push-evaluators/${encodeURIComponent(evaluatorCode)}`,
  );

  const getPushEvaluatorVersion = (
    projectId: string,
    evaluatorCode: string,
    policyVersion: string,
  ): Promise<PushEvaluatorDetailV1> => request(
    `${base(projectId)}/push-evaluators/${encodeURIComponent(evaluatorCode)}`
    + `/versions/${encodeURIComponent(policyVersion)}`,
  );

  const getPushEvaluatorUsages = (
    projectId: string,
    evaluatorCode: string,
  ): Promise<PushEvaluatorUsageV1> => request(
    `${base(projectId)}/push-evaluators/${encodeURIComponent(evaluatorCode)}`
    + '/usages',
  );

  const getPushEvaluatorExecutionContract = (
    projectId: string,
    evaluatorCode: string,
    evaluatorVersionId: string,
    profileId: string,
    profileVersion: number,
  ): Promise<PushEvaluatorExecutionContractV1> => request(
    `${base(projectId)}/push-evaluators/${encodeURIComponent(evaluatorCode)}`
    + `/versions/${encodeURIComponent(evaluatorVersionId)}/execution-contract?`
    + new URLSearchParams({ profileId, profileVersion: String(profileVersion) }),
  );

  const getPushEvaluatorCapabilities = (
    projectId: string,
  ): Promise<PushEvaluatorCapabilitiesV1> => request(
    `${base(projectId)}/push-evaluator-capabilities`,
  );

  const listPushEvaluatorExecutions = (
    projectId: string,
    evaluatorCode: string,
    filters: PushEvaluatorExecutionFilters = {},
  ): Promise<PushEvaluatorExecutionPageV1> => {
    const query = new URLSearchParams();
    Object.entries(filters).forEach(([key, value]) => {
      if (value !== undefined && value !== '') query.set(key, String(value));
    });
    const suffix = query.toString();
    return request(
      `${base(projectId)}/push-evaluators/${encodeURIComponent(evaluatorCode)}`
      + `/executions${suffix ? `?${suffix}` : ''}`,
    );
  };

  const getPushEvaluatorExecution = (
    projectId: string,
    evaluatorCode: string,
    runId: string,
  ): Promise<PushEvaluatorExecutionDetailV1> => request(
    `${base(projectId)}/push-evaluators/${encodeURIComponent(evaluatorCode)}`
    + `/executions/${encodeURIComponent(runId)}`,
  );

  const getPushEvaluatorExecutionResults = (
    projectId: string,
    evaluatorCode: string,
    runId: string,
  ): Promise<PushEvaluatorExecutionResultsV1> => request<PushEvaluatorExecutionResultsV1>(
    `${base(projectId)}/push-evaluators/${encodeURIComponent(evaluatorCode)}`
    + `/executions/${encodeURIComponent(runId)}/results`,
  ).then(data => {
    if (data.execution.projectId !== projectId || data.execution.evaluatorCode !== evaluatorCode
      || data.execution.runId !== runId) throw new Error('EXECUTION_IDENTITY_MISMATCH');
    return { ...data, attemptLineage: parseEvaluatorAttemptLineage(data.attemptLineage, evaluatorCode, data.execution.evaluatorVersionId) };
  });

  const getPushEvaluatorAttemptResult = (context: AttemptResultContext) => request<unknown>(
    `${base(context.projectId)}/push-evaluators/${encodeURIComponent(context.evaluatorCode)}`
    + `/executions/${encodeURIComponent(context.runId)}/attempts/${encodeURIComponent(context.attemptId)}`
    + `/members/${encodeURIComponent(context.subject.itemRef)}/result`,
  ).then(data => parseEvaluatorAttemptResult(data, context));

  return Object.freeze({
    listPushEvaluators,
    getPushEvaluator,
    getPushEvaluatorVersion,
    getPushEvaluatorUsages,
    getPushEvaluatorExecutionContract,
    getPushEvaluatorCapabilities,
    listPushEvaluatorExecutions,
    getPushEvaluatorExecution,
    getPushEvaluatorExecutionResults,
    getPushEvaluatorAttemptResult,
  });
};

const defaultPushEvaluatorApi = createPushEvaluatorApi(pushQualityPlatformTransport);
export const {
  listPushEvaluators,
  getPushEvaluator,
  getPushEvaluatorVersion,
  getPushEvaluatorUsages,
  getPushEvaluatorExecutionContract,
  getPushEvaluatorCapabilities,
  listPushEvaluatorExecutions,
  getPushEvaluatorExecution,
  getPushEvaluatorExecutionResults,
  getPushEvaluatorAttemptResult,
} = defaultPushEvaluatorApi;
