import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  createPushProfileDraft,
  createPushProfileVersionDraft,
  createPushProjectDictionaryDraft,
  deletePushProjectDictionaryDraft,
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
  allowances: {
    emojiAllowed: true, discountsAllowed: true, freeDeliveryAllowed: true, limitedUrgencyAllowed: false,
  },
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
        headers: expect.objectContaining({
          'Idempotency-Key': 'create-key',
          'Content-Type': 'application/json',
        }),
      }),
    );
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
        headers: expect.objectContaining({ 'If-Match': '"push-profile-draft-v1-3"' }),
        body: JSON.stringify({ form }),
      }),
    );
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
        headers: expect.objectContaining({
          'Idempotency-Key': 'next-version-key',
        }),
      }),
    );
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
        headers: expect.objectContaining({
          'Content-Type': 'application/json',
        }),
      }),
    );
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
        headers: expect.objectContaining({
          'If-Match': '"push-project-dictionary-draft-7"',
          'Idempotency-Key': 'reference-publish-key',
        }),
      }),
    );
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
        headers: expect.objectContaining({
          'If-Match': '"push-project-dictionary-draft-7"',
        }),
      }),
    );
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
        headers: expect.objectContaining({
          'If-Match': '"push-project-dictionary-draft-1"',
        }),
        body: JSON.stringify({
          displayName: 'Обновлённый словарь проекта',
          description: 'Новое описание из редактора справочника.',
          entries: [],
        }),
      }),
    );
  });

});
