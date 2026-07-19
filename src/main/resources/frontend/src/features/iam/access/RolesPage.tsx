import { useEffect, useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { CheckSquare, RefreshCw, Save, ShieldAlert, ShieldCheck, Square } from 'lucide-react';
import { Modal } from '../../../components/Modal';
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

  useEffect(() => {
    if (!role) return;
    setSelected(new Set(role.permissions));
    setReason('');
    setError('');
    setImpactOpen(false);
  }, [role?.id, role?.version]);

  if (rolesQuery.isLoading || catalogQuery.isLoading) return <div className={styles.loadingState}>Загружаем роли и каталог прав…</div>;
  if (rolesQuery.isError || catalogQuery.isError || !role) {
    return <div className={styles.errorPanel} role="alert"><strong>Не удалось загрузить права и роли</strong><span>{(rolesQuery.error as Error)?.message || (catalogQuery.error as Error)?.message}</span></div>;
  }

  const catalog = catalogQuery.data ?? [];
  const assignable = assignableHumanPermissions(catalog, false);
  const allowedCodes = new Set(assignable.map((permission) => permission.code));
  const categories = [...new Set(assignable.map((permission) => permission.category))].sort();
  const filtered = assignable.filter((permission) =>
    (!searchInput.trim() || `${permission.name} ${permission.code} ${permission.description ?? ''}`.toLowerCase().includes(searchInput.trim().toLowerCase()))
    && (!category || permission.category === category)
    && (!risk || permission.riskLevel === risk));
  const grouped = filtered.reduce<Record<string, IamPermissionItem[]>>((groups, permission) => {
    (groups[permission.category] ??= []).push(permission);
    return groups;
  }, {});
  const editable = canManage && role.editable && role.code !== 'ADMIN';
  const dirty = !sameSet(selected, role.permissions);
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
    <div className={styles.page}>
      <header className={styles.pageHeader}>
        <div><p className={styles.eyebrow}>Управление доступом</p><h1>Права и роли</h1><p>Системные роли и единый каталог возможностей платформы.</p></div>
        <button type="button" className={styles.iconButton} onClick={() => { void rolesQuery.refetch(); void catalogQuery.refetch(); }} aria-label="Обновить"><RefreshCw size={17} /></button>
      </header>
      <div className={styles.liveRegion} aria-live="polite">{message}</div>
      {error && <div className={styles.inlineError} role="alert"><span>{error}</span>{error.includes('другом окне') && <button type="button" onClick={() => rolesQuery.refetch()}>Перезагрузить</button>}</div>}

      <div className={styles.rolesLayout}>
        <aside className={styles.roleList} aria-label="Роли">
          {roles.filter((candidate) => !candidate.archived).map((candidate) => (
            <button
              type="button"
              key={candidate.id}
              className={candidate.id === role.id ? styles.activeRole : ''}
              onClick={() => navigate(`/access?role=${candidate.code}`)}
            >
              <span><strong>{candidate.name}</strong><code>{candidate.code}</code></span>
              <small>{candidate.userCount} пользователей · {candidate.permissions.length} прав</small>
              <span className={styles.roleBadges}>{candidate.system && <em>Системная</em>}{candidate.defaultRole && <em>По умолчанию</em>}</span>
            </button>
          ))}
        </aside>

        <section className={styles.roleEditor} aria-labelledby="role-editor-title">
          <header className={styles.panelHeading}>
            <div><h2 id="role-editor-title">{role.name} <code>{role.code}</code></h2><p>{role.description}</p></div>
            <div className={styles.summaryCount}><strong>{selected.size}</strong><span>из {assignable.length}</span></div>
          </header>
          {!editable && (
            <div className={styles.infoBox}><ShieldCheck size={20} /><div><strong>Роль доступна только для просмотра</strong><p>{role.code === 'ADMIN' ? 'ADMIN получает полный набор human permissions через server-side wildcard.' : 'Этот набор нельзя редактировать.'}</p></div></div>
          )}

          <div className={styles.matrixToolbar}>
            <input value={searchInput} onChange={(event) => setSearchInput(event.target.value)} placeholder="Найти право" aria-label="Поиск права" />
            <select value={category} onChange={(event) => setCategory(event.target.value)} aria-label="Категория"><option value="">Все категории</option>{categories.map((item) => <option key={item} value={item}>{item}</option>)}</select>
            <select value={risk} onChange={(event) => setRisk(event.target.value as PermissionRisk | '')} aria-label="Риск"><option value="">Любой риск</option><option value="LOW">LOW</option><option value="MEDIUM">MEDIUM</option><option value="HIGH">HIGH</option><option value="CRITICAL">CRITICAL</option></select>
          </div>

          <div className={styles.permissionGroups}>
            {Object.entries(grouped).map(([groupName, permissions]) => {
              const categorySelected = permissions.filter((permission) => permission.grantPolicy !== 'BASELINE').every((permission) => selected.has(permission.code));
              return (
                <fieldset key={groupName} className={styles.permissionGroup}>
                  <legend>
                    <span>{groupName}</span>
                    {editable && <button type="button" className={styles.textButton} onClick={() => toggleCategory(groupName, !categorySelected)}>{categorySelected ? <CheckSquare size={15} /> : <Square size={15} />}{categorySelected ? 'Снять категорию' : 'Выбрать категорию'}</button>}
                  </legend>
                  {permissions.map((permission) => {
                    const baseline = permission.grantPolicy === 'BASELINE';
                    return (
                      <label key={permission.code} className={styles.permissionRow}>
                        <input type="checkbox" checked={selected.has(permission.code) || role.code === 'ADMIN'} disabled={!editable || baseline} onChange={(event) => toggle(permission, event.target.checked)} />
                        <span className={styles.permissionBody}>
                          <span className={styles.permissionTitle}><strong>{permission.name}</strong><code>{permission.code}</code><span className={`${styles.riskBadge} ${styles[`risk${permission.riskLevel}`]}`}>{permission.riskLevel}</span>{baseline && <span className={styles.lockedBadge}>Базовое</span>}</span>
                          <small>{permission.description}</small>
                          {permission.dependencies.length > 0 && <small>Зависимости: {permission.dependencies.join(', ')}</small>}
                        </span>
                      </label>
                    );
                  })}
                </fieldset>
              );
            })}
            {filtered.length === 0 && <div className={styles.emptyState}><h3>Права не найдены</h3><p>Измените поиск или фильтры.</p></div>}
          </div>

          <details className={styles.effectiveDetails}>
            <summary>Read-only каталог административных, service и internal прав</summary>
            <ul>{catalog.filter((permission) => !assignable.includes(permission)).map((permission) => <li key={permission.code}><code>{permission.code}</code><span>{permission.audience} · {permission.grantPolicy}</span></li>)}</ul>
          </details>

          {editable && dirty && (
            <div className={styles.saveBar}>
              <label className={styles.reasonField}>Причина изменения<input value={reason} onChange={(event) => setReason(event.target.value)} maxLength={500} required /></label>
              <button type="button" className={styles.secondaryButton} onClick={() => { setSelected(new Set(role.permissions)); setReason(''); }}>Отменить</button>
              <button type="button" className={styles.primaryButton} disabled={!reason.trim()} onClick={() => { setHighRiskConfirmed(false); setImpactOpen(true); }}><Save size={16} /> Сохранить</button>
            </div>
          )}
        </section>
      </div>

      <Modal isOpen={impactOpen} onClose={() => setImpactOpen(false)} title="Влияние изменения роли" maxWidth="620px">
        <div className={styles.modalForm}>
          <div className={styles.warningBox}><ShieldAlert size={20} /><div><strong>Затронуто пользователей: {role.userCount}</strong><p>Их REST-сессии станут stale сразу, открытые SSE/WebSocket закроются не позднее authorization lease.</p></div></div>
          <div className={styles.diffGrid}>
            <div><h3>Добавится ({diff.added.length})</h3>{diff.added.length ? <ul>{diff.added.map((code) => <li key={code}><code>{code}</code></li>)}</ul> : <p>Нет изменений</p>}</div>
            <div><h3>Удалится ({diff.removed.length})</h3>{diff.removed.length ? <ul>{diff.removed.map((code) => <li key={code}><code>{code}</code></li>)}</ul> : <p>Нет изменений</p>}</div>
          </div>
          {changedHighRisk && <label className={styles.confirmCheck}><input type="checkbox" checked={highRiskConfirmed} onChange={(event) => setHighRiskConfirmed(event.target.checked)} />Я понимаю влияние изменения прав высокого риска.</label>}
          <div className={styles.modalActions}><button type="button" className={styles.secondaryButton} onClick={() => setImpactOpen(false)}>Отмена</button><button type="button" className={styles.primaryButton} disabled={saving || (changedHighRisk && !highRiskConfirmed)} onClick={() => void save()}>{saving ? 'Сохраняем…' : 'Применить и отозвать сессии'}</button></div>
        </div>
      </Modal>
    </div>
  );
};
