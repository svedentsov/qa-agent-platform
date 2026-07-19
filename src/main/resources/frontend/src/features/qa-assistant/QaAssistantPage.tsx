import React, { useEffect, useMemo, useRef, useState } from 'react';
import { Link2, RefreshCw, ShieldCheck } from 'lucide-react';
import { QaAssistantPanel } from './QaAssistantPanel';
import { createQaAssistantClient, QaAssistantHttpError } from './qaAssistantClient';
import type { QaAssistantClient, QaAssistantScope, QaAssistantWorkspaceOption } from './types';
import styles from './QaAssistantPage.module.css';

const STORAGE_KEY = 'qa-assistant.workspace-id';

const initialWorkspaceId = () => {
  const query = new URLSearchParams(window.location.search).get('workspaceId')?.trim();
  return query || window.localStorage.getItem(STORAGE_KEY)?.trim() || '';
};

export interface QaAssistantPageProps {
  client?: QaAssistantClient;
  listWorkspaces?: () => Promise<QaAssistantWorkspaceOption[]>;
}

const statusLabels: Record<string, string> = {
  REQUESTED: 'Запрошено',
  PREPARING: 'Готовится',
  READY: 'Готово',
  RUNNING: 'Выполняется',
  CHECKING: 'Проверяется',
  DEFECT_FOUND: 'Есть дефект',
  READY_FOR_REVIEW: 'Готово к проверке',
  MERGE_BLOCKED: 'Объединение заблокировано',
  MERGING: 'Объединяется',
  MERGED: 'Объединено',
  ABANDONED: 'Закрыто',
  CLEANED: 'Очищено',
  FAILED: 'Ошибка',
};

const formatUpdatedAt = (value: string) => {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return 'время не указано';
  return new Intl.DateTimeFormat('ru-RU', {
    dateStyle: 'short',
    timeStyle: 'short',
  }).format(date);
};

const workspaceLabel = (workspace: QaAssistantWorkspaceOption) => (
  `${workspace.taskTitle?.trim() || 'Задача без названия'} — ${statusLabels[workspace.status] || workspace.status} — ${formatUpdatedAt(workspace.updatedAt)}`
);

const sameWorkspaceId = (left: string, right: string) => (
  left.trim().toLowerCase() === right.trim().toLowerCase()
);

const hasCompleteScope = (scope: QaAssistantScope) => Boolean(
  scope.tenantId?.trim()
  && scope.projectId?.trim()
  && scope.sessionId?.trim()
  && scope.workspaceId?.trim(),
);

const UNAVAILABLE_WORKSPACE_MESSAGE =
  'Эта задача не готова для помощника или недоступна. Помощнику нужна задача, связанная с доской, проектом и сеансом.';
const TEMPORARY_WORKSPACE_ERROR_MESSAGE =
  'Не удалось проверить задачу из-за временной ошибки. Выбор сохранён — повторите открытие.';

const finalScopeErrorCodes: Record<number, readonly string[]> = {
  400: ['VALIDATION'],
  403: ['AUTHORIZATION'],
  404: ['VALIDATION'],
};

const isFinalScopeFailure = (failure: unknown) => (
  failure instanceof QaAssistantHttpError
  && Boolean(failure.code)
  && (finalScopeErrorCodes[failure.status] || []).includes(failure.code || '')
);

class ScopeIntegrityError extends Error {}

export const QaAssistantPage: React.FC<QaAssistantPageProps> = ({
  client: suppliedClient,
  listWorkspaces: suppliedWorkspaceLoader,
}) => {
  const defaultClient = useMemo(() => createQaAssistantClient(), []);
  const client = suppliedClient || defaultClient;
  const defaultWorkspaceLoader = useMemo(
    () => () => client.listWorkspaceScopes(),
    [client],
  );
  const workspaceLoader = suppliedWorkspaceLoader || defaultWorkspaceLoader;
  const [workspaceId, setWorkspaceId] = useState(initialWorkspaceId);
  const [workspaces, setWorkspaces] = useState<QaAssistantWorkspaceOption[]>([]);
  const [workspacesPending, setWorkspacesPending] = useState(true);
  const [workspacesError, setWorkspacesError] = useState('');
  const [scope, setScope] = useState<QaAssistantScope | null>(null);
  const [pending, setPending] = useState(false);
  const [error, setError] = useState('');
  const [retryWorkspaceId, setRetryWorkspaceId] = useState('');
  const connectionAttempt = useRef(0);
  const activeConnectionAttempt = useRef<number | null>(null);
  const workspaceListAttempt = useRef(0);
  const initialConnection = useRef(workspaceId);

  const rememberWorkspaceSelection = (value: string) => {
    const exact = value.trim();
    setWorkspaceId(exact);
    const url = new URL(window.location.href);
    if (exact) {
      window.localStorage.setItem(STORAGE_KEY, exact);
      url.searchParams.set('workspaceId', exact);
    } else {
      window.localStorage.removeItem(STORAGE_KEY);
      url.searchParams.delete('workspaceId');
    }
    window.history.replaceState({}, '', `${url.pathname}${url.search}${url.hash}`);
  };

  const rejectUnavailableWorkspace = () => {
    connectionAttempt.current += 1;
    activeConnectionAttempt.current = null;
    setPending(false);
    setScope(null);
    setRetryWorkspaceId('');
    rememberWorkspaceSelection('');
    setError(UNAVAILABLE_WORKSPACE_MESSAGE);
  };

  const connect = async (value = workspaceId) => {
    const exact = value.trim();
    if (!exact) {
      setError('Выберите задачу из списка');
      return;
    }
    const attempt = ++connectionAttempt.current;
    activeConnectionAttempt.current = attempt;
    setPending(true);
    setError('');
    setRetryWorkspaceId('');
    try {
      const resolved = await client.resolveWorkspaceScope(exact);
      if (attempt !== connectionAttempt.current) return;
      if (!hasCompleteScope(resolved)) {
        throw new ScopeIntegrityError('Сервер вернул неполные данные задачи');
      }
      if (!sameWorkspaceId(resolved.workspaceId, exact)) {
        throw new ScopeIntegrityError('Сервер вернул данные другой задачи');
      }
      setScope(resolved);
      rememberWorkspaceSelection(resolved.workspaceId);
    } catch (failure) {
      if (attempt !== connectionAttempt.current) return;
      if (isFinalScopeFailure(failure)) {
        rejectUnavailableWorkspace();
        return;
      }
      setScope(null);
      if (failure instanceof ScopeIntegrityError) {
        setError(failure.message);
        return;
      }
      setRetryWorkspaceId(exact);
      setError(TEMPORARY_WORKSPACE_ERROR_MESSAGE);
    } finally {
      if (activeConnectionAttempt.current === attempt) {
        activeConnectionAttempt.current = null;
        setPending(false);
      }
    }
  };

  const changeWorkspaceId = (value: string) => {
    initialConnection.current = '';
    rememberWorkspaceSelection(value);
    setError('');
    setRetryWorkspaceId('');
    if (activeConnectionAttempt.current !== null
      || (scope && !sameWorkspaceId(scope.workspaceId, value))) {
      connectionAttempt.current += 1;
      activeConnectionAttempt.current = null;
      setPending(false);
      setScope(null);
    }
  };

  const loadWorkspaces = async () => {
    const attempt = ++workspaceListAttempt.current;
    setWorkspacesPending(true);
    setWorkspacesError('');
    try {
      const listed = await workspaceLoader();
      if (attempt !== workspaceListAttempt.current) return;
      setWorkspaces([...listed].sort((left, right) => (
        new Date(right.updatedAt).getTime() - new Date(left.updatedAt).getTime()
      )));

      const initial = initialConnection.current.trim();
      initialConnection.current = '';
      if (initial) {
        rememberWorkspaceSelection(initial);
        void connect(initial);
      }
    } catch (failure) {
      if (attempt !== workspaceListAttempt.current) return;
      setWorkspaces([]);
      setWorkspacesError(failure instanceof Error
        ? failure.message
        : 'Не удалось загрузить рабочие окружения');

      const initial = initialConnection.current.trim();
      initialConnection.current = '';
      if (initial) {
        rememberWorkspaceSelection(initial);
        void connect(initial);
      }
    } finally {
      if (attempt === workspaceListAttempt.current) setWorkspacesPending(false);
    }
  };

  useEffect(() => {
    void loadWorkspaces();
    return () => {
      workspaceListAttempt.current += 1;
    };
    // Загрузчик стабилен для всего времени жизни страницы; повтор запускается отдельной кнопкой.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [workspaceLoader]);

  const selectedWorkspace = workspaces.find((workspace) => sameWorkspaceId(workspace.workspaceId, workspaceId));
  const hasUnlistedSelection = Boolean(workspaceId && !selectedWorkspace);

  return (
    <main className={styles.page}>
      <section className={styles.connect} aria-label="Выбор задачи для QA-помощника">
        <div>
          <h1><ShieldCheck size={24} /> Надёжный помощник тестировщика</h1>
          <p>Выберите задачу, с которой хотите работать. Технический номер искать и вводить не нужно.</p>
        </div>
        {workspacesPending && workspaces.length === 0 && (
          <div className={styles.loading} role="status">Загружаем ваши задачи…</div>
        )}
        {!workspacesPending && workspaces.length === 0 && !workspacesError && !workspaceId && (
          <div className={styles.empty} role="status">
            <strong>Нет задач, готовых для помощника</strong>
            <span>Здесь показываются только задачи, связанные с доской, проектом и сеансом.</span>
            <span>Создание такой связанной задачи в этом разделе пока не настроено.</span>
          </div>
        )}
        {workspacesError && (
          <div className={styles.listError} role="alert">
            <span>Не удалось получить список задач. {workspacesError}</span>
            <button type="button" onClick={() => void loadWorkspaces()} disabled={workspacesPending}>
              <RefreshCw size={15} /> Повторить
            </button>
          </div>
        )}
        {(workspaces.length > 0 || hasUnlistedSelection) && <label>
          <span>Задача для проверки</span>
          <form className={styles.inputRow} onSubmit={(event) => { event.preventDefault(); void connect(); }}>
            <select
              aria-label="Задача для проверки"
              value={workspaceId}
              onChange={(event) => changeWorkspaceId(event.target.value)}
            >
              <option value="">Выберите задачу</option>
              {hasUnlistedSelection && (
                <option value={workspaceId}>Задача, открытая по ссылке</option>
              )}
              {workspaces.map((workspace) => (
                <option key={workspace.workspaceId} value={workspace.workspaceId}>{workspaceLabel(workspace)}</option>
              ))}
            </select>
            <button type="submit" disabled={pending || !workspaceId}>
              <Link2 size={16} /> {pending ? 'Открываем…' : 'Открыть помощника'}
            </button>
          </form>
        </label>}
        {selectedWorkspace && (
          <div className={styles.selectionSummary} aria-live="polite">
            <strong>{selectedWorkspace.taskTitle?.trim() || 'Задача без названия'}</strong>
            <span>{statusLabels[selectedWorkspace.status] || selectedWorkspace.status}</span>
            <span>Обновлено {formatUpdatedAt(selectedWorkspace.updatedAt)}</span>
          </div>
        )}
        {scope && (
          <details className={styles.diagnostics}>
            <summary>Техническая информация</summary>
            <dl>
              <div><dt>Организация</dt><dd><code>{scope.tenantId}</code></dd></div>
              <div><dt>Проект</dt><dd><code>{scope.projectId}</code></dd></div>
              <div><dt>Сеанс</dt><dd><code>{scope.sessionId}</code></dd></div>
              <div><dt>Идентификатор окружения</dt><dd><code>{scope.workspaceId}</code></dd></div>
            </dl>
          </details>
        )}
        {error && <div className={styles.error} role="alert">
          <span>{error}</span>
          {retryWorkspaceId && (
            <button type="button" onClick={() => void connect(retryWorkspaceId)} disabled={pending}>
              <RefreshCw size={15} /> Повторить открытие
            </button>
          )}
        </div>}
      </section>

      {scope && <QaAssistantPanel key={scope.workspaceId} scope={scope} client={client} />}
    </main>
  );
};

export default QaAssistantPage;
