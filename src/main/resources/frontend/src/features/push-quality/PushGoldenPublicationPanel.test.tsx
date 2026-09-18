import { cleanup, fireEvent, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { PushGoldenPublicationPanel } from './PushGoldenPublicationPanel';
import { getPushGoldenPublication, type PushGoldenPublication } from './pushDatasetMvpStore';
import { renderPushQualityTest } from './pushQualityTestHarness';

vi.mock('./pushDatasetMvpStore', () => ({ getPushGoldenPublication: vi.fn() }));
const empty = (): PushGoldenPublication => ({ projectId: 'project', datasetId: 'dataset', evaluatorCode: 'CHECK',
  datasetStatus: 'READY_TO_PUBLISH', publishedDatasetId: null, publishedRevisionId: null, publication: null, control: null });
const published = (): PushGoldenPublication => ({ ...empty(), publishedRevisionId: 'revision', publication: {
  id: 'publication', state: 'RELEASED', candidateDatasetId: 'dataset', candidateRevisionId: 'revision',
  evaluatorVersionId: 'evaluator-version', controlDatasetId: 'control', controlRevisionId: 'control-revision',
  controlRunId: 'run', decision: 'APPROVED', failureCode: null, releasedRevisionId: 'revision',
  updatedAt: '2026-09-14T09:00:00Z',
} });
beforeEach(() => vi.mocked(getPushGoldenPublication).mockResolvedValue(empty()));
afterEach(() => { cleanup(); vi.resetAllMocks(); });

describe('PushGoldenPublicationPanel', () => {
  it('does not present absent publication as success or offer legacy decisions', async () => {
    renderPushQualityTest(<PushGoldenPublicationPanel projectId="project" datasetId="dataset" />);
    expect(await screen.findByText('Публикация ещё не подготовлена')).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Одобрить' })).toBeNull();
    expect(getPushGoldenPublication).toHaveBeenCalledWith('project', 'dataset');
  });
  it('shows retained partial control progress and its honest failure', async () => {
    vi.mocked(getPushGoldenPublication).mockResolvedValue({ ...empty(), control: {
      id: 'control', preparationRunId: 'preparation', state: 'FAILED', preparedItems: 106, requiredItems: 120,
      datasetId: 'control-dataset', revisionId: null, testRunId: null, completedItems: null,
      failureCode: 'GOLDEN_CONTROL_GENERATION_ATTEMPTS_EXHAUSTED', updatedAt: '2026-09-14T09:00:00Z',
    } });
    renderPushQualityTest(<PushGoldenPublicationPanel projectId="project" datasetId="dataset" />);
    expect(await screen.findByText('106 / 120')).toBeTruthy();
    expect(screen.getByText('Прогон не начат')).toBeTruthy();
    expect(screen.getByText('GOLDEN_CONTROL_GENERATION_ATTEMPTS_EXHAUSTED')).toBeTruthy();
    expect(screen.queryByText('Ревизия опубликована')).toBeNull();
  });
  it('shows the exact released revision from the successor', async () => {
    vi.mocked(getPushGoldenPublication).mockResolvedValue(published());
    renderPushQualityTest(<PushGoldenPublicationPanel projectId="project" datasetId="dataset" />);
    expect(await screen.findByText('Ревизия опубликована')).toBeTruthy();
    expect(screen.getByText('run')).toBeTruthy();
  });
  it('does not label mismatched publication pointers as successful', async () => {
    vi.mocked(getPushGoldenPublication).mockResolvedValue({ ...published(), publishedRevisionId: 'other-revision' });
    renderPushQualityTest(<PushGoldenPublicationPanel projectId="project" datasetId="dataset" />);
    expect(await screen.findByText('Несогласованное состояние публикации')).toBeTruthy();
    expect(screen.queryByText('Ревизия опубликована')).toBeNull();
  });
  it('keeps errors visible and retries the authoritative reader', async () => {
    vi.mocked(getPushGoldenPublication).mockRejectedValueOnce(new Error('Unavailable'));
    renderPushQualityTest(<PushGoldenPublicationPanel projectId="project" datasetId="dataset" />);
    expect(await screen.findByText('Не удалось загрузить состояние публикации')).toBeTruthy();
    const previousCalls = vi.mocked(getPushGoldenPublication).mock.calls.length;
    fireEvent.click(screen.getByRole('button', { name: 'Повторить' }));
    await waitFor(() => expect(getPushGoldenPublication).toHaveBeenCalledTimes(previousCalls + 1));
    expect(await screen.findByText('Публикация ещё не подготовлена')).toBeTruthy();
  });
});
