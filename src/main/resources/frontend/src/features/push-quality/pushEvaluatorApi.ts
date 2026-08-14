import { ApiError, buildIdentityHeaders } from '../../api';
import type {
  PushEvaluatorApplicabilityV1,
  PushEvaluatorAuthorityV1,
  PushEvaluatorCapabilitiesV1,
  PushEvaluatorCatalogV1,
  PushEvaluatorDetailV1,
  PushEvaluatorExecutionDetailV1,
  PushEvaluatorExecutionPageV1,
  PushEvaluatorMechanismV1,
  PushEvaluatorUsageV1,
} from './pushQualityAuditApiContract.generated';

export type {
  PushEvaluatorCapabilitiesV1,
  PushEvaluatorCatalogV1,
  PushEvaluatorDetailV1,
  PushEvaluatorExecutionDetailV1,
  PushEvaluatorExecutionPageV1,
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

const errorPayload = async (response: Response): Promise<unknown> => {
  const text = await response.text();
  if (!text) return { message: `HTTP ${response.status}` };
  try {
    return JSON.parse(text) as unknown;
  } catch {
    return { message: text };
  }
};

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

const request = async <T>(path: string): Promise<T> => {
  const response = await fetch(path, {
    headers: {
      Accept: 'application/json',
      ...buildIdentityHeaders(path),
    },
  });
  if (!response.ok) {
    const payload = await errorPayload(response);
    throw new ApiError(
      response.status,
      payload,
      errorMessage(payload, response.status),
    );
  }
  return response.json() as Promise<T>;
};

const queryString = (filters: PushEvaluatorFilters): string => {
  const query = new URLSearchParams();
  Object.entries(filters).forEach(([key, value]) => {
    if (value !== undefined && value !== '') query.set(key, String(value));
  });
  return query.toString();
};

export const listPushEvaluators = (
  projectId: string,
  filters: PushEvaluatorFilters = {},
): Promise<PushEvaluatorCatalogV1> => request(
  `${base(projectId)}/push-evaluators?${queryString(filters)}`,
);

export const getPushEvaluator = (
  projectId: string,
  evaluatorCode: string,
): Promise<PushEvaluatorDetailV1> => request(
  `${base(projectId)}/push-evaluators/${encodeURIComponent(evaluatorCode)}`,
);

export const getPushEvaluatorVersion = (
  projectId: string,
  evaluatorCode: string,
  policyVersion: string,
): Promise<PushEvaluatorDetailV1> => request(
  `${base(projectId)}/push-evaluators/${encodeURIComponent(evaluatorCode)}`
    + `/versions/${encodeURIComponent(policyVersion)}`,
);

export const getPushEvaluatorUsages = (
  projectId: string,
  evaluatorCode: string,
): Promise<PushEvaluatorUsageV1> => request(
  `${base(projectId)}/push-evaluators/${encodeURIComponent(evaluatorCode)}`
    + '/usages',
);

export const getPushEvaluatorCapabilities = (
  projectId: string,
): Promise<PushEvaluatorCapabilitiesV1> => request(
  `${base(projectId)}/push-evaluator-capabilities`,
);

export const listPushEvaluatorExecutions = (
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

export const getPushEvaluatorExecution = (
  projectId: string,
  evaluatorCode: string,
  runId: string,
): Promise<PushEvaluatorExecutionDetailV1> => request(
  `${base(projectId)}/push-evaluators/${encodeURIComponent(evaluatorCode)}`
    + `/executions/${encodeURIComponent(runId)}`,
);
