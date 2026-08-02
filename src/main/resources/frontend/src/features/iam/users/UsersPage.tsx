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
  Avatar,
  Button,
  Field,
  Input,
  Link,
  MessageBar,
  MessageBarBody,
  SearchBox,
  Select,
  Text,
  Textarea,
} from '@fluentui/react-components';
import {
  Add20Regular,
  ChevronLeft20Regular,
  ChevronRight20Regular,
  Delete20Regular,
  MoreHorizontal20Regular,
  Open20Regular,
  Person20Regular,
  Search20Regular,
  ArrowClockwise20Regular,
} from '@fluentui/react-icons';
import {
  AppDataGrid,
  AppDialog,
  AppFilterBar,
  AppPageHeader,
  AppPageState,
  AppStatusBadge,
  type AppDataGridColumn,
  type AppStatusTone,
} from '../../../components/fluent';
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
const STATUS_TONES: Record<IamUserStatus, AppStatusTone> = {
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
    const next = event.key === 'Home'
      ? 0
      : event.key === 'End'
        ? items.length - 1
        : event.key === 'ArrowDown'
          ? (current + 1) % items.length
          : (current - 1 + items.length) % items.length;
    items[next]?.focus();
  };

  const portalTarget = triggerRef.current?.closest<HTMLElement>('.fui-FluentProvider') ?? document.body;

  return (
    <>
      <Button
        ref={triggerRef}
        size="small"
        appearance="subtle"
        icon={<MoreHorizontal20Regular />}
        aria-label={`Действия для пользователя ${user.displayName}`}
        aria-haspopup="menu"
        aria-expanded={open}
        aria-controls={open ? menuId : undefined}
        onClick={toggle}
      />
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
            <Open20Regular aria-hidden="true" />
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
              <Delete20Regular aria-hidden="true" />
              <span>Удалить пользователя</span>
            </button>
          )}
        </div>,
        portalTarget,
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
  const columns = useMemo<AppDataGridColumn<IamUserSummary>[]>(() => [
    {
      columnId: 'user',
      label: 'Пользователь',
      minWidth: 180,
      idealWidth: 220,
      renderCell: (user) => (
        <div className={styles.userIdentity}>
          <Avatar name={user.displayName} color="colorful" size={24} />
          <Link
            href={userHref(user.id)}
            title={user.displayName}
            onClick={(event) => {
              if (!shouldUseClientNavigation(event)) return;
              event.preventDefault();
              openUser(user.id);
            }}
          >
            {user.displayName}
          </Link>
        </div>
      ),
    },
    {
      columnId: 'username',
      label: 'Логин',
      minWidth: 100,
      idealWidth: 130,
      renderCell: (user) => <Text className={styles.cellValue} title={user.username}>{user.username}</Text>,
    },
    {
      columnId: 'email',
      label: 'Email',
      minWidth: 180,
      idealWidth: 220,
      renderCell: (user) => (
        <Text className={styles.cellValue} title={user.email ?? undefined}>{user.email || '—'}</Text>
      ),
    },
    {
      columnId: 'status',
      label: 'Статус',
      minWidth: 110,
      idealWidth: 120,
      renderCell: (user) => (
        <AppStatusBadge tone={STATUS_TONES[user.status]}>{STATUS_LABELS[user.status]}</AppStatusBadge>
      ),
    },
    {
      columnId: 'passwordChange',
      label: 'Смена пароля',
      minWidth: 120,
      idealWidth: 130,
      renderCell: (user) => (
        <Text className={styles.cellValue}>{user.mustChangePassword ? 'Требуется' : 'Не требуется'}</Text>
      ),
    },
    {
      columnId: 'roles',
      label: 'Роли',
      minWidth: 140,
      idealWidth: 180,
      renderCell: (user) => (
        <div className={styles.badges} title={user.roles.map((role) => ROLE_LABELS[role] ?? role).join(', ')}>
          {user.roles.map((role) => (
            <AppStatusBadge key={role} tone={role === 'ADMIN' ? 'brand' : 'neutral'} title={role}>
              {ROLE_LABELS[role] ?? role}
            </AppStatusBadge>
          ))}
        </div>
      ),
    },
    {
      columnId: 'effectivePermissions',
      label: 'Все права',
      minWidth: 120,
      idealWidth: 140,
      renderCell: (user) => <Text weight="semibold">{user.effectivePermissionCount}</Text>,
    },
    {
      columnId: 'directPermissions',
      label: 'Индивид. права',
      minWidth: 130,
      idealWidth: 150,
      renderCell: (user) => <Text>{user.directPermissionCount}</Text>,
    },
    {
      columnId: 'lastLogin',
      label: 'Последний вход',
      minWidth: 145,
      idealWidth: 160,
      renderCell: (user) => <Text className={styles.cellValue}>{dateTime(user.lastLoginAt)}</Text>,
    },
    {
      columnId: 'lastActivity',
      label: 'Активность',
      minWidth: 145,
      idealWidth: 160,
      renderCell: (user) => <Text className={styles.cellValue}>{dateTime(user.lastActivityAt)}</Text>,
    },
    {
      columnId: 'actions',
      label: 'Действия',
      minWidth: 70,
      idealWidth: 80,
      renderCell: (user) => (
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
      ),
    },
  ], [canManage, currentUser?.id, navigate]);

  const filtered = Boolean(query.search || query.status || query.role);
  const totalElements = usersQuery.data?.totalElements ?? 0;
  const pageStart = totalElements === 0 ? 0 : (query.page ?? 0) * (query.size ?? 25) + 1;
  const pageEnd = Math.min(totalElements, pageStart + (usersQuery.data?.items.length ?? 0) - 1);

  return (
    <div className={styles.page}>
      <AppPageHeader
        title="Пользователи"
        description="Учётные записи людей, их статус, роли и индивидуальные права."
        actions={canManage ? (
          <Button appearance="primary" icon={<Add20Regular />} onClick={() => setCreateOpen(true)}>
            Создать пользователя
          </Button>
        ) : undefined}
      />

      <AppFilterBar
        label="Фильтры пользователей"
        className={styles.filtersWithoutDivider}
        actions={(
          <>
            {filtered && <Button appearance="subtle" onClick={resetFilters}>Сбросить</Button>}
            <Button
              appearance="secondary"
              icon={<ArrowClockwise20Regular />}
              onClick={() => void usersQuery.refetch()}
              disabled={usersQuery.isFetching}
            >
              Обновить
            </Button>
          </>
        )}
      >
        <Field label="Поиск">
          <SearchBox
            className={styles.searchBox}
            value={searchInput}
            onChange={(_, data) => setSearchInput(data.value)}
            placeholder="Имя, логин или email"
            contentBefore={<Search20Regular />}
          />
        </Field>
        <Field label="Статус">
          <Select value={query.status} onChange={(event) => updateQuery({ status: event.target.value, page: null })}>
            <option value="">Все статусы</option>
            <option value="ACTIVE">Активные</option>
            <option value="DISABLED">Отключённые</option>
            <option value="LOCKED">Заблокированные</option>
          </Select>
        </Field>
        <Field label="Роль">
          <Select value={query.role} onChange={(event) => updateQuery({ role: event.target.value, page: null })}>
            <option value="">Все роли</option>
            <option value="ADMIN">Администратор</option>
            <option value="USER">Пользователь</option>
          </Select>
        </Field>
        <Field label="Сортировка">
          <Select value={`${query.sort}:${query.direction}`} onChange={(event) => {
            const [sort, direction] = event.target.value.split(':');
            updateQuery({ sort, direction, page: null });
          }}>
            <option value="username:asc">Логин: А—Я</option>
            <option value="display_name:asc">Имя: А—Я</option>
            <option value="last_login_at:desc">Недавний вход</option>
            <option value="last_activity_at:desc">Недавняя активность</option>
            <option value="status:asc">Статус</option>
          </Select>
        </Field>
      </AppFilterBar>

      <div className={styles.content}>
        {usersQuery.isError ? (
          <AppPageState
            kind="error"
            title="Не удалось загрузить пользователей"
            description={usersQuery.error instanceof Error ? usersQuery.error.message : 'Неизвестная ошибка'}
            actionLabel="Повторить"
            onAction={() => void usersQuery.refetch()}
          />
        ) : usersQuery.isLoading ? (
          <AppPageState kind="loading" title="Загружаем пользователей…" />
        ) : usersQuery.data?.items.length === 0 ? (
          <AppPageState
            kind={filtered ? 'no-results' : 'empty'}
            title={filtered ? 'Пользователи не найдены' : 'Пользователей пока нет'}
            description={filtered
              ? 'Измените поиск или фильтры.'
              : 'Создайте первую учётную запись.'}
            action={filtered
              ? <Button onClick={resetFilters}>Сбросить фильтры</Button>
              : canManage
                ? <Button appearance="primary" icon={<Person20Regular />} onClick={() => setCreateOpen(true)}>Создать пользователя</Button>
                : undefined}
          />
        ) : (
          <AppDataGrid
            className={styles.usersGrid}
            ariaLabel="Список пользователей"
            items={usersQuery.data?.items ?? []}
            columns={columns}
            getRowId={(user) => user.id}
            getRowLabel={(user) => `пользователя ${user.displayName}`}
          />
        )}

        {usersQuery.data && usersQuery.data.totalPages > 0 && (
          <nav className={styles.pagination} aria-label="Страницы пользователей">
            <Text size={200} aria-live="polite">
              {pageStart}–{pageEnd} из {totalElements.toLocaleString('ru-RU')}
            </Text>
            <Button
              appearance="subtle"
              icon={<ChevronLeft20Regular />}
              disabled={query.page === 0}
              onClick={() => updateQuery({ page: Math.max(0, (query.page ?? 0) - 1) })}
              aria-label="Предыдущая страница"
            />
            <Text size={200}>Страница {(query.page ?? 0) + 1} из {usersQuery.data.totalPages}</Text>
            <Button
              appearance="subtle"
              icon={<ChevronRight20Regular />}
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
        <AppDialog
          open
          onOpenChange={(nextOpen) => { if (!nextOpen) closeDeleteDialog(); }}
          title={`Удалить ${userToDelete.displayName}?`}
          width={520}
          modalType="alert"
          actions={(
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
            <MessageBar intent="warning">
              <MessageBarBody>
                Пользователь потеряет доступ, все его сессии завершатся, а логин и email можно будет использовать снова.
                История действий и авторство сохранятся для аудита.
              </MessageBarBody>
            </MessageBar>
            <Field label="Причина удаления" required>
              <Textarea
                value={deleteReason}
                onChange={(_, data) => setDeleteReason(data.value)}
                maxLength={500}
                resize="vertical"
                required
                autoFocus
              />
            </Field>
            {deleteError && (
              <MessageBar intent="error">
                <MessageBarBody>{deleteError}</MessageBarBody>
              </MessageBar>
            )}
          </div>
        </AppDialog>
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
    <AppDialog
      open={open}
      onOpenChange={(nextOpen) => { if (!nextOpen && !submitting) onClose(); }}
      title="Новый пользователь"
      width={560}
      actions={(
        <>
          <Button type="button" appearance="secondary" onClick={onClose} disabled={submitting}>Отмена</Button>
          <Button type="submit" form="create-iam-user" appearance="primary" disabled={submitting}>
            {submitting ? 'Создаём…' : 'Создать'}
          </Button>
        </>
      )}
    >
      <form id="create-iam-user" className={styles.form} onSubmit={submit}>
        <Text>Роль <strong>Пользователь</strong> назначается автоматически. Временный пароль сгенерирует сервер.</Text>
        <Field label="Имя" required>
          <Input value={displayName} onChange={(_, data) => setDisplayName(data.value)} maxLength={200} required autoFocus />
        </Field>
        <Field label="Логин" required>
          <Input value={username} onChange={(_, data) => setUsername(data.value)} maxLength={100} autoCapitalize="none" required />
        </Field>
        <Field label="Email" hint="Необязательно">
          <Input type="email" value={email} onChange={(_, data) => setEmail(data.value)} maxLength={320} />
        </Field>
        <Field label="Причина" hint="Будет записана в аудит">
          <Textarea value={reason} onChange={(_, data) => setReason(data.value)} maxLength={500} resize="vertical" />
        </Field>
        {error && (
          <MessageBar intent="error">
            <MessageBarBody>{error}</MessageBarBody>
          </MessageBar>
        )}
      </form>
    </AppDialog>
  );
};
