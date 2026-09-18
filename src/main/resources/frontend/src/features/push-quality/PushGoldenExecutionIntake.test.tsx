import React from 'react';
import { cleanup, fireEvent, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { useUserStore } from '../../state/useUserStore';
import { renderPushQualityTest } from './pushQualityTestHarness';
import { PushGoldenExecutionIntake } from './PushGoldenExecutionIntake';
import * as intake from './pushGoldenExecutionIntakeApi';
import * as programs from './pushGoldenProgramApi';
vi.mock('./pushGoldenExecutionIntakeApi', () => ({ previewGoldenExecution: vi.fn(), createGoldenExecution: vi.fn() }));
vi.mock('./pushGoldenProgramApi', () => ({ listPushGoldenEvaluatorDatasets: vi.fn() }));
const id = '71000000-0000-4000-8000-000000000001';
const context: intake.GoldenExecutionContext = { projectId: id, evaluatorCode: 'TEST_RULE', runId: id, attemptId: id,
  memberId: 'member:1', evaluatorVersionId: id, source: 'PROFILE' };
beforeEach(() => {
  vi.clearAllMocks();
  useUserStore.getState().setAuthenticatedUser({ id: 'curator', name: 'Curator', email: 'curator@example.invalid', initials: 'C',
    permissions: ['PUSH_QUALITY_GOLDEN_CURATE', 'PUSH_QUALITY_PROFILE_READ', 'PUSH_QUALITY_LLM_TRACE_READ', 'PUSH_QUALITY_EVALUATION_READ'] });
  vi.mocked(programs.listPushGoldenEvaluatorDatasets).mockResolvedValue({ nextAfterId: null,
    datasets: [{ id, evaluatorCode: 'TEST_RULE', anchorEvaluatorVersionNumber: 1, status: 'LABELING' } as never] });
  vi.mocked(intake.previewGoldenExecution).mockResolvedValue({ datasetId: id, datasetRevision: 1,
    confirmationDigest: 'a'.repeat(64), expiresAt: new Date(Date.now() + 60_000).toISOString(),
    title: 'SOURCE_TITLE', body: 'SOURCE_BODY', insightTitle: null, insightDescription: null,
    contentPreparationVersion: 'push-golden-execution-source-original-v2' });
  vi.mocked(intake.createGoldenExecution).mockResolvedValue({ candidate: { id, projectId: id, datasetId: id,
    status: 'PENDING_REVIEW', revision: 1, existing: false }, cleanupPending: false });
});
afterEach(() => { cleanup(); useUserStore.getState().markAnonymous(null); });
const render = () => renderPushQualityTest(<PushGoldenExecutionIntake context={context} authScope={['curator']} enabled />);
async function preview() {
  fireEvent.click(screen.getByRole('button', { name: 'Добавить в Golden' }));
  fireEvent.change(await screen.findByRole('combobox', { name: 'Набор Golden' }), { target: { value: id } });
  expect(intake.previewGoldenExecution).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole('button', { name: 'Проверить источник и набор' }));
  await screen.findByText('SOURCE_BODY');
}
it.each(['PROFILE', 'EVALUATOR_TEST'] as const)('requires explicit preview and confirmation for %s and preserves exact member', async source => {
  context.source = source; render();
  expect(programs.listPushGoldenEvaluatorDatasets).not.toHaveBeenCalled();
  await preview();
  expect(intake.createGoldenExecution).not.toHaveBeenCalled();
  fireEvent.change(screen.getByRole('textbox', { name: /Обоснование/ }), { target: { value: 'Independent review required' } });
  fireEvent.click(screen.getByRole('button', { name: 'Подтвердить перенос в Golden' }));
  await screen.findByText(/Кандидат создан/);
  expect(intake.createGoldenExecution).toHaveBeenCalledTimes(1);
  expect(intake.createGoldenExecution).toHaveBeenCalledWith(context, { datasetId: id, confirmationDigest: 'a'.repeat(64),
    expectedResult: 'FAIL', rationale: 'Independent review required' });
});
it('does not expose the retired campaign context in the Golden preview', async () => {
  vi.mocked(intake.previewGoldenExecution).mockResolvedValue({ datasetId: id, datasetRevision: 1,
    confirmationDigest: 'a'.repeat(64), expiresAt: new Date(Date.now() + 60_000).toISOString(),
    title: 'SOURCE_TITLE', body: 'SOURCE_BODY', insightTitle: 'INSIGHT_TITLE',
    insightDescription: 'INSIGHT_DESCRIPTION', contentPreparationVersion: 'push-golden-execution-source-original-v2',
    campaignContext: 'legacy-campaign-context', userId: 'legacy-user', locale: 'ru-RU',
    platform: 'ANDROID', campaignType: 'PROMO', subjectGroupKey: 'legacy-group',
  } as unknown as intake.GoldenExecutionPreview);
  render();
  await preview();
  expect(screen.getByText('SOURCE_TITLE')).toBeTruthy();
  expect(screen.getByText('SOURCE_BODY')).toBeTruthy();
  expect(screen.getByText('INSIGHT_TITLE')).toBeTruthy();
  expect(screen.getByText('INSIGHT_DESCRIPTION')).toBeTruthy();
  expect(screen.queryByText('Контекст кампании')).toBeNull();
  expect(screen.queryByText('legacy-campaign-context')).toBeNull();
});
it('discards source and cached preview on close', async () => {
  const { queryClient } = render(); await preview();
  fireEvent.click(screen.getByRole('button', { name: 'Закрыть перенос в Golden' }));
  expect(screen.queryByText('SOURCE_BODY')).toBeNull();
  await waitFor(() => expect(queryClient.getQueryCache().findAll({ queryKey: ['golden-intake-preview'] })).toHaveLength(0));
  expect(intake.createGoldenExecution).not.toHaveBeenCalled();
});
it('never loads data for a user without permissions', () => {
  useUserStore.getState().markAnonymous(null); render();
  expect(screen.queryByRole('button')).toBeNull();
  expect(programs.listPushGoldenEvaluatorDatasets).not.toHaveBeenCalled();
  expect(intake.previewGoldenExecution).not.toHaveBeenCalled();
});
