import { cleanup, fireEvent, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import { PushEvaluatorDetailPage } from './PushEvaluatorDetailPage';
import { renderPushQualityTest } from './pushQualityTestHarness';

const mocks = vi.hoisted(() => ({
  listProjects: vi.fn(),
  getEvaluator: vi.fn(),
  getCapabilities: vi.fn(),
  getDefinition: vi.fn(),
  getUsage: vi.fn(),
  updateDefinition: vi.fn(),
  listExecutions: vi.fn(),
  getExecution: vi.fn(),
}));

vi.mock('./api', () => ({
  listPushEvaluationProjects: mocks.listProjects,
}));

vi.mock('./pushEvaluatorApi', () => ({
  getPushEvaluator: mocks.getEvaluator,
  getPushEvaluatorCapabilities: mocks.getCapabilities,
  getPushEvaluatorDefinition: mocks.getDefinition,
  getPushEvaluatorUsages: mocks.getUsage,
  updatePushEvaluatorDefinition: mocks.updateDefinition,
  createPushEvaluatorIdempotencyKey: () => 'test-idempotency-key',
  listPushEvaluatorExecutions: mocks.listExecutions,
  getPushEvaluatorExecution: mocks.getExecution,
}));

vi.mock('./PushEvaluatorPromptEditor', () => ({
  PushEvaluatorPromptEditor: () => <div>Редактор промпта</div>,
}));

const projectId = '10000000-0000-0000-0000-000000000001';
const evaluatorCode = 'TOV_FRIENDLY_TONE';

beforeEach(() => {
  vi.clearAllMocks();
  useTestCasesStore.getState().setSelectedProjectId(projectId);
  window.history.replaceState(
    {},
    '',
    `/ai-agent-testing/push-quality/evaluators/${evaluatorCode}?projectId=${projectId}`,
  );
  mocks.listProjects.mockResolvedValue([{ id: projectId, name: 'Push project' }]);
  mocks.getEvaluator.mockResolvedValue({
    summary: {
      evaluatorCode,
      label: 'Дружелюбный тон',
      description: 'Тон дружелюбный, но не фамильярный.',
      lifecycleState: 'ACTIVE',
      familyCode: 'CUSTOM_FAMILY',
      applicability: 'ALWAYS',
      severity: 'MEDIUM',
      maintainer: 'BRAND_VOICE_OWNER',
      definitionOwnership: 'PROJECT',
      definitionRevision: 1,
      sourceStatus: 'RULE_MAPPED',
      authority: 'ADVISORY_ONLY',
      resultContract: {
        valueKind: 'ADVISORY',
        direction: 'NEUTRAL',
        outcomeMapping: 'ADVISORY_NO_SCORE',
        evidenceRequired: true,
      },
      versionRef: { policyVersion: 'tov-policy-ru-RU-rollout-v1' },
    },
    implementation: { mechanisms: ['SEMANTIC'] },
    contextRequirements: [],
    referenceRequirements: [],
  });
  mocks.getCapabilities.mockResolvedValue({ operations: [] });
  mocks.getDefinition.mockResolvedValue({
    etag: 'definition-etag-1',
    resource: {
      evaluatorCode,
      label: 'Дружелюбный тон',
      description: 'Тон дружелюбный, но не фамильярный.',
      lifecycleState: 'ACTIVE',
      actions: [{ code: 'EDIT_METADATA', allowed: true }],
    },
  });
  mocks.getUsage.mockResolvedValue({
    summary: {
      available: true,
      publishedProfileCount: 0,
      activeDraftCount: 0,
      historicalPublishedProfileCount: 0,
    },
    rows: [],
  });
  mocks.updateDefinition.mockResolvedValue({});
  mocks.listExecutions.mockResolvedValue({ items: [] });
  mocks.getExecution.mockResolvedValue({ rows: [], llmExchanges: [] });
  Object.defineProperty(HTMLElement.prototype, 'scrollIntoView', {
    configurable: true,
    value: vi.fn(),
  });
});

afterEach(() => {
  cleanup();
  window.history.replaceState({}, '', '/');
});

describe('PushEvaluatorDetailPage', () => {
  it('edits and saves evaluator metadata on the detail page', async () => {
    mocks.getCapabilities.mockResolvedValue({
      readOnly: false,
      operations: [{ code: 'EDIT_EVALUATOR', allowed: true }],
    });
    renderPushQualityTest(
      <PushEvaluatorDetailPage evaluatorCode={evaluatorCode} />,
    );

    const description = await screen.findByRole('textbox', { name: 'Описание проверки' });
    fireEvent.change(description, { target: { value: 'Обновлённое описание.' } });
    fireEvent.click(screen.getByRole('button', { name: 'Сохранить изменения' }));

    await waitFor(() => expect(mocks.updateDefinition).toHaveBeenCalledWith(
      projectId,
      evaluatorCode,
      'definition-etag-1',
      'test-idempotency-key',
      {
        label: 'Дружелюбный тон',
        description: 'Обновлённое описание.',
      },
    ));
  });

  it('returns to the evaluator library without selecting an evaluator', async () => {
    renderPushQualityTest(
      <PushEvaluatorDetailPage evaluatorCode={evaluatorCode} />,
    );

    fireEvent.click(await screen.findByRole('button', { name: 'В библиотеку' }));

    await waitFor(() => expect(window.location.href).toBe(
      `http://localhost:3000/ai-agent-testing/push-quality/evaluators?projectId=${projectId}`,
    ));
    expect(new URLSearchParams(window.location.search).has('peek')).toBe(false);
  });

  it('shows page sections in the navigation row and scrolls to the selected section', async () => {
    const { container } = renderPushQualityTest(
      <PushEvaluatorDetailPage evaluatorCode={evaluatorCode} />,
    );

    const navigation = await screen.findByRole('tablist', { name: 'Разделы проверки' });
    expect(screen.getByRole('tab', { name: 'Обзор' }).getAttribute('aria-selected'))
      .toBe('true');
    expect(screen.getByRole('tab', { name: 'Настройка и версии' })).toBeTruthy();
    expect(screen.getByRole('tab', { name: 'История вызовов' })).toBeTruthy();
    expect(navigation).toBeTruthy();
    expect(container.querySelector('#push-evaluator-detail-section-overview')).toBeTruthy();
    expect(container.querySelector('#push-evaluator-detail-section-configuration')).toBeTruthy();
    expect(container.querySelector('#push-evaluator-detail-section-runs')).toBeTruthy();

    fireEvent.click(screen.getByRole('tab', { name: 'Настройка и версии' }));

    await waitFor(() => expect(window.location.hash)
      .toBe('#push-evaluator-detail-section-configuration'));
    expect(screen.getByRole('tab', {
      name: 'Настройка и версии',
    }).getAttribute('aria-selected')).toBe('true');
    await waitFor(() => expect(HTMLElement.prototype.scrollIntoView).toHaveBeenCalledWith({
      behavior: 'smooth',
      block: 'start',
    }));
  });

  it('opens the exact input and output of a selected execution from an explicit action', async () => {
    mocks.listExecutions.mockResolvedValue({
      items: [{
        runId: 'run-1',
        profileName: 'Профиль проверки',
        evaluatorVersion: 3,
        outcomeState: 'NO_VIOLATIONS',
        processedRows: 1,
        totalRows: 1,
        semanticAttemptCount: 0,
        startedAt: '2026-08-08T10:00:00Z',
        runHref: `/ai-agent-testing/push-quality/run-1?projectId=${projectId}`,
      }],
    });
    mocks.getExecution.mockResolvedValue({
      rows: [{
        rowId: 'row-1',
        rowNumber: 1,
        inputValues: { title: 'Короткий заголовок' },
        result: { status: 'COMPLETED', score: 100 },
      }],
      llmExchanges: [],
    });

    renderPushQualityTest(
      <PushEvaluatorDetailPage evaluatorCode={evaluatorCode} />,
    );

    fireEvent.click(await screen.findByRole('button', { name: 'Посмотреть' }));

    expect(await screen.findByText('Отправлено на проверку')).toBeTruthy();
    expect(screen.getByText('Получено от проверки')).toBeTruthy();
    expect(screen.getByText(/Короткий заголовок/)).toBeTruthy();
    expect(screen.getByText(/COMPLETED/)).toBeTruthy();
    expect(mocks.getExecution).toHaveBeenCalledWith(projectId, evaluatorCode, 'run-1');
  });
});
