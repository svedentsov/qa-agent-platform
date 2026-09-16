import { act, cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';
import React from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useUserStore } from '../../state/useUserStore';
import { PushEvaluatorUsagesSheet, safeEvaluatorUsageHref } from './PushEvaluatorUsagesSheet';
import * as api from './pushEvaluatorApi';
import type { PushEvaluatorUsageRowV1, PushEvaluatorUsageV1 } from './pushEvaluatorApi';
import { createPushQualityTestClient, PushQualityTestProviders, renderPushQualityTest } from './pushQualityTestHarness';

vi.mock('./pushEvaluatorApi', async original => ({ ...await original<typeof api>(), getPushEvaluatorUsages: vi.fn() }));
const projectId = 'project-a';
const evaluatorCode = 'CLARITY';
const row = (changes: Partial<PushEvaluatorUsageRowV1> = {}): PushEvaluatorUsageRowV1 => ({
  kind: 'PUBLISHED', profileFamilyId: 'family-a', profileId: 'profile-a', draftId: null,
  version: 17, profileName: 'Профиль A', defaultProfile: true, resolutionMode: 'EXPLICIT',
  href: `/ai-agent-testing/push-quality/profiles/family-a?projectId=${projectId}&version=17`,
  declaredEvaluatorVersionId: 'version-a', evaluatorVersionId: 'version-a', evaluatorVersion: 2,
  bindingMode: 'PINNED', resolutionSource: 'PUBLICATION_SNAPSHOT', resolutionReasonCode: 'AVAILABLE',
  draftRevision: null, profileFingerprint: 'fingerprint-a', definitionDigest: 'definition-a', promptDigest: 'prompt-a',
  ...changes,
});
const unknown = row({ profileId: 'profile-unknown', profileName: 'Неизвестная привязка',
  evaluatorVersionId: null, evaluatorVersion: null, bindingMode: 'UNRESOLVED', resolutionSource: 'UNAVAILABLE',
  resolutionReasonCode: 'PUBLICATION_BINDING_MISSING', definitionDigest: null, promptDigest: null });
const response = (changes: Partial<PushEvaluatorUsageV1> = {}): PushEvaluatorUsageV1 => ({
  projectId, evaluatorCode, policyVersion: 'policy-a',
  summary: { available: true, publishedProfileCount: 2, activeDraftCount: 0, defaultProfileCount: 1,
    historicalPublishedProfileCount: 1, resolutionMode: 'EXPLICIT', reasonCode: 'AVAILABLE' },
  rows: [row(), row({ kind: 'HISTORICAL', profileId: 'profile-old', profileName: 'Прежний профиль', defaultProfile: false,
    evaluatorVersionId: 'version-old', evaluatorVersion: 1, declaredEvaluatorVersionId: 'version-old' }), unknown], ...changes,
});
const permissions = (...values: string[]) => useUserStore.getState().setAuthenticatedUser({
  id: 'usage-reader', name: 'Reader', email: '', initials: 'R', permissions: values, authorizationStamp: values.join(':'),
});
const props = { projectId, evaluatorCode, evaluatorVersionId: 'version-a', evaluatorVersion: 2, open: true, onClose: vi.fn() };
beforeEach(() => { vi.clearAllMocks(); permissions('PUSH_QUALITY_PROFILE_READ'); vi.mocked(api.getPushEvaluatorUsages).mockResolvedValue(response()); });
afterEach(() => { cleanup(); useUserStore.getState().markAnonymous(null); });

describe('project-scoped exact evaluator usage', () => {
  it('offers execution contract only for the exact selected published version', async () => {
    const onOpenContract = vi.fn();
    renderPushQualityTest(<PushEvaluatorUsagesSheet {...props} onOpenContract={onOpenContract} />);
    const buttons = await screen.findAllByRole('button', { name: 'Контракт этой публикации' });
    expect(buttons).toHaveLength(1);
    fireEvent.click(buttons[0]);
    expect(onOpenContract).toHaveBeenCalledWith('profile-a', '17');
  });
  it('does not request a closed panel or trace-only reader', async () => {
    const client = createPushQualityTestClient();
    const view = renderPushQualityTest(<PushEvaluatorUsagesSheet {...props} open={false} />, client);
    await act(async () => {});
    expect(api.getPushEvaluatorUsages).not.toHaveBeenCalled();
    act(() => permissions('PUSH_QUALITY_LLM_TRACE_READ'));
    view.rerender(<PushQualityTestProviders client={client}><PushEvaluatorUsagesSheet {...props} /></PushQualityTestProviders>);
    expect(await screen.findByText('Нет доступа к использованию')).toBeTruthy();
    expect(api.getPushEvaluatorUsages).not.toHaveBeenCalled();
  });

  it('distinguishes profile v17 and evaluator v2, filtering only exact selected-version bindings', async () => {
    renderPushQualityTest(<PushEvaluatorUsagesSheet {...props} />);
    const list = await screen.findByRole('list', { name: 'Привязки проверки к профилям' });
    expect(within(list).getAllByText('v17')).toHaveLength(3);
    expect(within(list).getAllByText('version-a', { selector: 'code' }).length).toBeGreaterThan(0);
    expect(screen.getByText(/Текущая версия не подставляется/)).toBeTruthy();
    fireEvent.change(screen.getByLabelText('Показать привязки'), { target: { value: 'selected' } });
    expect(within(list).getAllByRole('listitem')).toHaveLength(1);
    expect(within(list).queryByText('Прежний профиль')).toBeNull();
    expect(within(list).queryByText('Неизвестная привязка')).toBeNull();
    expect(screen.getByText(/Подтверждённых привязок: 1. Без точной версии: 1/)).toBeTruthy();
    expect(api.getPushEvaluatorUsages).toHaveBeenCalledWith(projectId, evaluatorCode);
  });

  it('displays inherited active draft revision separately from the exact evaluator', async () => {
    vi.mocked(api.getPushEvaluatorUsages).mockResolvedValue(response({ rows: [row({
      kind: 'ACTIVE_DRAFT', version: null, profileId: null, draftId: 'draft-a', draftRevision: 9,
      resolutionMode: 'INHERITED_FROM_GROUP', resolutionSource: 'DRAFT_EXACT_VERSION',
      href: `/ai-agent-testing/push-quality/profiles/family-a?projectId=${projectId}&draftId=draft-a`,
    })] }));
    renderPushQualityTest(<PushEvaluatorUsagesSheet {...props} />);
    expect(await screen.findByText('Черновик · ревизия 9')).toBeTruthy();
    expect(screen.getByText('Точная версия · унаследована от группы')).toBeTruthy();
    expect(screen.getByText('Точная версия в черновике')).toBeTruthy();
  });

  it('does not invent zero counts or render partial rows for unavailable projection', async () => {
    vi.mocked(api.getPushEvaluatorUsages).mockResolvedValue(response({ summary: {
      ...response().summary, available: false, publishedProfileCount: 0, activeDraftCount: 0,
      historicalPublishedProfileCount: 0, defaultProfileCount: 0, reasonCode: 'USAGE_PROJECTION_LIMIT_EXCEEDED',
    } }));
    renderPushQualityTest(<PushEvaluatorUsagesSheet {...props} />);
    expect(await screen.findByText('Полный список использования недоступен')).toBeTruthy();
    expect(screen.queryByRole('list')).toBeNull();
    expect(screen.queryByText('Опубликованные профили')).toBeNull();
  });

  it('labels standalone execution publication as its own exact source', async () => {
    vi.mocked(api.getPushEvaluatorUsages).mockResolvedValue(response({ rows: [row({ resolutionSource: 'EVALUATOR_PUBLICATION' })] }));
    renderPushQualityTest(<PushEvaluatorUsagesSheet {...props} />);
    expect(await screen.findByText('Точная публикация привязок проверки')).toBeTruthy();
    expect(screen.queryByText('Неизменяемый снимок публикации')).toBeNull();
  });

  it('shows an empty selected version without assigning unresolved usage to current', async () => {
    renderPushQualityTest(<PushEvaluatorUsagesSheet {...props} evaluatorVersionId="unused-version" />);
    fireEvent.change(await screen.findByLabelText('Показать привязки'), { target: { value: 'selected' } });
    expect(screen.getByText('Подтверждённых привязок выбранной версии нет')).toBeTruthy();
    expect(screen.getByText('Проверьте строки без точной версии в списке всех версий.')).toBeTruthy();
  });

  it('rejects responses for another project', async () => {
    vi.mocked(api.getPushEvaluatorUsages).mockResolvedValue(response({ projectId: 'project-b' }));
    renderPushQualityTest(<PushEvaluatorUsagesSheet {...props} />);
    expect(await screen.findByText('Не удалось загрузить использование')).toBeTruthy();
    expect(screen.queryByText('Профиль A')).toBeNull();
  });

  it('hides cached rows immediately when permission is revoked', async () => {
    renderPushQualityTest(<PushEvaluatorUsagesSheet {...props} />);
    await screen.findByText('Профиль A');
    act(() => permissions('PUSH_QUALITY_LLM_TRACE_READ'));
    expect(screen.queryByText('Профиль A')).toBeNull();
    expect(screen.getByText('Нет доступа к использованию')).toBeTruthy();
    expect(api.getPushEvaluatorUsages).toHaveBeenCalledTimes(1);
  });

  it('does not retain rows on project switch while next request is pending', async () => {
    const client = createPushQualityTestClient();
    const view = renderPushQualityTest(<PushEvaluatorUsagesSheet {...props} />, client);
    await screen.findByText('Профиль A');
    vi.mocked(api.getPushEvaluatorUsages).mockReturnValue(new Promise(() => {}));
    view.rerender(<PushQualityTestProviders client={client}><PushEvaluatorUsagesSheet {...props} projectId="project-b" /></PushQualityTestProviders>);
    expect(screen.queryByText('Профиль A')).toBeNull();
    await waitFor(() => expect(api.getPushEvaluatorUsages).toHaveBeenCalledWith('project-b', evaluatorCode));
  });

  it('hides previously cached rows after refresh fails and offers retry', async () => {
    renderPushQualityTest(<PushEvaluatorUsagesSheet {...props} />);
    await screen.findByText('Профиль A');
    vi.mocked(api.getPushEvaluatorUsages).mockRejectedValue(new Error('Недоступно'));
    fireEvent.click(screen.getByRole('button', { name: 'Обновить' }));
    await screen.findByText('Не удалось загрузить использование');
    expect(screen.queryByText('Профиль A')).toBeNull();
    expect(screen.getByRole('button', { name: 'Повторить' })).toBeTruthy();
  });

  it('closes through Escape and does not mutate profile data', async () => {
    renderPushQualityTest(<PushEvaluatorUsagesSheet {...props} />);
    await screen.findByText('Профиль A');
    fireEvent.keyDown(document, { key: 'Escape' });
    expect(props.onClose).toHaveBeenCalledTimes(1);
  });
});

describe('exact usage native links', () => {
  it('accepts only same-project exact server profile paths', () => {
    expect(safeEvaluatorUsageHref(row(), projectId)).toBe(row().href);
    for (const href of ['https://example.com/', '//example.com/', '/\\example.com/',
      row().href.replace('project-a', 'project-b'), row().href.replace('version=17', 'version=18'),
      `${row().href}&projectId=project-a`, `${row().href}&returnTo=https://example.com`, `${row().href}#edit`]) {
      expect(safeEvaluatorUsageHref(row({ href }), projectId)).toBeUndefined();
    }
  });
});
