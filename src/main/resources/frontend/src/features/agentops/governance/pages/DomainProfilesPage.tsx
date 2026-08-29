import React, { useEffect, useMemo, useState } from 'react';
import { promptAction } from '@/components/confirmation/confirmAction';
import {
  Button,
  Checkbox,
  Popover,
  PopoverSurface,
  PopoverTrigger,
} from '../components/GovernanceControls';
import toast from 'react-hot-toast';
import {
  AlertTriangle,
  CheckCircle2,
  GitCompare,
  Plus,
  RefreshCw,
  ShieldCheck,
  SlidersHorizontal,
  UserCheck,
} from 'lucide-react';
import {
  useCreateDomainProfile,
  useDomainProfilesWorkspace,
  useUpdateDomainProfileAgentTypes,
  useUpsertDomainProfileEnvironmentOverride,
} from '../hooks/useAgentOpsGovernanceQueries';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import {
  DomainProfileDto,
  DomainProfileGroupRowDto,
  DomainProfileMetricRowDto,
  DomainProfilesWorkspaceResponse,
} from '../types';
import { canonicalDomainCode, displayDomainName } from '../utils/metricDomains';
import styles from '../styles/AgentOpsGovernance.module.css';
import { Select } from '../components/GovernanceControls';

const formatNumber = (value?: number | null, digits = 2): string => {
  if (value === undefined || value === null || Number.isNaN(Number(value))) {
    return '—';
  }
  return Number(value).toFixed(digits).replace(/\.?0+$/, '');
};

const formatPercent = (value?: number | null): string => `${formatNumber(value, 1)}%`;

const STATUS_LABELS: Record<string, string> = {
  active: 'Активен',
  archived: 'В архиве',
  draft: 'Черновик',
  published: 'Опубликован',
};

const GATE_ACTION_LABELS: Record<string, string> = {
  block: 'Блокировать',
  escalate: 'Эскалировать',
  warning: 'Предупредить',
};

const COLUMN_SETTINGS_STORAGE_KEY = 'agentops.domainProfiles.visibleColumns';
const MATRIX_COLUMNS = [
  { id: 'weight', label: 'Вес' },
  { id: 'pass', label: 'Проход' },
  { id: 'fail', label: 'Провал' },
  { id: 'hardGate', label: 'Жесткий порог' },
  { id: 'scenarios', label: 'Сценарии' },
  { id: 'escalation', label: 'Эскалация' },
] as const;

type MatrixColumnId = (typeof MATRIX_COLUMNS)[number]['id'];
type VisibleColumns = Record<MatrixColumnId, boolean>;

const DEFAULT_VISIBLE_COLUMNS: VisibleColumns = MATRIX_COLUMNS.reduce((acc, column) => {
  acc[column.id] = true;
  return acc;
}, {} as VisibleColumns);

const initialVisibleColumns = (): VisibleColumns => {
  if (typeof window === 'undefined') {
    return DEFAULT_VISIBLE_COLUMNS;
  }
  try {
    const raw = window.localStorage.getItem(COLUMN_SETTINGS_STORAGE_KEY);
    const parsed = raw ? JSON.parse(raw) as Partial<Record<MatrixColumnId, boolean>> : {};
    return MATRIX_COLUMNS.reduce((acc, column) => {
      acc[column.id] = parsed[column.id] ?? true;
      return acc;
    }, {} as VisibleColumns);
  } catch {
    return DEFAULT_VISIBLE_COLUMNS;
  }
};

const originLabel = (origin?: string): string => {
  if (origin === 'inherited') {
    return 'Наследуется';
  }
  if (origin === 'overridden') {
    return 'Переопределено';
  }
  return 'Локально';
};

const environmentLabel = (environment?: string): string => {
  if (!environment) {
    return 'Не задана';
  }
  return environment.toLowerCase() === 'unknown' ? 'Не задана' : environment;
};

const isConcreteEnvironment = (environment?: string | null): environment is string =>
  Boolean(environment?.trim()) && environment!.trim().toLowerCase() !== 'unknown';

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

const isUuid = (value?: string | null): value is string => Boolean(value && UUID_PATTERN.test(value));

const statusLabel = (status?: string | null): string => {
  if (!status) {
    return '—';
  }
  return STATUS_LABELS[status.toLowerCase()] ?? status;
};

const groupLabel = (code?: string | null, fallback?: string | null): string => {
  return fallback || code || 'Группа';
};

const metricLabel = (code?: string | null, fallback?: string | null): string => {
  return fallback || code || 'Метрика';
};

const scenarioLabels = (scenarioTypes?: string[] | null): string => {
  const labels = scenarioTypes ?? [];
  return labels.length ? labels.join(', ') : '—';
};

const gateActionLabel = (action?: string | null): string => {
  if (!action) {
    return 'Да';
  }
  return GATE_ACTION_LABELS[action] ?? action;
};

const metricCatalogDomainsLabel = (row: DomainProfileMetricRowDto): string => {
  const domains = Array.from(
    new Map((row.catalogDomains ?? [])
      .map((domain) => [canonicalDomainCode(domain.code), domain]))
      .values()
  );
  if (!domains.length) {
    return 'В каталоге домены не заданы';
  }
  return `Домены каталога: ${domains
    .map((domain) => displayDomainName(domain.code, domain.name))
    .filter(Boolean)
    .join(', ')}`;
};

const pluralRu = (count: number, one: string, few: string, many: string): string => {
  const abs = Math.abs(count) % 100;
  const last = abs % 10;
  if (abs > 10 && abs < 20) {
    return many;
  }
  if (last > 1 && last < 5) {
    return few;
  }
  if (last === 1) {
    return one;
  }
  return many;
};

const statusClass = (profile: DomainProfileDto): string => {
  if (profile.conflictCount > 0) {
    return styles.domainProfileStatusDanger;
  }
  if (profile.status?.toLowerCase() === 'active') {
    return styles.domainProfileStatusOk;
  }
  return styles.domainProfileStatusNeutral;
};

const matrixRows = (workspace?: DomainProfilesWorkspaceResponse): Array<{ kind: 'group'; group: DomainProfileGroupRowDto } | { kind: 'metric'; metric: DomainProfileMetricRowDto; group: DomainProfileGroupRowDto }> =>
  (workspace?.matrix.groups ?? []).flatMap((group) => [
    { kind: 'group' as const, group },
    ...group.metrics.map((metric) => ({ kind: 'metric' as const, metric, group })),
  ]);

const initialQueryValue = (key: string, fallback = ''): string => {
  if (typeof window === 'undefined') {
    return fallback;
  }
  return new URLSearchParams(window.location.search).get(key) ?? fallback;
};

export const DomainProfilesPage: React.FC = () => {
  const [domainCode, setDomainCode] = useState(() => canonicalDomainCode(initialQueryValue('domain')));
  const [profileId, setProfileId] = useState(() => initialQueryValue('profile'));
  const [environment, setEnvironment] = useState(() => initialQueryValue('environment'));
  const [compareOpen, setCompareOpen] = useState(false);
  const [columnSettingsOpen, setColumnSettingsOpen] = useState(false);
  const [visibleColumns, setVisibleColumns] = useState<VisibleColumns>(() => initialVisibleColumns());

  const workspaceQuery = useDomainProfilesWorkspace({
    domainCode: domainCode || undefined,
    profileId: isUuid(profileId) ? profileId : undefined,
    environment,
  });
  const createProfileMutation = useCreateDomainProfile();
  const updateAgentTypesMutation = useUpdateDomainProfileAgentTypes();
  const upsertOverrideMutation = useUpsertDomainProfileEnvironmentOverride();

  const workspace = workspaceQuery.data;
  const selectedProfile = workspace?.inspector.profile ?? workspace?.profiles.find((profile) => profile.id === workspace.selectedProfileId) ?? null;
  const domainNameByCode = useMemo(() => new Map((workspace?.domains ?? [])
    .map((domain) => [canonicalDomainCode(domain.code), domain.name])), [workspace?.domains]);
  const domainDisplayName = (code?: string | null): string =>
    displayDomainName(code, domainNameByCode.get(canonicalDomainCode(code)));
  const rows = useMemo(() => matrixRows(workspace), [workspace]);
  const visibleColumnCount = MATRIX_COLUMNS.filter((column) => visibleColumns[column.id]).length;
  const matrixColumnSpan = visibleColumnCount + 2;

  useEffect(() => {
    if (profileId && !isUuid(profileId)) {
      setProfileId('');
    }
  }, [profileId]);

  useEffect(() => {
    if (!workspace) {
      return;
    }
    if (!domainCode && workspace.selectedDomainCode) {
      setDomainCode(canonicalDomainCode(workspace.selectedDomainCode));
    }
    if (!profileId && isUuid(workspace.selectedProfileId)) {
      setProfileId(workspace.selectedProfileId);
    }
    if (environment.toLowerCase() === 'unknown') {
      setEnvironment('');
      return;
    }
    if (workspace.selectedEnvironment && workspace.selectedEnvironment !== environment) {
      setEnvironment(workspace.selectedEnvironment);
    }
  }, [domainCode, environment, profileId, workspace]);

  useEffect(() => {
    if (typeof window === 'undefined') {
      return;
    }
    const params = new URLSearchParams();
    if (domainCode) {
      params.set('domain', domainCode);
    }
    if (profileId) {
      params.set('profile', profileId);
    }
    if (environment) {
      params.set('environment', environment);
    }
    const query = params.toString();
    const nextUrl = `${window.location.pathname}${query ? `?${query}` : ''}`;
    window.history.replaceState(null, '', nextUrl);
  }, [domainCode, environment, profileId]);

  useEffect(() => {
    if (typeof window === 'undefined') {
      return;
    }
    window.localStorage.setItem(COLUMN_SETTINGS_STORAGE_KEY, JSON.stringify(visibleColumns));
  }, [visibleColumns]);

  const createProfile = async () => {
    const name = await promptAction({
      title: 'Название профиля',
      defaultValue: selectedProfile
        ? `${selectedProfile.name} — копия`
        : 'Новый профиль домена',
      confirmLabel: 'Создать',
    });
    if (!name?.trim()) {
      return;
    }
    createProfileMutation.mutate(
      {
        name: name.trim(),
        domainCode: canonicalDomainCode(workspace?.selectedDomainCode ?? domainCode) || 'universal',
        inheritsFromModelId: selectedProfile?.id ?? null,
        supportedAgentTypes: selectedProfile?.supportedAgentTypes ?? [],
      },
      {
        onSuccess: (nextWorkspace) => {
          setDomainCode(canonicalDomainCode(nextWorkspace.selectedDomainCode ?? domainCode));
          setProfileId(nextWorkspace.selectedProfileId ?? '');
          toast.success('Профиль создан');
        },
        onError: (error) => toast.error(error instanceof Error ? error.message : 'Не удалось создать профиль'),
      }
    );
  };

  const toggleAgentType = (agentType: string) => {
    if (!selectedProfile) {
      return;
    }
    const current = new Set(selectedProfile.supportedAgentTypes ?? []);
    if (current.has(agentType)) {
      current.delete(agentType);
    } else {
      current.add(agentType);
    }
    updateAgentTypesMutation.mutate(
      {
        modelId: selectedProfile.id,
        payload: { agentTypes: Array.from(current) },
      },
      {
        onSuccess: (nextWorkspace) => {
          setProfileId(nextWorkspace.selectedProfileId ?? selectedProfile.id);
          toast.success('Типы агентов обновлены');
        },
        onError: (error) => toast.error(error instanceof Error ? error.message : 'Не удалось обновить типы агентов'),
      }
    );
  };

  const quickOverride = async (row: DomainProfileMetricRowDto) => {
    const modelVersionId = workspace?.matrix.modelVersionId;
    if (!modelVersionId) {
      return;
    }
    if (!environment || environment.toLowerCase() === 'unknown') {
      toast.error('Сначала выберите сохраненную среду');
      return;
    }
    const nextWarn = await promptAction({
      title: 'Порог предупреждения',
      message: `Новое значение для среды «${environment}».`,
      inputLabel: 'Порог',
      defaultValue: String(
        row.environmentOverride?.warnThreshold
          ?? row.rule.warnThreshold
          ?? '',
      ),
      confirmLabel: 'Сохранить',
    });
    if (nextWarn === null) {
      return;
    }
    const warnThreshold = Number(nextWarn);
    if (!Number.isFinite(warnThreshold)) {
      toast.error('Порог должен быть числом');
      return;
    }
    upsertOverrideMutation.mutate(
      {
        modelVersionId,
        payload: {
          ruleId: row.rule.id,
          ruleKind: 'metric',
          environment,
          warnThreshold,
          failThreshold: row.environmentOverride?.failThreshold ?? row.rule.failThreshold,
        },
      },
      {
        onSuccess: () => toast.success('Переопределение среды сохранено'),
        onError: (error) => toast.error(error instanceof Error ? error.message : 'Не удалось сохранить переопределение'),
      }
    );
  };

  const toggleColumn = (columnId: MatrixColumnId) => {
    setVisibleColumns((current) => {
      const next = { ...current, [columnId]: !current[columnId] };
      return next;
    });
  };

  const resetColumns = () => {
    setVisibleColumns(DEFAULT_VISIBLE_COLUMNS);
  };

  const isBusy = workspaceQuery.isLoading || createProfileMutation.isPending || updateAgentTypesMutation.isPending || upsertOverrideMutation.isPending;

  return (
    <AgentOpsGovernanceTemplate
      title="Домены и профили"
      subtitle="Матрица профилей оценки, наследования, конфликтов и поддерживаемых типов агентов."
      toolbar={(
        <div className={styles.domainProfilesToolbar}>
          <Select
            value={environment}
            onChange={(event) => setEnvironment(event.target.value)}
            aria-label="Среда"
          >
            <option value="">{environmentLabel()}</option>
            {(workspace?.environments ?? []).filter(isConcreteEnvironment).map((item) => (
              <option key={item} value={item}>{environmentLabel(item)}</option>
            ))}
          </Select>
          <Button className={styles.secondaryButton} type="button" onClick={() => setCompareOpen((value) => !value)}>
            <GitCompare size={16} />
            Сравнить
          </Button>
          <Button className={styles.secondaryButton} type="button" onClick={() => workspaceQuery.refetch()} disabled={workspaceQuery.isFetching}>
            <RefreshCw size={16} />
            Обновить
          </Button>
          <Button className={styles.primaryButton} type="button" onClick={createProfile} disabled={isBusy}>
            <Plus size={16} />
            Создать профиль
          </Button>
        </div>
      )}
    >
      {workspaceQuery.error instanceof Error ? (
        <div className={styles.domainProfilesEmpty}>Ошибка загрузки: {workspaceQuery.error.message}</div>
      ) : null}

      <div className={styles.domainProfilesShell}>
        <aside className={styles.domainProfilesRail}>
          <div className={styles.domainProfilesRailHeader}>
            <strong>Домены</strong>
            <span>{workspace?.domains.length ?? 0}</span>
          </div>
          <div className={styles.domainProfilesSearch}>
            <SlidersHorizontal size={15} />
            <span>Оценка агентов</span>
          </div>
          <div className={styles.domainProfilesDomainList}>
            {(workspace?.domains ?? []).map((domain) => {
              const code = canonicalDomainCode(domain.code);
              return (
              <Button
                key={domain.code}
                type="button"
                className={`${styles.domainProfilesDomainButton} ${domainCode === code || canonicalDomainCode(workspace?.selectedDomainCode) === code ? styles.domainProfilesDomainButtonActive : ''}`}
                onClick={() => {
                  setDomainCode(code);
                  setProfileId('');
                }}
              >
                <span>{displayDomainName(code, domain.name)}</span>
                <span className={domain.conflictCount ? styles.domainProfilesCounterDanger : styles.domainProfilesCounter}>
                  {domain.profileCount}
                </span>
              </Button>
            );
            })}
          </div>
        </aside>

        <div className={styles.domainProfilesMain}>
          <section className={styles.domainProfilesCards}>
            {(workspace?.profiles ?? []).map((profile) => (
              <Button
                key={profile.id}
                type="button"
                className={`${styles.domainProfileCard} ${profile.id === selectedProfile?.id ? styles.domainProfileCardActive : ''}`}
                onClick={() => setProfileId(profile.id)}
              >
                <span className={styles.domainProfileCardTitle}>{profile.name}</span>
                <span className={styles.domainProfileCardMeta}>
                  {profile.inheritsFromName ? `Наследуется от ${profile.inheritsFromName}` : 'Базовый профиль'}
                </span>
                <span className={styles.domainProfileCardFooter}>
                  <span className={`${styles.domainProfileStatus} ${statusClass(profile)}`}>
                    {profile.conflictCount > 0
                      ? `${profile.conflictCount} ${pluralRu(profile.conflictCount, 'конфликт', 'конфликта', 'конфликтов')}`
                      : statusLabel(profile.status)}
                  </span>
                  <span>
                    {profile.overrideCount} {pluralRu(profile.overrideCount, 'переопределение', 'переопределения', 'переопределений')}
                  </span>
                </span>
              </Button>
            ))}
          </section>

          {compareOpen ? (
            <section className={styles.domainProfilesCompare}>
              {(workspace?.profiles ?? []).map((profile) => (
                <div key={profile.id} className={styles.domainProfilesCompareItem}>
                  <strong>{profile.name}</strong>
                  <span>
                    {profile.overrideCount} {pluralRu(profile.overrideCount, 'переопределение', 'переопределения', 'переопределений')}
                  </span>
                  <span>
                    {profile.conflictCount} {pluralRu(profile.conflictCount, 'конфликт', 'конфликта', 'конфликтов')}
                  </span>
                  <span>
                    {profile.supportedAgentTypes.length} {pluralRu(profile.supportedAgentTypes.length, 'тип агента', 'типа агента', 'типов агентов')}
                  </span>
                </div>
              ))}
            </section>
          ) : null}

          <section className={styles.domainProfilesMatrix}>
            <div className={styles.domainProfilesMatrixHeader}>
              <div>
                <h2>{selectedProfile?.name ?? 'Профиль не выбран'}</h2>
                <p>
                  Версия {workspace?.matrix.version ?? '—'} · {workspace?.matrix.totals.metricCount ?? 0} метрик · {workspace?.matrix.totals.overriddenCount ?? 0} изменений
                </p>
              </div>
              <div className={styles.domainProfilesLegend}>
                <span><CheckCircle2 size={14} /> Наследуется</span>
                <span><ShieldCheck size={14} /> Переопределено</span>
                <span><AlertTriangle size={14} /> Конфликт</span>
              </div>
              <div className={styles.domainProfilesColumnSettings}>
                <Popover
                  open={columnSettingsOpen}
                  onOpenChange={(_, data) => setColumnSettingsOpen(data.open)}
                  positioning="below-end"
                >
                  <PopoverTrigger disableButtonEnhancement>
                    <Button
                      appearance="secondary"
                      icon={<SlidersHorizontal size={15} />}
                      aria-expanded={columnSettingsOpen}
                    >
                      Настроить столбцы
                    </Button>
                  </PopoverTrigger>
                  <PopoverSurface
                    id="domain-profile-column-settings"
                    className={styles.domainProfilesColumnPopover}
                    aria-label="Настройки столбцов матрицы"
                  >
                    <strong>Столбцы матрицы</strong>
                    {MATRIX_COLUMNS.map((column) => (
                      <Checkbox
                          key={column.id}
                          className={styles.domainProfilesColumnOption}
                          checked={visibleColumns[column.id]}
                          onChange={() => toggleColumn(column.id)}
                          label={column.label}
                      />
                    ))}
                    <Button appearance="subtle" onClick={resetColumns}>
                      Сбросить столбцы
                    </Button>
                  </PopoverSurface>
                </Popover>
              </div>
            </div>

            <div className={styles.domainProfilesTableWrap}>
              <table className={styles.domainProfilesTable}>
                <thead>
                  <tr>
                    <th>Группа / метрика</th>
                    {visibleColumns.weight ? <th>Вес</th> : null}
                    {visibleColumns.pass ? <th>Проход</th> : null}
                    {visibleColumns.fail ? <th>Провал</th> : null}
                    {visibleColumns.hardGate ? <th>Жесткий порог</th> : null}
                    {visibleColumns.scenarios ? <th>Сценарии</th> : null}
                    {visibleColumns.escalation ? <th>Эскалация</th> : null}
                    <th />
                  </tr>
                </thead>
                <tbody>
                  {rows.map((row, index) => row.kind === 'group' ? (
                    <tr key={`group-${row.group.rule.groupId}-${index}`} className={styles.domainProfilesGroupRow}>
                      <td>
                        <span className={styles.domainProfilesRowTitle}>{groupLabel(row.group.rule.groupCode, row.group.rule.groupName)}</span>
                        <span className={styles.domainProfilesOrigin}>{originLabel(row.group.origin)}</span>
                      </td>
                      {visibleColumns.weight ? <td>{formatPercent(row.group.rule.weightPercent)}</td> : null}
                      {visibleColumns.pass ? <td>{formatNumber(row.group.rule.targetValue)}</td> : null}
                      {visibleColumns.fail ? <td>{formatNumber(row.group.rule.failThreshold)}</td> : null}
                      {visibleColumns.hardGate ? <td>{row.group.rule.hardGate ? 'Да' : 'Нет'}</td> : null}
                      {visibleColumns.scenarios ? <td>{scenarioLabels(row.group.rule.scenarioTypes)}</td> : null}
                      {visibleColumns.escalation ? <td>{row.group.environmentOverride?.escalationTarget ?? '—'}</td> : null}
                      <td />
                    </tr>
                  ) : (
                    <tr key={`metric-${row.metric.rule.id}`} className={row.metric.conflict ? styles.domainProfilesConflictRow : undefined}>
                      <td>
                        <span className={styles.domainProfilesMetricName}>{metricLabel(row.metric.rule.metricCode, row.metric.rule.metricName)}</span>
                        <span className={styles.domainProfilesOrigin}>{originLabel(row.metric.origin)}{row.metric.environmentOverride ? ` · ${environmentLabel(environment)}` : ''}</span>
                        <span className={styles.domainProfilesMetricDomains}>{metricCatalogDomainsLabel(row.metric)}</span>
                        {row.metric.domainMismatch ? (
                          <span className={styles.domainProfilesDomainMismatch}>
                            Не отмечена для домена {domainDisplayName(workspace?.selectedDomainCode ?? domainCode)}
                          </span>
                        ) : null}
                      </td>
                      {visibleColumns.weight ? <td>{formatPercent(row.metric.environmentOverride?.weightPercent ?? row.metric.rule.weightPercent)}</td> : null}
                      {visibleColumns.pass ? <td>{formatNumber(row.metric.rule.targetValue)}</td> : null}
                      {visibleColumns.fail ? <td>{formatNumber(row.metric.environmentOverride?.failThreshold ?? row.metric.rule.failThreshold)}</td> : null}
                      {visibleColumns.hardGate ? <td>{row.metric.environmentOverride?.hardGate ?? row.metric.rule.hardGate ? gateActionLabel(row.metric.rule.hardGateAction) : 'Нет'}</td> : null}
                      {visibleColumns.scenarios ? <td>{scenarioLabels(row.metric.rule.scenarioTypes)}</td> : null}
                      {visibleColumns.escalation ? <td>{row.metric.environmentOverride?.escalationTarget ?? row.metric.escalationTarget ?? '—'}</td> : null}
                      <td>
                        <Button className={styles.iconButton} type="button" title="Переопределить для среды" onClick={() => quickOverride(row.metric)}>
                          <SlidersHorizontal size={15} />
                        </Button>
                      </td>
                    </tr>
                  ))}
                  {!rows.length ? (
                    <tr>
                      <td colSpan={matrixColumnSpan} className={styles.domainProfilesEmpty}>Нет правил для выбранного профиля</td>
                    </tr>
                  ) : null}
                </tbody>
              </table>
            </div>
          </section>
        </div>

        <aside className={styles.domainProfilesInspector}>
          <section className={styles.domainProfilesInspectorSection}>
            <h3>{selectedProfile?.name ?? 'Инспектор'}</h3>
            <dl className={styles.domainProfilesMetaList}>
              <div><dt>Домен</dt><dd>{selectedProfile?.domainCode ? domainDisplayName(selectedProfile.domainCode) : '—'}</dd></div>
              <div><dt>Профиль</dt><dd>{selectedProfile?.profileCode ?? '—'}</dd></div>
              <div><dt>Наследуется</dt><dd>{selectedProfile?.inheritsFromName ?? '—'}</dd></div>
              <div><dt>Последнее изменение</dt><dd>{selectedProfile?.updatedAt ? new Date(selectedProfile.updatedAt).toLocaleString() : '—'}</dd></div>
            </dl>
          </section>

          <section className={styles.domainProfilesInspectorSection}>
            <h3>Поддерживаемые типы агентов</h3>
            <div className={styles.domainProfilesAgentList}>
              {(workspace?.inspector.supportedAgentTypes ?? []).slice(0, 12).map((agent) => (
                <Button
                  key={agent.name}
                  type="button"
                  className={`${styles.domainProfilesAgentButton} ${agent.supported ? styles.domainProfilesAgentButtonActive : ''}`}
                  onClick={() => toggleAgentType(agent.name)}
                >
                  <span><UserCheck size={14} /> {agent.name}</span>
                  <span>{agent.supported ? 'Да' : 'Нет'}</span>
                </Button>
              ))}
            </div>
          </section>

          <section className={styles.domainProfilesInspectorSection}>
            <h3>Конфликты</h3>
            {(workspace?.matrix.conflicts ?? []).length ? (
              <div className={styles.domainProfilesConflictList}>
                {workspace?.matrix.conflicts.map((conflict) => (
                  <div key={`${conflict.code}-${conflict.ruleId ?? 'profile'}`} className={styles.domainProfilesConflictItem}>
                    <strong>{conflict.code}</strong>
                    <span>{conflict.message}</span>
                  </div>
                ))}
              </div>
            ) : (
              <div className={styles.domainProfilesOkLine}><CheckCircle2 size={15} /> Конфликтов нет</div>
            )}
          </section>

          <section className={styles.domainProfilesInspectorSection}>
            <h3>Предпросмотр правил</h3>
            <pre className={styles.domainProfilesPreview}>{JSON.stringify(workspace?.preview ?? {}, null, 2)}</pre>
          </section>
        </aside>
      </div>
    </AgentOpsGovernanceTemplate>
  );
};
