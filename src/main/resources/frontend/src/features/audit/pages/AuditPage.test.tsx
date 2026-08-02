import { act, cleanup, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { RouterProvider } from '../../../hooks/useRouter';
import { useUserStore } from '../../../state/useUserStore';
import { auditApi, AuditApiError } from '../api/auditApi';
import { authApi } from '../../auth/authApi';
import type { AuditEventDetail, AuditEventListItem, AuditEventPage } from '../api/auditApiTypes';
import { FluentThemeProvider } from '../../../components/fluent';
import { AuditPage } from './AuditPage';

vi.mock('../api/auditApi', async (importOriginal) => {
  const original = await importOriginal<typeof import('../api/auditApi')>();
  return {
    ...original,
    auditApi: {
      capabilities: vi.fn(),
      eventTypes: vi.fn(),
      listEvents: vi.fn(),
      eventDetail: vi.fn(),
      relatedEvents: vi.fn(),
      newEvents: vi.fn(),
      sensitiveView: vi.fn(),
      createExport: vi.fn(),
      exportStatus: vi.fn(),
      downloadExport: vi.fn(),
    },
  };
});

vi.mock('../../auth/authApi', async (importOriginal) => {
  const original = await importOriginal<typeof import('../../auth/authApi')>();
  return { ...original, authApi: { ...original.authApi, reauthenticate: vi.fn() } };
});

const apiMock = vi.mocked(auditApi);
const authApiMock = vi.mocked(authApi);

const event = (id: string, type: string, occurredAt: string): AuditEventListItem => ({
  eventId: id,
  eventType: type,
  schemaVersion: 1,
  category: type.startsWith('agent.') ? 'AGENT_LIFECYCLE' : 'SECURITY_ACCESS',
  occurredAt,
  observedAt: occurredAt,
  recordedAt: occurredAt,
  environment: 'test',
  action: type.split('.').at(-1) || 'unknown',
  outcome: type.endsWith('failed') ? 'FAILURE' : 'SUCCESS',
  severity: type.endsWith('failed') ? 'ERROR' : 'INFO',
  summaryCode: `audit.${type}`,
  actor: { type: 'AGENT', id: 'test-designer', displaySnapshot: 'Test Designer' },
  initiator: { type: 'HUMAN', id: 'user-1', displaySnapshot: 'QA Lead' },
  target: { type: 'agent-run', id: id, displaySnapshot: 'Run' },
  scope: { type: 'INSTANCE', id: 'platform', projectId: '550e8400-e29b-41d4-a716-446655440000' },
  correlation: { requestId: 'request-1', runId: '0d238070-1fd2-45d6-af55-fbda7ff59c29' },
  source: { system: 'agent-runtime', recordType: 'run', recordId: id, sequence: 0, provenance: 'NATIVE' },
  dataClassification: 'INTERNAL',
  redactionStatus: 'REDACTED',
  retentionClass: 'AGENT_LIFECYCLE',
});

const newest = event('11111111-1111-4111-8111-111111111111', 'agent.run.completed', '2026-07-16T10:00:00Z');
const older = event('22222222-2222-4222-8222-222222222222', 'agent.run.failed', '2026-07-16T09:00:00Z');
const assistantFailure: AuditEventListItem = {
  ...event('44444444-4444-4444-8444-444444444444', 'assistant.turn.failed', '2026-07-18T00:05:06Z'),
  category: 'AGENT_LIFECYCLE',
  actor: { type: 'AGENT', id: 'assistant-orchestrator' },
  initiator: { type: 'HUMAN', id: 'admin-1' },
  target: { type: 'ASSISTANT_TURN', id: '55555555-5555-4555-8555-555555555555' },
  correlation: {
    correlationId: '55555555-5555-4555-8555-555555555555',
    sessionId: '66666666-6666-4666-8666-666666666666',
    runId: '77777777-7777-4777-8777-777777777777',
  },
  source: {
    system: 'assistant-runtime',
    recordType: 'assistant_turn_event_journal',
    recordId: '88888888-8888-4888-8888-888888888888',
    sequence: 0,
    provenance: 'NATIVE',
  },
  reasonCode: 'INTERNAL_FAILURE',
  diagnosticRef: 'assistant-stream-diagnostic-1',
  dataClassification: 'RESTRICTED',
};

const page = (items: AuditEventListItem[], cursor?: string): AuditEventPage => ({
  items,
  nextCursor: cursor,
  hasMore: Boolean(cursor),
  snapshotAt: '2026-07-16T10:01:00Z',
  sourceHealth: [{ source: 'agent-runtime', status: 'DEGRADED', lagSeconds: 42 }],
  appliedFilters: {
    from: '2026-07-15T10:01:00Z', to: '2026-07-16T10:01:00Z',
    categories: [], eventTypes: [], outcomes: [], severities: [],
  },
});

const detail: AuditEventDetail = {
  event: newest,
  changes: [],
  metadata: {},
  restrictedFieldsOmitted: true,
};

const capabilities = {
  uiEnabled: true,
  view: true,
  viewSensitive: false,
  export: false,
  administer: false,
  instanceScopeOnly: true,
  maxPageSize: 100,
  maxRangeDays: 31,
};

const profile = (stamp: string) => ({
  id: 'admin-1', name: 'Admin', email: 'admin@example.test', initials: 'AD',
  roles: ['ADMIN'], permissions: ['AUDIT_VIEW'], authorizationStamp: stamp,
});

const renderPage = () => {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const rendered = render(
    <FluentThemeProvider>
      <QueryClientProvider client={queryClient}>
        <RouterProvider><AuditPage /></RouterProvider>
      </QueryClientProvider>
    </FluentThemeProvider>,
  );
  return { ...rendered, queryClient };
};

describe('AuditPage', () => {
  beforeEach(() => {
    window.history.replaceState({}, '', '/audit');
    useUserStore.setState({ user: profile('stamp-1'), status: 'authenticated', authIssue: null, isAuthenticated: true });
    apiMock.capabilities.mockResolvedValue(capabilities);
    apiMock.eventTypes.mockResolvedValue([]);
    apiMock.listEvents.mockResolvedValue(page([newest, older]));
    apiMock.eventDetail.mockResolvedValue(detail);
    apiMock.relatedEvents.mockResolvedValue({ items: [] });
    apiMock.newEvents.mockResolvedValue({ hasNewEvents: false, newestRecordedAt: null, checkedAt: '2026-07-16T10:01:30Z' });
    apiMock.sensitiveView.mockResolvedValue({ ...detail, restrictedFieldsOmitted: false });
    apiMock.createExport.mockResolvedValue({
      jobId: '33333333-3333-4333-8333-333333333333',
      status: 'PENDING',
      downloadToken: 'one-time-export-token-that-never-enters-state',
      snapshotAt: '2026-07-16T10:01:00Z',
      expiresAt: '2026-07-16T10:16:00Z',
    });
    apiMock.exportStatus.mockResolvedValue({
      jobId: '33333333-3333-4333-8333-333333333333',
      status: 'COMPLETED',
      format: 'CSV',
      snapshotAt: '2026-07-16T10:01:00Z',
      rowCount: 2,
      byteCount: 128,
      failureCode: null,
      downloadUrl: '/api/v1/audit/exports/33333333-3333-4333-8333-333333333333/download',
      createdAt: '2026-07-16T10:01:00Z',
      completedAt: '2026-07-16T10:01:02Z',
      expiresAt: '2026-07-16T10:16:00Z',
    });
    apiMock.downloadExport.mockResolvedValue({ blob: new Blob(['eventId\n1']), filename: 'audit.csv' });
    authApiMock.reauthenticate.mockResolvedValue({
      userId: 'admin-1', username: 'admin@example.test', displayName: 'Admin', email: 'admin@example.test',
      roles: ['ADMIN'], permissions: ['AUDIT_VIEW', 'AUDIT_VIEW_SENSITIVE'], authorizationStamp: 'stamp-1',
      authenticatedAt: '2026-07-16T10:02:00Z', mustChangePassword: false,
    });
  });

  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  it('показывает server order без edit/delete/client sort и доступный restricted detail', async () => {
    const user = userEvent.setup();
    renderPage();

    expect(await screen.findByText('Запуск агента завершён')).toBeTruthy();
    const rows = screen.getAllByRole('row').slice(1);
    expect(within(rows[0]).getByText('Запуск агента завершён')).toBeTruthy();
    expect(within(rows[1]).getByText('Запуск агента завершился ошибкой')).toBeTruthy();
    expect(screen.getByRole('columnheader', { name: 'Время' }).getAttribute('aria-sort')).toBe('descending');
    expect(screen.queryByRole('button', { name: /редактировать/i })).toBeNull();
    expect(screen.queryByRole('button', { name: /удалить/i })).toBeNull();
    expect(await screen.findByText('Результаты могут быть неполными')).toBeTruthy();
    expect(screen.getByText(/1 источник требует внимания/)).toBeTruthy();
    expect(screen.queryByText('agent-runtime')).toBeNull();
    await user.click(screen.getByRole('button', { name: 'Подробнее' }));
    const sourceDrawer = await screen.findByRole('dialog', { name: 'Технические сведения об источниках аудита' });
    expect(within(sourceDrawer).getByText('agent-runtime')).toBeTruthy();
    await user.keyboard('{Escape}');
    const opener = await screen.findByRole(
      'row',
      { name: /Запуск агента завершён,/ },
      { timeout: 5_000 },
    );
    await user.click(opener);
    const dialog = await screen.findByRole('dialog', { name: 'Запуск агента завершён' });
    expect(window.location.search).toContain(`event=${newest.eventId}`);
    expect(within(dialog).getByText('Часть полей скрыта')).toBeTruthy();
    expect(document.querySelector('.fui-OverlayDrawer__backdrop')).toBeNull();
    expect(screen.getByRole('grid', { name: 'События аудита в порядке от новых к старым' })).toBeTruthy();
    const closeButton = within(dialog).getByRole('button', { name: 'Закрыть детали' });
    await waitFor(() => {
      expect(document.activeElement).toBe(closeButton);
    });

    await user.keyboard('{Escape}');
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
    await waitFor(() => expect(document.activeElement).toBe(opener));
  });

  it('раскрывает причину ошибки ассистента и копирует безопасный пакет для Codex', async () => {
    const user = userEvent.setup();
    const writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, 'clipboard', {
      configurable: true,
      value: { writeText },
    });
    apiMock.listEvents.mockResolvedValue(page([assistantFailure]));
    apiMock.eventDetail.mockResolvedValue({
      event: assistantFailure,
      changes: [],
      metadata: {
        component: 'assistant-event-stream',
        errorCode: 'INTERNAL_FAILURE',
        diagnosticAvailable: true,
        captureStatus: 'CAPTURED',
        retryable: false,
        interactionMode: 'CHAT',
        safeMessage: 'Внутренняя ошибка помощника.',
        failureType: 'java.lang.IllegalStateException',
        rootCauseType: 'java.lang.IllegalArgumentException',
        failureMessage: 'Нарушено состояние обработки.',
        rootCauseMessage: 'Не найден обязательный параметр.',
        failureOrigin: 'com.svedentsov.qa.chat.ChatService.send(ChatService.java:77)',
        sourceReference: 'cca63cdb-…17d4ea',
        causeChain: [{
          type: 'java.lang.IllegalArgumentException',
          message: 'Не найден обязательный параметр.',
          origin: 'com.svedentsov.qa.chat.ChatService.send(ChatService.java:77)',
        }],
        stackFrames: ['com.svedentsov.qa.chat.ChatService.send(ChatService.java:77)'],
      },
      restrictedFieldsOmitted: false,
    });

    renderPage();
    await user.click(await screen.findByRole('row', {
      name: /Сообщение ассистента завершилось ошибкой,/,
    }));

    const dialog = await screen.findByRole('dialog', { name: 'Сообщение ассистента завершилось ошибкой' });
    expect(within(dialog).getByRole('heading', { name: 'Что конкретно пошло не так' })).toBeTruthy();
    expect(within(dialog).getAllByText('java.lang.IllegalArgumentException')).not.toHaveLength(0);
    expect(within(dialog).getAllByText('com.svedentsov.qa.chat.ChatService.send(ChatService.java:77)')).not.toHaveLength(0);
    expect(within(dialog).getByText('cca63cdb-…17d4ea')).toBeTruthy();
    await user.click(within(dialog).getByRole('button', { name: 'Копировать пакет для Codex' }));

    await waitFor(() => expect(writeText).toHaveBeenCalledTimes(1));
    const copied = String(writeText.mock.calls[0][0]);
    expect(copied).toContain('# Диагностика ошибки ассистента');
    expect(copied).toContain('java.lang.IllegalArgumentException');
    expect(copied).toContain('assistant-stream-diagnostic-1');
    expect(copied).toContain('cca63cdb-…17d4ea');
    expect(copied).not.toContain('cca63cdb-2e1c-4728-9226-18c6e317d4ea');
    expect(copied).not.toContain('prompt');
    expect(await within(dialog).findAllByText('Диагностический пакет для Codex скопирован.')).not.toHaveLength(0);
  });

  it('загружает следующую страницу только по opaque cursor', async () => {
    const user = userEvent.setup();
    apiMock.listEvents.mockImplementation(async (_filters, cursor) => (
      cursor ? page([older]) : page([newest], 'signed.next')
    ));
    renderPage();

    await user.click(await screen.findByRole('button', { name: 'Загрузить ещё' }));
    expect(await screen.findByText('Запуск агента завершился ошибкой')).toBeTruthy();
    expect(apiMock.listEvents).toHaveBeenLastCalledWith(
      expect.any(Object), 'signed.next', 50, expect.any(AbortSignal),
    );
  });

  it('не раскрывает counts или list при прямом переходе без server capability', async () => {
    apiMock.capabilities.mockResolvedValue({ ...capabilities, view: false });
    renderPage();

    expect(await screen.findByRole('heading', { name: 'Недостаточно прав' })).toBeTruthy();
    expect(apiMock.listEvents).not.toHaveBeenCalled();
  });

  it('удаляет audit cache при смене authorization boundary', async () => {
    const { queryClient } = renderPage();
    expect(await screen.findByText('Запуск агента завершён')).toBeTruthy();

    act(() => useUserStore.setState({ user: profile('stamp-2') }));
    await waitFor(() => expect(apiMock.capabilities).toHaveBeenCalledTimes(2));
    await waitFor(() => {
      const keys = queryClient.getQueryCache().getAll().map((query) => JSON.stringify(query.queryKey));
      expect(keys.some((key) => key.includes('stamp-1'))).toBe(false);
      expect(keys.some((key) => key.includes('stamp-2'))).toBe(true);
    });
  });

  it('показывает новые события баннером и не переставляет строки до подтверждения', async () => {
    const user = userEvent.setup();
    apiMock.listEvents
      .mockResolvedValueOnce(page([newest]))
      .mockResolvedValueOnce(page([older, newest]));
    apiMock.newEvents.mockResolvedValue({
      hasNewEvents: true,
      newestRecordedAt: '2026-07-16T10:02:00Z',
      checkedAt: '2026-07-16T10:02:01Z',
    });
    renderPage();

    expect(await screen.findByText('После текущего snapshot появились новые события. Открытая выдача не изменена.')).toBeTruthy();
    expect(screen.queryByText('Запуск агента завершился ошибкой')).toBeNull();
    await user.click(screen.getByRole('button', { name: 'Показать новые события' }));
    expect(await screen.findByText('Запуск агента завершился ошибкой')).toBeTruthy();
    expect(apiMock.listEvents).toHaveBeenCalledTimes(2);
  });

  it('загружает server-related события и открывает их по immutable event ID', async () => {
    const user = userEvent.setup();
    apiMock.relatedEvents.mockResolvedValue({ items: [{ event: older, relation: 'PARENT_CHILD_RUN' }] });
    apiMock.eventDetail.mockImplementation(async (eventId) => ({
      ...detail,
      event: eventId === older.eventId ? older : newest,
    }));
    renderPage();

    await user.click(await screen.findByRole('row', { name: /Запуск агента завершён,/ }));
    const relatedButton = await screen.findByRole('button', { name: /Запуск агента завершился ошибкой.*Родительский или дочерний запуск/i });
    await user.click(relatedButton);
    await waitFor(() => expect(window.location.search).toContain(`event=${older.eventId}`));
    expect(await screen.findByRole('dialog', { name: 'Запуск агента завершился ошибкой' })).toBeTruthy();
  });

  it('показывает только server-authorized local target link и сохраняет snapshot удалённого target без ссылки', async () => {
    const user = userEvent.setup();
    apiMock.eventDetail.mockImplementation(async (eventId) => ({
      ...detail,
      event: eventId === older.eventId ? older : newest,
      targetLink: eventId === newest.eventId
        ? {
            kind: 'AGENT_TRAJECTORY',
            label: 'Открыть траекторию агента',
            href: '/ai-agent-testing/trajectories?sessionId=550e8400-e29b-41d4-a716-446655440000',
          }
        : null,
    }));
    renderPage();

    await user.click(await screen.findByRole('row', { name: /Запуск агента завершён,/ }));
    const allowed = await screen.findByRole('link', { name: 'Открыть траекторию агента' });
    expect(allowed.getAttribute('href')).toBe('/ai-agent-testing/trajectories?sessionId=550e8400-e29b-41d4-a716-446655440000');

    await user.click(screen.getByRole('row', { name: /Запуск агента завершился ошибкой,/ }));
    const deletedDialog = await screen.findByRole('dialog', { name: 'Запуск агента завершился ошибкой' });
    expect(within(deletedDialog).getByText('Run')).toBeTruthy();
    expect(within(deletedDialog).queryByRole('link', { name: 'Открыть траекторию агента' })).toBeNull();
  });

  it('повторно аутентифицирует пользователя перед sensitive-view и не кладёт ответ в query cache', async () => {
    const user = userEvent.setup();
    apiMock.capabilities.mockResolvedValue({ ...capabilities, viewSensitive: true });
    apiMock.sensitiveView
      .mockRejectedValueOnce(new AuditApiError(403, 'RECENT_AUTH_REQUIRED', 'Требуется повторная аутентификация'))
      .mockResolvedValueOnce({
        event: newest,
        changes: [{ field: 'status', before: 'LOCKED', after: 'ACTIVE' }],
        metadata: { failureCode: 'INVALID_CREDENTIALS' },
        restrictedFieldsOmitted: false,
      });
    const { queryClient } = renderPage();

    await user.click(await screen.findByRole('row', { name: /Запуск агента завершён,/ }));
    await user.click(await screen.findByRole('button', { name: 'Показать чувствительные поля' }));
    expect(await screen.findByRole('heading', { name: 'Подтвердите действие' })).toBeTruthy();
    await user.type(await screen.findByLabelText('Текущий пароль'), 'Current-Password!42');
    await user.click(screen.getByRole('button', { name: 'Подтвердить' }));

    expect(await screen.findByText(/Чувствительные поля раскрыты после серверной проверки/)).toBeTruthy();
    expect(apiMock.sensitiveView).toHaveBeenCalledTimes(2);
    expect(authApiMock.reauthenticate).toHaveBeenCalledWith('Current-Password!42');
    expect(queryClient.getQueryCache().getAll().some((query) => JSON.stringify(query.state.data).includes('INVALID_CREDENTIALS'))).toBe(false);
    expect(screen.queryByDisplayValue('Current-Password!42')).toBeNull();
  });

  it('скрывает export при server capability OFF', async () => {
    renderPage();
    expect(await screen.findByRole('heading', { name: 'Аудит' })).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Подтвердить и создать экспорт' })).toBeNull();
  });

  it('показывает истёкший export без возможности скачать artifact', async () => {
    const user = userEvent.setup();
    apiMock.capabilities.mockResolvedValue({ ...capabilities, export: true });
    apiMock.exportStatus.mockResolvedValue({
      jobId: '33333333-3333-4333-8333-333333333333',
      status: 'EXPIRED',
      format: 'CSV',
      snapshotAt: '2026-07-16T10:01:00Z',
      rowCount: 2,
      byteCount: 128,
      failureCode: null,
      downloadUrl: null,
      createdAt: '2026-07-16T10:01:00Z',
      completedAt: '2026-07-16T10:01:02Z',
      expiresAt: '2026-07-16T10:01:03Z',
    });

    renderPage();
    await user.click(await screen.findByRole('button', { name: 'Экспорт текущей выборки' }));
    await user.click(await screen.findByRole('button', { name: 'Подтвердить и создать экспорт' }));
    await user.type(await screen.findByLabelText('Текущий пароль'), 'Current-Password!42');
    await user.click(screen.getByRole('button', { name: 'Подтвердить' }));

    expect(await screen.findByText('Срок хранения истёк', {}, { timeout: 2_000 })).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Скачать один раз' })).toBeNull();
    expect(screen.getByRole('button', { name: 'Создать новый экспорт' })).toBeTruthy();
  });

  it('хранит one-time token только в памяти при export create, polling и download flow', async () => {
    const user = userEvent.setup();
    const token = 'one-time-export-token-that-never-enters-state';
    apiMock.capabilities.mockResolvedValue({ ...capabilities, export: true });
    const createObjectUrl = vi.fn(() => 'blob:audit-export');
    const revokeObjectUrl = vi.fn();
    const anchorClick = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => undefined);
    const NativeURL = URL;
    class TestURL extends NativeURL {}
    Object.assign(TestURL, { createObjectURL: createObjectUrl, revokeObjectURL: revokeObjectUrl });
    vi.stubGlobal('URL', TestURL);

    renderPage();
    await user.click(await screen.findByRole('button', { name: 'Экспорт текущей выборки' }));
    await user.click(await screen.findByRole('button', { name: 'Подтвердить и создать экспорт' }));
    await user.type(await screen.findByLabelText('Текущий пароль'), 'Current-Password!42');
    await user.click(screen.getByRole('button', { name: 'Подтвердить' }));

    expect(await screen.findByText('Готов к скачиванию', {}, { timeout: 2_000 })).toBeTruthy();
    expect(screen.getByText('2')).toBeTruthy();
    await user.click(screen.getByRole('button', { name: 'Скачать один раз' }));
    await user.type(await screen.findByLabelText('Текущий пароль'), 'Current-Password!42');
    await user.click(screen.getByRole('button', { name: 'Подтвердить' }));

    expect(await screen.findByText('Скачан и отозван')).toBeTruthy();
    expect(apiMock.createExport).toHaveBeenCalledWith('CSV', expect.any(String), expect.objectContaining({
      categories: [], outcomes: [], severities: [], eventTypes: [],
    }));
    expect(apiMock.downloadExport).toHaveBeenCalledWith('33333333-3333-4333-8333-333333333333', token);
    expect(authApiMock.reauthenticate).toHaveBeenCalledTimes(2);
    expect(document.body.textContent).not.toContain(token);
    expect(window.location.href).not.toContain(token);
    expect(JSON.stringify(window.localStorage)).not.toContain(token);
    expect(JSON.stringify(window.sessionStorage)).not.toContain(token);
    expect(createObjectUrl).toHaveBeenCalled();
    expect(revokeObjectUrl).toHaveBeenCalledWith('blob:audit-export');
    anchorClick.mockRestore();
  }, 15_000);
});
