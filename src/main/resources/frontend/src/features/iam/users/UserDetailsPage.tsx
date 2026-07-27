import { useEffect, useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import {
  Button,
  Checkbox,
  Field,
  Input,
  MessageBar,
  MessageBarActions,
  MessageBarBody,
  Select,
  Tab,
  TabList,
} from '@fluentui/react-components';
import {
  ArrowLeft20Regular,
  ArrowSync20Regular,
  Save20Regular,
} from '@fluentui/react-icons';
import {
  KeyRound,
  LockKeyhole,
  Shield,
  ShieldAlert,
  UserRound,
} from 'lucide-react';
import { AppDialog } from '../../../components/fluent/AppDialog';
import { AppPageHeader } from '../../../components/fluent/AppPageHeader';
import { AppPageState } from '../../../components/fluent/AppPageState';
import { AppStatusBadge } from '../../../components/fluent/AppStatusBadge';
import { useRouter } from '../../../hooks/useRouter';
import { queryClient } from '../../../queryClient';
import { useAuthStore } from '../../../state/useUserStore';
import { iamApi, IamApiError } from '../api/iamApi';
import type {
  IamPermissionItem,
  IamUserDetail,
  IamUserStatus,
  TemporaryPasswordResult,
} from '../api/iamApiTypes';
import { OneTimeCredentialDialog } from '../components/OneTimeCredentialDialog';
import { ReauthenticateDialog } from '../components/ReauthenticateDialog';
import {
  addWithDependencies,
  assignableHumanPermissions,
  removeWithDependents,
  resolveEffectivePermissionPreview,
} from '../permissions/permissionGraph';
import styles from '../IamManagement.module.css';

type DetailTab = 'profile' | 'access' | 'security';
type ReauthAction = { label: string; run: () => Promise<void> } | null;

const STATUS_LABELS: Record<IamUserStatus, string> = {
  ACTIVE: 'Активен',
  DISABLED: 'Отключён',
  LOCKED: 'Заблокирован',
};

const dateTime = (value?: string | null) => value
  ? new Date(value).toLocaleString('ru-RU', { dateStyle: 'long', timeStyle: 'short' })
  : 'Нет данных';

const errorMessage = (error: unknown) => error instanceof IamApiError
  ? error.message
  : 'Не удалось выполнить операцию.';

export const UserDetailsPage = ({ userId, canManage }: { userId: string; canManage: boolean }) => {
  const { search, navigate } = useRouter();
  const currentUser = useAuthStore((state) => state.user);
  const params = useMemo(() => new URLSearchParams(search), [search]);
  const requestedTab = params.get('tab');
  const tab: DetailTab = requestedTab === 'access' || requestedTab === 'security' ? requestedTab : 'profile';

  const userQuery = useQuery({
    queryKey: ['iam', 'user', userId],
    queryFn: ({ signal }) => iamApi.getUser(userId, signal),
  });
  const rolesQuery = useQuery({
    queryKey: ['iam', 'roles'],
    queryFn: ({ signal }) => iamApi.listRoles(signal),
  });
  const permissionsQuery = useQuery({
    queryKey: ['iam', 'permissions'],
    queryFn: ({ signal }) => iamApi.listPermissions(signal),
  });

  const [displayName, setDisplayName] = useState('');
  const [email, setEmail] = useState('');
  const [status, setStatus] = useState<IamUserStatus>('ACTIVE');
  const [profileReason, setProfileReason] = useState('');
  const [selectedRoleIds, setSelectedRoleIds] = useState<Set<string>>(new Set());
  const [directPermissions, setDirectPermissions] = useState<Set<string>>(new Set());
  const [accessReason, setAccessReason] = useState('');
  const [message, setMessage] = useState('');
  const [error, setError] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [deactivationOpen, setDeactivationOpen] = useState(false);
  const [adminConfirmationOpen, setAdminConfirmationOpen] = useState(false);
  const [reauthAction, setReauthAction] = useState<ReauthAction>(null);
  const [temporaryCredential, setTemporaryCredential] = useState<TemporaryPasswordResult | null>(null);
  const [resetReason, setResetReason] = useState('');
  const [revokeReason, setRevokeReason] = useState('');
  const [loginThrottleReason, setLoginThrottleReason] = useState('');

  const user = userQuery.data;
  const isSelf = Boolean(user && currentUser?.id === user.id);

  useEffect(() => {
    if (!user) return;
    setDisplayName(user.displayName);
    setEmail(user.email ?? '');
    setStatus(user.status);
    setSelectedRoleIds(new Set(user.roles.map((role) => role.id)));
    setDirectPermissions(new Set(user.directPermissions));
    setProfileReason('');
    setAccessReason('');
  }, [user?.id, user?.version]);

  const setTab = (next: DetailTab) => navigate(`/users/${userId}?tab=${next}`);
  const refresh = () => Promise.all([
    queryClient.invalidateQueries({ queryKey: ['iam', 'user', userId] }),
    queryClient.invalidateQueries({ queryKey: ['iam', 'users'] }),
  ]);

  const runVersioned = async (label: string, operation: () => Promise<void>) => {
    setSubmitting(true);
    setError('');
    setMessage('');
    try {
      await operation();
    } catch (requestError) {
      if (requestError instanceof IamApiError && requestError.code === 'RECENT_AUTH_REQUIRED') {
        setReauthAction({ label, run: operation });
      } else if (requestError instanceof IamApiError && requestError.code === 'IAM_VERSION_CONFLICT') {
        setError('Данные изменились в другом окне. Перезагрузите карточку и повторите изменение.');
      } else {
        setError(errorMessage(requestError));
      }
    } finally {
      setSubmitting(false);
    }
  };

  const saveProfile = async () => {
    if (!user) return;
    await runVersioned('изменение профиля пользователя', async () => {
      const updated = await iamApi.updateUser(user.id, {
        displayName,
        email: email || undefined,
        status,
        version: user.version,
        reason: profileReason || undefined,
      });
      queryClient.setQueryData(['iam', 'user', user.id], updated);
      await refresh();
      setMessage('Профиль пользователя обновлён.');
      setDeactivationOpen(false);
    });
  };

  const rolesById = useMemo(() => new Map((rolesQuery.data ?? []).map((role) => [role.id, role])), [rolesQuery.data]);
  const currentRoleCodes = new Set(user?.roles.map((role) => role.code) ?? []);
  const selectedRoleCodes = new Set([...selectedRoleIds].map((id) => rolesById.get(id)?.code).filter(Boolean));
  const adminRoleChanged = currentRoleCodes.has('ADMIN') !== selectedRoleCodes.has('ADMIN');

  const saveAccess = async (confirmed: boolean) => {
    if (!user) return;
    if (selectedRoleIds.size === 0) {
      setError('У пользователя должна остаться хотя бы одна роль.');
      return;
    }
    if (!accessReason.trim()) {
      setError('Укажите причину изменения доступа.');
      return;
    }
    if (adminRoleChanged && !confirmed) {
      setAdminConfirmationOpen(true);
      return;
    }
    setAdminConfirmationOpen(false);
    await runVersioned('назначение роли ADMIN', async () => {
      const updated = await iamApi.replaceUserAccess(user.id, {
        roleIds: [...selectedRoleIds],
        directPermissions: [...directPermissions],
        version: user.version,
        reason: accessReason.trim(),
        confirmed,
      });
      queryClient.setQueryData(['iam', 'user', user.id], updated);
      await refresh();
      setMessage('Доступ обновлён; прежние сессии пользователя отозваны.');
    });
  };

  const resetPassword = async () => {
    if (!user || !resetReason.trim()) {
      setError('Укажите причину сброса временного пароля.');
      return;
    }
    await runVersioned('сброс пароля пользователя', async () => {
      const result = await iamApi.resetTemporaryPassword(user.id, resetReason.trim());
      setTemporaryCredential(result);
      setResetReason('');
      await refresh();
    });
  };

  const revokeSessions = async () => {
    if (!user || !revokeReason.trim()) {
      setError('Укажите причину завершения сессий.');
      return;
    }
    await runVersioned('завершение сессий пользователя', async () => {
      await iamApi.revokeSessions(user.id, revokeReason.trim());
      setRevokeReason('');
      await refresh();
      setMessage('Все активные сессии пользователя завершены.');
    });
  };

  const resetLoginThrottle = async () => {
    if (!user || !loginThrottleReason.trim()) {
      setError('Укажите причину сброса защиты входа.');
      return;
    }
    await runVersioned('сброс защиты входа пользователя', async () => {
      await iamApi.resetLoginThrottle(user.username, loginThrottleReason.trim());
      setLoginThrottleReason('');
      setMessage('Операция выполнена. Наличие предыдущей блокировки не раскрывается.');
    });
  };

  const backToUsersAction = (
    <Button
      appearance="transparent"
      icon={<ArrowLeft20Regular />}
      onClick={() => navigate('/users')}
    >
      Пользователи
    </Button>
  );

  if (userQuery.isLoading) {
    return (
      <div className={`${styles.page} ${styles.userDetailsPage}`}>
        <AppPageHeader title="Карточка пользователя" actions={backToUsersAction} />
        <div className={styles.userDetailsBody}>
          <AppPageState kind="loading" title="Загружаем карточку пользователя…" />
        </div>
      </div>
    );
  }
  if (userQuery.isError || !user) {
    return (
      <div className={`${styles.page} ${styles.userDetailsPage}`}>
        <AppPageHeader title="Карточка пользователя" actions={backToUsersAction} />
        <div className={styles.userDetailsBody}>
          <AppPageState
            kind="error"
            title="Карточка пользователя недоступна"
            description={errorMessage(userQuery.error)}
            actionLabel="К списку пользователей"
            onAction={() => navigate('/users')}
          />
        </div>
      </div>
    );
  }

  const profileDirty = displayName !== user.displayName
    || email !== (user.email ?? '')
    || status !== user.status;
  const accessDirty = !sameSet(selectedRoleIds, user.roles.map((role) => role.id))
    || !sameSet(directPermissions, user.directPermissions);

  return (
    <div className={`${styles.page} ${styles.userDetailsPage}`}>
      <AppPageHeader
        title={user.displayName}
        description={`${user.username}${user.email ? ` · ${user.email}` : ''}`}
        actions={(
          <>
            <AppStatusBadge tone={user.status === 'ACTIVE' ? 'success' : user.status === 'LOCKED' ? 'danger' : 'warning'}>
              {STATUS_LABELS[user.status]}
            </AppStatusBadge>
            {isSelf && <AppStatusBadge tone="brand">Это вы</AppStatusBadge>}
            {backToUsersAction}
          </>
        )}
      />

      <div className={styles.userDetailsBody}>
        <nav className={styles.tabs} aria-label="Разделы карточки пользователя">
          <TabList
            selectedValue={tab}
            onTabSelect={(_, data) => setTab(data.value as DetailTab)}
            aria-label="Разделы карточки пользователя"
          >
            <Tab value="profile" icon={<UserRound size={17} />}>Профиль</Tab>
            <Tab value="access" icon={<Shield size={17} />}>Доступ</Tab>
            <Tab value="security" icon={<LockKeyhole size={17} />}>Безопасность</Tab>
          </TabList>
        </nav>

      <div className={styles.liveRegion} aria-live="polite">{message}</div>
      {error && (
        <MessageBar intent="error">
          <MessageBarBody>{error}</MessageBarBody>
          {error.includes('другом окне') && (
            <MessageBarActions>
              <Button appearance="transparent" icon={<ArrowSync20Regular />} onClick={() => userQuery.refetch()}>
                Перезагрузить
              </Button>
            </MessageBarActions>
          )}
        </MessageBar>
      )}

      {tab === 'profile' && (
        <section className={styles.panel} aria-labelledby="profile-heading">
          <div className={styles.panelHeading}><div><h2 id="profile-heading">Профиль</h2><p>Основные данные и состояние учетной записи.</p></div></div>
          <div className={styles.formGrid}>
            <Field className={styles.field} label="Имя">
              <Input value={displayName} onChange={(event) => setDisplayName(event.target.value)} disabled={!canManage} maxLength={200} />
            </Field>
            <Field className={styles.field} label="Логин" hint="Логин нельзя изменить.">
              <Input value={user.username} disabled />
            </Field>
            <Field className={styles.field} label="Email">
              <Input type="email" value={email} onChange={(event) => setEmail(event.target.value)} disabled={!canManage} maxLength={320} />
            </Field>
            <Field className={styles.field} label="Статус" hint={isSelf ? 'Собственную учетную запись нельзя отключить.' : undefined}>
              <Select value={status} onChange={(event) => setStatus(event.target.value as IamUserStatus)} disabled={!canManage || isSelf}>
                <option value="ACTIVE">Активен</option><option value="DISABLED">Отключён</option><option value="LOCKED">Заблокирован</option>
              </Select>
            </Field>
          </div>
          <dl className={styles.metadataGrid}>
            <div><dt>Последний вход</dt><dd>{dateTime(user.lastLoginAt)}</dd></div>
            <div><dt>Последняя активность</dt><dd>{dateTime(user.lastActivityAt)}</dd></div>
            <div><dt>Версия</dt><dd>{user.version}</dd></div>
            <div><dt>Пароль</dt><dd>{user.mustChangePassword ? 'Требуется смена' : 'Постоянный'}</dd></div>
          </dl>
          {canManage && profileDirty && (
            <div className={styles.saveBar}>
              <Field className={styles.reasonField} label="Причина изменения">
                <Input value={profileReason} onChange={(event) => setProfileReason(event.target.value)} maxLength={500} />
              </Field>
              <Button appearance="secondary" onClick={() => {
                setDisplayName(user.displayName); setEmail(user.email ?? ''); setStatus(user.status); setProfileReason('');
              }}>Отменить</Button>
              <Button
                appearance="primary"
                icon={<Save20Regular />}
                disabled={submitting}
                onClick={() => status !== 'ACTIVE' && user.status === 'ACTIVE' ? setDeactivationOpen(true) : void saveProfile()}
              >
                Сохранить
              </Button>
            </div>
          )}
        </section>
      )}

      {tab === 'access' && (
        <AccessPanel
          user={user}
          roles={rolesQuery.data ?? []}
          catalog={permissionsQuery.data ?? []}
          selectedRoleIds={selectedRoleIds}
          directPermissions={directPermissions}
          reason={accessReason}
          canManage={canManage}
          isSelf={isSelf}
          dirty={accessDirty}
          submitting={submitting}
          onRolesChange={setSelectedRoleIds}
          onDirectChange={setDirectPermissions}
          onReasonChange={setAccessReason}
          onReset={() => {
            setSelectedRoleIds(new Set(user.roles.map((role) => role.id)));
            setDirectPermissions(new Set(user.directPermissions));
            setAccessReason('');
          }}
          onSave={() => void saveAccess(false)}
        />
      )}

      {tab === 'security' && (
        <section className={styles.panel} aria-labelledby="security-heading">
          <div className={styles.panelHeading}><div><h2 id="security-heading">Безопасность</h2><p>Пароль и активные серверные сессии.</p></div></div>
          {user.mustChangePassword && <div className={styles.warningBox}><ShieldAlert size={20} /><div><strong>Ожидается смена пароля</strong><p>Пользователь находится в ограниченной сессии либо ещё не вошёл.</p></div></div>}
          <div className={styles.securityActions}>
            <article>
              <KeyRound size={22} />
              <div><h3>Новый временный пароль</h3><p>Предыдущий пароль и все сессии будут отозваны. Пароль показывается один раз.</p></div>
              <Field className={styles.field} label="Причина">
                <Input value={resetReason} onChange={(event) => setResetReason(event.target.value)} disabled={!canManage || isSelf} maxLength={500} />
              </Field>
              <Button appearance="secondary" onClick={() => void resetPassword()} disabled={!canManage || isSelf || submitting || !resetReason.trim()}>Сгенерировать</Button>
              {isSelf && <small>Для себя используйте смену пароля в личных настройках.</small>}
            </article>
            <article>
              <LockKeyhole size={22} />
              <div><h3>Завершить все сессии</h3><p>REST, SSE и WebSocket соединения прекратятся в пределах authorization lease.</p></div>
              <Field className={styles.field} label="Причина">
                <Input value={revokeReason} onChange={(event) => setRevokeReason(event.target.value)} disabled={!canManage} maxLength={500} />
              </Field>
              <Button appearance="primary" onClick={() => void revokeSessions()} disabled={!canManage || submitting || !revokeReason.trim()}>Завершить сессии</Button>
            </article>
            <article>
              <ShieldAlert size={22} />
              <div><h3>Сбросить защиту входа</h3><p>Снимает временную блокировку и очищает накопленные ошибки логина. Состояние и количество попыток не отображаются.</p></div>
              <Field className={styles.field} label="Причина" required>
                <Input
                  value={loginThrottleReason}
                  onChange={(event) => setLoginThrottleReason(event.target.value)}
                  disabled={!canManage}
                  maxLength={500}
                  required
                />
              </Field>
              <Button
                appearance="secondary"
                onClick={() => void resetLoginThrottle()}
                disabled={!canManage || submitting || !loginThrottleReason.trim()}
              >
                Сбросить блокировку
              </Button>
            </article>
          </div>
        </section>
      )}
      </div>

      {deactivationOpen ? (
      <AppDialog
        open
        onOpenChange={(open) => !open && !submitting && setDeactivationOpen(false)}
        title={`Отключить ${user.displayName}?`}
        width={520}
        modalType="alert"
        actions={(
          <>
            <Button appearance="secondary" onClick={() => setDeactivationOpen(false)} disabled={submitting}>Отмена</Button>
            <Button appearance="primary" disabled={!profileReason.trim() || submitting} onClick={() => void saveProfile()}>
              {submitting ? 'Отключаем…' : 'Отключить'}
            </Button>
          </>
        )}
      >
        <div className={styles.modalForm}>
          <div className={styles.warningBox}><ShieldAlert size={20} /><div><strong>Доступ будет отозван немедленно</strong><p>Все сессии завершатся, но история и авторство сохранятся. Учетную запись можно активировать позже.</p></div></div>
          <Field label="Причина" required>
            <Input value={profileReason} onChange={(event) => setProfileReason(event.target.value)} maxLength={500} required />
          </Field>
        </div>
      </AppDialog>
      ) : null}

      {adminConfirmationOpen ? (
      <AppDialog
        open
        onOpenChange={(open) => !open && !submitting && setAdminConfirmationOpen(false)}
        title="Изменить роль ADMIN?"
        width={540}
        modalType="alert"
        actions={(
          <>
            <Button appearance="secondary" onClick={() => setAdminConfirmationOpen(false)} disabled={submitting}>Отмена</Button>
            <Button appearance="primary" onClick={() => void saveAccess(true)} disabled={submitting}>
              {submitting ? 'Применяем…' : 'Подтвердить изменение'}
            </Button>
          </>
        )}
      >
        <div className={styles.modalForm}>
          <div className={styles.warningBox}><ShieldAlert size={20} /><div><strong>Критичное изменение доступа</strong><p>Роль ADMIN даёт полный human-доступ и управление IAM. Текущие сессии пользователя будут завершены.</p></div></div>
        </div>
      </AppDialog>
      ) : null}

      <ReauthenticateDialog
        open={Boolean(reauthAction)}
        actionLabel={reauthAction?.label ?? ''}
        onClose={() => setReauthAction(null)}
        onAuthenticated={async () => { if (reauthAction) await reauthAction.run(); }}
      />
      {temporaryCredential && (
        <OneTimeCredentialDialog
          open
          username={user.username}
          temporaryPassword={temporaryCredential.temporaryPassword}
          expiresAt={temporaryCredential.expiresAt}
          onClose={() => setTemporaryCredential(null)}
        />
      )}
    </div>
  );
};

const AccessPanel = ({
  user,
  roles,
  catalog,
  selectedRoleIds,
  directPermissions,
  reason,
  canManage,
  isSelf,
  dirty,
  submitting,
  onRolesChange,
  onDirectChange,
  onReasonChange,
  onReset,
  onSave,
}: {
  user: IamUserDetail;
  roles: Awaited<ReturnType<typeof iamApi.listRoles>>;
  catalog: IamPermissionItem[];
  selectedRoleIds: Set<string>;
  directPermissions: Set<string>;
  reason: string;
  canManage: boolean;
  isSelf: boolean;
  dirty: boolean;
  submitting: boolean;
  onRolesChange: (value: Set<string>) => void;
  onDirectChange: (value: Set<string>) => void;
  onReasonChange: (value: string) => void;
  onReset: () => void;
  onSave: () => void;
}) => {
  const assignable = assignableHumanPermissions(catalog, true);
  const allowedCodes = new Set(assignable.map((permission) => permission.code));
  const effectivePermissions = dirty
    ? resolveEffectivePermissionPreview(selectedRoleIds, roles, directPermissions, catalog)
    : user.effectivePermissions;
  const effectiveByCode = new Map(effectivePermissions.map((permission) => [permission.code, permission]));
  const grouped = groupPermissions(assignable);

  const toggleDirect = (permission: IamPermissionItem, checked: boolean) => {
    if (checked) {
      const next = addWithDependencies(directPermissions, permission.code, catalog);
      onDirectChange(new Set([...next].filter((code) => allowedCodes.has(code))));
    } else {
      onDirectChange(removeWithDependents(directPermissions, permission.code, catalog).selected);
    }
  };

  return (
    <section className={styles.panel} aria-labelledby="access-heading">
      <div className={styles.panelHeading}><div><h2 id="access-heading">Роли и доступ</h2><p>Источники прав показаны отдельно от итогового effective access.</p></div><span className={styles.countBadge}>{effectivePermissions.length} итоговых прав{dirty ? ' · предпросмотр' : ''}</span></div>
      <div className={styles.subsection}>
        <h3>Роли</h3>
        <div className={styles.roleChoiceGrid}>
          {roles.filter((role) => !role.archived).map((role) => {
            const checked = selectedRoleIds.has(role.id);
            const selfAdminRemoval = isSelf && role.code === 'ADMIN' && checked;
            return (
              <div key={role.id} className={`${styles.choiceCard} ${checked ? styles.choiceChecked : ''}`}>
                <Checkbox
                  checked={checked}
                  disabled={!canManage || selfAdminRemoval}
                  aria-label={`Роль ${role.name} ${role.code}`}
                  onChange={(_, data) => {
                  const next = new Set(selectedRoleIds);
                  if (data.checked === true) next.add(role.id); else next.delete(role.id);
                  onRolesChange(next);
                  }}
                />
                <span className={styles.choiceBody}><strong>{role.name}</strong><code>{role.code}</code><small>{role.description}</small></span>
                {role.system && <span className={styles.systemBadge}>Системная</span>}
              </div>
            );
          })}
        </div>
        {isSelf && <p className={styles.hint}>Собственную роль ADMIN снять нельзя.</p>}
      </div>

      <div className={styles.subsection}>
        <h3>Индивидуальные права</h3>
        <p className={styles.hint}>Если право уже получено через роль, отдельный grant не требуется. Зависимости добавляются и снимаются каскадно.</p>
        <div className={styles.permissionGroups}>
          {Object.entries(grouped).map(([category, permissions]) => (
            <fieldset key={category} className={styles.permissionGroup}>
              <legend>{category}</legend>
              {permissions.map((permission) => {
                const effective = effectiveByCode.get(permission.code);
                const inheritedSources = effective?.sources.filter((source) => source.source !== 'DIRECT') ?? [];
                const inherited = inheritedSources.length > 0;
                const direct = directPermissions.has(permission.code);
                return (
                  <div key={permission.code} className={styles.permissionRow}>
                    <Checkbox
                      checked={direct || inherited}
                      disabled={!canManage || inherited}
                      aria-label={`Индивидуальное право ${permission.name} ${permission.code}`}
                      onChange={(_, data) => toggleDirect(permission, data.checked === true)}
                    />
                    <span className={styles.permissionBody}>
                      <span className={styles.permissionTitle}><strong>{permission.name}</strong><code>{permission.code}</code><span className={`${styles.riskBadge} ${styles[`risk${permission.riskLevel}`]}`}>{permission.riskLevel}</span></span>
                      <small>{permission.description}</small>
                      {permission.dependencies.length > 0 && <small>Требует: {permission.dependencies.join(', ')}</small>}
                      {inherited && <span className={styles.sourceChips}>Через {inheritedSources.map((source) => source.sourceCode || source.source).join(', ')}</span>}
                      {direct && !inherited && <span className={styles.directChip}>Индивидуально</span>}
                    </span>
                  </div>
                );
              })}
            </fieldset>
          ))}
        </div>
      </div>

      <details className={styles.effectiveDetails}>
        <summary>Показать полный итоговый доступ и provenance</summary>
        <ul>
          {effectivePermissions.map((permission) => (
            <li key={permission.code}><code>{permission.code}</code><span>{permission.sources.map((source) => source.sourceCode || source.source).join(', ')}</span></li>
          ))}
        </ul>
      </details>

      {canManage && dirty && (
        <div className={styles.saveBar}>
          <Field className={styles.reasonField} label="Причина изменения" required>
            <Input value={reason} onChange={(event) => onReasonChange(event.target.value)} maxLength={500} required />
          </Field>
          <Button appearance="secondary" onClick={onReset}>Отменить</Button>
          <Button appearance="primary" icon={<Save20Regular />} disabled={submitting || !reason.trim()} onClick={onSave}>Сохранить доступ</Button>
        </div>
      )}
    </section>
  );
};

const groupPermissions = (catalog: IamPermissionItem[]) => catalog.reduce<Record<string, IamPermissionItem[]>>((groups, permission) => {
  (groups[permission.category] ??= []).push(permission);
  return groups;
}, {});

const sameSet = (left: Iterable<string>, right: Iterable<string>) => {
  const a = new Set(left);
  const b = new Set(right);
  return a.size === b.size && [...a].every((item) => b.has(item));
};
