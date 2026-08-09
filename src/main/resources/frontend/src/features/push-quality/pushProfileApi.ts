import { ApiError, buildIdentityHeaders } from '../../api';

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

export interface PushProfileScope {
  campaignTypes: Array<'PROMO' | 'SERVICE' | 'WINBACK'>;
  locales: ['ru-RU'];
  platforms: Array<'ANDROID' | 'IOS' | 'WEB'>;
  providers: Array<'FCM' | 'APNS' | 'HUAWEI'>;
}

export interface PushProfileEvaluatorBinding {
  evaluatorCode: string;
  evaluatorVersionId: string;
}

export interface PushProfileForm {
  schemaVersion: string;
  name: string;
  description: string | null;
  preset: 'RECOMMENDED' | 'PROMO' | 'SERVICE' | 'WINBACK';
  scope: PushProfileScope;
  allowances: {
    emojiAllowed: boolean;
    discountsAllowed: boolean;
    freeDeliveryAllowed: boolean;
    limitedUrgencyAllowed: boolean;
  };
  evaluatorBindings: PushProfileEvaluatorBinding[];
}

export interface PushProfileCatalog {
  contractVersion: string;
  catalogVersion: string;
  formSchemaVersion: string;
  profileSchemaVersion: string;
  locale: string;
  readOnly: boolean;
  arbitraryJsonAccepted: false;
}

export type PushProfileOperationCode =
  | 'READ_CATALOG'
  | 'EDIT_PROFILE'
  | 'PUBLISH_PROFILE'
  | 'EDIT_PROJECT_DICTIONARIES';

export interface PushProfileCapabilities {
  projectId: string;
  contractVersion: string;
  profileSchemaVersion: string;
  readOnly: boolean;
  operations: Array<{
    code: PushProfileOperationCode;
    implemented: boolean;
    permissionRegistered: boolean;
    authorized: boolean;
    allowed: boolean;
    requiredPermission: string;
    reasonCode: string;
  }>;
}

export interface PushProfileValidationIssue {
  severity: 'ERROR' | 'WARNING';
  code: string;
  fieldPath: string;
  message: string;
  correction: string;
}

export interface PushProfileDraft {
  id: string;
  projectId: string;
  profileFamilyId: string;
  status: 'DRAFT' | 'PUBLISHED' | 'ABANDONED';
  revision: number;
  form: PushProfileForm;
  validationState: 'DIRTY' | 'VALID' | 'INVALID';
  validationIssues: PushProfileValidationIssue[];
  configFingerprint: string | null;
  createdBy: string;
  createdAt: string;
  updatedBy: string;
  updatedAt: string;
}

export interface PushProfileFamily {
  profileFamilyId: string;
  name: string;
  description: string | null;
  status: 'DRAFT' | 'PUBLISHED' | 'RETIRED' | 'ABANDONED';
  draftId: string | null;
  draftRevision: number | null;
  latestProfileId: string | null;
  latestVersion: number | null;
  defaultProfile: boolean;
  updatedAt: string;
  updatedBy: string;
}

export interface PushProfileVersion {
  profileFamilyId: string;
  profileId: string;
  version: number;
  name: string;
  description: string | null;
  availabilityStatus: 'PUBLISHED' | 'RETIRED';
  defaultProfile: boolean;
  configFingerprint: string;
  policy: Record<string, unknown>;
  score: {
    definitionVersion: string;
    reducerVersion: string;
    formulaCode: string;
    weights: Record<string, number>;
    rowThreshold: number;
    batchThreshold: number;
    reaction: string;
    requestedAiMode: string;
  };
  publishedBy: string;
  publishedAt: string;
  retiredBy: string | null;
  retiredAt: string | null;
  retirementReasonCode: string | null;
}

export interface PushProfileVersionDetail {
  version: PushProfileVersion;
  form: PushProfileForm;
  formFingerprint: string;
  centralReferences: Array<{
    type: PushProfileReferenceType;
    version: string;
    referenceDigest: string;
  }>;
  projectReferences: Array<{
    type: PushProfileReferenceType;
    referenceVersionId: string;
    version: number;
    referenceDigest: string;
  }>;
}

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
  version: number;
  status: 'PUBLISHED' | 'RETIRED';
  entries: PushProjectDictionaryEntry[];
  contentDigest: string;
  publishedBy: string;
  publishedAt: string;
}

export interface PushProjectDictionaryState {
  type: PushProjectDictionaryType;
  editor: 'CHIPS' | 'TWO_COLUMN_TABLE';
  draft: PushProjectDictionaryDraft | null;
  latestPublished: PushProjectDictionaryVersion | null;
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
  entries: PushProjectDictionaryEntry[],
  idempotencyKey: string,
): Promise<PushProfileEnvelope<PushProjectDictionaryDraft>> => {
  const response = await request<PushProjectDictionaryDraft>(
    `${profileBase(projectId)}/push-project-dictionary-drafts`,
    {
      method: 'POST',
      headers: idempotencyHeaders(idempotencyKey),
      body: JSON.stringify({ type, baseVersionId, entries }),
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
  entries: PushProjectDictionaryEntry[],
): Promise<PushProfileEnvelope<PushProjectDictionaryDraft>> => {
  const response = await request<PushProjectDictionaryDraft>(
    `${profileBase(projectId)}/push-project-dictionary-drafts/${encodeURIComponent(draftId)}`,
    {
      method: 'PATCH',
      headers: { 'If-Match': etag },
      body: JSON.stringify({ entries }),
    },
  );
  return {
    resource: response.data,
    etag: response.etag ?? dictionaryEtag(response.data.revision),
  };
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
