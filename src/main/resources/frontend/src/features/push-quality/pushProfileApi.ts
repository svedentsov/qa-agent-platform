import { ApiError, buildIdentityHeaders } from '../../api';
import type {
  PushProfileCapabilities as GeneratedPushProfileCapabilities,
  PushProfileCatalog as GeneratedPushProfileCatalog,
  PushProfileDraft as GeneratedPushProfileDraft,
  PushProfileEvaluatorBinding as GeneratedPushProfileEvaluatorBinding,
  PushProfileFamilySummary as GeneratedPushProfileFamily,
  PushProfileForm as GeneratedPushProfileForm,
  PushProfileOperationCode as GeneratedPushProfileOperationCode,
  PushScoreFormulaDefinition as GeneratedPushScoreFormulaDefinition,
  PushScoreFormulaPreview as GeneratedPushScoreFormulaPreview,
  PushScoreFormulaSnapshot as GeneratedPushScoreFormulaSnapshot,
  PushProfileValidationIssue as GeneratedPushProfileValidationIssue,
  PushProfileVersion as GeneratedPushProfileVersion,
  PushProfileVersionDetail as GeneratedPushProfileVersionDetail,
} from './pushQualityApiContract.generated';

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
export type PushScoreFormulaPreview = GeneratedPushScoreFormulaPreview;
export type PushScoreFormulaSnapshot = GeneratedPushScoreFormulaSnapshot;
export type PushProfileCatalog = GeneratedPushProfileCatalog;
export type PushProfileOperationCode = GeneratedPushProfileOperationCode;
export type PushProfileCapabilities = GeneratedPushProfileCapabilities;
export type PushProfileValidationIssue = GeneratedPushProfileValidationIssue;
export type PushProfileDraft = GeneratedPushProfileDraft;
export type PushProfileFamily = GeneratedPushProfileFamily;
export type PushProfileVersion = GeneratedPushProfileVersion;
export type PushProfileVersionDetail = GeneratedPushProfileVersionDetail;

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
  const response = await fetch(path, {
    ...init,
    headers: {
      Accept: 'application/json',
      ...(init.body === undefined ? {} : { 'Content-Type': 'application/json' }),
      ...buildIdentityHeaders(path),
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

export const createPushProfileIdempotencyKey = (operation: string): string => {
  const suffix = globalThis.crypto?.randomUUID?.()
    ?? `${Date.now()}-${Math.random().toString(16).slice(2)}`;
  return `push-profile-v1-${operation}-${suffix}`;
};

export const getPushProfileCatalog = async (projectId: string) => (
  (await request<PushProfileCatalog>(
    `${profileBase(projectId)}/push-evaluation-profile-catalog`,
  )).data
);

export const getPushProfileCapabilities = async (projectId: string) => (
  (await request<PushProfileCapabilities>(
    `${profileBase(projectId)}/push-evaluation-profile-capabilities`,
  )).data
);

export const listPushProfileFamilies = async (
  projectId: string,
  limit = 50,
  offset = 0,
) => (await request<PushProfileFamily[]>(
  `${profileBase(projectId)}/push-evaluation-profile-families?limit=${limit}&offset=${offset}`,
)).data;

export const createPushProfileDraft = async (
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

export const createPushProfileVersionDraft = async (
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

export const getPushProfileDraft = async (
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

export const updatePushProfileDraft = async (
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

export const previewPushProfileScoreFormula = async (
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

export const validatePushProfileDraft = (
  projectId: string,
  draftId: string,
  etag: string,
  idempotencyKey: string,
) => profileDraftCommand('validate', projectId, draftId, etag, idempotencyKey);

export const abandonPushProfileDraft = (
  projectId: string,
  draftId: string,
  etag: string,
  idempotencyKey: string,
) => profileDraftCommand('abandon', projectId, draftId, etag, idempotencyKey);

export const publishPushProfileDraft = async (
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

export const listPushProfileVersions = async (
  projectId: string,
  familyId: string,
  limit = 50,
  offset = 0,
) => (await request<PushProfileVersion[]>(
  `${profileBase(projectId)}/push-evaluation-profile-families/${encodeURIComponent(familyId)}/versions?limit=${limit}&offset=${offset}`,
)).data;

export const getPushProfileVersion = async (
  projectId: string,
  familyId: string,
  version: number,
) => (await request<PushProfileVersionDetail>(
  `${profileBase(projectId)}/push-evaluation-profile-families/${encodeURIComponent(familyId)}/versions/${version}`,
)).data;

export const makeDefaultPushProfileVersion = async (
  projectId: string,
  familyId: string,
  version: number,
  idempotencyKey: string,
) => (await request<PushProfileVersion>(
  `${profileBase(projectId)}/push-evaluation-profile-families/${encodeURIComponent(familyId)}/versions/${version}/make-default`,
  { method: 'POST', headers: idempotencyHeaders(idempotencyKey) },
)).data;

export const retirePushProfileVersion = async (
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

export const listPushProjectDictionaries = async (projectId: string) => (
  (await request<PushProjectDictionaryState[]>(
    `${profileBase(projectId)}/push-project-dictionaries`,
  )).data
);

export const createPushProjectDictionaryDraft = async (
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

export const updatePushProjectDictionaryDraft = async (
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

export const deletePushProjectDictionaryDraft = async (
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

export const publishPushProjectDictionaryDraft = async (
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

export const listPushProjectDictionaryVersions = async (
  projectId: string,
  type: PushProjectDictionaryType,
) => (await request<PushProjectDictionaryVersion[]>(
  `${profileBase(projectId)}/push-project-dictionary-versions/${type}`,
)).data;
