import {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
  type KeyboardEvent as ReactKeyboardEvent,
  type MouseEvent as ReactMouseEvent,
} from 'react';
import { createPortal } from 'react-dom';
import { useQuery } from '@tanstack/react-query';
import {
  Badge,
  Button,
  Field,
  FeedbackBanner,
  Input,
  Modal,
  PageState,
  SearchInput,
  Select,
  Textarea,
} from '../../../components';
import { PageHeader } from '../../../components/containers';
import { DataTable, type ColumnDef } from '../../../components/table';
import {
  ChevronLeft,
  ChevronRight,
  ExternalLink,
  MoreHorizontal,
  Plus,
  RefreshCw,
  Trash2,
} from 'lucide-react';
import { useDebounce } from '../../../hooks/useDebounce';
import { useRouter } from '../../../hooks/useRouter';
import { queryClient } from '../../../queryClient';
import { useAuthStore } from '../../../state/useUserStore';
import { iamApi, IamApiError } from '../api/iamApi';
import { cspClassName } from '../../../security/cspDynamicStyles';
import type {
  CreatedIamUser,
  IamUserStatus,
  IamUserSummary,
  IamUsersQuery,
} from '../api/iamApiTypes';
import { OneTimeCredentialDialog } from '../components/OneTimeCredentialDialog';
import { ReauthenticateDialog } from '../components/ReauthenticateDialog';
import styles from './UsersPage.module.css';

const STATUS_LABELS: Record<IamUserStatus, string> = {
  ACTIVE: 'Активен',
  DISABLED: 'Отключён',
  LOCKED: 'Заблокирован',
};
const STATUS_TONES: Record<IamUserStatus, 'success' | 'neutral' | 'danger'> = {
  ACTIVE: 'success',
  DISABLED: 'neutral',
  LOCKED: 'danger',
};

const ROLE_LABELS: Record<string, string> = {
  ADMIN: 'Администратор',
  USER: 'Пользователь',
};

const dateTime = (value?: string | null) => value
  ? new Date(value).toLocaleString('ru-RU', { dateStyle: 'short', timeStyle: 'short' })
  : '—';

const initials = (value: string) => value
  .trim()
  .split(/\s+/)
  .slice(0, 2)
  .map((part) => part[0]?.toUpperCase())
  .join('') || '?';

const numberParam = (params: URLSearchParams, name: string, fallback: number) => {
  const value = Number(params.get(name));
  return Number.isInteger(value) && value >= 0 ? value : fallback;
};

const shouldUseClientNavigation = (event: ReactMouseEvent<HTMLAnchorElement>) => (
  event.button === 0
  && !event.metaKey
  && !event.ctrlKey
  && !event.shiftKey
  && !event.altKey
);

const UserActionsMenu = ({
  user,
  canDelete,
  onOpen,
  onDelete,
}: {
  user: IamUserSummary;
  canDelete: boolean;
  onOpen: () => void;
  onDelete: () => void;
}) => {
  const triggerRef = useRef<HTMLButtonElement>(null);
  const menuRef = useRef<HTMLDivElement>(null);
  const [open, setOpen] = useState(false);
  const [position, setPosition] = useState({ top: 0, left: 0 });
  const menuId = `user-actions-${user.id}`;

  const close = useCallback((restoreFocus = false) => {
    setOpen(false);
    if (restoreFocus) window.requestAnimationFrame(() => triggerRef.current?.focus());
  }, []);

  useEffect(() => {
    if (!open) return;
    const focusFrame = window.requestAnimationFrame(() => {
      menuRef.current?.querySelector<HTMLButtonElement>('[role="menuitem"]')?.focus();
    });
    const onPointerDown = (event: PointerEvent) => {
      const target = event.target as Node;
      if (!menuRef.current?.contains(target) && !triggerRef.current?.contains(target)) close();
    };
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') close(true);
      else if (event.key === 'Tab') close();
    };
    const onViewportChange = () => close();
    document.addEventListener('pointerdown', onPointerDown);
    document.addEventListener('keydown', onKeyDown);
    window.addEventListener('resize', onViewportChange);
    window.addEventListener('scroll', onViewportChange, true);
    return () => {
      window.cancelAnimationFrame(focusFrame);
      document.removeEventListener('pointerdown', onPointerDown);
      document.removeEventListener('keydown', onKeyDown);
      window.removeEventListener('resize', onViewportChange);
      window.removeEventListener('scroll', onViewportChange, true);
    };
  }, [close, open]);

  const toggle = () => {
    if (open) {
      close();
      return;
    }
    const trigger = triggerRef.current;
    if (!trigger) return;
    const rect = trigger.getBoundingClientRect();
    const menuWidth = 220;
    const estimatedHeight = canDelete ? 76 : 40;
    const viewportGap = 8;
    const below = rect.bottom + 4;
    const top = below + estimatedHeight <= window.innerHeight - viewportGap
      ? below
      : Math.max(viewportGap, rect.top - estimatedHeight - 4);
    const left = Math.min(
      Math.max(viewportGap, rect.right - menuWidth),
      Math.max(viewportGap, window.innerWidth - menuWidth - viewportGap),
    );
    setPosition({ top, left });
    setOpen(true);
  };

  const handleMenuKeyDown = (event: ReactKeyboardEvent<HTMLDivElement>) => {
    if (!['ArrowDown', 'ArrowUp', 'Home', 'End'].includes(event.key)) return;
    const items = Array.from(menuRef.current?.querySelectorAll<HTMLButtonElement>('[role="menuitem"]') ?? []);
    if (!items.length) return;
    event.preventDefault();
    const current = items.indexOf(document.activeElement as HTMLButtonElement);
    const next = current < 0
      ? event.key === 'ArrowUp' || event.key === 'End' ? items.length - 1 : 0
      : event.key === 'Home'
      ? 0
      : event.key === 'End'
        ? items.length - 1
        : event.key === 'ArrowDown'
          ? (current + 1) % items.length
          : (current - 1 + items.length) % items.length;
    items[next]?.focus();
  };

  return (
    <>
      <button
        ref={triggerRef}
        type="button"
        className={styles.menuTrigger}
        aria-label={`Действия для пользователя ${user.displayName}`}
        aria-haspopup="menu"
        aria-expanded={open}
        aria-controls={open ? menuId : undefined}
        onClick={toggle}
      >
        <MoreHorizontal size={18} aria-hidden="true" />
      </button>
      {open && createPortal(
        <div
          ref={menuRef}
          id={menuId}
          className={cspClassName({
            top: position.top,
            left: position.left,
          }, styles.actionsMenu)}
          role="menu"
          aria-label={`Действия для пользователя ${user.displayName}`}
          onKeyDown={handleMenuKeyDown}
        >
          <button
            className={styles.actionsMenuItem}
            type="button"
            role="menuitem"
            onClick={() => {
              close();
              onOpen();
            }}
          >
            <ExternalLink size={16} aria-hidden="true" />
            <span>Открыть пользователя</span>
          </button>
          {canDelete && (
            <button
              className={`${styles.actionsMenuItem} ${styles.actionsMenuItemDanger}`}
              type="button"
              role="menuitem"
              onClick={() => {
                close();
                onDelete();
              }}
            >
              <Trash2 size={16} aria-hidden="true" />
              <span>Удалить пользователя</span>
            </button>
          )}
        </div>,
        document.body,
      )}
    </>
  );
};

export const UsersPage = ({ canManage }: { canManage: boolean }) => {
  const { search, navigate } = useRouter();
  const currentUser = useAuthStore((state) => state.user);
  const params = useMemo(() => new URLSearchParams(search), [search]);
  const [searchInput, setSearchInput] = useState(params.get('search') ?? '');
  const debouncedSearch = useDebounce(searchInput.trim(), 350);
  const [createOpen, setCreateOpen] = useState(false);
  const [createdCredential, setCreatedCredential] = useState<CreatedIamUser | null>(null);
  const [userToDelete, setUserToDelete] = useState<IamUserSummary | null>(null);
  const [deleteReason, setDeleteReason] = useState('');
  const [deleteError, setDeleteError] = useState('');
  const [deleting, setDeleting] = useState(false);
  const [deleteNeedsReauthentication, setDeleteNeedsReauthentication] = useState(false);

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

  const resetFilters = () => {
    setSearchInput('');
    navigate('/users');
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
    placeholderData: (previousData) => previousData,
    staleTime: 10_000,
  });

  const openUser = (userId: string) => navigate(`/users/${userId}`);
  const userHref = (userId: string) => `/users/${userId}`;
  const closeDeleteDialog = () => {
    if (deleting) return;
    setUserToDelete(null);
    setDeleteReason('');
    setDeleteError('');
    setDeleteNeedsReauthentication(false);
  };
  const deleteUser = async () => {
    if (!userToDelete || !deleteReason.trim()) return;
    setDeleting(true);
    setDeleteError('');
    try {
      await iamApi.deleteUser(userToDelete.id, {
        version: userToDelete.version,
        reason: deleteReason.trim(),
      });
      setUserToDelete(null);
      setDeleteReason('');
      setDeleteNeedsReauthentication(false);
      await queryClient.invalidateQueries({ queryKey: ['iam', 'users'] });
      if ((usersQuery.data?.items.length ?? 0) === 1 && (query.page ?? 0) > 0) {
        updateQuery({ page: (query.page ?? 0) - 1 });
      }
    } catch (requestError) {
      if (requestError instanceof IamApiError && requestError.code === 'RECENT_AUTH_REQUIRED') {
        setDeleteNeedsReauthentication(true);
      } else if (requestError instanceof IamApiError && requestError.code === 'IAM_VERSION_CONFLICT') {
        setDeleteError('Пользователь изменился в другом окне. Обновите список и повторите удаление.');
      } else {
        setDeleteError(requestError instanceof IamApiError
          ? requestError.message
          : 'Не удалось удалить пользователя.');
      }
    } finally {
      setDeleting(false);
    }
  };
  const columns = useMemo<ColumnDef<IamUserSummary>[]>(() => [
    {
      key: 'user',
      label: 'Пользователь',
      width: 'minmax(180px, 1.4fr)',
      sortable: false,
      visible: true,
      order: 0,
      render: (user) => (
        <div className={styles.userIdentity}>
          <span className={styles.avatar} aria-hidden="true">{initials(user.displayName)}</span>
          <a
            href={userHref(user.id)}
            title={user.displayName}
            onClick={(event) => {
              if (!shouldUseClientNavigation(event)) return;
              event.preventDefault();
              openUser(user.id);
            }}
          >
            {user.displayName}
          </a>
        </div>
      ),
    },
    {
      key: 'username',
      label: 'Логин',
      width: 'minmax(110px, 1fr)',
      sortable: false,
      visible: true,
      order: 1,
      render: (user) => <span className={styles.cellValue} title={user.username}>{user.username}</span>,
    },
    {
      key: 'email',
      label: 'Email',
      width: 'minmax(180px, 1.4fr)',
      sortable: false,
      visible: true,
      order: 2,
      render: (user) => (
        <span className={styles.cellValue} title={user.email ?? undefined}>{user.email || '—'}</span>
      ),
    },
    {
      key: 'status',
      label: 'Статус',
      width: '120px',
      sortable: false,
      visible: true,
      order: 3,
      render: (user) => (
        <Badge variant={STATUS_TONES[user.status]}>{STATUS_LABELS[user.status]}</Badge>
      ),
    },
    {
      key: 'passwordChange',
      label: 'Смена пароля',
      width: '130px',
      sortable: false,
      visible: true,
      order: 4,
      render: (user) => (
        <span className={styles.cellValue}>{user.mustChangePassword ? 'Требуется' : 'Не требуется'}</span>
      ),
    },
    {
      key: 'roles',
      label: 'Роли',
      width: 'minmax(140px, 1fr)',
      sortable: false,
      visible: true,
      order: 5,
      render: (user) => (
        <div className={styles.badges} title={user.roles.map((role) => ROLE_LABELS[role] ?? role).join(', ')}>
          {user.roles.map((role) => (
            <Badge key={role} variant={role === 'ADMIN' ? 'primary' : 'neutral'} title={role}>
              {ROLE_LABELS[role] ?? role}
            </Badge>
          ))}
        </div>
      ),
    },
    {
      key: 'effectivePermissions',
      label: 'Все права',
      width: '120px',
      sortable: false,
      visible: true,
      order: 6,
      render: (user) => <strong>{user.effectivePermissionCount}</strong>,
    },
    {
      key: 'directPermissions',
      label: 'Индивид. права',
      width: '130px',
      sortable: false,
      visible: true,
      order: 7,
      render: (user) => <span>{user.directPermissionCount}</span>,
    },
    {
      key: 'lastLogin',
      label: 'Последний вход',
      width: '155px',
      sortable: false,
      visible: true,
      order: 8,
      render: (user) => <span className={styles.cellValue}>{dateTime(user.lastLoginAt)}</span>,
    },
    {
      key: 'lastActivity',
      label: 'Активность',
      width: '155px',
      sortable: false,
      visible: true,
      order: 9,
      render: (user) => <span className={styles.cellValue}>{dateTime(user.lastActivityAt)}</span>,
    },
    {
      key: 'actions',
      label: 'Действия',
      width: '80px',
      sortable: false,
      visible: true,
      order: 10,
      align: 'center',
    },
  ], [navigate]);

  const filtered = Boolean(query.search || query.status || query.role);
  const totalElements = usersQuery.data?.totalElements ?? 0;
  const pageStart = totalElements === 0 ? 0 : (query.page ?? 0) * (query.size ?? 25) + 1;
  const pageEnd = Math.min(totalElements, pageStart + (usersQuery.data?.items.length ?? 0) - 1);

  return (
    <div className={styles.page}>
      <PageHeader
        title="Пользователи"
        subtitle="Учётные записи людей, их статус, роли и индивидуальные права."
        sticky={false}
        actions={canManage ? (
          <Button appearance="primary" icon={<Plus aria-hidden="true" />} onClick={() => setCreateOpen(true)}>
            Создать пользователя
          </Button>
        ) : undefined}
      />

      <section className={`${styles.filters} ${styles.filtersWithoutDivider}`} aria-label="Фильтры пользователей">
        <Field label="Поиск">
          <SearchInput
            wrapperClassName={styles.searchBox}
            value={searchInput}
            onChange={setSearchInput}
            placeholder="Имя, логин или email"
          />
        </Field>
        <Field label="Статус">
          <Select
            value={query.status}
            onChange={(event) => updateQuery({ status: event.target.value, page: null })}
            options={[
              { value: '', label: 'Все статусы' },
              { value: 'ACTIVE', label: 'Активные' },
              { value: 'DISABLED', label: 'Отключённые' },
              { value: 'LOCKED', label: 'Заблокированные' },
            ]}
          />
        </Field>
        <Field label="Роль">
          <Select
            value={query.role}
            onChange={(event) => updateQuery({ role: event.target.value, page: null })}
            options={[
              { value: '', label: 'Все роли' },
              { value: 'ADMIN', label: 'Администратор' },
              { value: 'USER', label: 'Пользователь' },
            ]}
          />
        </Field>
        <Field label="Сортировка">
          <Select
            value={`${query.sort}:${query.direction}`}
            onChange={(event) => {
              const [sort, direction] = event.target.value.split(':');
              updateQuery({ sort, direction, page: null });
            }}
            options={[
              { value: 'username:asc', label: 'Логин: А—Я' },
              { value: 'display_name:asc', label: 'Имя: А—Я' },
              { value: 'last_login_at:desc', label: 'Недавний вход' },
              { value: 'last_activity_at:desc', label: 'Недавняя активность' },
              { value: 'status:asc', label: 'Статус' },
            ]}
          />
        </Field>
        <div className={styles.filterActions}>
            {filtered && <Button appearance="subtle" onClick={resetFilters}>Сбросить</Button>}
            <Button
              appearance="secondary"
              icon={<RefreshCw aria-hidden="true" />}
              onClick={() => void usersQuery.refetch()}
              disabled={usersQuery.isFetching}
            >
              Обновить
            </Button>
        </div>
      </section>

      <div className={styles.content}>
        {usersQuery.isError ? (
          <PageState
            kind="error"
            title="Не удалось загрузить пользователей"
            description={usersQuery.error instanceof Error ? usersQuery.error.message : 'Неизвестная ошибка'}
            retryLabel="Повторить"
            onRetry={() => void usersQuery.refetch()}
          />
        ) : usersQuery.isLoading ? (
          <PageState kind="loading" title="Загружаем пользователей…" />
        ) : usersQuery.data?.items.length === 0 ? (
          <PageState
            kind="empty"
            title={filtered ? 'Пользователи не найдены' : 'Пользователей пока нет'}
            description={filtered
              ? 'Измените поиск или фильтры.'
              : 'Создайте первую учётную запись.'}
            primaryAction={filtered
              ? { label: 'Сбросить фильтры', onClick: resetFilters }
              : canManage
                ? { label: 'Создать пользователя', onClick: () => setCreateOpen(true) }
                : undefined}
          />
        ) : (
          <DataTable
            ariaLabel="Список пользователей"
            data={usersQuery.data?.items ?? []}
            columns={columns}
            getItemId={(user) => user.id}
            getRowLabel={(user) => `пользователя ${user.displayName}`}
            pagination={false}
            compact
            responsiveCards
            onRowClick={(user) => openUser(user.id)}
            renderActions={(user) => (
              <UserActionsMenu
                user={user}
                canDelete={canManage && user.id !== currentUser?.id}
                onOpen={() => openUser(user.id)}
                onDelete={() => {
                  setUserToDelete(user);
                  setDeleteReason('');
                  setDeleteError('');
                }}
              />
            )}
          />
        )}

        {usersQuery.data && usersQuery.data.totalPages > 0 && (
          <nav className={styles.pagination} aria-label="Страницы пользователей">
            <span aria-live="polite">
              {pageStart}–{pageEnd} из {totalElements.toLocaleString('ru-RU')}
            </span>
            <Button
              appearance="subtle"
              icon={<ChevronLeft aria-hidden="true" />}
              iconOnly
              disabled={query.page === 0}
              onClick={() => updateQuery({ page: Math.max(0, (query.page ?? 0) - 1) })}
              aria-label="Предыдущая страница"
            />
            <span>Страница {(query.page ?? 0) + 1} из {usersQuery.data.totalPages}</span>
            <Button
              appearance="subtle"
              icon={<ChevronRight aria-hidden="true" />}
              iconOnly
              disabled={(query.page ?? 0) + 1 >= usersQuery.data.totalPages}
              onClick={() => updateQuery({ page: (query.page ?? 0) + 1 })}
              aria-label="Следующая страница"
            />
          </nav>
        )}
      </div>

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
      {userToDelete && (
        <Modal
          isOpen
          onClose={closeDeleteDialog}
          title={`Удалить ${userToDelete.displayName}?`}
          maxWidth="520px"
          beforeClose={() => !deleting}
          footer={(
            <>
              <Button appearance="secondary" onClick={closeDeleteDialog} disabled={deleting}>Отмена</Button>
              <Button
                appearance="primary"
                disabled={deleting || !deleteReason.trim()}
                onClick={() => void deleteUser()}
              >
                {deleting ? 'Удаляем…' : 'Удалить'}
              </Button>
            </>
          )}
        >
          <div className={styles.form}>
            <FeedbackBanner
              tone="warning"
              title="Доступ будет удалён"
              body="Пользователь потеряет доступ, все его сессии завершатся, а логин и email можно будет использовать снова. История действий и авторство сохранятся для аудита."
            />
            <Field label="Причина удаления" required>
              <Textarea
                value={deleteReason}
                onChange={(event) => setDeleteReason(event.target.value)}
                maxLength={500}
                required
                autoFocus
              />
            </Field>
            {deleteError && (
              <FeedbackBanner tone="error" title="Не удалось удалить пользователя" body={deleteError} />
            )}
          </div>
        </Modal>
      )}
      <ReauthenticateDialog
        open={deleteNeedsReauthentication}
        actionLabel="удаление пользователя"
        onClose={() => setDeleteNeedsReauthentication(false)}
        onAuthenticated={deleteUser}
      />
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
      const result = await iamApi.createUser({
        displayName,
        username,
        email: email || undefined,
        reason: reason || undefined,
      });
      onCreated(result);
    } catch (requestError) {
      setError(requestError instanceof IamApiError
        ? requestError.message
        : 'Не удалось создать пользователя.');
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <Modal
      isOpen={open}
      onClose={() => { if (!submitting) onClose(); }}
      title="Новый пользователь"
      maxWidth="560px"
      beforeClose={() => !submitting}
      footer={(
        <>
          <Button type="button" appearance="secondary" onClick={onClose} disabled={submitting}>Отмена</Button>
          <Button type="submit" form="create-iam-user" appearance="primary" disabled={submitting}>
            {submitting ? 'Создаём…' : 'Создать'}
          </Button>
        </>
      )}
    >
      <form id="create-iam-user" className={styles.form} onSubmit={submit}>
        <p className={styles.formIntro}>Роль <strong>Пользователь</strong> назначается автоматически. Временный пароль сгенерирует сервер.</p>
        <Field label="Имя" required>
          <Input value={displayName} onChange={(event) => setDisplayName(event.target.value)} maxLength={200} required autoFocus />
        </Field>
        <Field label="Логин" required>
          <Input value={username} onChange={(event) => setUsername(event.target.value)} maxLength={100} autoCapitalize="none" required />
        </Field>
        <Field label="Email" hint="Необязательно">
          <Input type="email" value={email} onChange={(event) => setEmail(event.target.value)} maxLength={320} />
        </Field>
        <Field label="Причина" hint="Будет записана в аудит">
          <Textarea value={reason} onChange={(event) => setReason(event.target.value)} maxLength={500} />
        </Field>
        {error && (
          <FeedbackBanner tone="error" title="Не удалось создать пользователя" body={error} />
        )}
      </form>
    </Modal>
  );
};
