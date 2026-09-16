import { cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiError } from '../../api';
import { PushDatasetPreparationHistory } from './PushDatasetPreparationHistory';
import * as historyApi from './pushGoldenInferenceApi';
import { PushQualityTestProviders, renderPushQualityTest } from './pushQualityTestHarness';

vi.mock('./pushGoldenInferenceApi', async importOriginal => ({
  ...(await importOriginal<typeof import('./pushGoldenInferenceApi')>()),
  listPushGoldenInferences: vi.fn(), readPushGoldenInferencePayload: vi.fn(),
}));

const projectId = crypto.randomUUID();
const datasetId = crypto.randomUUID();
const entry = (overrides: Partial<historyApi.PushGoldenInference> = {}): historyApi.PushGoldenInference => ({
  id: crypto.randomUUID(), goldenDatasetId: datasetId, evaluatorCode: 'TECHNICAL',
  evaluatorVersionId: null, stage: 'ANNOTATION', role: 'REVIEWER_A', attempt: 1,
  settings: null, state: 'RECORDED', failureCode: null, fingerprint: 'a'.repeat(64), revision: 1,
  createdAt: '2026-09-14T00:00:00Z', updatedAt: '2026-09-14T00:00:01Z', origin: 'RECORDED_CALL',
  requestAvailable: false, responseAvailable: true, requestMissingReason: 'EXACT_REQUEST_NOT_RECORDED',
  ...overrides,
});
const props = () => ({ projectId, datasetId, canReadPayloads: true });
const open = async (id: string) => fireEvent.click(await screen.findByRole('button', { name: `Открыть вызов ${id}` }));
const runtimePayload = () => ` ${String.fromCodePoint(0x451, 0x43f, 0x440)} ${crypto.randomUUID()}\r\n`;

beforeEach(() => {
  vi.resetAllMocks();
  window.localStorage.clear();
  vi.mocked(historyApi.listPushGoldenInferences).mockResolvedValue([]);
});
afterEach(cleanup);

describe('dataset preparation history', () => {
  it('loads exact response only after selection and does not invent the missing request or model', async () => {
    const call = entry();
    const body = runtimePayload();
    vi.mocked(historyApi.listPushGoldenInferences).mockResolvedValue([call]);
    vi.mocked(historyApi.readPushGoldenInferencePayload).mockResolvedValue(body);
    renderPushQualityTest(<PushDatasetPreparationHistory {...props()} />);
    await screen.findByText('Ответ сохранён');
    expect(historyApi.readPushGoldenInferencePayload).not.toHaveBeenCalled();
    await open(call.id);
    const response = await screen.findByRole('region', { name: 'Ответ языковой модели' });
    expect(response.textContent === body).toBe(true);
    expect(screen.getByText(/Точный запрос не был сохранён/)).toBeTruthy();
    expect(screen.getAllByText('Не сохранена')).toHaveLength(2);
    expect(historyApi.readPushGoldenInferencePayload).toHaveBeenCalledTimes(1);
    expect(historyApi.readPushGoldenInferencePayload).toHaveBeenCalledWith(projectId, call.id, 'response', expect.any(AbortSignal));
    expect(Object.values(localStorage).some(value => value.includes(body))).toBe(false);
    fireEvent.click(screen.getByRole('button', { name: 'Закрыть подробности' }));
    expect(screen.queryByRole('region', { name: 'Ответ языковой модели' })).toBeNull();
    expect(document.activeElement?.getAttribute('aria-label')).toBe(`Открыть вызов ${call.id}`);
  });

  it('keeps every preparation call as one table row instead of a responsive card', async () => {
    const call = entry();
    vi.mocked(historyApi.listPushGoldenInferences).mockResolvedValue([call]);
    renderPushQualityTest(<PushDatasetPreparationHistory {...props()} />);

    const table = await screen.findByRole('table', {
      name: 'Вызовы подготовки датасета',
    });
    expect(table.closest('[class*="responsiveCards"]')).toBeNull();
    const rows = within(table).getAllByRole('row');
    expect(rows).toHaveLength(2);
    expect(rows[1]?.querySelectorAll('[role="cell"]')).toHaveLength(6);
  });

  it('shows unknown outcome without requesting absent content or implying success', async () => {
    const call = entry({ state: 'UNKNOWN', responseAvailable: false, failureCode: 'OUTCOME_UNKNOWN' });
    vi.mocked(historyApi.listPushGoldenInferences).mockResolvedValue([call]);
    renderPushQualityTest(<PushDatasetPreparationHistory {...props()} />);
    await open(call.id);
    expect(screen.getByText(/Просмотр истории не запускает вызов повторно/)).toBeTruthy();
    expect(screen.getByText(/Ответ не сохранён/)).toBeTruthy();
    expect(historyApi.readPushGoldenInferencePayload).not.toHaveBeenCalled();
    expect(screen.queryByText('Вызов выполнен')).toBeNull();
  });

  it('retains native model settings including zero temperature and reads both exact bodies', async () => {
    const call = entry({ origin: 'PLATFORM_EXECUTION', state: 'SUCCEEDED', requestAvailable: true,
      requestMissingReason: null, evaluatorVersionId: crypto.randomUUID(),
      settings: { provider: 'LOCAL_AI', model: crypto.randomUUID(), contextTokens: 32768,
        maximumOutputTokens: 8192, temperature: 0, timeoutSeconds: 60 } });
    const body = runtimePayload();
    vi.mocked(historyApi.listPushGoldenInferences).mockResolvedValue([call]);
    vi.mocked(historyApi.readPushGoldenInferencePayload).mockResolvedValue(body);
    renderPushQualityTest(<PushDatasetPreparationHistory {...props()} />);
    await open(call.id);
    await screen.findByRole('region', { name: 'Ответ языковой модели' });
    expect(historyApi.readPushGoldenInferencePayload).toHaveBeenCalledTimes(2);
    const detail = screen.getByRole('region', { name: 'Подробности вызова подготовки' });
    expect(within(detail).getByText(call.settings!.model)).toBeTruthy();
    expect(within(detail).getByText('Температура').nextElementSibling?.textContent).toBe('0');
  });

  it('never fetches payload without curator permission and hides it when permission is lost', async () => {
    const call = entry();
    const body = runtimePayload();
    vi.mocked(historyApi.listPushGoldenInferences).mockResolvedValue([call]);
    vi.mocked(historyApi.readPushGoldenInferencePayload).mockResolvedValue(body);
    const { rerender, queryClient } = renderPushQualityTest(<PushDatasetPreparationHistory {...props()} canReadPayloads={false} />);
    await open(call.id);
    expect(historyApi.readPushGoldenInferencePayload).not.toHaveBeenCalled();
    expect(screen.getAllByText(/требуется право куратора/)).toHaveLength(2);
    rerender(<PushQualityTestProviders client={queryClient}>
      <PushDatasetPreparationHistory {...props()} />
    </PushQualityTestProviders>);
    await screen.findByRole('region', { name: 'Ответ языковой модели' });
    rerender(<PushQualityTestProviders client={queryClient}>
      <PushDatasetPreparationHistory {...props()} canReadPayloads={false} />
    </PushQualityTestProviders>);
    expect(screen.queryByRole('region', { name: 'Ответ языковой модели' })).toBeNull();
    expect(document.body.textContent?.includes(body)).toBe(false);
  });

  it('loads older pages using the last identity and retains rows on next-page failure', async () => {
    const first = Array.from({ length: historyApi.GOLDEN_INFERENCE_PAGE_SIZE }, () => entry());
    const older = entry();
    vi.mocked(historyApi.listPushGoldenInferences).mockResolvedValueOnce(first)
      .mockRejectedValueOnce(new ApiError(503, null)).mockResolvedValueOnce([older]);
    renderPushQualityTest(<PushDatasetPreparationHistory {...props()} />);
    fireEvent.click(await screen.findByRole('button', { name: 'Загрузить более ранние вызовы' }));
    await screen.findByText('История подготовки недоступна');
    expect(screen.getByText(/Показана ранее загруженная часть истории/)).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Повторить загрузку истории' }));
    await waitFor(() => expect(screen.getByRole('status').textContent).toContain('51 · история загружена полностью'));
    expect(historyApi.listPushGoldenInferences).toHaveBeenLastCalledWith(projectId, datasetId, first.at(-1)!.id, expect.any(AbortSignal));
    expect(screen.getByRole('button', { name: `Открыть вызов ${older.id}` })).toBeTruthy();
    expect(screen.getAllByRole('button', { name: /^Открыть вызов / })).toHaveLength(51);
  });

  it('keeps older rows and the close focus target available when another page is appended', async () => {
    const first = Array.from({ length: historyApi.GOLDEN_INFERENCE_PAGE_SIZE }, () => entry());
    const second = Array.from({ length: historyApi.GOLDEN_INFERENCE_PAGE_SIZE }, () => entry());
    const last = entry();
    const selected = second.at(-1)!;
    vi.mocked(historyApi.listPushGoldenInferences).mockResolvedValueOnce(first)
      .mockResolvedValueOnce(second).mockResolvedValueOnce([last]);
    renderPushQualityTest(<PushDatasetPreparationHistory {...props()} canReadPayloads={false} />);
    fireEvent.click(await screen.findByRole('button', { name: 'Загрузить более ранние вызовы' }));
    await open(selected.id);
    fireEvent.click(screen.getByRole('button', { name: 'Загрузить более ранние вызовы' }));
    await screen.findByRole('button', { name: `Открыть вызов ${last.id}` });
    expect(screen.getAllByRole('button', { name: /^Открыть вызов / })).toHaveLength(101);
    expect(screen.getByRole('region', { name: 'Подробности вызова подготовки' })
      .getAttribute('data-operation-id')).toBe(selected.id);
    fireEvent.click(screen.getByRole('button', { name: 'Закрыть подробности' }));
    expect(document.activeElement?.getAttribute('aria-label')).toBe(`Открыть вызов ${selected.id}`);
    expect(historyApi.readPushGoldenInferencePayload).not.toHaveBeenCalled();
  });

  it('does not label API failures as empty history or leak raw errors', async () => {
    const body = runtimePayload();
    vi.mocked(historyApi.listPushGoldenInferences).mockRejectedValue(new ApiError(503, body, body));
    renderPushQualityTest(<PushDatasetPreparationHistory {...props()} />);
    await screen.findByText('История подготовки недоступна');
    expect(screen.queryByText('Вызовов подготовки пока нет')).toBeNull();
    expect(document.body.textContent?.includes(body)).toBe(false);
  });

  it('shows explicit payload errors with retry instead of an empty successful viewer', async () => {
    const call = entry();
    vi.mocked(historyApi.listPushGoldenInferences).mockResolvedValue([call]);
    vi.mocked(historyApi.readPushGoldenInferencePayload).mockRejectedValue(new ApiError(403, null));
    renderPushQualityTest(<PushDatasetPreparationHistory {...props()} />);
    await open(call.id);
    await screen.findByText('Ответ недоступен');
    expect(screen.queryByRole('region', { name: 'Ответ языковой модели' })).toBeNull();
    expect(screen.getByRole('button', { name: 'Повторить загрузку ответа' })).toBeTruthy();
  });
});
