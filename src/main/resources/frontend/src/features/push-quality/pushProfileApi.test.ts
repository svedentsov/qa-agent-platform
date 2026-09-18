import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  createPushProfileDraft,
  createPushProfileVersionDraft,
  createPushProjectDictionaryDraft,
  deletePushProjectDictionaryDraft,
  deletePushProfileFamily,
  listAllPushProfileVersions,
  listPushProfileAudits,
  previewPushProfileScoreFormula,
  publishPushProjectDictionaryDraft,
  updatePushProjectDictionaryDraft,
  updatePushProfileDraft,
  type PushProfileDraft,
  type PushProfileForm,
  type PushScoreFormulaDefinition,
  type PushProjectDictionaryVersion,
} from './pushProfileApi';

const projectId = '10000000-0000-0000-0000-000000000001';
const draftId = '20000000-0000-0000-0000-000000000001';

const jsonResponse = (body: unknown, init: ResponseInit = {}) => new Response(
  JSON.stringify(body),
  {
    status: 200,
    headers: { 'Content-Type': 'application/json', ...init.headers },
    ...init,
  },
);

const form = {
  schemaVersion: 'push-evaluation-profile-v1',
  name: 'Профиль проверок',
  description: null,
  preset: 'RECOMMENDED',
  evaluatorBindings: [{
    evaluatorCode: 'TITLE_LENGTH',
    evaluatorVersionId: '40000000-0000-4000-8000-000000000001',
  }],
} as unknown as PushProfileForm;

const draft = {
  id: draftId,
  projectId,
  profileFamilyId: '30000000-0000-0000-0000-000000000001',
  status: 'DRAFT',
  revision: 3,
  form,
  validationState: 'DIRTY',
  validationIssues: [],
  configFingerprint: null,
  createdBy: 'owner',
  createdAt: '2026-08-04T00:00:00Z',
  updatedBy: 'owner',
  updatedAt: '2026-08-04T00:00:00Z',
} satisfies PushProfileDraft;

const scoreFormula = {
  schemaVersion: 'push-profile-score-formula-v2',
  reducer: 'WEIGHTED_MEAN',
  groups: [{ groupId: 'QUALITY', label: 'Качество', weight: 100, order: 0 }],
  evaluatorWeights: [{
    evaluatorCode: 'TITLE_LENGTH',
    evaluatorVersionId: '40000000-0000-4000-8000-000000000001',
    groupId: 'QUALITY',
    weight: 100,
  }],
  missingResultPolicy: 'EXCLUDE_WITH_COVERAGE',
  minimumCoverage: 1,
  displayBands: [{
    bandCode: 'GOOD', label: 'Хорошо', lowerInclusive: 0,
    upperExclusive: 1, colorToken: 'quality-good',
  }],
  roundingPolicy: { mode: 'HALF_UP', displayScale: 1 },
} satisfies PushScoreFormulaDefinition;

describe('push profile API v1', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  it('requests a scoped audit page and passes cancellation through', async () => {
    const response = { projectId, profileFamilyId: 'family/1', page: 2, size: 20, totalItems: 0, totalPages: 0, items: [] };
    const fetchMock = vi.fn().mockResolvedValue(jsonResponse(response));
    vi.stubGlobal('fetch', fetchMock);
    const signal = new AbortController().signal;
    await expect(listPushProfileAudits(projectId, 'family/1', 2, 20, signal)).resolves.toEqual(response);
    expect(fetchMock).toHaveBeenCalledWith(
      `/api/v1/projects/${projectId}/push-evaluation-profile-families/family%2F1/audits?page=2&size=20`,
      expect.objectContaining({ signal }),
    );
  });

  it('does not disguise a denied audit request as an empty page', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(jsonResponse({ message: 'Forbidden' }, { status: 403 })));
    await expect(listPushProfileAudits(projectId, 'family-1')).rejects.toMatchObject({ status: 403 });
  });

  it('loads version history beyond the first server page', async () => {
    const familyId = '30000000-0000-0000-0000-000000000001';
    const firstPage = Array.from({ length: 200 }, (_, index) => ({ version: 201 - index }));
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(jsonResponse(firstPage))
      .mockResolvedValueOnce(jsonResponse([{ version: 1 }]));
    vi.stubGlobal('fetch', fetchMock);

    const history = await listAllPushProfileVersions(projectId, familyId);

    expect(history).toHaveLength(201);
    expect(history.at(-1)).toEqual({ version: 1 });
    expect(fetchMock.mock.calls.map(([url]) => url)).toEqual([
      `/api/v1/projects/${projectId}/push-evaluation-profile-families/${familyId}/versions?limit=200&offset=0`,
      `/api/v1/projects/${projectId}/push-evaluation-profile-families/${familyId}/versions?limit=200&offset=200`,
    ]);
  });

  it('creates through the public v1 boundary and preserves ETag', async () => {
    const fetchMock = vi.fn().mockResolvedValue(jsonResponse(draft, {
      status: 201,
      headers: { ETag: '"push-profile-draft-v1-3"' },
    }));
    vi.stubGlobal('fetch', fetchMock);

    await expect(createPushProfileDraft(
      projectId,
      'RECOMMENDED',
      'create-key',
    )).resolves.toEqual({
      resource: draft,
      etag: '"push-profile-draft-v1-3"',
    });
    expect(fetchMock).toHaveBeenCalledWith(
      `/api/v1/projects/${projectId}/push-evaluation-profile-drafts`,
      expect.objectContaining({
        method: 'POST',
        body: JSON.stringify({ presetCode: 'RECOMMENDED' }),
      }),
    );
    const createHeaders = new Headers(
      (fetchMock.mock.calls[0][1] as RequestInit).headers,
    );
    expect(createHeaders.get('idempotency-key')).toBe('create-key');
    expect(createHeaders.get('content-type')).toBe('application/json');
  });

  it('removes a profile family through the authenticated v1 boundary', async () => {
    const familyId = '30000000-0000-0000-0000-000000000001';
    const fetchMock = vi.fn().mockResolvedValue(new Response(null, { status: 204 }));
    vi.stubGlobal('fetch', fetchMock);

    await deletePushProfileFamily(projectId, familyId, 'remove-family-key');

    expect(fetchMock).toHaveBeenCalledWith(
      `/api/v1/projects/${projectId}/push-evaluation-profile-families/${familyId}`,
      expect.objectContaining({
        method: 'DELETE',
      }),
    );
    expect(new Headers((fetchMock.mock.calls[0][1] as RequestInit).headers)
      .get('idempotency-key')).toBe('remove-family-key');
  });

  it('updates the typed form with If-Match and no JSON editor contract', async () => {
    const updated = { ...draft, revision: 4 };
    const fetchMock = vi.fn().mockResolvedValue(jsonResponse(updated));
    vi.stubGlobal('fetch', fetchMock);

    await updatePushProfileDraft(
      projectId,
      draftId,
      '"push-profile-draft-v1-3"',
      form,
    );
    expect(fetchMock).toHaveBeenCalledWith(
      `/api/v1/projects/${projectId}/push-evaluation-profile-drafts/${draftId}`,
      expect.objectContaining({
        method: 'PATCH',
        body: JSON.stringify({ form }),
      }),
    );
    expect(new Headers((fetchMock.mock.calls[0][1] as RequestInit).headers)
      .get('if-match')).toBe('"push-profile-draft-v1-3"');
  });

  it('creates a successor draft from one immutable published version', async () => {
    const fetchMock = vi.fn().mockResolvedValue(jsonResponse(draft, {
      status: 201,
      headers: { ETag: '"push-profile-draft-v1-3"' },
    }));
    vi.stubGlobal('fetch', fetchMock);

    await expect(createPushProfileVersionDraft(
      projectId,
      draft.profileFamilyId,
      2,
      'next-version-key',
    )).resolves.toEqual({
      resource: draft,
      etag: '"push-profile-draft-v1-3"',
    });
    expect(fetchMock).toHaveBeenCalledWith(
      `/api/v1/projects/${projectId}/push-evaluation-profile-families/${draft.profileFamilyId}`
        + '/versions/2/drafts',
      expect.objectContaining({
        method: 'POST',
      }),
    );
    expect(new Headers((fetchMock.mock.calls[0][1] as RequestInit).headers)
      .get('idempotency-key')).toBe('next-version-key');
  });

  it('previews score formulas through the authenticated backend authority', async () => {
    const preview = {
      contractVersion: 'push-score-formula-preview-v1',
      engineVersion: 'push-weighted-group-score-v1',
      formulaDigest: 'a'.repeat(64),
      score: 0.75,
      displayScore: 75,
      bandCode: 'GOOD',
      groups: [],
      evaluators: [],
    };
    const fetchMock = vi.fn().mockResolvedValue(jsonResponse(preview));
    vi.stubGlobal('fetch', fetchMock);

    await expect(previewPushProfileScoreFormula(
      projectId,
      scoreFormula,
      { TITLE_LENGTH: 0.75 },
    )).resolves.toEqual(preview);
    expect(fetchMock).toHaveBeenCalledWith(
      `/api/v1/projects/${projectId}/push-evaluation-profile-score-formula/preview`,
      expect.objectContaining({
        method: 'POST',
        body: JSON.stringify({
          formula: scoreFormula,
          evaluatorScores: { TITLE_LENGTH: 0.75 },
        }),
      }),
    );
    expect(new Headers((fetchMock.mock.calls[0][1] as RequestInit).headers)
      .get('content-type')).toBe('application/json');
  });

  it('publishes a reference draft manually with the exact draft revision', async () => {
    const version = {
      id: '40000000-0000-0000-0000-000000000001',
      type: 'EDITORIAL_LEXICON',
      version: 2,
    } as PushProjectDictionaryVersion;
    const fetchMock = vi.fn().mockResolvedValue(jsonResponse(version, { status: 201 }));
    vi.stubGlobal('fetch', fetchMock);

    await publishPushProjectDictionaryDraft(
      projectId,
      draftId,
      '"push-project-dictionary-draft-7"',
      'reference-publish-key',
    );
    expect(fetchMock).toHaveBeenCalledWith(
      `/api/v1/projects/${projectId}/push-project-dictionary-drafts/${draftId}/publish`,
      expect.objectContaining({
        method: 'POST',
      }),
    );
    const publishHeaders = new Headers(
      (fetchMock.mock.calls[0][1] as RequestInit).headers,
    );
    expect(publishHeaders.get('if-match')).toBe('"push-project-dictionary-draft-7"');
    expect(publishHeaders.get('idempotency-key')).toBe('reference-publish-key');
  });

  it('abandons a mutable dictionary draft with the exact draft revision', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response(null, { status: 204 }));
    vi.stubGlobal('fetch', fetchMock);

    await deletePushProjectDictionaryDraft(
      projectId,
      draftId,
      '"push-project-dictionary-draft-7"',
    );

    expect(fetchMock).toHaveBeenCalledWith(
      `/api/v1/projects/${projectId}/push-project-dictionary-drafts/${draftId}`,
      expect.objectContaining({
        method: 'DELETE',
      }),
    );
    expect(new Headers((fetchMock.mock.calls[0][1] as RequestInit).headers)
      .get('if-match')).toBe('"push-project-dictionary-draft-7"');
  });

  it('sends authored dictionary presentation metadata on create and update', async () => {
    const dictionaryDraft = {
      id: draftId,
      projectId,
      type: 'EDITORIAL_LEXICON',
      displayName: 'Редакторский словарь проекта',
      description: 'Формулировки, настроенные владельцем проекта.',
      baseVersionId: null,
      status: 'DRAFT',
      revision: 1,
      entries: [],
      contentDigest: 'a'.repeat(64),
      createdBy: 'owner',
      createdAt: '2026-09-01T00:00:00Z',
      updatedBy: 'owner',
      updatedAt: '2026-09-01T00:00:00Z',
    } as const;
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(jsonResponse(dictionaryDraft, {
        status: 201,
        headers: { ETag: '"push-project-dictionary-draft-1"' },
      }))
      .mockResolvedValueOnce(jsonResponse({
        ...dictionaryDraft,
        displayName: 'Обновлённый словарь проекта',
        description: 'Новое описание из редактора справочника.',
        revision: 2,
      }, {
        headers: { ETag: '"push-project-dictionary-draft-2"' },
      }));
    vi.stubGlobal('fetch', fetchMock);

    await createPushProjectDictionaryDraft(
      projectId,
      'EDITORIAL_LEXICON',
      null,
      dictionaryDraft.displayName,
      dictionaryDraft.description,
      [],
      'dictionary-create-key',
    );
    await updatePushProjectDictionaryDraft(
      projectId,
      draftId,
      '"push-project-dictionary-draft-1"',
      'Обновлённый словарь проекта',
      'Новое описание из редактора справочника.',
      [],
    );

    expect(fetchMock).toHaveBeenNthCalledWith(
      1,
      `/api/v1/projects/${projectId}/push-project-dictionary-drafts`,
      expect.objectContaining({
        method: 'POST',
        body: JSON.stringify({
          type: 'EDITORIAL_LEXICON',
          baseVersionId: null,
          displayName: dictionaryDraft.displayName,
          description: dictionaryDraft.description,
          entries: [],
        }),
      }),
    );
    expect(fetchMock).toHaveBeenNthCalledWith(
      2,
      `/api/v1/projects/${projectId}/push-project-dictionary-drafts/${draftId}`,
      expect.objectContaining({
        method: 'PATCH',
        body: JSON.stringify({
          displayName: 'Обновлённый словарь проекта',
          description: 'Новое описание из редактора справочника.',
          entries: [],
        }),
      }),
    );
    expect(new Headers((fetchMock.mock.calls[1][1] as RequestInit).headers)
      .get('if-match')).toBe('"push-project-dictionary-draft-1"');
  });

});
