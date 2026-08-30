import { useEffect, useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import {
  Badge,
  Button,
  Checkbox,
  Field,
  FeedbackBanner,
  Input,
  Modal,
  PageState,
  SearchInput,
  Select,
  type BadgeVariant,
} from '../../../components';
import { PageHeader } from '../../../components/containers';
import { RefreshCw, Save } from 'lucide-react';
import { useRouter } from '../../../hooks/useRouter';
import { queryClient } from '../../../queryClient';
import { iamApi, IamApiError } from '../api/iamApi';
import type { IamPermissionItem, IamRoleSummary, PermissionRisk } from '../api/iamApiTypes';
import {
  addWithDependencies,
  assignableHumanPermissions,
  permissionDiff,
  removeWithDependents,
} from '../permissions/permissionGraph';
import styles from '../IamManagement.module.css';

const sameSet = (left: Iterable<string>, right: Iterable<string>) => {
  const a = new Set(left);
  const b = new Set(right);
  return a.size === b.size && [...a].every((item) => b.has(item));
};

const riskPresentation: Record<PermissionRisk, { label: string; variant: BadgeVariant; description: string }> = {
  LOW: { label: 'Низкий риск', variant: 'success', description: 'Обычная рабочая возможность.' },
  MEDIUM: { label: 'Средний риск', variant: 'warning', description: 'Может изменить данные или поведение проекта.' },
  HIGH: { label: 'Высокий риск', variant: 'warning', description: 'Может затронуть доступ, интеграции или критичные данные.' },
  CRITICAL: { label: 'Критический риск', variant: 'danger', description: 'Может дать административный доступ или нарушить безопасность.' },
};

export const RolesPage = ({ canManage }: { canManage: boolean }) => {
  const { search, navigate } = useRouter();
  const params = useMemo(() => new URLSearchParams(search), [search]);
  const rolesQuery = useQuery({ queryKey: ['iam', 'roles'], queryFn: ({ signal }) => iamApi.listRoles(signal) });
  const catalogQuery = useQuery({ queryKey: ['iam', 'permissions'], queryFn: ({ signal }) => iamApi.listPermissions(signal) });
  const roles = rolesQuery.data ?? [];
  const selectedCode = params.get('role') ?? 'USER';
  const role = roles.find((candidate) => candidate.code === selectedCode) ?? roles[0];

  const [selected, setSelected] = useState<Set<string>>(new Set());
  const [searchInput, setSearchInput] = useState('');
  const [category, setCategory] = useState('');
  const [risk, setRisk] = useState<PermissionRisk | ''>('');
  const [reason, setReason] = useState('');
  const [error, setError] = useState('');
  const [message, setMessage] = useState('');
  const [saving, setSaving] = useState(false);
  const [impactOpen, setImpactOpen] = useState(false);
  const [highRiskConfirmed, setHighRiskConfirmed] = useState(false);
  const [discardOpen, setDiscardOpen] = useState(false);
  const [pendingRoleCode, setPendingRoleCode] = useState<string | null>(null);

  const dirty = role ? !sameSet(selected, role.permissions) : false;

  useEffect(() => {
    if (!role) return;
    setSelected(new Set(role.permissions));
    setReason('');
    setError('');
    setImpactOpen(false);
  }, [role?.id, role?.version]);

  const pageHeader = (
    <PageHeader
      title="Права и роли"
      subtitle="Системные роли и единый каталог возможностей платформы."
      sticky={false}
      actions={(
        <Button
          appearance="secondary"
          icon={<RefreshCw aria-hidden="true" />}
          onClick={() => { void rolesQuery.refetch(); void catalogQuery.refetch(); }}
        >
          Обновить
        </Button>
      )}
    />
  );

  if (rolesQuery.isLoading || catalogQuery.isLoading) {
    return (
      <div className={`${styles.page} ${styles.accessPage}`}>
        {pageHeader}
        <div className={styles.accessBody}>
          <PageState kind="loading" title="Загружаем роли и каталог прав…" />
        </div>
      </div>
    );
  }
  if (rolesQuery.isError || catalogQuery.isError || !role) {
    return (
      <div className={`${styles.page} ${styles.accessPage}`}>
        {pageHeader}
        <div className={styles.accessBody}>
          <PageState
            kind="error"
            title="Не удалось загрузить права и роли"
            description={(rolesQuery.error as Error)?.message || (catalogQuery.error as Error)?.message}
            retryLabel="Повторить"
            onRetry={() => { void rolesQuery.refetch(); void catalogQuery.refetch(); }}
          />
        </div>
      </div>
    );
  }

  const catalog = catalogQuery.data ?? [];
  const assignable = assignableHumanPermissions(catalog, false);
  const allowedCodes = new Set(assignable.map((permission) => permission.code));
  const categories = [...new Set(assignable.map((permission) => permission.category))].sort();
  const normalizedSearch = searchInput.trim().toLowerCase();
  const filtered = assignable.filter((permission) =>
    (!normalizedSearch || `${permission.name} ${permission.code} ${permission.description ?? ''}`.toLowerCase().includes(normalizedSearch))
    && (!category || permission.category === category)
    && (!risk || permission.riskLevel === risk));
  const grouped = filtered.reduce<Record<string, IamPermissionItem[]>>((groups, permission) => {
    (groups[permission.category] ??= []).push(permission);
    return groups;
  }, {});
  const editable = canManage && role.editable && role.code !== 'ADMIN';
  const diff = permissionDiff(role.permissions, selected);
  const changedHighRisk = [...diff.added, ...diff.removed].some((code) => {
    const level = catalog.find((permission) => permission.code === code)?.riskLevel;
    return level === 'HIGH' || level === 'CRITICAL';
  });

  const toggle = (permission: IamPermissionItem, checked: boolean) => {
    if (!editable || permission.grantPolicy === 'BASELINE') return;
    if (checked) {
      const next = addWithDependencies(selected, permission.code, catalog);
      setSelected(new Set([...next].filter((code) => allowedCodes.has(code))));
    } else {
      const next = removeWithDependents(selected, permission.code, catalog).selected;
      assignable.filter((item) => item.grantPolicy === 'BASELINE').forEach((item) => next.add(item.code));
      setSelected(next);
    }
  };

  const toggleCategory = (name: string, checked: boolean) => {
    let next = new Set(selected);
    const items = assignable.filter((permission) => permission.category === name && permission.grantPolicy !== 'BASELINE');
    if (checked) {
      items.forEach((permission) => { next = addWithDependencies(next, permission.code, catalog); });
      next = new Set([...next].filter((code) => allowedCodes.has(code)));
    } else {
      items.forEach((permission) => { next = removeWithDependents(next, permission.code, catalog).selected; });
      assignable.filter((item) => item.grantPolicy === 'BASELINE').forEach((item) => next.add(item.code));
    }
    setSelected(next);
  };

  const requestRole = (code: string) => {
    if (code === role.code) return;
    if (dirty) {
      setPendingRoleCode(code);
      setDiscardOpen(true);
      return;
    }
    navigate(`/access?role=${encodeURIComponent(code)}`);
  };

  const resetFilters = () => {
    setSearchInput('');
    setCategory('');
    setRisk('');
  };

  const openImpact = () => {
    if (!reason.trim()) {
      setError('Укажите причину изменения роли.');
      return;
    }
    setError('');
    setHighRiskConfirmed(false);
    setImpactOpen(true);
  };

  const save = async () => {
    if (!reason.trim()) {
      setError('Укажите причину изменения роли.');
      return;
    }
    setSaving(true);
    setError('');
    try {
      const impact = await iamApi.replaceRolePermissions(role.id, {
        permissions: [...selected],
        version: role.version,
        reason: reason.trim(),
      });
      queryClient.setQueryData<IamRoleSummary[]>(['iam', 'roles'], (current = []) =>
        current.map((candidate) => candidate.id === impact.role.id ? impact.role : candidate));
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ['iam', 'roles'] }),
        queryClient.invalidateQueries({ queryKey: ['iam', 'users'] }),
        queryClient.invalidateQueries({ queryKey: ['iam', 'user'] }),
      ]);
      setSelected(new Set(impact.role.permissions));
      setReason('');
      setImpactOpen(false);
      setHighRiskConfirmed(false);
      setMessage(`Роль обновлена. Сессии ${impact.affectedUsers} пользователей отозваны.`);
    } catch (requestError) {
      setImpactOpen(false);
      if (requestError instanceof IamApiError && requestError.code === 'IAM_VERSION_CONFLICT') {
        setError('Роль изменилась в другом окне. Перезагрузите данные перед повторным сохранением.');
      } else {
        setError(requestError instanceof Error ? requestError.message : 'Не удалось сохранить роль.');
      }
    } finally {
      setSaving(false);
    }
  };

  return (
    <div className={`${styles.page} ${styles.accessPage}`}>
      {pageHeader}

      <div className={styles.accessBody}>
        {message && (
          <FeedbackBanner tone="success" title="Роль обновлена" body={message} />
        )}
        {error && (
          <FeedbackBanner
            tone="error"
            title="Не удалось применить изменения"
            body={error}
            actions={error.includes('другом окне')
              ? <Button appearance="transparent" onClick={() => rolesQuery.refetch()}>Перезагрузить</Button>
              : undefined}
          />
        )}

        <div className={styles.rolesLayout}>
        <aside className={styles.roleList} aria-label="Роли">
          <Select
            className={styles.mobileRoleSelect}
            aria-label="Выберите роль"
            value={role.code}
            onChange={(event) => requestRole(event.target.value)}
            options={roles.filter((candidate) => !candidate.archived).map((candidate) => ({
              value: candidate.code,
              label: `${candidate.name} · ${candidate.userCount} пользователей`,
            }))}
          />
          <div className={styles.desktopRoleTabs} role="tablist" aria-label="Системные роли" aria-orientation="vertical">
              {roles.filter((candidate) => !candidate.archived).map((candidate) => (
                <button
                  key={candidate.id}
                  type="button"
                  role="tab"
                  id={`role-tab-${candidate.code}`}
                  aria-controls="role-editor-panel"
                  aria-selected={role.code === candidate.code}
                  tabIndex={role.code === candidate.code ? 0 : -1}
                  className={styles.roleTab}
                  onClick={() => requestRole(candidate.code)}
                  onKeyDown={(event) => {
                    const visibleRoles = roles.filter((item) => !item.archived);
                    const index = visibleRoles.findIndex((item) => item.code === candidate.code);
                    const nextIndex = event.key === 'ArrowDown'
                      ? (index + 1) % visibleRoles.length
                      : event.key === 'ArrowUp'
                        ? (index - 1 + visibleRoles.length) % visibleRoles.length
                        : event.key === 'Home'
                          ? 0
                          : event.key === 'End'
                            ? visibleRoles.length - 1
                            : -1;
                    if (nextIndex >= 0) {
                      event.preventDefault();
                      const tabs = event.currentTarget.parentElement?.querySelectorAll<HTMLButtonElement>('[role="tab"]');
                      tabs?.[nextIndex]?.focus();
                      requestRole(visibleRoles[nextIndex].code);
                    }
                  }}
                >
                  <span className={styles.roleTabContent}>
                    <span className={styles.roleTabTitle}>
                      <strong>{candidate.name}</strong>
                      <code>{candidate.code}</code>
                    </span>
                    <small>{candidate.userCount} пользователей · {candidate.permissions.length} прав</small>
                    <span className={styles.roleBadges}>
                      {candidate.system && <Badge variant="neutral">Системная</Badge>}
                      {candidate.defaultRole && <Badge variant="primary">По умолчанию</Badge>}
                    </span>
                  </span>
                </button>
              ))}
          </div>
        </aside>

        <section
          id="role-editor-panel"
          className={styles.roleEditor}
          role="tabpanel"
          aria-labelledby={`role-tab-${role.code}`}
        >
          <header className={styles.panelHeading}>
            <div>
              <h2 id="role-editor-title">{role.name} <code>{role.code}</code></h2>
              <p>{role.description}</p>
            </div>
            <div className={styles.summaryCount} aria-label={`${selected.size} из ${assignable.length} прав выбрано`}>
              <strong>{selected.size}</strong><span>из {assignable.length}</span>
            </div>
          </header>

          {!editable && (
            <FeedbackBanner
              tone="info"
              title="Роль доступна только для просмотра"
              body={role.code === 'ADMIN'
                ? 'ADMIN получает полный набор пользовательских прав через серверное правило wildcard.'
                : 'Этот набор нельзя редактировать.'}
            />
          )}

          <section className={`${styles.toolbar} ${styles.accessFilters}`} aria-label="Фильтры каталога прав">
            <Field label="Поиск права">
              <SearchInput
                value={searchInput}
                onChange={setSearchInput}
                placeholder="Например, управление аудитом"
              />
            </Field>
            <Field label="Категория">
              <Select
                value={category}
                onChange={(event) => setCategory(event.target.value)}
                options={[{ value: '', label: 'Все категории' }, ...categories.map((item) => ({ value: item, label: item }))]}
              />
            </Field>
            <Field label="Уровень риска">
              <Select
                value={risk}
                onChange={(event) => setRisk(event.target.value as PermissionRisk | '')}
                options={[
                  { value: '', label: 'Любой риск' },
                  ...(Object.keys(riskPresentation) as PermissionRisk[]).map((level) => ({
                    value: level,
                    label: riskPresentation[level].label,
                  })),
                ]}
              />
            </Field>
            {(searchInput || category || risk) && (
              <Button appearance="subtle" onClick={resetFilters}>Сбросить фильтры</Button>
            )}
          </section>

          {filtered.length > 0 ? (
            <div className={styles.permissionGroups}>
              {Object.entries(grouped).map(([groupName, permissions]) => {
                const categoryItems = assignable.filter((permission) => permission.category === groupName && permission.grantPolicy !== 'BASELINE');
                const selectedCount = categoryItems.filter((permission) => selected.has(permission.code)).length;
                const categoryChecked: boolean | 'mixed' = selectedCount === categoryItems.length
                  ? true
                  : selectedCount > 0 ? 'mixed' : false;
                return (
                  <details key={groupName} className={styles.permissionGroup} open>
                    <summary className={styles.permissionGroupSummary}>
                      <span className={styles.permissionGroupHeader}>
                        <span>{groupName}</span>
                        <small>{selectedCount} из {categoryItems.length}</small>
                      </span>
                    </summary>
                    <div className={styles.permissionGroupBody}>
                      {editable && categoryItems.length > 0 && (
                        <div className={styles.categoryAction}>
                          <Checkbox
                            checked={categoryChecked === true}
                            indeterminate={categoryChecked === 'mixed'}
                            onChange={(event) => toggleCategory(groupName, event.target.checked)}
                          >
                            {categoryChecked === true ? 'Снять все права категории' : 'Выбрать все права категории'}
                          </Checkbox>
                        </div>
                      )}
                      <div className={styles.permissionRows}>
                        {permissions.map((permission) => {
                          const baseline = permission.grantPolicy === 'BASELINE';
                          const disabledReason = baseline
                            ? 'Базовое право назначается автоматически и не может быть снято.'
                            : !editable ? 'Роль доступна только для просмотра.' : '';
                          const riskInfo = riskPresentation[permission.riskLevel];
                          return (
                            <div key={permission.code} className={styles.permissionRow}>
                              <Checkbox
                                checked={selected.has(permission.code) || role.code === 'ADMIN'}
                                disabled={!editable || baseline}
                                aria-describedby={disabledReason ? `${permission.code}-disabled-reason` : undefined}
                                onChange={(event) => toggle(permission, event.target.checked)}
                              >
                                <span className={styles.permissionBody}>
                                    <span className={styles.permissionTitle}>
                                      <strong>{permission.name}</strong>
                                      <code>{permission.code}</code>
                                      <Badge variant={riskInfo.variant} title={riskInfo.description}>
                                        {riskInfo.label}
                                      </Badge>
                                      {baseline && <Badge variant="primary">Базовое</Badge>}
                                    </span>
                                    {permission.description && <small>{permission.description}</small>}
                                </span>
                              </Checkbox>
                              {disabledReason && <small id={`${permission.code}-disabled-reason`}>{disabledReason}</small>}
                              {permission.dependencies.length > 0 && (
                                <details className={styles.permissionDependencies}>
                                  <summary>Зависимости: {permission.dependencies.length}</summary>
                                  <ul>{permission.dependencies.map((dependency) => <li key={dependency}><code>{dependency}</code></li>)}</ul>
                                </details>
                              )}
                            </div>
                          );
                        })}
                      </div>
                    </div>
                  </details>
                );
              })}
            </div>
          ) : (
            <PageState
              kind="empty"
              variant="compact"
              title="Права не найдены"
              description="Измените условия поиска или сбросьте фильтры."
              primaryAction={{ label: 'Сбросить фильтры', onClick: resetFilters }}
            />
          )}

          <details className={styles.permissionGroup}>
              <summary className={styles.permissionGroupSummary}>Административные, служебные и внутренние права</summary>
              <div className={styles.permissionGroupBody}>
                <ul className={styles.effectivePermissionList}>
                  {catalog.filter((permission) => !assignable.includes(permission)).map((permission) => (
                    <li key={permission.code}>
                      <code>{permission.code}</code>
                      <span>{permission.audience} · {permission.grantPolicy}</span>
                    </li>
                  ))}
                </ul>
              </div>
          </details>

          {editable && dirty && (
            <div className={styles.saveBar} role="region" aria-label="Несохранённые изменения роли">
              <Field
                className={styles.reasonField}
                label="Причина изменения"
                required
                error={error === 'Укажите причину изменения роли.' ? error : undefined}
              >
                <Input value={reason} onChange={(event) => { setReason(event.target.value); setError(''); }} maxLength={500} />
              </Field>
              <Badge variant="info">Изменений: {diff.added.length + diff.removed.length}</Badge>
              <Button appearance="secondary" onClick={() => { setSelected(new Set(role.permissions)); setReason(''); setError(''); }}>Отменить</Button>
              <Button appearance="primary" icon={<Save aria-hidden="true" />} onClick={openImpact}>Проверить и сохранить</Button>
            </div>
          )}
        </section>
        </div>
      </div>

      <Modal
        isOpen={impactOpen}
        onClose={() => { if (!saving) setImpactOpen(false); }}
        title="Влияние изменения роли"
        maxWidth="620px"
        beforeClose={() => !saving}
        footer={(
          <>
            <Button appearance="secondary" disabled={saving} onClick={() => setImpactOpen(false)}>Отмена</Button>
            <Button
              appearance="primary"
              disabled={saving || (changedHighRisk && !highRiskConfirmed)}
              onClick={() => void save()}
            >
              {saving ? 'Сохраняем…' : 'Применить и отозвать сессии'}
            </Button>
          </>
        )}
      >
        <div className={styles.modalForm}>
          <FeedbackBanner
            tone="warning"
            title={`Затронуто пользователей: ${role.userCount}`}
            body="Их REST-сессии станут устаревшими сразу, открытые SSE/WebSocket закроются не позднее срока authorization lease."
          />
          <div className={styles.diffGrid}>
            <div><h3>Добавится ({diff.added.length})</h3>{diff.added.length ? <ul>{diff.added.map((code) => <li key={code}><code>{code}</code></li>)}</ul> : <p>Нет изменений</p>}</div>
            <div><h3>Удалится ({diff.removed.length})</h3>{diff.removed.length ? <ul>{diff.removed.map((code) => <li key={code}><code>{code}</code></li>)}</ul> : <p>Нет изменений</p>}</div>
          </div>
          {changedHighRisk && (
            <Checkbox
              checked={highRiskConfirmed}
              onChange={(event) => setHighRiskConfirmed(event.target.checked)}
            >
              Я понимаю влияние изменения прав высокого или критического риска.
            </Checkbox>
          )}
        </div>
      </Modal>

      <Modal
        isOpen={discardOpen}
        onClose={() => setDiscardOpen(false)}
        title="Отменить несохранённые изменения?"
        maxWidth="480px"
        footer={(
          <>
            <Button appearance="secondary" onClick={() => { setDiscardOpen(false); setPendingRoleCode(null); }}>Продолжить редактирование</Button>
            <Button
              appearance="primary"
              onClick={() => {
                const nextCode = pendingRoleCode;
                setSelected(new Set(role.permissions));
                setDiscardOpen(false);
                setPendingRoleCode(null);
                if (nextCode) navigate(`/access?role=${encodeURIComponent(nextCode)}`);
              }}
            >
              Отменить изменения
            </Button>
          </>
        )}
      >
        Вы изменили набор прав роли. При переходе к другой роли эти изменения будут потеряны.
      </Modal>
    </div>
  );
};
