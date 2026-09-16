import React from 'react';
import { act, cleanup, fireEvent, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { ApiError } from '../../api';
import { useUserStore } from '../../state/useUserStore';
import { PushEvaluatorMetadataHistoryPanel } from './PushEvaluatorMetadataHistoryPanel';
import { PushEvaluatorCloneProvenance } from './PushEvaluatorCloneDialog';
import { getEvaluatorMetadataHistory } from './pushEvaluatorMetadataHistoryApi';
import { getPushEvaluatorCloneSource } from './pushGlobalEvaluatorApi';
import { renderPushQualityTest } from './pushQualityTestHarness';

vi.mock('./pushEvaluatorMetadataHistoryApi', () => ({ getEvaluatorMetadataHistory: vi.fn() }));
vi.mock('./pushGlobalEvaluatorApi', async original => ({
  ...await original<typeof import('./pushGlobalEvaluatorApi')>(), getPushEvaluatorCloneSource: vi.fn(),
}));
const project = '00000000-0000-4000-8000-000000000001', code = 'HISTORY_CHECK';
const created = '2026-09-08T04:00:00Z';
const setIdentity = (read = true, stamp = 'first', id = 'reader') => useUserStore.getState().setAuthenticatedUser({
  id, name: 'Reader', email: 'reader@example.invalid', initials: 'R', authorizationStamp: stamp,
  permissions: ['PUSH_QUALITY_PROMPT_EDIT', ...(read ? ['PUSH_QUALITY_PROFILE_READ'] : [])],
});
const page = () => ({ contractVersion: 'push-evaluator-metadata-history-v1' as const,
  projectId: project, evaluatorCode: code, definitionCreatedAt: created, recordingStartedAt: created,
  nextBeforeRevision: 5, items: [{ definitionRevision: 5, previousLabel: 'Previous name', previousDescription: 'Previous description',
    label: 'Visible historical name', description: 'Recorded description', changedBy: 'historical-actor', changedAt: created }],
});
const tree = () => <><PushEvaluatorMetadataHistoryPanel projectId={project} evaluatorCode={code} active />
  <PushEvaluatorCloneProvenance projectId={project} evaluatorCode={code} /></>;
beforeEach(() => {
  vi.clearAllMocks(); setIdentity();
  vi.mocked(getEvaluatorMetadataHistory).mockResolvedValue(page());
  vi.mocked(getPushEvaluatorCloneSource).mockResolvedValue({ source: {
    evaluatorCode: code, versionId: project, sourceEvaluatorCode: 'ORIGINAL_CHECK', sourceVersionId: project,
    sourceVersion: 1, sourceContentDigest: 'a'.repeat(64), sourcePromptDigest: 'b'.repeat(64),
    createdBy: 'actor', createdAt: created,
  } });
});
afterEach(() => { cleanup(); useUserStore.getState().markAnonymous(null); });

it('immediately removes metadata and clone provenance when read permission is revoked but edit remains', async () => {
  renderPushQualityTest(tree());
  await screen.findByText('Visible historical name'); await screen.findByRole('link', { name: 'ORIGINAL_CHECK · v1' });
  act(() => setIdentity(false));
  expect(screen.queryByText('Visible historical name')).toBeNull();
  expect(screen.queryByRole('link', { name: 'ORIGINAL_CHECK · v1' })).toBeNull();
  expect(getEvaluatorMetadataHistory).toHaveBeenCalledTimes(1);
  expect(getPushEvaluatorCloneSource).toHaveBeenCalledTimes(1);
});

it.each(['stamp', 'principal'] as const)('does not reuse the previous %s history during a pending read or denied response', async dimension => {
  renderPushQualityTest(tree()); await screen.findByText('Visible historical name');
  let reject!: (error: Error) => void;
  vi.mocked(getEvaluatorMetadataHistory).mockImplementation(() => new Promise((_resolve, fail) => { reject = fail; }));
  vi.mocked(getPushEvaluatorCloneSource).mockRejectedValue(new ApiError(403, null, 'Access changed'));
  act(() => setIdentity(true, dimension === 'stamp' ? 'second' : 'first', dimension === 'principal' ? 'another-reader' : 'reader'));
  expect(screen.queryByText('Visible historical name')).toBeNull();
  expect(screen.queryByRole('link', { name: 'ORIGINAL_CHECK · v1' })).toBeNull();
  await waitFor(() => expect(reject).toBeDefined());
  await act(async () => reject(new ApiError(403, null, 'Access changed')));
  await screen.findByText('История сведений недоступна');
  expect(screen.queryByText('Visible historical name')).toBeNull();
});

it('pins older pages to the definition incarnation and hides all retained pages on a denied fetch', async () => {
  renderPushQualityTest(tree()); await screen.findByText('Visible historical name');
  vi.mocked(getEvaluatorMetadataHistory).mockRejectedValue(new ApiError(403, null, 'Access changed'));
  fireEvent.click(screen.getByRole('button', { name: 'Показать более ранние изменения' }));
  await screen.findByText('История сведений недоступна');
  expect(getEvaluatorMetadataHistory).toHaveBeenLastCalledWith(project, code, 5, expect.any(AbortSignal), created);
  expect(screen.queryByText('Visible historical name')).toBeNull();
  expect(screen.queryByRole('button', { name: 'Показать более ранние изменения' })).toBeNull();
});
