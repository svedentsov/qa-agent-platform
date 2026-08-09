import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  createPushProfileDraft,
  createPushProfileVersionDraft,
  publishPushProjectDictionaryDraft,
  updatePushProfileDraft,
  type PushProfileDraft,
  type PushProfileForm,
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
  scope: {
    campaignTypes: ['PROMO'], locales: ['ru-RU'], platforms: ['ANDROID'], providers: ['FCM'],
  },
  allowances: {
    emojiAllowed: true, discountsAllowed: true, freeDeliveryAllowed: true, limitedUrgencyAllowed: false,
  },
  evaluations: [],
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

});
