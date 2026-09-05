import { ApiError } from '../../api';
import {
  createPushQualityRawRequest,
  pushQualityPlatformTransport,
} from './platform/pushQualityPlatformTransport';
import type {
  PushProfileAuditPage as GeneratedPushProfileAuditPage,
  PushProfileCapabilities as GeneratedPushProfileCapabilities,
  PushProfileCatalog as GeneratedPushProfileCatalog,
  PushProfileDraft as GeneratedPushProfileDraft,
  PushProfileEvaluatorBinding as GeneratedPushProfileEvaluatorBinding,
  PushProfileFamilySummary as GeneratedPushProfileFamily,
  PushProfileForm as GeneratedPushProfileForm,
  PushProfileOperationCode as GeneratedPushProfileOperationCode,
  PreviewPushScoreFormulaRequest as GeneratedPreviewPushScoreFormulaRequest,
  PushBatchDecisionPolicy as GeneratedPushBatchDecisionPolicy,
  PushRowVerdictBand as GeneratedPushRowVerdictBand,
  PushScoreDecisionPolicy as GeneratedPushScoreDecisionPolicy,
  PushScoreDecisionPolicySnapshot as GeneratedPushScoreDecisionPolicySnapshot,
  PushScoreFloorRule as GeneratedPushScoreFloorRule,
  PushScoreThresholdOperator as GeneratedPushScoreThresholdOperator,
  PushScoreFormulaDefinition as GeneratedPushScoreFormulaDefinition,
  PushScoreBandOverride as GeneratedPushScoreBandOverride,
  PushScoreBandScope as GeneratedPushScoreBandScope,
  PushScoreFormulaPreview as GeneratedPushScoreFormulaPreview,
  PushScoreFormulaSnapshot as GeneratedPushScoreFormulaSnapshot,
  PushProfileValidationIssue as GeneratedPushProfileValidationIssue,
  PushProfileVersion as GeneratedPushProfileVersion,
  PushProfileVersionDetail as GeneratedPushProfileVersionDetail,
} from './pushQualityApiContract.generated';
import type {
  PushDecisionScenarioPreview,
} from './pushProfileDecisionPreview';
import { requirePushDecisionScenarioPreview } from './pushProfileDecisionPreview';
import type { PushQualityTransport } from './platform/PushQualityHost';

export type PushProjectDictionaryType =
  | 'COUNTRY_POLICY'
  | 'HOLIDAY_POLICY'
  | 'LEGAL_REFERENCE'
  | 'EMOJI_COMPATIBILITY_POLICY'
  | 'PRODUCT_CATALOG'
  | 'EDITORIAL_LEXICON'
  | 'PAIN_WORD_LIST'
  | 'BRAND_DICTIONARY'
  | 'WORD_REPLACEMENTS'
  | 'EXCEPTIONS'
  | 'EMOJI_ALLOWLIST';

export type PushProfileReferenceType = PushProjectDictionaryType;

export type PushProfileEvaluatorBinding = GeneratedPushProfileEvaluatorBinding;
export type PushProfileForm = GeneratedPushProfileForm;
export type PushScoreFormulaDefinition = GeneratedPushScoreFormulaDefinition;
export type PushScoreBandOverride = GeneratedPushScoreBandOverride;
export type PushScoreBandScope = GeneratedPushScoreBandScope;
export type PushScoreFormulaPreview = GeneratedPushScoreFormulaPreview;
export type PushScoreFormulaSnapshot = GeneratedPushScoreFormulaSnapshot;
export type PushProfileCatalog = GeneratedPushProfileCatalog;
export type PushProfileOperationCode = GeneratedPushProfileOperationCode;
export type PushProfileCapabilities = GeneratedPushProfileCapabilities;
export type PushProfileValidationIssue = GeneratedPushProfileValidationIssue;
export type PushProfileDraft = GeneratedPushProfileDraft;
export type PushProfileFamily = GeneratedPushProfileFamily;
export type PushProfileAuditPage = GeneratedPushProfileAuditPage;
export type PushProfileVersion = GeneratedPushProfileVersion;
export type PushProfileVersionDetail = GeneratedPushProfileVersionDetail;
export type PushBatchDecisionPolicy = GeneratedPushBatchDecisionPolicy;
export type PushRowVerdictBand = GeneratedPushRowVerdictBand;
export type PushScoreDecisionPolicy = GeneratedPushScoreDecisionPolicy;
export type PushScoreDecisionPolicySnapshot = GeneratedPushScoreDecisionPolicySnapshot;
export type PushScoreFloorRule = GeneratedPushScoreFloorRule;
export type PushScoreThresholdOperator = GeneratedPushScoreThresholdOperator;
export type {
  PushScoreDecisionVerdict,
  PushScoreFloorScope,
} from './pushProfileDecisionPolicy';

export interface PushProjectDictionaryEntry {
  entryId: string;
  term: string;
  value: string | null;
  note: string | null;
}

export interface PushProjectDictionaryDraft {
  id: string;
  projectId: string;
  type: PushProjectDictionaryType;
  displayName: string;
  description: string;
  baseVersionId: string | null;
  status: 'DRAFT' | 'PUBLISHED' | 'ABANDONED';
  revision: number;
  entries: PushProjectDictionaryEntry[];
  contentDigest: string;
  createdBy: string;
  createdAt: string;
  updatedBy: string;
  updatedAt: string;
}

export interface PushProjectDictionaryVersion {
  id: string;
  projectId: string;
  type: PushProjectDictionaryType;
  displayName: string;
  description: string;
  version: number;
  status: 'PUBLISHED' | 'RETIRED';
  entries: PushProjectDictionaryEntry[];
  contentDigest: string;
  publishedBy: string;
  publishedAt: string;
}

export interface PushProjectDictionaryEvaluatorUsage {
  type: PushProjectDictionaryType;
  evaluatorCode: string;
  evaluatorLabel: string;
  lifecycleState: 'DRAFT' | 'ACTIVE' | 'ARCHIVED';
  versionId: string;
  version: number;
  current: boolean;
  production: boolean;
}

export interface PushProjectDictionaryState {
  type: PushProjectDictionaryType;
  editor: 'CHIPS' | 'TWO_COLUMN_TABLE';
  draft: PushProjectDictionaryDraft | null;
  latestPublished: PushProjectDictionaryVersion | null;
  evaluatorUsages: PushProjectDictionaryEvaluatorUsage[];
}

export type PushProfileEnvelope<T> = { resource: T; etag: string };

const profileBase = (projectId: string) => (
  `/api/v1/projects/${encodeURIComponent(projectId)}`
);

export const createPushProfileApi = (transport: PushQualityTransport) => {
  const rawRequest = createPushQualityRawRequest(transport);

  const readError = async (response: Response): Promise<unknown> => {
    const body = await response.text();
    if (!body) return { message: `HTTP ${response.status}` };
    try {
      return JSON.parse(body) as unknown;
    } catch {
      return { message: body };
    }
  };

  const errorText = (body: unknown, fallback: string): string => {
    if (typeof body === 'object' && body) {
      const record = body as Record<string, unknown>;
      for (const key of ['detail', 'message', 'error', 'title']) {
        if (typeof record[key] === 'string' && record[key]) {
          return String(record[key]);
        }
      }
    }
    return fallback;
  };

  const request = async <T>(path: string, init: RequestInit = {}): Promise<{
    data: T;
    etag: string | null;
  }> => {
    const response = await rawRequest(path, {
      ...init,
      headers: {
        Accept: 'application/json',
        ...(init.body === undefined ? {} : { 'Content-Type': 'application/json' }),
        ...init.headers,
      },
    });
    if (!response.ok) {
      const body = await readError(response);
      throw new ApiError(
        response.status,
        body,
        errorText(body, `Ошибка запроса профиля: HTTP ${response.status}`),
      );
    }
    return {
      data: response.status === 204 ? undefined as T : await response.json() as T,
      etag: response.headers.get('etag'),
    };
  };

  const draftEtag = (revision: number) => `"push-profile-draft-v1-${revision}"`;
  const dictionaryEtag = (revision: number) => (
    `"push-project-dictionary-draft-${revision}"`
  );
  const idempotencyHeaders = (key: string): HeadersInit => ({
    'Idempotency-Key': key,
  });

  const createPushProfileIdempotencyKey = (operation: string): string => {
    const suffix = globalThis.crypto?.randomUUID?.()
      ?? `${Date.now()}-${Math.random().toString(16).slice(2)}`;
    return `push-profile-v1-${operation}-${suffix}`;
  };

  const getPushProfileCatalog = async (projectId: string) => (
    (await request<PushProfileCatalog>(
      `${profileBase(projectId)}/push-evaluation-profile-catalog`,
    )).data
  );

  const getPushProfileCapabilities = async (projectId: string) => (
    (await request<PushProfileCapabilities>(
      `${profileBase(projectId)}/push-evaluation-profile-capabilities`,
    )).data
  );

  const listPushProfileFamilies = async (
    projectId: string,
    limit = 50,
    offset = 0,
  ) => (await request<PushProfileFamily[]>(
    `${profileBase(projectId)}/push-evaluation-profile-families?limit=${limit}&offset=${offset}`,
  )).data;

  const deletePushProfileFamily = async (
    projectId: string,
    familyId: string,
    idempotencyKey: string,
  ): Promise<void> => {
    await request<void>(
      `${profileBase(projectId)}/push-evaluation-profile-families/${encodeURIComponent(familyId)}`,
      {
        method: 'DELETE',
        headers: idempotencyHeaders(idempotencyKey),
      },
    );
  };

  const createPushProfileDraft = async (
    projectId: string,
    presetCode: PushProfileForm['preset'],
    idempotencyKey: string,
  ): Promise<PushProfileEnvelope<PushProfileDraft>> => {
    const response = await request<PushProfileDraft>(
      `${profileBase(projectId)}/push-evaluation-profile-drafts`,
      {
        method: 'POST',
        headers: idempotencyHeaders(idempotencyKey),
        body: JSON.stringify({ presetCode }),
      },
    );
    return {
      resource: response.data,
      etag: response.etag ?? draftEtag(response.data.revision),
    };
  };

  const createPushProfileVersionDraft = async (
    projectId: string,
    familyId: string,
    version: number,
    idempotencyKey: string,
  ): Promise<PushProfileEnvelope<PushProfileDraft>> => {
    const response = await request<PushProfileDraft>(
      `${profileBase(projectId)}/push-evaluation-profile-families/${encodeURIComponent(familyId)}`
      + `/versions/${version}/drafts`,
      {
        method: 'POST',
        headers: idempotencyHeaders(idempotencyKey),
      },
    );
    return {
      resource: response.data,
      etag: response.etag ?? draftEtag(response.data.revision),
    };
  };

  const reopenPushProfileAbandonedDraft = async (
    projectId: string,
    familyId: string,
    idempotencyKey: string,
  ): Promise<PushProfileEnvelope<PushProfileDraft>> => {
    const response = await request<PushProfileDraft>(
      `${profileBase(projectId)}/push-evaluation-profile-families/${encodeURIComponent(familyId)}/drafts`,
      {
        method: 'POST',
        headers: idempotencyHeaders(idempotencyKey),
      },
    );
    return {
      resource: response.data,
      etag: response.etag ?? draftEtag(response.data.revision),
    };
  };

  const getPushProfileDraft = async (
    projectId: string,
    draftId: string,
  ): Promise<PushProfileEnvelope<PushProfileDraft>> => {
    const response = await request<PushProfileDraft>(
      `${profileBase(projectId)}/push-evaluation-profile-drafts/${encodeURIComponent(draftId)}`,
    );
    return {
      resource: response.data,
      etag: response.etag ?? draftEtag(response.data.revision),
    };
  };

  const updatePushProfileDraft = async (
    projectId: string,
    draftId: string,
    etag: string,
    form: PushProfileForm,
  ): Promise<PushProfileEnvelope<PushProfileDraft>> => {
    const response = await request<PushProfileDraft>(
      `${profileBase(projectId)}/push-evaluation-profile-drafts/${encodeURIComponent(draftId)}`,
      {
        method: 'PATCH',
        headers: { 'If-Match': etag },
        body: JSON.stringify({ form }),
      },
    );
    return {
      resource: response.data,
      etag: response.etag ?? draftEtag(response.data.revision),
    };
  };

  const previewPushProfileScoreFormula = async (
    projectId: string,
    formula: PushScoreFormulaDefinition,
    evaluatorScores: Record<string, number>,
  ): Promise<PushScoreFormulaPreview> => (await request<PushScoreFormulaPreview>(
    `${profileBase(projectId)}/push-evaluation-profile-score-formula/preview`,
    {
      method: 'POST',
      body: JSON.stringify({ formula, evaluatorScores }),
    },
  )).data;

  /** Calls the generated policy-scenario branch of the shared preview endpoint. */
  const previewPushProfileDecisionScenario = async (
    projectId: string,
    scenarioRequest: Extract<
      GeneratedPreviewPushScoreFormulaRequest,
      { decisionPolicy: GeneratedPushScoreDecisionPolicy }
    >,
  ): Promise<PushDecisionScenarioPreview> => {
    const response = await request<GeneratedPushScoreFormulaPreview>(
      `${profileBase(projectId)}/push-evaluation-profile-score-formula/preview`,
      {
        method: 'POST',
        body: JSON.stringify(scenarioRequest),
      },
    );
    return requirePushDecisionScenarioPreview(response.data);
  };

  const profileDraftCommand = async (
    operation: 'validate' | 'abandon',
    projectId: string,
    draftId: string,
    etag: string,
    idempotencyKey: string,
  ): Promise<PushProfileEnvelope<PushProfileDraft>> => {
    const response = await request<PushProfileDraft>(
      `${profileBase(projectId)}/push-evaluation-profile-drafts/${encodeURIComponent(draftId)}/${operation}`,
      {
        method: 'POST',
        headers: { 'If-Match': etag, ...idempotencyHeaders(idempotencyKey) },
      },
    );
    return {
      resource: response.data,
      etag: response.etag ?? draftEtag(response.data.revision),
    };
  };

  const validatePushProfileDraft = (
    projectId: string,
    draftId: string,
    etag: string,
    idempotencyKey: string,
  ) => profileDraftCommand('validate', projectId, draftId, etag, idempotencyKey);

  const abandonPushProfileDraft = (
    projectId: string,
    draftId: string,
    etag: string,
    idempotencyKey: string,
  ) => profileDraftCommand('abandon', projectId, draftId, etag, idempotencyKey);

  const publishPushProfileDraft = async (
    projectId: string,
    draftId: string,
    etag: string,
    idempotencyKey: string,
  ) => (await request<PushProfileVersion>(
    `${profileBase(projectId)}/push-evaluation-profile-drafts/${encodeURIComponent(draftId)}/publish`,
    {
      method: 'POST',
      headers: { 'If-Match': etag, ...idempotencyHeaders(idempotencyKey) },
    },
  )).data;

  const listPushProfileVersions = async (
    projectId: string,
    familyId: string,
    limit = 50,
    offset = 0,
    signal?: AbortSignal,
  ) => (await request<PushProfileVersion[]>(
    `${profileBase(projectId)}/push-evaluation-profile-families/${encodeURIComponent(familyId)}/versions?limit=${limit}&offset=${offset}`,
    { signal },
  )).data;

  const listAllPushProfileVersions = async (
    projectId: string,
    familyId: string,
    signal?: AbortSignal,
  ): Promise<PushProfileVersion[]> => {
    const pageSize = 200;
    const versions: PushProfileVersion[] = [];
    for (let offset = 0;;offset += pageSize) {
      const page = await listPushProfileVersions(projectId, familyId, pageSize, offset, signal);
      versions.push(...page);
      if (page.length < pageSize) return versions;
    }
  };

  const listPushProfileAudits = async (
    projectId: string,
    familyId: string,
    page = 0,
    size = 20,
    signal?: AbortSignal,
  ): Promise<PushProfileAuditPage> => (await request<PushProfileAuditPage>(
    `${profileBase(projectId)}/push-evaluation-profile-families/${encodeURIComponent(familyId)}/audits?page=${page}&size=${size}`,
    { signal },
  )).data;

  const getPushProfileVersion = async (
    projectId: string,
    familyId: string,
    version: number,
  ) => (await request<PushProfileVersionDetail>(
    `${profileBase(projectId)}/push-evaluation-profile-families/${encodeURIComponent(familyId)}/versions/${version}`,
  )).data;

  const makeDefaultPushProfileVersion = async (
    projectId: string,
    familyId: string,
    version: number,
    idempotencyKey: string,
  ) => (await request<PushProfileVersion>(
    `${profileBase(projectId)}/push-evaluation-profile-families/${encodeURIComponent(familyId)}/versions/${version}/make-default`,
    { method: 'POST', headers: idempotencyHeaders(idempotencyKey) },
  )).data;

  const retirePushProfileVersion = async (
    projectId: string,
    familyId: string,
    version: number,
    reasonCode: string,
    idempotencyKey: string,
  ) => (await request<PushProfileVersion>(
    `${profileBase(projectId)}/push-evaluation-profile-families/${encodeURIComponent(familyId)}/versions/${version}/retire`,
    {
      method: 'POST',
      headers: idempotencyHeaders(idempotencyKey),
      body: JSON.stringify({ reasonCode }),
    },
  )).data;

  const listPushProjectDictionaries = async (projectId: string) => (
    (await request<PushProjectDictionaryState[]>(
      `${profileBase(projectId)}/push-project-dictionaries`,
    )).data
  );

  const createPushProjectDictionaryDraft = async (
    projectId: string,
    type: PushProjectDictionaryType,
    baseVersionId: string | null,
    displayName: string,
    description: string,
    entries: PushProjectDictionaryEntry[],
    idempotencyKey: string,
  ): Promise<PushProfileEnvelope<PushProjectDictionaryDraft>> => {
    const response = await request<PushProjectDictionaryDraft>(
      `${profileBase(projectId)}/push-project-dictionary-drafts`,
      {
        method: 'POST',
        headers: idempotencyHeaders(idempotencyKey),
        body: JSON.stringify({
          type,
          baseVersionId,
          displayName,
          description,
          entries,
        }),
      },
    );
    return {
      resource: response.data,
      etag: response.etag ?? dictionaryEtag(response.data.revision),
    };
  };

  const updatePushProjectDictionaryDraft = async (
    projectId: string,
    draftId: string,
    etag: string,
    displayName: string,
    description: string,
    entries: PushProjectDictionaryEntry[],
  ): Promise<PushProfileEnvelope<PushProjectDictionaryDraft>> => {
    const response = await request<PushProjectDictionaryDraft>(
      `${profileBase(projectId)}/push-project-dictionary-drafts/${encodeURIComponent(draftId)}`,
      {
        method: 'PATCH',
        headers: { 'If-Match': etag },
        body: JSON.stringify({ displayName, description, entries }),
      },
    );
    return {
      resource: response.data,
      etag: response.etag ?? dictionaryEtag(response.data.revision),
    };
  };

  const deletePushProjectDictionaryDraft = async (
    projectId: string,
    draftId: string,
    etag: string,
  ): Promise<void> => {
    await request<void>(
      `${profileBase(projectId)}/push-project-dictionary-drafts/${encodeURIComponent(draftId)}`,
      {
        method: 'DELETE',
        headers: { 'If-Match': etag },
      },
    );
  };

  const publishPushProjectDictionaryDraft = async (
    projectId: string,
    draftId: string,
    etag: string,
    idempotencyKey: string,
  ) => (await request<PushProjectDictionaryVersion>(
    `${profileBase(projectId)}/push-project-dictionary-drafts/${encodeURIComponent(draftId)}/publish`,
    {
      method: 'POST',
      headers: { 'If-Match': etag, ...idempotencyHeaders(idempotencyKey) },
    },
  )).data;

  const listPushProjectDictionaryVersions = async (
    projectId: string,
    type: PushProjectDictionaryType,
  ) => (await request<PushProjectDictionaryVersion[]>(
    `${profileBase(projectId)}/push-project-dictionary-versions/${type}`,
  )).data;

  return Object.freeze({
    createPushProfileIdempotencyKey,
    getPushProfileCatalog,
    getPushProfileCapabilities,
    listPushProfileFamilies,
    deletePushProfileFamily,
    createPushProfileDraft,
    createPushProfileVersionDraft,
    reopenPushProfileAbandonedDraft,
    getPushProfileDraft,
    updatePushProfileDraft,
    previewPushProfileScoreFormula,
    previewPushProfileDecisionScenario,
    validatePushProfileDraft,
    abandonPushProfileDraft,
    publishPushProfileDraft,
    listPushProfileVersions,
    listAllPushProfileVersions,
    listPushProfileAudits,
    getPushProfileVersion,
    makeDefaultPushProfileVersion,
    retirePushProfileVersion,
    listPushProjectDictionaries,
    createPushProjectDictionaryDraft,
    updatePushProjectDictionaryDraft,
    deletePushProjectDictionaryDraft,
    publishPushProjectDictionaryDraft,
    listPushProjectDictionaryVersions,
  });
};

const defaultPushProfileApi = createPushProfileApi(pushQualityPlatformTransport);
export const {
  createPushProfileIdempotencyKey,
  getPushProfileCatalog,
  getPushProfileCapabilities,
  listPushProfileFamilies,
  deletePushProfileFamily,
  createPushProfileDraft,
  createPushProfileVersionDraft,
  reopenPushProfileAbandonedDraft,
  getPushProfileDraft,
  updatePushProfileDraft,
  previewPushProfileScoreFormula,
  previewPushProfileDecisionScenario,
  validatePushProfileDraft,
  abandonPushProfileDraft,
  publishPushProfileDraft,
  listPushProfileVersions,
  listAllPushProfileVersions,
  listPushProfileAudits,
  getPushProfileVersion,
  makeDefaultPushProfileVersion,
  retirePushProfileVersion,
  listPushProjectDictionaries,
  createPushProjectDictionaryDraft,
  updatePushProjectDictionaryDraft,
  deletePushProjectDictionaryDraft,
  publishPushProjectDictionaryDraft,
  listPushProjectDictionaryVersions,
} = defaultPushProfileApi;
