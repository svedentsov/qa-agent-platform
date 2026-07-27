import { useEffect, useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import {
  Accordion,
  AccordionHeader,
  AccordionItem,
  AccordionPanel,
  Badge,
  Button,
  Checkbox,
  Field,
  Input,
  MessageBar,
  MessageBarActions,
  MessageBarBody,
  SearchBox,
  Select,
  Tab,
  TabList,
  Text,
} from '@fluentui/react-components';
import {
  ArrowClockwise20Regular,
  Save20Regular,
  Shield20Regular,
  Warning20Regular,
} from '@fluentui/react-icons';
import {
  AppDialog,
  AppFilterBar,
  AppPageHeader,
  AppPageState,
  AppStatusBadge,
  type AppStatusTone,
} from '../../../components/fluent';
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

const riskPresentation: Record<PermissionRisk, { label: string; tone: AppStatusTone; description: string }> = {
  LOW: { label: 'Низкий риск', tone: 'success', description: 'Обычная рабочая возможность.' },
  MEDIUM: { label: 'Средний риск', tone: 'warning', description: 'Может изменить данные или поведение проекта.' },
  HIGH: { label: 'Высокий риск', tone: 'warning', description: 'Может затронуть доступ, интеграции или критичные данные.' },
  CRITICAL: { label: 'Критический риск', tone: 'danger', description: 'Может дать административный доступ или нарушить безопасность.' },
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

  useEffect(() => {
    if (!dirty) return undefined;
    const preventAccidentalClose = (event: BeforeUnloadEvent) => event.preventDefault();
    window.addEventListener('beforeunload', preventAccidentalClose);
    return () => window.removeEventListener('beforeunload', preventAccidentalClose);
  }, [dirty]);

  const pageHeader = (
    <AppPageHeader
      title="Права и роли"
      description="Системные роли и единый каталог возможностей платформы."
      actions={(
        <Button
          appearance="secondary"
          icon={<ArrowClockwise20Regular />}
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
          <AppPageState kind="loading" title="Загружаем роли и каталог прав…" />
        </div>
      </div>
    );
  }
  if (rolesQuery.isError || catalogQuery.isError || !role) {
    return (
      <div className={`${styles.page} ${styles.accessPage}`}>
        {pageHeader}
        <div className={styles.accessBody}>
          <AppPageState
            kind="error"
            title="Не удалось загрузить права и роли"
            description={(rolesQuery.error as Error)?.message || (catalogQuery.error as Error)?.message}
            actionLabel="Повторить"
            onAction={() => { void rolesQuery.refetch(); void catalogQuery.refetch(); }}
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
          <MessageBar intent="success">
            <MessageBarBody>{message}</MessageBarBody>
          </MessageBar>
        )}
        {error && (
          <MessageBar intent="error">
            <MessageBarBody>{error}</MessageBarBody>
            {error.includes('другом окне') && (
              <MessageBarActions>
                <Button appearance="transparent" onClick={() => rolesQuery.refetch()}>Перезагрузить</Button>
              </MessageBarActions>
            )}
          </MessageBar>
        )}

        <div className={styles.rolesLayout}>
        <aside className={styles.roleList} aria-label="Роли">
          <Select
            className={styles.mobileRoleSelect}
            aria-label="Выберите роль"
            value={role.code}
            onChange={(event) => requestRole(event.target.value)}
          >
            {roles.filter((candidate) => !candidate.archived).map((candidate) => (
              <option key={candidate.id} value={candidate.code}>{candidate.name} · {candidate.userCount} пользователей</option>
            ))}
          </Select>
          <div className={styles.desktopRoleTabs}>
            <TabList
              vertical
              selectedValue={role.code}
              onTabSelect={(_, data) => requestRole(String(data.value))}
              aria-label="Системные роли"
            >
              {roles.filter((candidate) => !candidate.archived).map((candidate) => (
                <Tab key={candidate.id} value={candidate.code} className={styles.roleTab}>
                  <span className={styles.roleTabContent}>
                    <span className={styles.roleTabTitle}>
                      <strong>{candidate.name}</strong>
                      <code>{candidate.code}</code>
                    </span>
                    <Text size={200}>{candidate.userCount} пользователей · {candidate.permissions.length} прав</Text>
                    <span className={styles.roleBadges}>
                      {candidate.system && <Badge appearance="tint">Системная</Badge>}
                      {candidate.defaultRole && <Badge appearance="tint" color="brand">По умолчанию</Badge>}
                    </span>
                  </span>
                </Tab>
              ))}
            </TabList>
          </div>
        </aside>

        <section className={styles.roleEditor} aria-labelledby="role-editor-title">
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
            <MessageBar intent="info" icon={<Shield20Regular />}>
              <MessageBarBody>
                <strong>Роль доступна только для просмотра.</strong>{' '}
                {role.code === 'ADMIN'
                  ? 'ADMIN получает полный набор пользовательских прав через серверное правило wildcard.'
                  : 'Этот набор нельзя редактировать.'}
              </MessageBarBody>
            </MessageBar>
          )}

          <AppFilterBar
            label="Фильтры каталога прав"
            className={styles.accessFilters}
            actions={(searchInput || category || risk) && (
              <Button appearance="subtle" onClick={resetFilters}>Сбросить фильтры</Button>
            )}
          >
            <Field label="Поиск права">
              <SearchBox
                value={searchInput}
                onChange={(_, data) => setSearchInput(data.value)}
                placeholder="Например, управление аудитом"
              />
            </Field>
            <Field label="Категория">
              <Select value={category} onChange={(event) => setCategory(event.target.value)}>
                <option value="">Все категории</option>
                {categories.map((item) => <option key={item} value={item}>{item}</option>)}
              </Select>
            </Field>
            <Field label="Уровень риска">
              <Select value={risk} onChange={(event) => setRisk(event.target.value as PermissionRisk | '')}>
                <option value="">Любой риск</option>
                {(Object.keys(riskPresentation) as PermissionRisk[]).map((level) => (
                  <option key={level} value={level}>{riskPresentation[level].label}</option>
                ))}
              </Select>
            </Field>
          </AppFilterBar>

          {filtered.length > 0 ? (
            <Accordion multiple collapsible defaultOpenItems={Object.keys(grouped)} className={styles.permissionGroups}>
              {Object.entries(grouped).map(([groupName, permissions]) => {
                const categoryItems = assignable.filter((permission) => permission.category === groupName && permission.grantPolicy !== 'BASELINE');
                const selectedCount = categoryItems.filter((permission) => selected.has(permission.code)).length;
                const categoryChecked: boolean | 'mixed' = selectedCount === categoryItems.length
                  ? true
                  : selectedCount > 0 ? 'mixed' : false;
                return (
                  <AccordionItem key={groupName} value={groupName} className={styles.permissionGroup}>
                    <AccordionHeader>
                      <span className={styles.permissionGroupHeader}>
                        <span>{groupName}</span>
                        <Text size={200}>{selectedCount} из {categoryItems.length}</Text>
                      </span>
                    </AccordionHeader>
                    <AccordionPanel>
                      {editable && categoryItems.length > 0 && (
                        <div className={styles.categoryAction}>
                          <Checkbox
                            checked={categoryChecked}
                            label={categoryChecked === true ? 'Снять все права категории' : 'Выбрать все права категории'}
                            onChange={(_, data) => toggleCategory(groupName, data.checked === true)}
                          />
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
                                onChange={(_, data) => toggle(permission, data.checked === true)}
                                label={(
                                  <span className={styles.permissionBody}>
                                    <span className={styles.permissionTitle}>
                                      <strong>{permission.name}</strong>
                                      <code>{permission.code}</code>
                                      <AppStatusBadge tone={riskInfo.tone} title={riskInfo.description}>
                                        {riskInfo.label}
                                      </AppStatusBadge>
                                      {baseline && <Badge appearance="tint" color="brand">Базовое</Badge>}
                                    </span>
                                    {permission.description && <Text size={200}>{permission.description}</Text>}
                                  </span>
                                )}
                              />
                              {disabledReason && <Text id={`${permission.code}-disabled-reason`} size={200}>{disabledReason}</Text>}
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
                    </AccordionPanel>
                  </AccordionItem>
                );
              })}
            </Accordion>
          ) : (
            <AppPageState
              kind="no-results"
              title="Права не найдены"
              description="Измените условия поиска или сбросьте фильтры."
              actionLabel="Сбросить фильтры"
              onAction={resetFilters}
            />
          )}

          <Accordion collapsible>
            <AccordionItem value="service-permissions">
              <AccordionHeader>Административные, служебные и внутренние права</AccordionHeader>
              <AccordionPanel>
                <ul className={styles.effectivePermissionList}>
                  {catalog.filter((permission) => !assignable.includes(permission)).map((permission) => (
                    <li key={permission.code}>
                      <code>{permission.code}</code>
                      <span>{permission.audience} · {permission.grantPolicy}</span>
                    </li>
                  ))}
                </ul>
              </AccordionPanel>
            </AccordionItem>
          </Accordion>

          {editable && dirty && (
            <div className={styles.saveBar} role="region" aria-label="Несохранённые изменения роли">
              <Field
                className={styles.reasonField}
                label="Причина изменения"
                required
                validationState={error === 'Укажите причину изменения роли.' ? 'error' : 'none'}
                validationMessage={error === 'Укажите причину изменения роли.' ? error : undefined}
              >
                <Input value={reason} onChange={(_, data) => { setReason(data.value); setError(''); }} maxLength={500} />
              </Field>
              <Badge appearance="tint" color="informative">Изменений: {diff.added.length + diff.removed.length}</Badge>
              <Button appearance="secondary" onClick={() => { setSelected(new Set(role.permissions)); setReason(''); setError(''); }}>Отменить</Button>
              <Button appearance="primary" icon={<Save20Regular />} onClick={openImpact}>Проверить и сохранить</Button>
            </div>
          )}
        </section>
        </div>
      </div>

      <AppDialog
        open={impactOpen}
        onOpenChange={(open) => { if (!saving) setImpactOpen(open); }}
        title="Влияние изменения роли"
        width={620}
        actions={(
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
          <MessageBar intent="warning" icon={<Warning20Regular />}>
            <MessageBarBody>
              <strong>Затронуто пользователей: {role.userCount}.</strong>{' '}
              Их REST-сессии станут устаревшими сразу, открытые SSE/WebSocket закроются не позднее срока authorization lease.
            </MessageBarBody>
          </MessageBar>
          <div className={styles.diffGrid}>
            <div><h3>Добавится ({diff.added.length})</h3>{diff.added.length ? <ul>{diff.added.map((code) => <li key={code}><code>{code}</code></li>)}</ul> : <p>Нет изменений</p>}</div>
            <div><h3>Удалится ({diff.removed.length})</h3>{diff.removed.length ? <ul>{diff.removed.map((code) => <li key={code}><code>{code}</code></li>)}</ul> : <p>Нет изменений</p>}</div>
          </div>
          {changedHighRisk && (
            <Checkbox
              checked={highRiskConfirmed}
              onChange={(_, data) => setHighRiskConfirmed(data.checked === true)}
              label="Я понимаю влияние изменения прав высокого или критического риска."
            />
          )}
        </div>
      </AppDialog>

      <AppDialog
        open={discardOpen}
        onOpenChange={setDiscardOpen}
        title="Отменить несохранённые изменения?"
        width={480}
        actions={(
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
      </AppDialog>
    </div>
  );
};
