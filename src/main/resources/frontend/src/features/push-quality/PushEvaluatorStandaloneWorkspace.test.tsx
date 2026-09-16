import React, { useState } from 'react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ConfirmationDialogHost } from '../../components/confirmation';
import { RouterProvider } from '../../hooks/useRouter';
import { useUserStore } from '../../state/useUserStore';
import { PushEvaluatorStandaloneWorkspace } from './PushEvaluatorStandaloneWorkspace';
import { evaluatorNavigationPreservesDraft } from './usePushEvaluatorDraftGuard';
import type { PushEvaluatorQualityClient } from './pushEvaluatorQualityClient';
import type { PushEvaluatorQualityRuntime } from './pushEvaluatorQualityRuntime';

const mocks = vi.hoisted(() => ({ globalRead: vi.fn(), projectRead: vi.fn(), editorMounts: vi.fn() }));
vi.mock('./pushGlobalEvaluatorApi', () => ({
  getGlobalPushEvaluator: mocks.globalRead, getProjectPushEvaluatorDefinition: mocks.projectRead,
}));
vi.mock('./PushQualitySectionShell', () => ({
  PushQualitySectionShell: ({ children, title, contextNavigation, navigationActions }: {
    children: React.ReactNode;
    title?: string;
    navigationActions?: React.ReactNode;
    contextNavigation?: {
      ariaLabel: string;
      selectedValue: string;
      items: Array<{ id: string; label: string }>;
      onSelect: (id: string) => void;
    };
  }) => <>
    <div data-testid="push-quality-shell-title">{title}</div>
    <header data-testid="push-quality-navigation-actions">{navigationActions}</header>
    {contextNavigation && <nav aria-label={contextNavigation.ariaLabel}>
      {contextNavigation.items.map(item => <button key={item.id} type="button" role="tab"
        aria-selected={contextNavigation.selectedValue === item.id}
        onClick={() => contextNavigation.onSelect(item.id)}>{item.label}</button>)}
    </nav>}
    {children}
  </>,
}));
vi.mock('./PushGlobalEvaluatorCatalogPage', () => ({
  PushGlobalEvaluatorEditor: ({ onDirtyChange, readOnly }: {onDirtyChange: (value: boolean) => void; readOnly: boolean}) => {
    const [value, setValue] = useState(() => { mocks.editorMounts(); return 'Сохранённое правило'; });
    return <textarea aria-label="Правило" readOnly={readOnly} value={value} onChange={event => {
      setValue(event.target.value); onDirtyChange(true);
    }} />;
  },
}));
vi.mock('./PushEvaluatorReviewComments', () => ({ PushEvaluatorReviewComments: () => <p>Обсуждение проверки</p> }));
vi.mock('./PushEvaluatorForecastPanel', () => ({
  PushEvaluatorForecastPanel: ({ active, onClose }: { active: boolean; onClose: () => void }) => active
    ? <section aria-label="Панель прогноза"><button type="button" onClick={onClose}>Закрыть прогноз</button></section>
    : null,
}));
vi.mock('./PushEvaluatorVersionsPanel', () => ({ PushEvaluatorVersionsPanel: ({ onCompareOnData, canCompare, comparisonAvailable }: {
  onCompareOnData: (baseline: string, candidate: string) => void;
  canCompare: boolean;
  comparisonAvailable: boolean;
}) => <div><p>Сравнение версий</p>{canCompare && <button type="button" disabled={!comparisonAvailable}
  onClick={() => onCompareOnData('baseline-v1', 'candidate-v2')}>Сравнить на данных</button>}</div> }));
vi.mock('./PushEvaluatorDetailWorkspace', () => ({ PushEvaluatorDetailWorkspace: () => <p>График качества</p> }));
vi.mock('./PushEvaluatorLlmSettingsPanel', () => ({ PushEvaluatorLlmSettingsPanel: () => <p>Настройки модели</p> }));

const runtime: PushEvaluatorQualityRuntime = {
  earlyUiEnabled: false, fixtureMode: false, fixtureScenario: 'normal-pair', source: 'DISABLED', capabilities: null,
};
const client = {} as PushEvaluatorQualityClient;
const detail = {
  etag: '"rev1"', resource: {
    definition: { evaluatorCode: 'CHECK_A', label: 'Название проверки', familyCode: 'CUSTOM', currentVersionId: 'v1' },
    versions: [{ versionId: 'v1', version: 1, current: true, production: false }],
  },
};
const renderPage = (tab = 'definition', qualityRuntime = runtime) => {
  window.history.replaceState({}, '', `/ai-agent-testing/push-quality/evaluators/CHECK_A?projectId=p1&tab=${tab}&evaluatorVersionId=v1&catalogQuery=search`);
  return render(<QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
    <RouterProvider><ConfirmationDialogHost /><PushEvaluatorStandaloneWorkspace evaluatorCode="CHECK_A" runtime={qualityRuntime} client={client} /></RouterProvider>
  </QueryClientProvider>);
};

describe('dedicated evaluator page', () => {
  beforeEach(() => {
    vi.clearAllMocks(); mocks.globalRead.mockResolvedValue(detail); mocks.projectRead.mockResolvedValue(detail);
    useUserStore.setState({ user: { id: 'reader', name: 'Reader', email: '', initials: 'R', roles: [], permissions: ['PUSH_QUALITY_PROFILE_READ'] } });
  });
  afterEach(cleanup);

  it('opens definition and versions with quality rollout disabled and without admin reads', async () => {
    renderPage();
    expect(await screen.findByLabelText('Правило')).toHaveProperty('readOnly', true);
    expect(screen.getByTestId('push-quality-shell-title').textContent).toBe('Название проверки');
    expect(mocks.globalRead).not.toHaveBeenCalled();
    expect(mocks.projectRead).toHaveBeenCalledWith('p1', 'CHECK_A');
    fireEvent.click(screen.getByRole('tab', { name: 'Версии' }));
    await waitFor(() => expect(window.location.search).toContain('tab=versions'));
    expect(screen.getByRole('tabpanel', { name: 'Версии' }).textContent).toContain('Сравнение версий');
    fireEvent.click(screen.getByRole('tab', { name: 'Качество' }));
    expect(await screen.findByText('Динамика качества пока недоступна')).toBeTruthy();
    expect(screen.getByRole('link', { name: 'Каталог проверок' }).getAttribute('href')).toContain('q=search');
  });

  it('places the primary action in navigation and keeps selected version tools in the right rail', async () => {
    renderPage();
    const navigationActions = screen.getByTestId('push-quality-navigation-actions');
    expect((await within(navigationActions).findByRole('button', { name: 'Пробный запуск' })).id)
      .toBe('push-evaluator-test-trigger');
    expect(within(navigationActions).queryByRole('button', { name: 'Создать на основе' })).toBeNull();

    const rail = screen.getByRole('complementary', { name: 'Контекст проверки и инструменты' });
    expect(within(rail).getByRole('heading', { name: 'Версия проверки' })).toBeTruthy();
    expect(within(rail).getByText('CHECK_A')).toBeTruthy();
    expect(within(rail).getByText('Выбранная версия')).toBeTruthy();
    expect(within(rail).getByText('Текущая')).toBeTruthy();
    expect(new URLSearchParams(window.location.search).get('evaluatorVersionId')).toBe('v1');
    expect(within(rail).getByRole('button', { name: 'Контракт исполнения' })).toBeTruthy();
    const forecastTrigger = within(rail).getByRole('button', { name: 'Прогноз' });
    expect(forecastTrigger.id).toBe('push-evaluator-forecast-trigger');

    fireEvent.click(forecastTrigger);
    expect(await screen.findByRole('region', { name: 'Панель прогноза' })).toBeTruthy();
    expect(forecastTrigger.getAttribute('aria-expanded')).toBe('true');
    await waitFor(() => expect(new URLSearchParams(window.location.search).get('panel')).toBe('forecast'));
    fireEvent.click(screen.getByRole('button', { name: 'Закрыть прогноз' }));
    await waitFor(() => expect(new URLSearchParams(window.location.search).has('panel')).toBe(false));
    expect(document.activeElement).toBe(forecastTrigger);
  });

  it('shows the clone action in navigation only for users who can manage evaluators', async () => {
    useUserStore.setState({ user: { id: 'admin', name: 'Admin', email: '', initials: 'A', roles: ['ADMIN'],
      permissions: ['PUSH_QUALITY_PROFILE_READ', 'PUSH_QUALITY_PROMPT_EDIT'] } });
    renderPage();
    const navigationActions = screen.getByTestId('push-quality-navigation-actions');
    expect(await within(navigationActions).findByRole('button', { name: 'Пробный запуск' })).toBeTruthy();
    expect(within(navigationActions).getByRole('button', { name: 'Создать на основе' }).id).toBe('push-evaluator-clone-trigger');
  });

  it('preserves unsaved edits on tab switches, and cancellation blocks leaving the page', async () => {
    useUserStore.setState({ user: { id: 'admin', name: 'Admin', email: '', initials: 'A', roles: ['ADMIN'], permissions: ['PUSH_QUALITY_PROMPT_EDIT'] } });
    renderPage();
    fireEvent.change(await screen.findByLabelText('Правило'), { target: { value: 'Новый черновик' } });
    const unload = new Event('beforeunload', { cancelable: true });
    window.dispatchEvent(unload); expect(unload.defaultPrevented).toBe(true);
    fireEvent.click(screen.getByRole('tab', { name: 'Комментарии' }));
    await waitFor(() => expect(window.location.search).toContain('tab=comments'));
    expect(screen.queryByRole('dialog')).toBeNull();
    fireEvent.click(screen.getByRole('tab', { name: 'Определение' }));
    await waitFor(() => expect(window.location.search).toContain('tab=definition'));
    expect(screen.getByLabelText('Правило')).toHaveProperty('value', 'Новый черновик');
    expect(mocks.editorMounts).toHaveBeenCalledTimes(1);
    fireEvent.click(screen.getByRole('link', { name: 'Каталог проверок' }));
    await screen.findByRole('button', { name: 'Продолжить редактирование' });
    fireEvent.click(screen.getByRole('button', { name: 'Продолжить редактирование' }));
    expect(window.location.pathname).toContain('/CHECK_A');
    expect(screen.getByLabelText('Правило')).toHaveProperty('value', 'Новый черновик');
  });

  it('keeps definition lazy on a versions deep link', async () => {
    renderPage('versions');
    await screen.findByTestId('push-quality-shell-title');
    expect(mocks.editorMounts).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole('tab', { name: 'Определение' }));
    await screen.findByLabelText('Правило');
    expect(mocks.editorMounts).toHaveBeenCalledTimes(1);
  });

  it('carries both selected versions into an exploratory quality comparison', async () => {
    useUserStore.setState({ user: { id: 'approver', name: 'Approver', email: '', initials: 'A', roles: [],
      permissions: ['PUSH_QUALITY_PROFILE_READ', 'PUSH_QUALITY_EVALUATOR_APPROVE'] } });
    renderPage('versions', { ...runtime, earlyUiEnabled: true, source: 'SERVER_CAPABILITY' });
    fireEvent.click(await screen.findByRole('button', { name: 'Сравнить на данных' }));
    await waitFor(() => expect(new URLSearchParams(window.location.search).get('tab')).toBe('quality'));
    const parameters = new URLSearchParams(window.location.search);
    expect(parameters.get('draftPurpose')).toBe('EXPLORATORY');
    expect(parameters.get('draftBaselineMode')).toBe('SAVED_VERSION');
    expect(parameters.get('draftBaselineSelectorId')).toBe('baseline-v1');
    expect(parameters.get('draftCandidateVersionId')).toBe('candidate-v2');
  });

  it('allows only same-project and same-version in-page draft transitions', () => {
    const path = '/ai-agent-testing/push-quality/evaluators/CHECK_A';
    const search = '?projectId=p1&evaluatorVersionId=v1&tab=definition';
    expect(evaluatorNavigationPreservesDraft(path, search, `${path}?projectId=p1&evaluatorVersionId=v1&tab=comments&panel=usages`)).toBe(true);
    expect(evaluatorNavigationPreservesDraft(path, search, `${path}?projectId=p2&evaluatorVersionId=v1`)).toBe(false);
    expect(evaluatorNavigationPreservesDraft(path, search, `${path}?projectId=p1&evaluatorVersionId=v2`)).toBe(false);
    expect(evaluatorNavigationPreservesDraft(path, search, 'https://example.com/')).toBe(false);
  });
});
