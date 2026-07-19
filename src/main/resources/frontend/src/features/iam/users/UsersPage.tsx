import { useEffect, useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { ChevronLeft, ChevronRight, Plus, RefreshCw, Search, Users } from 'lucide-react';
import { Modal } from '../../../components/Modal';
import { useDebounce } from '../../../hooks/useDebounce';
import { useRouter } from '../../../hooks/useRouter';
import { queryClient } from '../../../queryClient';
import { iamApi, IamApiError } from '../api/iamApi';
import type { CreatedIamUser, IamUserStatus, IamUsersQuery } from '../api/iamApiTypes';
import { OneTimeCredentialDialog } from '../components/OneTimeCredentialDialog';
import styles from '../IamManagement.module.css';

const STATUS_LABELS: Record<IamUserStatus, string> = {
  ACTIVE: 'Активен',
  DISABLED: 'Отключён',
  LOCKED: 'Заблокирован',
};

const dateTime = (value?: string | null) => value
  ? new Date(value).toLocaleString('ru-RU', { dateStyle: 'short', timeStyle: 'short' })
  : '—';

const numberParam = (params: URLSearchParams, name: string, fallback: number) => {
  const value = Number(params.get(name));
  return Number.isInteger(value) && value >= 0 ? value : fallback;
};

export const UsersPage = ({ canManage }: { canManage: boolean }) => {
  const { search, navigate } = useRouter();
  const params = useMemo(() => new URLSearchParams(search), [search]);
  const [searchInput, setSearchInput] = useState(params.get('search') ?? '');
  const debouncedSearch = useDebounce(searchInput.trim(), 350);
  const [createOpen, setCreateOpen] = useState(false);
  const [createdCredential, setCreatedCredential] = useState<CreatedIamUser | null>(null);

  const query: IamUsersQuery = {
    search: params.get('search') ?? '',
    status: (params.get('status') ?? '') as IamUserStatus | '',
    role: params.get('role') ?? '',
    page: numberParam(params, 'page', 0),
    size: Math.min(100, Math.max(10, numberParam(params, 'size', 25))),
    sort: (params.get('sort') ?? 'username') as IamUsersQuery['sort'],
    direction: (params.get('direction') ?? 'asc') as 'asc' | 'desc',
  };

  const updateQuery = (values: Record<string, string | number | null | undefined>) => {
    const next = new URLSearchParams(search);
    Object.entries(values).forEach(([name, value]) => {
      if (value === undefined || value === null || value === '') next.delete(name);
      else next.set(name, String(value));
    });
    navigate(`/users${next.toString() ? `?${next}` : ''}`);
  };

  useEffect(() => {
    const current = params.get('search') ?? '';
    if (debouncedSearch !== current) updateQuery({ search: debouncedSearch || null, page: null });
    // updateQuery intentionally tracks the current URL through search.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [debouncedSearch]);

  useEffect(() => {
    setSearchInput(params.get('search') ?? '');
  }, [params]);

  const usersQuery = useQuery({
    queryKey: ['iam', 'users', query],
    queryFn: ({ signal }) => iamApi.listUsers(query, signal),
    staleTime: 10_000,
  });

  return (
    <div className={styles.page}>
      <header className={styles.pageHeader}>
        <div>
          <p className={styles.eyebrow}>Управление доступом</p>
          <h1>Пользователи</h1>
          <p>Учетные записи людей, их статус, роли и индивидуальные права.</p>
        </div>
        {canManage && (
          <button type="button" className={styles.primaryButton} onClick={() => setCreateOpen(true)}>
            <Plus size={17} /> Создать пользователя
          </button>
        )}
      </header>

      <section className={styles.toolbar} aria-label="Фильтры пользователей">
        <label className={styles.searchField}>
          <Search size={17} aria-hidden="true" />
          <span className={styles.srOnly}>Поиск</span>
          <input
            value={searchInput}
            onChange={(event) => setSearchInput(event.target.value)}
            placeholder="Имя, логин или email"
          />
        </label>
        <label>
          <span className={styles.srOnly}>Статус</span>
          <select value={query.status} onChange={(event) => updateQuery({ status: event.target.value, page: null })}>
            <option value="">Все статусы</option>
            <option value="ACTIVE">Активные</option>
            <option value="DISABLED">Отключённые</option>
            <option value="LOCKED">Заблокированные</option>
          </select>
        </label>
        <label>
          <span className={styles.srOnly}>Роль</span>
          <select value={query.role} onChange={(event) => updateQuery({ role: event.target.value, page: null })}>
            <option value="">Все роли</option>
            <option value="ADMIN">ADMIN</option>
            <option value="USER">USER</option>
          </select>
        </label>
        <label>
          <span className={styles.srOnly}>Сортировка</span>
          <select value={`${query.sort}:${query.direction}`} onChange={(event) => {
            const [sort, direction] = event.target.value.split(':');
            updateQuery({ sort, direction, page: null });
          }}>
            <option value="username:asc">Логин: А—Я</option>
            <option value="display_name:asc">Имя: А—Я</option>
            <option value="last_login_at:desc">Недавний вход</option>
            <option value="last_activity_at:desc">Недавняя активность</option>
            <option value="status:asc">Статус</option>
          </select>
        </label>
        <button type="button" className={styles.iconButton} onClick={() => usersQuery.refetch()} aria-label="Обновить список">
          <RefreshCw size={17} />
        </button>
      </section>

      {usersQuery.isLoading ? (
        <div className={styles.loadingState} role="status">Загружаем пользователей…</div>
      ) : usersQuery.isError ? (
        <div className={styles.errorPanel} role="alert">
          <strong>Не удалось загрузить пользователей</strong>
          <span>{usersQuery.error instanceof Error ? usersQuery.error.message : 'Неизвестная ошибка'}</span>
          <button type="button" className={styles.secondaryButton} onClick={() => usersQuery.refetch()}>Повторить</button>
        </div>
      ) : usersQuery.data?.items.length === 0 ? (
        <div className={styles.emptyState}>
          <Users size={36} />
          <h2>{query.search || query.status || query.role ? 'Ничего не найдено' : 'Пользователей пока нет'}</h2>
          <p>{query.search || query.status || query.role ? 'Измените поиск или фильтры.' : 'Создайте первую учетную запись.'}</p>
        </div>
      ) : (
        <div className={styles.tableWrap}>
          <table className={styles.table}>
            <thead>
              <tr>
                <th>Пользователь</th>
                <th>Статус</th>
                <th>Роли</th>
                <th>Права</th>
                <th>Последний вход</th>
                <th><span className={styles.srOnly}>Действия</span></th>
              </tr>
            </thead>
            <tbody>
              {usersQuery.data?.items.map((user) => (
                <tr key={user.id}>
                  <td>
                    <button type="button" className={styles.userLink} onClick={() => navigate(`/users/${user.id}`)}>
                      <span className={styles.avatar} aria-hidden="true">{user.displayName.slice(0, 2).toUpperCase()}</span>
                      <span><strong>{user.displayName}</strong><small>{user.username}{user.email ? ` · ${user.email}` : ''}</small></span>
                    </button>
                  </td>
                  <td>
                    <span className={`${styles.statusBadge} ${styles[`status${user.status}`]}`}>{STATUS_LABELS[user.status]}</span>
                    {user.mustChangePassword && <small className={styles.inlineWarning}>Требуется смена пароля</small>}
                  </td>
                  <td><div className={styles.chips}>{user.roles.map((role) => <span key={role}>{role}</span>)}</div></td>
                  <td><strong>{user.effectivePermissionCount}</strong><small className={styles.blockHint}>{user.directPermissionCount} индивидуальных</small></td>
                  <td>{dateTime(user.lastLoginAt)}<small className={styles.blockHint}>Активность: {dateTime(user.lastActivityAt)}</small></td>
                  <td><button type="button" className={styles.textButton} onClick={() => navigate(`/users/${user.id}`)}>Открыть</button></td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {usersQuery.data && usersQuery.data.totalPages > 0 && (
        <nav className={styles.pagination} aria-label="Пагинация пользователей">
          <span>{usersQuery.data.totalElements.toLocaleString('ru-RU')} пользователей</span>
          <div>
            <button type="button" className={styles.iconButton} disabled={query.page === 0} onClick={() => updateQuery({ page: Math.max(0, (query.page ?? 0) - 1) })} aria-label="Предыдущая страница"><ChevronLeft size={17} /></button>
            <span>Страница {(query.page ?? 0) + 1} из {usersQuery.data.totalPages}</span>
            <button type="button" className={styles.iconButton} disabled={(query.page ?? 0) + 1 >= usersQuery.data.totalPages} onClick={() => updateQuery({ page: (query.page ?? 0) + 1 })} aria-label="Следующая страница"><ChevronRight size={17} /></button>
          </div>
        </nav>
      )}

      <CreateUserDialog
        open={createOpen}
        onClose={() => setCreateOpen(false)}
        onCreated={(created) => {
          setCreateOpen(false);
          setCreatedCredential(created);
          void queryClient.invalidateQueries({ queryKey: ['iam', 'users'] });
        }}
      />
      {createdCredential && (
        <OneTimeCredentialDialog
          open
          username={createdCredential.user.username}
          temporaryPassword={createdCredential.temporaryPassword}
          expiresAt={createdCredential.expiresAt}
          onClose={() => setCreatedCredential(null)}
        />
      )}
    </div>
  );
};

const CreateUserDialog = ({
  open,
  onClose,
  onCreated,
}: {
  open: boolean;
  onClose: () => void;
  onCreated: (result: CreatedIamUser) => void;
}) => {
  const [displayName, setDisplayName] = useState('');
  const [username, setUsername] = useState('');
  const [email, setEmail] = useState('');
  const [reason, setReason] = useState('');
  const [error, setError] = useState('');
  const [submitting, setSubmitting] = useState(false);

  useEffect(() => {
    if (!open) {
      setDisplayName('');
      setUsername('');
      setEmail('');
      setReason('');
      setError('');
      setSubmitting(false);
    }
  }, [open]);

  const submit = async (event: React.FormEvent) => {
    event.preventDefault();
    setError('');
    setSubmitting(true);
    try {
      const result = await iamApi.createUser({ displayName, username, email: email || undefined, reason: reason || undefined });
      onCreated(result);
    } catch (requestError) {
      setError(requestError instanceof IamApiError ? requestError.message : 'Не удалось создать пользователя.');
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <Modal isOpen={open} onClose={onClose} title="Новый пользователь" maxWidth="560px">
      <form className={styles.modalForm} onSubmit={submit}>
        <p className={styles.formIntro}>Роль <strong>USER</strong> назначается автоматически. Временный пароль сгенерирует сервер.</p>
        <label className={styles.field}>Имя<input value={displayName} onChange={(event) => setDisplayName(event.target.value)} maxLength={200} required /></label>
        <label className={styles.field}>Логин<input value={username} onChange={(event) => setUsername(event.target.value)} maxLength={100} autoCapitalize="none" required /></label>
        <label className={styles.field}>Email <span className={styles.optional}>(необязательно)</span><input type="email" value={email} onChange={(event) => setEmail(event.target.value)} maxLength={320} /></label>
        <label className={styles.field}>Причина <span className={styles.optional}>(для аудита)</span><textarea value={reason} onChange={(event) => setReason(event.target.value)} maxLength={500} /></label>
        <div className={styles.errorText} role="alert" aria-live="assertive">{error}</div>
        <div className={styles.modalActions}>
          <button type="button" className={styles.secondaryButton} onClick={onClose} disabled={submitting}>Отмена</button>
          <button type="submit" className={styles.primaryButton} disabled={submitting}>{submitting ? 'Создаём…' : 'Создать'}</button>
        </div>
      </form>
    </Modal>
  );
};
