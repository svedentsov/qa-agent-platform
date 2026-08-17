import {
  cleanup,
  createEvent,
  fireEvent,
  screen,
  waitFor,
  within,
} from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import { PushProfileBuilderPage } from './PushProfileBuilderPage';
import { renderPushQualityTest } from './pushQualityTestHarness';
import type {
  PushProfileCapabilities,
  PushProfileCatalog,
  PushProfileDraft,
  PushProfileForm,
  PushProfileVersionDetail,
} from './pushProfileApi';

const mocks = vi.hoisted(() => ({
  listProjects: vi.fn(),
  getCatalog: vi.fn(),
  getCapabilities: vi.fn(),
  listFamilies: vi.fn(),
  createDraft: vi.fn(),
  createVersionDraft: vi.fn(),
  getDraft: vi.fn(),
  updateDraft: vi.fn(),
  validateDraft: vi.fn(),
  abandonDraft: vi.fn(),
  publishDraft: vi.fn(),
  previewFormula: vi.fn(),
  listVersions: vi.fn(),
  getVersion: vi.fn(),
  makeDefault: vi.fn(),
  retire: vi.fn(),
  listReferenceState: vi.fn(),
  listReferenceVersions: vi.fn(),
  createReferenceDraft: vi.fn(),
  updateReferenceDraft: vi.fn(),
  publishReferenceDraft: vi.fn(),
  listEvaluators: vi.fn(),
  getPublication: vi.fn(),
  getDefault: vi.fn(),
  publish: vi.fn(),
  selectDefault: vi.fn(),
}));

vi.mock('./api', () => ({
  listPushEvaluationProjects: mocks.listProjects,
}));

vi.mock('./pushProfileApi', () => ({
  getPushProfileCatalog: mocks.getCatalog,
  getPushProfileCapabilities: mocks.getCapabilities,
  listPushProfileFamilies: mocks.listFamilies,
  createPushProfileDraft: mocks.createDraft,
  createPushProfileVersionDraft: mocks.createVersionDraft,
  getPushProfileDraft: mocks.getDraft,
  updatePushProfileDraft: mocks.updateDraft,
  validatePushProfileDraft: mocks.validateDraft,
  abandonPushProfileDraft: mocks.abandonDraft,
  publishPushProfileDraft: mocks.publishDraft,
  previewPushProfileScoreFormula: mocks.previewFormula,
  listPushProfileVersions: mocks.listVersions,
  getPushProfileVersion: mocks.getVersion,
  makeDefaultPushProfileVersion: mocks.makeDefault,
  retirePushProfileVersion: mocks.retire,
  listPushProjectDictionaries: mocks.listReferenceState,
  listPushProjectDictionaryVersions: mocks.listReferenceVersions,
  createPushProjectDictionaryDraft: mocks.createReferenceDraft,
  updatePushProjectDictionaryDraft: mocks.updateReferenceDraft,
  publishPushProjectDictionaryDraft: mocks.publishReferenceDraft,
  createPushProfileIdempotencyKey: (operation: string) => `test-${operation}`,
}));

vi.mock('./pushEvaluatorApi', () => ({
  listPushEvaluators: mocks.listEvaluators,
}));

vi.mock('./pushEvaluatorProfileV1Api', () => ({
  getPushEvaluatorProfileV1Publication: mocks.getPublication,
  getPushEvaluatorProfileV1Default: mocks.getDefault,
  publishPushEvaluatorProfileV1: mocks.publish,
  selectPushEvaluatorProfileV1Default: mocks.selectDefault,
}));

const projectId = '10000000-0000-0000-0000-000000000001';
const draftId = '20000000-0000-0000-0000-000000000001';
const familyId = '30000000-0000-0000-0000-000000000001';
const deterministicVersionId = '40000000-0000-4000-8000-000000000001';

const catalog: PushProfileCatalog = {
  contractVersion: 'push-quality-profile-api-v1',
  catalogVersion: 'push-profile-catalog-ru-v1',
  formSchemaVersion: 'push-profile-builder-form-v1',
  profileSchemaVersion: 'push-evaluation-profile-v1',
  locale: 'ru-RU',
  readOnly: true,
  arbitraryJsonAccepted: false,
};

const capabilities: PushProfileCapabilities = {
  projectId,
  contractVersion: 'push-quality-profile-api-v1',
  profileSchemaVersion: 'push-evaluation-profile-v1',
  readOnly: false,
  operations: [
    ['READ_CATALOG', true], ['EDIT_PROFILE', true], ['PUBLISH_PROFILE', true],
    ['EDIT_PROJECT_DICTIONARIES', true],
  ].map(([code, allowed]) => ({
    code, implemented: true, permissionRegistered: true,
    authorized: Boolean(allowed), allowed: Boolean(allowed), requiredPermission: 'TEST',
    reasonCode: allowed ? 'AVAILABLE' : 'PERMISSION_REQUIRED',
  })) as PushProfileCapabilities['operations'],
};

const form: PushProfileForm = {
  schemaVersion: 'push-evaluation-profile-v1',
  name: 'Профиль проверок',
  description: 'Серверный профиль',
  preset: 'RECOMMENDED',
  scope: {
    campaignTypes: ['PROMO'], locales: ['ru-RU'], platforms: ['ANDROID'], providers: ['FCM'],
  },
  allowances: {
    emojiAllowed: true, discountsAllowed: true, freeDeliveryAllowed: true, limitedUrgencyAllowed: false,
  },
  evaluatorBindings: [{
    evaluatorCode: 'TOV_TITLE_LENGTH',
    evaluatorVersionId: deterministicVersionId,
  }],
};

const evaluatorItem = (
  evaluatorCode: string,
  label: string,
  familyCode: string,
  mechanism: 'DETERMINISTIC' | 'SEMANTIC' = 'DETERMINISTIC',
) => ({
  evaluatorCode,
  familyCode,
  label,
  description: `${label}: описание`,
  mechanisms: [mechanism],
  resultContract: {
    valueKind: mechanism === 'SEMANTIC' ? 'ADVISORY' : 'CATEGORICAL',
    direction: mechanism === 'SEMANTIC' ? 'NEUTRAL' : 'HIGHER_IS_BETTER',
    categories: ['COMPLIANT'], specialStates: ['REVIEW'],
    outcomeMapping: mechanism === 'SEMANTIC' ? 'ADVISORY_NO_SCORE' : 'BINARY_DETERMINISTIC_100_0',
    evidenceRequired: true, reasoningStored: false,
  },
  authority: mechanism === 'SEMANTIC' ? 'ADVISORY_ONLY' : 'DECISION_ELIGIBLE',
  applicability: 'ALWAYS', missingContextOutcome: 'NO_CONTEXT_REQUIRED',
  severity: 'LOW', referenceRequired: false,
  versionRef: {
    policyId: 'push-tov-policy-ru', policyVersion: 'push-tov-policy-ru-v1',
    policyDigest: 'a'.repeat(64), evaluatorCode,
    evaluatorVersionId: null,
    definitionDigest: 'b'.repeat(64),
  },
  maintainer: 'EDITORIAL_POLICY_OWNER', sourceStatus: 'RULE_MAPPED',
  usageSummary: {
    available: true, publishedProfileCount: 0, activeDraftCount: 0,
    defaultProfileCount: 0, historicalPublishedProfileCount: 0,
    resolutionMode: 'INHERITED_FROM_GROUP', reasonCode: 'AVAILABLE',
  },
  actions: [],
});

const evaluatorCatalog = {
  contractVersion: 'push-evaluator-catalog-api-v1',
  catalogVersion: 'push-evaluator-catalog-ru-v1',
  projectId,
  locale: 'ru-RU',
  generatedAt: '2026-08-05T00:00:00Z',
  currentPolicyRef: {
    policyId: 'push-tov-policy-ru',
    policyVersion: 'push-tov-policy-ru-v1',
    policyDigest: 'a'.repeat(64),
    ruleCatalogDigest: 'c'.repeat(64),
  },
  total: 7, filteredTotal: 7, limit: 100, offset: 0,
  filters: {},
  facets: {
    families: [], mechanisms: [], authorities: [],
    applicabilities: [], sourceStatuses: [],
    lifecycleStates: [],
  },
  items: [
    evaluatorItem('TOV_TITLE_LENGTH', 'Длина заголовка', 'TEXT_COMPOSITION'),
    evaluatorItem('TOV_QUESTION_MARK', 'Вопросительный знак', 'TEXT_COMPOSITION'),
    evaluatorItem('TOV_FRIENDLY_TONE', 'Дружелюбный тон', 'ADDRESS_STYLE', 'SEMANTIC'),
    evaluatorItem('TOV_PROMO_MECHANIC_CLARITY', 'Промо-механика', 'PROMO'),
    evaluatorItem('TOV_BRAND_SPELLING', 'Название бренда', 'BRAND_WORDS'),
    evaluatorItem('TOV_EMOJI_COUNT', 'Количество эмодзи', 'EMOJI'),
    evaluatorItem('TOV_HEALTH_CLAIM', 'Утверждения о здоровье', 'LEGAL_SENSITIVE'),
  ],
};

const draft = (revision = 1): PushProfileDraft => ({
  id: draftId,
  projectId,
  profileFamilyId: familyId,
  status: 'DRAFT',
  revision,
  form,
  validationState: 'DIRTY',
  validationIssues: [],
  configFingerprint: null,
  createdBy: 'owner',
  createdAt: '2026-08-04T00:00:00Z',
  updatedBy: 'owner',
  updatedAt: '2026-08-04T00:00:00Z',
});

const versionDetail = (): PushProfileVersionDetail => ({
  version: {
    profileFamilyId: familyId,
    profileId: '50000000-0000-0000-0000-000000000001',
    version: 1,
    name: 'Опубликованный Tone of Voice',
    description: null,
    availabilityStatus: 'PUBLISHED',
    defaultProfile: true,
    configFingerprint: '4'.repeat(64),
    policy: {},
    score: {
      definitionVersion: 'score-v1', reducerVersion: 'reducer-v1',
      formulaCode: 'TONE_OF_VOICE_WEIGHTED_PENALTY',
      weights: {}, rowThreshold: 70, batchThreshold: 80,
      reaction: 'SHOW', requestedAiMode: 'ADVISORY',
    },
    publishedBy: 'owner',
    publishedAt: '2026-08-04T00:00:00Z',
    retiredBy: null,
    retiredAt: null,
    retirementReasonCode: null,
  },
  form,
  formFingerprint: '5'.repeat(64),
  centralReferences: [],
  projectReferences: [],
});

describe('PushProfileWorkspace', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    Object.defineProperty(HTMLElement.prototype, 'scrollIntoView', {
      configurable: true,
      value: vi.fn(),
    });
    useTestCasesStore.getState().setSelectedProjectId(projectId);
    mocks.listProjects.mockResolvedValue([{ id: projectId, name: 'Проект' }]);
    mocks.getCatalog.mockResolvedValue(catalog);
    mocks.getCapabilities.mockResolvedValue(capabilities);
    mocks.listFamilies.mockResolvedValue([]);
    mocks.getDraft.mockResolvedValue({ resource: draft(), etag: '"push-profile-draft-v1-1"' });
    mocks.listReferenceState.mockResolvedValue([]);
    mocks.listReferenceVersions.mockResolvedValue([]);
    mocks.listVersions.mockResolvedValue([]);
    mocks.listEvaluators.mockResolvedValue(evaluatorCatalog);
    mocks.getPublication.mockRejectedValue({ status: 404 });
    mocks.getDefault.mockRejectedValue({ status: 404 });
    mocks.previewFormula.mockImplementation((
      _project: string,
      formula: NonNullable<PushProfileForm['scoreFormula']>,
      evaluatorScores: Record<string, number>,
    ) => Promise.resolve({
      contractVersion: 'push-score-formula-preview-v1',
      engineVersion: 'push-weighted-group-score-v1',
      formulaDigest: 'a'.repeat(64),
      score: evaluatorScores.TOV_TITLE_LENGTH ?? 0.75,
      displayScore: (evaluatorScores.TOV_TITLE_LENGTH ?? 0.75) * 100,
      bandCode: 'HIGH',
      groups: formula.groups.map(group => ({
        groupId: group.groupId,
        label: group.label,
        configuredWeight: group.weight,
        score: evaluatorScores.TOV_TITLE_LENGTH ?? 0.75,
        displayScore: (evaluatorScores.TOV_TITLE_LENGTH ?? 0.75) * 100,
        weightedContribution: evaluatorScores.TOV_TITLE_LENGTH ?? 0.75,
      })),
      evaluators: formula.evaluatorWeights.map(weight => ({
        evaluatorCode: weight.evaluatorCode,
        evaluatorVersionId: weight.evaluatorVersionId,
        groupId: weight.groupId,
        rawScore: evaluatorScores[weight.evaluatorCode] ?? 0.75,
        effectiveWeight: 1,
        weightedContribution: evaluatorScores[weight.evaluatorCode] ?? 0.75,
      })),
    }));
  });

  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
    delete (HTMLElement.prototype as { scrollIntoView?: unknown }).scrollIntoView;
    window.history.replaceState({}, '', '/');
  });

  it('opens the creation screen before creating a profile draft', async () => {
    mocks.createDraft.mockResolvedValue({ resource: draft(), etag: '"push-profile-draft-v1-1"' });
    mocks.listFamilies.mockResolvedValue([{
      profileFamilyId: familyId,
      name: 'Tone of Voice профиль',
      description: 'Серверный профиль',
      status: 'PUBLISHED',
      draftId: null,
      draftRevision: null,
      latestProfileId: '50000000-0000-0000-0000-000000000001',
      latestVersion: 1,
      defaultProfile: true,
      updatedAt: '2026-08-04T00:00:00Z',
      updatedBy: 'owner',
    }]);
    window.history.replaceState({}, '', `/ai-agent-testing/push-quality/profiles?projectId=${projectId}`);
    renderPushQualityTest(<PushProfileBuilderPage />);

    expect(await screen.findByRole('heading', { name: 'Профили проверок' })).toBeTruthy();
    const profileTable = screen.getByRole('table', {
      name: 'Профили проверок',
    });
    expect(within(profileTable).getByText(
      /^04\.08\.2026 \d{2}:\d{2}:\d{2}$/,
    ).tagName).toBe('TIME');
    expect(within(profileTable).getByRole('columnheader', { name: 'Профиль' })
      .querySelector('button')).toBeTruthy();
    expect(within(profileTable).getByRole('columnheader', { name: 'Статус' })
      .querySelector('button')).toBeTruthy();
    expect(within(profileTable).getByRole('columnheader', { name: 'Обновлено' })
      .querySelector('button')).toBeTruthy();
    const profileCheckboxes = within(profileTable).getAllByRole('checkbox');
    expect(profileCheckboxes).toHaveLength(2);
    fireEvent.click(profileCheckboxes[1]);
    expect((profileCheckboxes[1] as HTMLInputElement).checked).toBe(true);
    expect(screen.getByRole('navigation', {
      name: 'Навигация по страницам таблицы',
    })).toBeTruthy();
    expect(screen.queryByText(/Произвольный JSON отключён/)).toBeNull();
    fireEvent.click(screen.getByRole('button', { name: 'Создать профиль' }));
    await waitFor(() => expect(window.location.pathname).toBe(
      '/ai-agent-testing/push-quality/profiles/new',
    ));
    expect(window.location.search).toContain(`projectId=${projectId}`);
    expect(mocks.createDraft).not.toHaveBeenCalled();
    expect(await screen.findByRole('heading', { name: 'Создать профиль проверки' }))
      .toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: 'Создать рекомендуемый черновик' }));
    await waitFor(() => expect(window.location.pathname).toBe(
      `/ai-agent-testing/push-quality/profiles/drafts/${draftId}`,
    ));
    expect(mocks.createDraft).toHaveBeenCalledWith(projectId, 'RECOMMENDED', 'test-create');
    expect(await screen.findByRole('heading', { name: 'Проверки' })).toBeTruthy();
  });

  it('keeps cached profiles visible when every active profile request fails', async () => {
    mocks.listFamilies.mockResolvedValue([{
      profileFamilyId: familyId,
      name: 'Кешированный Tone of Voice профиль',
      description: 'Данные должны пережить потерю связи',
      status: 'PUBLISHED',
      draftId: null,
      draftRevision: null,
      latestProfileId: '50000000-0000-0000-0000-000000000001',
      latestVersion: 1,
      defaultProfile: true,
      updatedAt: '2026-08-04T00:00:00Z',
      updatedBy: 'owner',
    }]);
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles?projectId=${projectId}`,
    );
    const { queryClient } = renderPushQualityTest(<PushProfileBuilderPage />);

    expect(await screen.findByText('Кешированный Tone of Voice профиль'))
      .toBeTruthy();

    const offline = new Error('network unavailable');
    mocks.getCatalog.mockRejectedValue(offline);
    mocks.getCapabilities.mockRejectedValue(offline);
    mocks.listFamilies.mockRejectedValue(offline);
    await queryClient.refetchQueries({ type: 'active' });

    await waitFor(() => expect(screen.getByText(
      'Показаны ранее загруженные профили. Обновление временно недоступно.',
    )).toBeTruthy());
    expect(screen.getByText('Кешированный Tone of Voice профиль')).toBeTruthy();
    expect(screen.getByRole('table', {
      name: 'Профили проверок',
    })).toBeTruthy();
  });

  it('shows 50 profiles on the first page by default', async () => {
    mocks.listFamilies.mockResolvedValue(Array.from({ length: 51 }, (_, index) => ({
      profileFamilyId: `30000000-0000-0000-0000-${String(index + 1).padStart(12, '0')}`,
      name: `Профиль ${index + 1}`,
      description: `Описание профиля ${index + 1}`,
      status: 'PUBLISHED',
      draftId: null,
      draftRevision: null,
      latestProfileId: `50000000-0000-0000-0000-${String(index + 1).padStart(12, '0')}`,
      latestVersion: 1,
      defaultProfile: index === 0,
      updatedAt: '2026-08-04T00:00:00Z',
      updatedBy: 'owner',
    })));
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles?projectId=${projectId}`,
    );

    renderPushQualityTest(<PushProfileBuilderPage />);

    expect(await screen.findByRole('button', {
      name: 'Изменить количество отображаемых строк: Показано 1-50 из 51',
    })).toBeTruthy();
    expect(within(screen.getByRole('table', {
      name: 'Профили проверок',
    })).getAllByRole('row')).toHaveLength(51);
  });

  it('opens an existing draft when the profile name is clicked', async () => {
    mocks.listFamilies.mockResolvedValue([{
      profileFamilyId: familyId,
      name: 'Профиль с черновиком',
      description: 'Редактируемая версия',
      status: 'DRAFT',
      draftId,
      draftRevision: 1,
      latestProfileId: null,
      latestVersion: null,
      defaultProfile: false,
      updatedAt: '2026-08-04T00:00:00Z',
      updatedBy: 'owner',
    }]);
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles?projectId=${projectId}`,
    );

    renderPushQualityTest(<PushProfileBuilderPage />);
    fireEvent.click(await screen.findByRole('button', {
      name: 'Профиль с черновиком',
    }));

    await waitFor(() => expect(window.location.pathname).toBe(
      `/ai-agent-testing/push-quality/profiles/drafts/${draftId}`,
    ));
    expect(window.location.search).toContain(`projectId=${projectId}`);
  });

  it('creates a recommended server draft and preserves project scope', async () => {
    mocks.createDraft.mockResolvedValue({ resource: draft(), etag: '"push-profile-draft-v1-1"' });
    window.history.replaceState({}, '', `/ai-agent-testing/push-quality/profiles/new?projectId=${projectId}`);
    renderPushQualityTest(<PushProfileBuilderPage />);

    expect(document.querySelector('[data-push-quality-layout]')
      ?.getAttribute('data-push-quality-layout')).toBe('detail-first');

    fireEvent.click(await screen.findByRole('button', { name: 'Создать рекомендуемый черновик' }));
    await waitFor(() => expect(window.location.pathname).toBe(
      `/ai-agent-testing/push-quality/profiles/drafts/${draftId}`,
    ));
    expect(window.location.search).toContain(`projectId=${projectId}`);
    expect(mocks.createDraft).toHaveBeenCalledWith(projectId, 'RECOMMENDED', 'test-create');
  });

  it('keeps evaluator configuration in the library and removes legacy profile sections', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/drafts/${draftId}?projectId=${projectId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    expect(await screen.findByRole('heading', {
      name: 'Проверки',
    })).toBeTruthy();
    const draftActions = await screen.findByRole('group', { name: 'Действия с черновиком' });
    expect(within(draftActions).getByRole('button', { name: 'Сохранить и проверить' })).toBeTruthy();
    expect(within(draftActions).getByRole('button', { name: 'Проверить и опубликовать' })).toBeTruthy();
    expect(draftActions.closest('[data-push-quality-navigation-row="true"]')).toBeTruthy();
    const draftNavigation = screen.getByRole('navigation', {
      name: 'Разделы черновика профиля',
    });
    expect(draftNavigation.closest('[data-push-quality-layout]')
      ?.getAttribute('data-push-quality-layout')).toBe('detail-first');
    expect(within(draftNavigation).getAllByRole('tab')).toHaveLength(4);
    expect(within(draftNavigation).queryByRole('tab', { name: 'Оценки' })).toBeNull();
    for (const [name, panelId] of [
      ['Название и применение', 'profile-draft-section-identity'],
      ['Проверки', 'profile-draft-section-evaluators'],
      ['Формула оценки', 'profile-draft-section-formula'],
      ['Публикация', 'profile-draft-section-publication'],
    ] as const) {
      expect(document.getElementById(panelId)).toBeTruthy();
      fireEvent.click(within(draftNavigation).getByRole('tab', { name }));
      await waitFor(() => expect(window.location.hash).toBe(`#${panelId}`));
      expect(within(draftNavigation).getByRole('tab', {
        name,
        selected: true,
      })).toBeTruthy();
    }
    for (const [heading, number] of [
      ['Название и применение', '1'],
      ['Проверки', '2'],
      ['Формула оценки', '3'],
      ['Проверка и публикация', '4'],
    ] as const) {
      expect(screen.getByRole('heading', { name: heading })
        .parentElement?.querySelector('span')?.textContent).toBe(number);
    }
    expect(within(draftNavigation).queryByRole('tab', { name: /Tone of Voice/i })).toBeNull();
    expect(within(draftNavigation).queryByRole('tab', { name: /Калибровка|Проверка точности/i })).toBeNull();
    expect(screen.queryByRole('heading', { name: 'Правила Tone of Voice' })).toBeNull();
    expect(screen.queryByRole('button', { name: /Быстрая проверка|Полная калибровка/i })).toBeNull();
    expect(screen.getByText(/выберите проверки и их точные версии/i)).toBeTruthy();
  });

  it('shows the draft profile name as the current breadcrumb', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/drafts/${draftId}?projectId=${projectId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const breadcrumbs = await screen.findByRole('navigation', {
      name: 'Хлебные крошки',
    });
    await within(breadcrumbs).findByRole('heading', {
      name: form.name,
      level: 1,
    });
    expect(within(breadcrumbs).getAllByRole('button').map(button => button.textContent))
      .toEqual(['Аудит push-контента', 'Профили проверки', form.name]);
    expect(within(breadcrumbs).getByRole('button', {
      name: form.name,
      current: 'page',
    })).toBeTruthy();
  });

  it('uses feature and global components for publication states', async () => {
    mocks.getDraft.mockResolvedValue({
      resource: {
        ...draft(),
        form: { ...form, name: '' },
      },
      etag: '"push-profile-draft-v1-1"',
    });
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/drafts/${draftId}?projectId=${projectId}`
        + '#profile-draft-section-publication',
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const publication = await screen.findByRole('region', {
      name: 'Проверка и публикация',
    });
    expect(publication.querySelector('[data-app-status-badge="true"]')).toBeTruthy();
    expect(publication.querySelector('[data-profile-notice="warning"]')).toBeTruthy();
    expect(publication.querySelector('[data-profile-notice="informative"]')).toBeTruthy();
    expect(publication.querySelector('[class*="fui-MessageBar"]')).toBeNull();
  });

  it('realigns a formula deep link after evaluator content has loaded', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/drafts/${draftId}?projectId=${projectId}#profile-draft-section-formula`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    await screen.findByRole('heading', { name: 'Формула оценки' });
    await waitFor(() => expect(HTMLElement.prototype.scrollIntoView).toHaveBeenCalledWith({
      behavior: 'auto',
      block: 'start',
    }));
  });

  it('builds and saves a typed numeric score formula with exact evaluator pins', async () => {
    mocks.updateDraft.mockImplementation((
      _project: string,
      _draft: string,
      _etag: string,
      submittedForm: PushProfileForm,
    ) => Promise.resolve({
      resource: { ...draft(2), form: submittedForm },
      etag: '"push-profile-draft-v1-2"',
    }));
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/drafts/${draftId}?projectId=${projectId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    fireEvent.click(await screen.findByRole('button', {
      name: 'Настроить числовую формулу',
    }));

    expect(screen.getByText(/Двухуровневое средневзвешенное/)).toBeTruthy();
    expect(screen.getAllByText('100%', { selector: 'strong' })).toHaveLength(2);
    expect(screen.getByRole('table', {
      name: 'Проверки группы Общее качество',
    })).toBeTruthy();
    expect(screen.getByRole('searchbox', {
      name: 'Поиск проверок в группе Общее качество',
    })).toBeTruthy();
    const workspace = document.querySelector<HTMLElement>(
      '[data-push-profile-v1-ui="api-backed-v1"]',
    );
    expect(workspace).not.toBeNull();
    workspace!.style.overflowY = 'auto';
    Object.defineProperties(workspace!, {
      clientHeight: { configurable: true, value: 600 },
      scrollHeight: { configurable: true, value: 1600 },
      scrollTop: { configurable: true, value: 0, writable: true },
    });
    const formulaTable = screen.getByRole('table', {
      name: 'Проверки группы Общее качество',
    });
    const verticalWheel = createEvent.wheel(formulaTable, { cancelable: true });
    Object.defineProperties(verticalWheel, {
      deltaMode: { configurable: true, value: 0 },
      deltaX: { configurable: true, value: 0 },
      deltaY: { configurable: true, value: 120 },
    });
    fireEvent(formulaTable, verticalWheel);
    expect(workspace!.scrollTop).toBe(120);
    expect(verticalWheel.defaultPrevented).toBe(true);
    expect(screen.getByText('TOV_TITLE_LENGTH', { selector: 'code' })).toBeTruthy();
    expect((screen.getByRole('spinbutton', {
      name: 'Вес проверки TOV_TITLE_LENGTH',
    }) as HTMLInputElement).value).toBe('100');
    await waitFor(() => expect(mocks.previewFormula).toHaveBeenCalledWith(
      projectId,
      expect.objectContaining({ schemaVersion: 'push-profile-score-formula-v2' }),
      { TOV_TITLE_LENGTH: 0.75 },
    ));
    expect(await screen.findByText('Итог backend: 75')).toBeTruthy();
    expect(screen.getByText(`Digest: ${'a'.repeat(64)}`)).toBeTruthy();

    fireEvent.change(screen.getByRole('spinbutton', {
      name: 'Минимальное покрытие формулы',
    }), { target: { value: '0.8' } });
    fireEvent.change(screen.getByRole('textbox', {
      name: 'Название группы QUALITY',
    }), { target: { value: 'Качество сообщения' } });
    fireEvent.click(screen.getByRole('button', { name: 'Сохранить всё' }));

    await waitFor(() => expect(mocks.updateDraft).toHaveBeenCalledTimes(1));
    const savedForm = mocks.updateDraft.mock.calls[0][3] as PushProfileForm;
    expect(savedForm.scoreFormula).toEqual(expect.objectContaining({
      schemaVersion: 'push-profile-score-formula-v2',
      reducer: 'WEIGHTED_MEAN',
      minimumCoverage: 0.8,
      missingResultPolicy: 'EXCLUDE_WITH_COVERAGE',
    }));
    expect(savedForm.scoreFormula?.groups).toEqual([{
      groupId: 'QUALITY', label: 'Качество сообщения', weight: 100, order: 0,
    }]);
    expect(savedForm.scoreFormula?.evaluatorWeights).toEqual([{
      evaluatorCode: 'TOV_TITLE_LENGTH',
      evaluatorVersionId: deterministicVersionId,
      groupId: 'QUALITY',
      weight: 100,
    }]);
    expect(savedForm.scoreFormula?.displayBands.map(band => band.bandCode))
      .toEqual(['LOW', 'MEDIUM', 'HIGH']);
  });

  it('allows editing but blocks publication without the separate publication permission', async () => {
    mocks.getCapabilities.mockResolvedValue({
      ...capabilities,
      operations: capabilities.operations.map((operation) => (
        operation.code === 'PUBLISH_PROFILE'
          ? {
            ...operation,
            authorized: false,
            allowed: false,
            requiredPermission: 'PUSH_QUALITY_PROFILE_PUBLISH',
            reasonCode: 'PERMISSION_REQUIRED',
          }
          : operation
      )),
    });
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/drafts/${draftId}?projectId=${projectId}`,
    );

    renderPushQualityTest(<PushProfileBuilderPage />);

    const draftActions = await screen.findByRole('group', {
      name: 'Действия с черновиком',
    });
    const validateButton = await within(draftActions).findByRole(
      'button',
      { name: 'Сохранить и проверить' },
      { timeout: 5_000 },
    ) as HTMLButtonElement;
    const publishButton = await within(draftActions).findByRole(
      'button',
      { name: 'Проверить и опубликовать' },
      { timeout: 5_000 },
    ) as HTMLButtonElement;

    expect(validateButton.disabled).toBe(false);
    expect(publishButton.disabled).toBe(true);
    expect(screen.getByText(
      'Публикация недоступна: требуется отдельное право на публикацию профиля.',
    ).closest('[role="note"]')).toBeTruthy();
  });

  it('shows published evaluator bindings in a readable table', async () => {
    const detail = versionDetail();
    mocks.getVersion.mockResolvedValue(detail);
    mocks.listVersions.mockResolvedValue([detail.version]);
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}/versions/1?projectId=${projectId}`,
    );

    renderPushQualityTest(<PushProfileBuilderPage />);

    const table = await screen.findByRole('table', { name: 'Проверки и версии' });
    const backButton = screen.getByRole('button', { name: 'К профилям' });
    const sectionNavigation = screen.getByRole('navigation', {
      name: 'Разделы аудита push-контента',
    });
    expect(sectionNavigation.closest('[data-push-quality-layout]')
      ?.getAttribute('data-push-quality-layout')).toBe('detail-first');
    expect(sectionNavigation.parentElement?.contains(backButton)).toBe(true);
    expect(screen.getByText('Сохранённая конфигурация · только чтение')
      .closest('header')?.contains(backButton)).toBe(false);
    expect(within(table).getByText('Длина заголовка')).toBeTruthy();
    expect(within(table).getByText('Длина заголовка: описание')).toBeTruthy();
    expect(within(table).getByText('TOV_TITLE_LENGTH')).toBeTruthy();
    expect(within(table).getByText('TEXT_COMPOSITION')).toBeTruthy();
    expect(within(table).getByText(deterministicVersionId)).toBeTruthy();
  });

  it('keeps exact published binding data when evaluator names are unavailable', async () => {
    const detail = versionDetail();
    mocks.getVersion.mockResolvedValue(detail);
    mocks.listVersions.mockResolvedValue([detail.version]);
    mocks.listEvaluators.mockRejectedValue(new Error('catalog unavailable'));
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}/versions/1?projectId=${projectId}`,
    );

    renderPushQualityTest(<PushProfileBuilderPage />);

    const table = await screen.findByRole('table', { name: 'Проверки и версии' });
    expect(within(table).getAllByText('TOV_TITLE_LENGTH')).toHaveLength(2);
    expect(within(table).getByText(deterministicVersionId)).toBeTruthy();
    expect(await screen.findByText(/точные коды и версии сохранены ниже без потери данных/i))
      .toBeTruthy();
  });

  it('creates the next mutable version from the immutable publication', async () => {
    const detail = versionDetail();
    mocks.getVersion.mockResolvedValue(detail);
    mocks.listVersions.mockResolvedValue([detail.version]);
    mocks.createVersionDraft.mockResolvedValue({
      resource: draft(),
      etag: '"push-profile-draft-v1-1"',
    });
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}/versions/1?projectId=${projectId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    fireEvent.click(await screen.findByRole('button', {
      name: 'Создать следующую версию',
    }));

    await waitFor(() => expect(mocks.createVersionDraft).toHaveBeenCalledWith(
      projectId,
      familyId,
      1,
      'test-new-version',
    ));
    expect(window.location.pathname).toBe(
      `/ai-agent-testing/push-quality/profiles/drafts/${draftId}`,
    );
  });

});
