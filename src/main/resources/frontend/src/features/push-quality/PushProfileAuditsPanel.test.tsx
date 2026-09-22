import { cleanup, fireEvent, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { PushProfileAuditsPanel } from './PushProfileAuditsPanel';
import { PushQualityTestProviders, renderPushQualityTest } from './pushQualityTestHarness';
import type { PushProfileAuditPage } from './pushProfileApi';

const listAudits = vi.hoisted(() => vi.fn());
vi.mock('./pushProfileApi', () => ({ listPushProfileAudits: listAudits }));

const projectId = '10000000-0000-0000-0000-000000000001';
const familyId = '30000000-0000-0000-0000-000000000001';
const auditPage = (page = 0, totalItems = 1): PushProfileAuditPage => ({
  projectId,
  profileFamilyId: familyId,
  page,
  size: 20,
  totalItems,
  totalPages: Math.ceil(totalItems / 20),
  items: Array.from({ length: Math.min(20, Math.max(0, totalItems - page * 20)) }, (_, index) => ({
    runId: `run-${page * 20 + index}`,
    sourceFilename: `audit-${page * 20 + index}.csv`,
    profileId: 'profile-exact-version',
    profileVersion: 7,
    createdAt: '2026-09-22T10:00:00Z',
  })),
});

const renderPanel = () => renderPushQualityTest(
  <PushProfileAuditsPanel projectId={projectId} familyId={familyId} />,
);

describe('profile audits sidebar', () => {
  beforeEach(() => {
    listAudits.mockReset();
    listAudits.mockResolvedValue(auditPage());
  });
  afterEach(cleanup);

  it('shows a loading state without an empty-state flash', () => {
    listAudits.mockReturnValue(new Promise(() => {}));
    renderPanel();
    expect(screen.getByText('Загружаем аудиты…')).toBeTruthy();
    expect(screen.queryByText('Этот профиль ещё не использовался в аудитах.')).toBeNull();
  });

  it('links the file to its audit and the exact applied version to its profile', async () => {
    renderPanel();
    const file = await screen.findByRole('link', { name: 'audit-0.csv' });
    expect(file.getAttribute('href')).toBe(`/ai-agent-testing/push-quality/run-0?projectId=${projectId}`);
    expect(screen.getByRole('link', { name: 'Версия профиля 7' }).getAttribute('href'))
      .toBe(`/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&version=7`);
    expect(listAudits).toHaveBeenCalledWith(projectId, familyId, 0, 20, expect.any(AbortSignal));
    expect(screen.getByText('1–1 из 1')).toBeTruthy();
    expect((screen.getByRole('button', { name: 'Предыдущие аудиты' }) as HTMLButtonElement).disabled).toBe(true);
    expect((screen.getByRole('button', { name: 'Следующие аудиты' }) as HTMLButtonElement).disabled).toBe(true);
  });

  it('shows an empty state for a profile never used in an audit', async () => {
    listAudits.mockResolvedValue(auditPage(0, 0));
    renderPanel();
    expect(await screen.findByText('Этот профиль ещё не использовался в аудитах.')).toBeTruthy();
    expect(screen.queryByRole('list')).toBeNull();
    expect(screen.queryByRole('button', { name: 'Следующие аудиты' })).toBeNull();
  });

  it('reports an error instead of empty data and retries on request', async () => {
    listAudits.mockRejectedValueOnce(new Error('unavailable')).mockResolvedValueOnce(auditPage());
    renderPanel();
    expect(await screen.findByRole('alert')).toBeTruthy();
    expect(screen.queryByText('Этот профиль ещё не использовался в аудитах.')).toBeNull();
    fireEvent.click(screen.getByRole('button', { name: 'Повторить загрузку' }));
    expect(await screen.findByRole('link', { name: 'audit-0.csv' })).toBeTruthy();
    expect(screen.queryByRole('alert')).toBeNull();
  });

  it('loads pages from the server and can return to the preceding page', async () => {
    listAudits.mockImplementation((_project: string, _family: string, page: number) => Promise.resolve(auditPage(page, 21)));
    renderPanel();
    expect(await screen.findByText('1–20 из 21')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Следующие аудиты' }));
    expect(await screen.findByText('21–21 из 21')).toBeTruthy();
    expect(screen.queryByRole('link', { name: 'audit-0.csv' })).toBeNull();
    expect(listAudits).toHaveBeenCalledWith(projectId, familyId, 1, 20, expect.any(AbortSignal));
    fireEvent.click(screen.getByRole('button', { name: 'Предыдущие аудиты' }));
    expect(await screen.findByRole('link', { name: 'audit-0.csv' })).toBeTruthy();
  });

  it('keeps a missing filename navigable without inventing a filename', async () => {
    const response = auditPage();
    response.items[0].sourceFilename = null;
    listAudits.mockResolvedValue(response);
    renderPanel();
    expect(await screen.findByRole('link', { name: 'Файл без названия' })).toBeTruthy();
  });

  it('does not carry audits into another project or family', async () => {
    const view = renderPanel();
    await screen.findByRole('link', { name: 'audit-0.csv' });
    listAudits.mockResolvedValue({ ...auditPage(0, 0), projectId: 'another-project', profileFamilyId: 'another-family' });
    view.rerender(
      <PushQualityTestProviders client={view.queryClient}>
        <PushProfileAuditsPanel projectId="another-project" familyId="another-family" />
      </PushQualityTestProviders>,
    );
    await waitFor(() => expect(listAudits).toHaveBeenCalledWith('another-project', 'another-family', 0, 20, expect.any(AbortSignal)));
    expect(await screen.findByText('Этот профиль ещё не использовался в аудитах.')).toBeTruthy();
    expect(screen.queryByRole('link', { name: 'audit-0.csv' })).toBeNull();
  });
});
