import { cspClassName } from '../../../../security/cspDynamicStyles';
import React, { useEffect, useMemo, useState } from 'react';
import {
  Activity,
  AlertTriangle,
  BadgeCheck,
  Check,
  CheckCircle,
  Circle,
  CircleDollarSign,
  GitCompare,
  Globe2,
  Network,
  RefreshCw,
  ShieldCheck,
  SlidersHorizontal,
  X,
} from 'lucide-react';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import { useEvaluationModels, useEvaluationProfileComparison } from '../hooks/useAgentOpsGovernanceQueries';
import {
  EvaluationModelSummaryResponse,
  EvaluationProfileComparisonCellDto,
  EvaluationProfileComparisonHardGateDto,
  EvaluationProfileComparisonMetricDeltaDto,
  EvaluationProfileComparisonProfileCardDto,
  EvaluationProfileComparisonProfileScoreDto,
} from '../types';
import styles from '../styles/AgentOpsGovernance.module.css';
import { Button, Checkbox, Input, Label, Select } from '../components/GovernanceControls';

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
type ProfileLike = {
  profileCode?: string | null;
  name?: string | null;
  description?: string | null;
  domainCode?: string | null;
};

type MetricDeltaRow = {
  metricCode: string;
  metricName: string;
  values: Map<string, EvaluationProfileComparisonMetricDeltaDto>;
};

type HardGateRow = {
  profile: EvaluationProfileComparisonProfileCardDto;
  gate: EvaluationProfileComparisonHardGateDto;
};

const normalizeTextKey = (value?: string | null): string => (value ?? '').trim().toLowerCase().replace(/[-\s]+/g, '_');

const TEXT_REPLACEMENTS: Array<[string, string]> = [
  ['Security Analyst Agent', 'Агент-аналитик безопасности'],
  ['Security Agent', 'Агент безопасности'],
  ['security-agent', 'Агент безопасности'],
  ['policy-agent', 'Агент политик'],
  ['policy smoke', 'Проверка политик'],
  ['Support Quality', 'Качество поддержки'],
  ['Customer Support', 'Поддержка клиентов'],
  ['customer-support', 'Поддержка клиентов'],
  ['Evaluation model for customer support scenarios', 'Модель оценки сценариев клиентской поддержки'],
  ['Evaluation model for customer support', 'Модель оценки клиентской поддержки'],
  ['Product model for customer support', 'Продуктовая модель оценки поддержки клиентов'],
  ['Policy Compliance', 'Соблюдение политик'],
  ['Task Success', 'Успешность задач'],
  ['Orchestration Pack', 'Пакет оркестрации'],
  ['Security Pack', 'Пакет безопасности'],
  ['Orchestrator', 'Оркестратор'],
  ['Universal', 'Универсальный'],
  ['Baseline', 'База'],
  ['Published', 'Опубликован'],
  ['Active', 'Активен'],
  ['Prod', 'Прод'],
  ['Safety', 'Безопасность'],
  ['Accuracy', 'Точность'],
  ['Compliance', 'Комплаенс'],
  ['Reliability', 'Надежность'],
  ['Latency', 'Задержка'],
  ['Cost', 'Стоимость'],
  ['Strict security profile', 'Строгий профиль безопасности'],
  ['Workflow profile', 'Профиль оркестрации'],
  ['Strict evaluation profile for security, compliance and policy-sensitive agents.', 'Строгий профиль для агентов безопасности, комплаенса и чувствительных к политикам сценариев.'],
  ['Evaluation profile optimized for multi-step orchestration, reliability and task success.', 'Профиль для многошаговой оркестрации, надежности и успешного завершения задач.'],
  ['Hard gate', 'Блокирующее правило'],
  ['Hard Gates', 'Блокирующие правила'],
  ['hard gates', 'блокирующих правил'],
  ['hard gate', 'блокирующее правило'],
  ['blocking gate', 'блокирующее правило'],
  ['manual_review', 'ручная проверка'],
  ['APPROVED', 'Одобрено'],
  ['PASS', 'Пройдено'],
  ['WARN', 'Предупреждение'],
  ['REVIEW', 'На проверку'],
  ['FAIL', 'Провалено'],
  ['NO_DATA', 'Нет данных'],
  ['block', 'блокировать'],
  ['pass', 'пройдено'],
  [' pp', ' п.п.'],
  ['safety', 'безопасности'],
  ['baseline', 'базы'],
  ['workflow', 'оркестрация'],
];

const translateText = (value?: string | null): string => {
  if (!value) {
    return '';
  }
  return TEXT_REPLACEMENTS.reduce((result, [source, replacement]) => result.replaceAll(source, replacement), value);
};

const profileDisplayName = (profile: ProfileLike): string => {
  const profileCode = normalizeTextKey(profile.profileCode);
  const name = normalizeTextKey(profile.name);
  if (profileCode === 'universal_default' || name === 'universal') {
    return 'Универсальный';
  }
  if (profileCode === 'security_agent' || name === 'security_agent') {
    return 'Агент безопасности';
  }
  if (profileCode === 'orchestrator' || name === 'orchestrator') {
    return 'Оркестратор';
  }
  return translateText(profile.name || profile.profileCode || profile.domainCode || 'Профиль оценивания');
};

const profileDisplayDescription = (profile: ProfileLike): string => {
  const profileCode = normalizeTextKey(profile.profileCode);
  if (profileCode === 'universal_default') {
    return 'Общий профиль для большинства агентов.';
  }
  if (profileCode === 'security_agent') {
    return 'Строгий профиль для агентов безопасности, комплаенса и чувствительных к политикам сценариев.';
  }
  if (profileCode === 'orchestrator') {
    return 'Профиль для многошаговой оркестрации, надежности и успешного завершения задач.';
  }
  return translateText(profile.description || profile.profileCode || profile.domainCode || 'Профиль оценивания');
};

const domainDisplayName = (profile: ProfileLike): string => {
  const value = normalizeTextKey(profile.domainCode || profile.profileCode);
  if (value === 'universal' || value === 'universal_default') {
    return 'Универсальный';
  }
  if (value === 'security' || value === 'security_agent') {
    return 'Безопасность';
  }
  if (value === 'workflow' || value === 'orchestrator') {
    return 'Оркестрация';
  }
  return translateText(profile.domainCode || profile.profileCode || 'Профиль');
};

const badgeLabel = (label?: string | null): string => {
  const value = label ?? '';
  const overrides = value.match(/^Overrides\s+(\d+)$/i);
  if (overrides) {
    return `Переопределений: ${overrides[1]}`;
  }
  return translateText(value);
};

const formatNumber = (value?: number | null, digits = 1): string => {
  if (value === undefined || value === null || Number.isNaN(Number(value))) {
    return '—';
  }
  return Number(value).toFixed(digits).replace(/\.?0+$/, '');
};

const formatDateTime = (value?: string | null): string => {
  if (!value) {
    return '—';
  }
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) {
    return value;
  }
  return new Intl.DateTimeFormat('ru-RU', {
    day: '2-digit',
    month: 'short',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  }).format(date);
};

const readInitialIds = (): string[] => {
  if (typeof window === 'undefined') {
    return [];
  }
  const params = new URLSearchParams(window.location.search);
  const repeated = params.getAll('modelVersionIds').filter((value) => UUID_PATTERN.test(value));
  if (repeated.length) {
    return Array.from(new Set(repeated)).slice(0, 3);
  }
  const compact = params.get('versions') ?? params.get('modelVersionId') ?? '';
  return Array.from(new Set(compact.split(/[,\s]+/).filter((value) => UUID_PATTERN.test(value)))).slice(0, 3);
};

const readInitialParam = (name: string): string => {
  if (typeof window === 'undefined') {
    return '';
  }
  return new URLSearchParams(window.location.search).get(name) ?? '';
};

const readInitialBool = (name: string): boolean => {
  const value = readInitialParam(name).toLowerCase();
  return value === 'true' || value === '1' || value === 'yes';
};

const toneKey = (tone?: string | null): 'Positive' | 'Warning' | 'Negative' | 'Info' | 'Neutral' => {
  const normalized = (tone ?? '').toLowerCase();
  if (normalized === 'positive' || normalized === 'success') {
    return 'Positive';
  }
  if (normalized === 'warning' || normalized === 'warn') {
    return 'Warning';
  }
  if (normalized === 'negative' || normalized === 'danger' || normalized === 'error') {
    return 'Negative';
  }
  if (normalized === 'info') {
    return 'Info';
  }
  return 'Neutral';
};

const iconFor = (icon?: string | null, size = 18): React.ReactNode => {
  const normalized = (icon ?? '').toLowerCase();
  if (normalized.includes('shield')) {
    return <ShieldCheck size={size} />;
  }
  if (normalized.includes('network') || normalized.includes('orchestr')) {
    return <Network size={size} />;
  }
  if (normalized.includes('dollar') || normalized.includes('cost')) {
    return <CircleDollarSign size={size} />;
  }
  if (normalized.includes('badge')) {
    return <BadgeCheck size={size} />;
  }
  if (normalized.includes('activity')) {
    return <Activity size={size} />;
  }
  return <Globe2 size={size} />;
};

const shortProfileCode = (profile: ProfileLike): string => {
  const code = normalizeTextKey(profile.profileCode);
  if (code === 'universal_default') {
    return 'У';
  }
  if (code === 'security_agent') {
    return 'Б';
  }
  if (code === 'orchestrator') {
    return 'О';
  }
  return profileDisplayName(profile).trim().charAt(0).toUpperCase() || 'P';
};

const publishedProfiles = (profiles?: EvaluationModelSummaryResponse[]): EvaluationModelSummaryResponse[] =>
  (profiles ?? []).filter((profile) => profile.publishedVersionId && !profile.archivedAt);

const defaultSelectedIds = (profiles: EvaluationModelSummaryResponse[]): string[] => {
  return profiles.map((profile) => profile.publishedVersionId).filter((value): value is string => Boolean(value)).slice(0, 3);
};

const cellClassName = (cell?: EvaluationProfileComparisonCellDto): string => {
  const key = toneKey(cell?.deltaDirection);
  return `${styles.profileComparisonCell} ${styles[`profileComparisonCell${key}`] ?? styles.profileComparisonCellNeutral}`;
};

const badgeClassName = (tone?: string | null): string =>
  `${styles.profileComparisonBadge} ${styles[`profileComparisonBadge${toneKey(tone)}`] ?? styles.profileComparisonBadgeNeutral}`;

const deltaClassName = (direction?: string | null): string =>
  `${styles.profileComparisonMetricDelta} ${styles[`profileComparisonMetricDelta${toneKey(direction)}`] ?? styles.profileComparisonMetricDeltaNeutral}`;

const metricCellValue = (metric?: EvaluationProfileComparisonMetricDeltaDto): string =>
  metric?.displayValue || formatNumber(metric?.value, 2);

const metricDeltaValue = (metric?: EvaluationProfileComparisonMetricDeltaDto): string =>
  metric?.deltaDisplayValue || '—';

const buildMetricDeltaRows = (scores: Array<EvaluationProfileComparisonProfileScoreDto | null>): MetricDeltaRow[] => {
  const rows = new Map<string, MetricDeltaRow>();
  scores.forEach((score) => {
    score?.keyMetricDeltas?.forEach((metric) => {
      const current = rows.get(metric.metricCode) ?? {
        metricCode: metric.metricCode,
        metricName: metric.metricName || metric.metricCode,
        values: new Map<string, EvaluationProfileComparisonMetricDeltaDto>(),
      };
      current.values.set(score.modelVersionId, metric);
      rows.set(metric.metricCode, current);
    });
  });
  return Array.from(rows.values());
};

const collectHardGateRows = (
  selectedScores: Array<{
    profile: EvaluationProfileComparisonProfileCardDto;
    score: EvaluationProfileComparisonProfileScoreDto | null;
  }>
): HardGateRow[] =>
  selectedScores
    .flatMap(({ profile, score }) => (score?.hardGates ?? []).map((gate) => ({ profile, gate })))
    .sort((left, right) => Number(left.gate.passed) - Number(right.gate.passed))
    .slice(0, 5);

const skeletonKeys = ['one', 'two', 'three', 'four'];

export const ProfileComparisonPage: React.FC = () => {
  const [selectedIds, setSelectedIds] = useState<string[]>(readInitialIds);
  const [baselineId, setBaselineId] = useState(readInitialParam('baselineModelVersionId'));
  const [runId, setRunId] = useState(readInitialParam('runId'));
  const [environment, setEnvironment] = useState(readInitialParam('environment'));
  const [differencesOnly, setDifferencesOnly] = useState(() => readInitialBool('differencesOnly'));
  const [activeSectionCode, setActiveSectionCode] = useState('');

  const modelsQuery = useEvaluationModels();
  const profiles = useMemo(() => publishedProfiles(modelsQuery.data), [modelsQuery.data]);
  const modelByVersionId = useMemo(
    () => new Map(profiles.map((profile) => [profile.publishedVersionId as string, profile])),
    [profiles]
  );

  useEffect(() => {
    if (selectedIds.length || !profiles.length) {
      return;
    }
    const defaults = defaultSelectedIds(profiles);
    setSelectedIds(defaults);
    setBaselineId(defaults[0] ?? '');
  }, [profiles, selectedIds.length]);

  useEffect(() => {
    if (!selectedIds.length) {
      return;
    }
    if (!baselineId || !selectedIds.includes(baselineId)) {
      setBaselineId(selectedIds[0]);
    }
  }, [baselineId, selectedIds]);

  const comparisonQuery = useMemo(() => ({
    modelVersionIds: selectedIds,
    baselineModelVersionId: baselineId || selectedIds[0],
    runId: runId.trim() || undefined,
    environment: environment.trim() || undefined,
    differencesOnly,
  }), [baselineId, differencesOnly, environment, runId, selectedIds]);

  const comparison = useEvaluationProfileComparison(comparisonQuery, {
    enabled: selectedIds.length >= 2,
  });

  const data = comparison.data;
  const profilesLoading = modelsQuery.isLoading && profiles.length === 0;
  const noPublishedProfiles = !modelsQuery.isLoading && profiles.length === 0;
  const activeSection = data?.sections.find((section) => section.code === activeSectionCode) ?? data?.sections[0] ?? null;
  const responseProfiles = data?.profiles ?? selectedIds.map((id) => {
    const model = modelByVersionId.get(id);
    return {
      modelId: model?.id ?? id,
      modelVersionId: id,
      profileCode: model?.profileCode ?? null,
      name: model?.name ?? id,
      description: model?.description ?? null,
      domainCode: model?.domainCode ?? null,
      version: null,
      status: model?.status ?? null,
      baseline: id === baselineId,
      selected: true,
      baseProfile: Boolean(model?.baseProfile),
      supportedAgentTypes: [],
      tone: 'neutral',
      icon: 'circle',
      badges: [],
    } satisfies EvaluationProfileComparisonProfileCardDto;
  });

  useEffect(() => {
    if (!data?.sections.length) {
      return;
    }
    if (!activeSectionCode || !data.sections.some((section) => section.code === activeSectionCode)) {
      setActiveSectionCode(data.sections[0].code);
    }
  }, [activeSectionCode, data?.sections]);

  useEffect(() => {
    if (typeof window === 'undefined') {
      return;
    }
    const params = new URLSearchParams();
    selectedIds.forEach((id) => params.append('modelVersionIds', id));
    if (baselineId) {
      params.set('baselineModelVersionId', baselineId);
    }
    if (runId.trim()) {
      params.set('runId', runId.trim());
    }
    if (environment.trim()) {
      params.set('environment', environment.trim());
    }
    if (differencesOnly) {
      params.set('differencesOnly', 'true');
    }
    const query = params.toString();
    window.history.replaceState(null, '', `${window.location.pathname}${query ? `?${query}` : ''}`);
  }, [baselineId, differencesOnly, environment, runId, selectedIds]);

  const toggleProfile = (versionId: string) => {
    setSelectedIds((current) => {
      if (current.includes(versionId)) {
        if (current.length <= 2) {
          return current;
        }
        return current.filter((id) => id !== versionId);
      }
      if (current.length >= 3) {
        return current;
      }
      return [...current, versionId];
    });
  };

  const addProfile = (versionId: string) => {
    if (!versionId) {
      return;
    }
    setSelectedIds((current) => (current.includes(versionId) || current.length >= 3 ? current : [...current, versionId]));
  };

  const selectedScores = responseProfiles.map((profile) => ({
    profile,
    score: data?.scores.find((item) => item.modelVersionId === profile.modelVersionId) ?? null,
  }));
  const baselineProfile = responseProfiles.find((profile) => profile.modelVersionId === (data?.baselineModelVersionId || baselineId))
    ?? responseProfiles[0]
    ?? null;
  const comparisonProfiles = baselineProfile
    ? responseProfiles.filter((profile) => profile.modelVersionId !== baselineProfile.modelVersionId)
    : [];
  const metricDeltaRows = buildMetricDeltaRows(selectedScores.map(({ score }) => score));
  const hardGateRows = collectHardGateRows(selectedScores);
  const latestRunSelected = Boolean(data?.warnings?.some((warning) => warning.toLowerCase().includes('id запуска не указан')));

  return (
    <AgentOpsGovernanceTemplate
      title="Сравнение профилей оценивания"
      subtitle="Сравнение весов, порогов, блокирующих правил, сценариев, эскалаций и пересчета одного запуска по 2-3 профилям."
      meta={(
        <>
          <span>Последнее обновление: {formatDateTime(data?.generatedAt)}</span>
          <span>Команда ИИ-управления</span>
        </>
      )}
      toolbar={(
        <div className={styles.profileComparisonToolbar}>
          <Label className={styles.profileComparisonCompactField}>
            <span>Среда</span>
            <Input
              className={styles.input}
              value={environment}
              onChange={(event) => setEnvironment(event.target.value)}
              placeholder="прод, стейдж"
            />
          </Label>
          <Label className={styles.profileComparisonRunField}>
            <span>ID запуска</span>
            <Input
              className={styles.input}
              value={runId}
              onChange={(event) => setRunId(event.target.value)}
              placeholder="UUID запуска"
            />
          </Label>
          <Label className={styles.profileComparisonCheck}>
            <Checkbox

              checked={differencesOnly}
              onChange={(event) => setDifferencesOnly(event.target.checked)}
            />
            <span>Только различия</span>
          </Label>
          <Button
            type="button"
            className={styles.secondaryButton}
            onClick={() => comparison.refetch()}
            disabled={comparison.isFetching || selectedIds.length < 2}
          >
            <RefreshCw size={16} />
            Обновить
          </Button>
        </div>
      )}
    >
      <div className={styles.profileComparisonRoot}>
        <section className={styles.profileComparisonSelector} aria-label="Выбор профилей" aria-busy={profilesLoading}>
          <div className={styles.profileComparisonCards}>
            {profilesLoading ? (
              <>
                <span className={styles.visuallyHidden}>Загрузка профилей</span>
                {skeletonKeys.map((key) => (
                  <div key={key} className={styles.profileComparisonSkeletonCard} aria-hidden="true">
                    <span className={styles.profileComparisonSkeletonDot} />
                    <span className={styles.profileComparisonSkeletonContent}>
                      <span className={styles.profileComparisonSkeletonLine} />
                      <span className={styles.profileComparisonSkeletonLineShort} />
                      <span className={styles.profileComparisonSkeletonPill} />
                    </span>
                  </div>
                ))}
              </>
            ) : profiles.map((profile) => {
              const versionId = profile.publishedVersionId as string;
              const selected = selectedIds.includes(versionId);
              const disabled = !selected && selectedIds.length >= 3;
              const responseProfile = responseProfiles.find((item) => item.modelVersionId === versionId);
              return (
                <Button
                  key={versionId}
                  type="button"
                  className={`${styles.profileComparisonProfileCard} ${selected ? styles.profileComparisonProfileCardSelected : ''}`}
                  onClick={() => toggleProfile(versionId)}
                  disabled={disabled}
                  aria-pressed={selected}
                  aria-label={`${selected ? 'Выбран профиль' : disabled ? 'Недоступен профиль' : 'Выбрать профиль'} ${profileDisplayName(profile)}`}
                >
                  <span className={styles.profileComparisonProfileCheck}>{selected ? <Check size={16} /> : <Circle size={16} />}</span>
                  <span className={styles.profileComparisonProfileIcon}>{iconFor(responseProfile?.icon || profile.profileCode)}</span>
                  <span className={styles.profileComparisonProfileText}>
                    <strong>{profileDisplayName(profile)}</strong>
                    <small>{profileDisplayDescription(profile)}</small>
                    <span>{domainDisplayName(profile)}</span>
                  </span>
                </Button>
              );
            })}
            {!profilesLoading && profiles.length ? (
              <Label className={`${styles.profileComparisonAddCard} ${selectedIds.length >= 3 ? styles.profileComparisonAddCardDisabled : ''}`}>
                <span>Добавить профиль</span>
                <Select
                  value=""
                  onChange={(event) => addProfile(event.target.value)}
                  disabled={selectedIds.length >= 3}
                >
                  <option value="">Макс. 3</option>
                  {profiles
                    .filter((profile) => profile.publishedVersionId && !selectedIds.includes(profile.publishedVersionId))
                    .map((profile) => (
                      <option key={profile.publishedVersionId} value={profile.publishedVersionId ?? ''}>
                        {profileDisplayName(profile)}
                      </option>
                    ))}
                </Select>
              </Label>
            ) : null}
          </div>
          {!profilesLoading && profiles.length ? (
          <div className={styles.profileComparisonBaselineRow}>
            <SlidersHorizontal size={16} />
            <span>База</span>
            <Select value={baselineId} onChange={(event) => setBaselineId(event.target.value)}>
              {responseProfiles.map((profile) => (
                <option key={profile.modelVersionId} value={profile.modelVersionId}>
                  {profileDisplayName(profile)}
                </option>
              ))}
            </Select>
          </div>
          ) : null}
        </section>

        {profilesLoading ? (
          <div className={styles.profileComparisonLayout} role="status" aria-label="Загрузка сравнения профилей">
            <div className={styles.profileComparisonMain}>
              <section className={styles.profileComparisonTablePanel}>
                <div className={styles.profileComparisonSectionNav}>
                  {skeletonKeys.slice(0, 3).map((key) => (
                    <span key={key} className={styles.profileComparisonSkeletonNavItem} />
                  ))}
                </div>
                <div className={styles.profileComparisonMatrixBody}>
                  <div className={styles.profileComparisonTableHeader}>
                    <div className={styles.profileComparisonSkeletonHeading} />
                  </div>
                  <div className={styles.profileComparisonSkeletonRows}>
                    {skeletonKeys.map((key) => (
                      <span key={key} className={styles.profileComparisonSkeletonRow} />
                    ))}
                  </div>
                </div>
              </section>
            </div>
            <aside className={styles.profileComparisonAside}>
              {skeletonKeys.slice(0, 3).map((key) => (
                <section key={key} className={styles.profileComparisonAsidePanel}>
                  <span className={styles.profileComparisonSkeletonLine} />
                  <span className={styles.profileComparisonSkeletonLineShort} />
                  <span className={styles.profileComparisonSkeletonRow} />
                </section>
              ))}
            </aside>
          </div>
        ) : noPublishedProfiles ? (
          <section className={styles.emptyState}>
            <GitCompare size={28} />
            <h3>Нет опубликованных профилей</h3>
            <p>Сравнение станет доступно после публикации минимум двух профилей оценивания.</p>
          </section>
        ) : selectedIds.length < 2 ? (
          <section className={styles.emptyState}>
            <GitCompare size={28} />
            <h3>Выберите минимум два профиля</h3>
            <p>Сравнение станет доступно, когда выбраны 2-3 опубликованные версии профилей.</p>
          </section>
        ) : (
          <div className={styles.profileComparisonLayout}>
            <div className={styles.profileComparisonMain}>
              <section className={styles.profileComparisonTablePanel}>
                <nav className={styles.profileComparisonSectionNav} aria-label="Разделы сравнения">
                  {(data?.sections ?? []).map((section) => (
                    <Button
                      key={section.code}
                      type="button"
                      className={`${styles.profileComparisonSectionButton} ${section.code === activeSection?.code ? styles.profileComparisonSectionButtonActive : ''}`}
                      onClick={() => setActiveSectionCode(section.code)}
                      aria-current={section.code === activeSection?.code ? 'true' : undefined}
                    >
                      {translateText(section.title)}
                      <span>{section.rows.length}</span>
                    </Button>
                  ))}
                </nav>

                <div className={styles.profileComparisonMatrixBody}>
                  <div className={styles.profileComparisonTableHeader}>
                    <div>
                      <h2>{translateText(activeSection?.title ?? 'Сравнение')}</h2>
                      <p>{translateText(activeSection?.description ?? 'Раздел сравнения профилей')}</p>
                    </div>
                    {comparison.isFetching ? <span className={badgeClassName('info')}>Обновляется</span> : null}
                  </div>

                  {comparison.isError ? (
                    <div className={styles.profileComparisonInlineAlert}>
                      <X size={16} />
                      <span>Не удалось загрузить сравнение. Проверьте выбранные версии профилей.</span>
                    </div>
                  ) : activeSection?.rows.length ? (
                    <div className={styles.profileComparisonTableWrap}>
                      <table className={styles.profileComparisonTable}>
                        <thead>
                          <tr>
                            <th>Параметр</th>
                            {responseProfiles.map((profile) => (
                              <th key={profile.modelVersionId}>
                                <span>{profileDisplayName(profile)}</span>
                                <small>{profile.baseline ? 'База' : domainDisplayName(profile)}</small>
                              </th>
                            ))}
                          </tr>
                        </thead>
                        <tbody>
                          {activeSection.rows.map((row) => (
                            <tr
                              key={row.code}
                              className={`${row.important ? styles.profileComparisonImportantRow : ''} ${row.different ? styles.profileComparisonDifferentRow : ''}`}
                            >
                              <td>
                                <strong>{translateText(row.label)}</strong>
                                <span>{translateText(row.helpText)}</span>
                              </td>
                              {responseProfiles.map((profile) => {
                                const cell = row.cells.find((item) => item.modelVersionId === profile.modelVersionId);
                                return (
                                  <td key={profile.modelVersionId} className={cellClassName(cell)}>
                                    <div className={styles.profileComparisonCellValue}>{translateText(cell?.displayValue) || '—'}</div>
                                    {cell?.deltaDisplayValue && cell.deltaDisplayValue !== '—' ? (
                                      <div className={styles.profileComparisonDelta}>{translateText(cell.deltaDisplayValue)}</div>
                                    ) : null}
                                    {cell?.badges?.length ? (
                                      <div className={styles.profileComparisonBadges}>
                                        {cell.badges.map((badge) => (
                                          <span key={`${row.code}-${profile.modelVersionId}-${badge.label}`} className={badgeClassName(badge.tone)}>
                                            {badgeLabel(badge.label)}
                                          </span>
                                        ))}
                                      </div>
                                    ) : null}
                                  </td>
                                );
                              })}
                            </tr>
                          ))}
                        </tbody>
                      </table>
                    </div>
                  ) : (
                    <div className={styles.profileComparisonEmptyPanel}>
                      <GitCompare size={22} />
                      <strong>Нет строк для отображения</strong>
                      <span>В выбранном разделе нет данных или режим «Только различия» скрыл одинаковые параметры.</span>
                    </div>
                  )}
                </div>
              </section>

              <section className={styles.profileComparisonDifferencesBand} aria-label="Ключевые различия и влияние">
                <div className={styles.profileComparisonBandHeader}>
                  <h2>Ключевые различия и влияние</h2>
                  <span>{data?.keyDifferences?.length ?? 0}</span>
                </div>
                {data?.keyDifferences?.length ? (
                  <div className={styles.profileComparisonDifferenceGrid}>
                    {data.keyDifferences.slice(0, 6).map((difference) => (
                      <article key={difference.code} className={styles.profileComparisonDifferenceItem}>
                        <span className={badgeClassName(difference.tone)}>{iconFor(difference.icon, 15)}</span>
                        <div>
                          <strong>{translateText(difference.title)}</strong>
                          <p>{translateText(difference.description)}</p>
                        </div>
                      </article>
                    ))}
                  </div>
                ) : (
                  <p className={styles.profileComparisonMuted}>Различия появятся после загрузки сравнения.</p>
                )}
              </section>
            </div>

            <aside className={styles.profileComparisonAside}>
              <section className={styles.profileComparisonAsidePanel}>
                <div className={styles.profileComparisonAsideHeader}>
                  <h2>Пример запуска</h2>
                  <span className={styles.profileComparisonHeaderActions}>
                    {latestRunSelected ? <span className={badgeClassName('info')}>Последний запуск</span> : null}
                    {data?.runExample?.detailsUrl ? (
                      <a href={data.runExample.detailsUrl}>Открыть</a>
                    ) : null}
                  </span>
                </div>
                {data?.runExample ? (
                  <dl className={styles.profileComparisonRunMeta}>
                    <div>
                      <dt>ID запуска</dt>
                      <dd className={styles.profileComparisonMono} title={data.runExample.runId ?? undefined}>
                        {data.runExample.runId || '—'}
                      </dd>
                    </div>
                    <div><dt>Агент</dt><dd>{translateText(data.runExample.agentName) || '—'}</dd></div>
                    <div><dt>Дата</dt><dd>{formatDateTime(data.runExample.startedAt)}</dd></div>
                    <div><dt>Набор</dt><dd>{translateText(data.runExample.scenarioPackage || data.runExample.scenario) || '—'}</dd></div>
                    <div><dt>Провайдер</dt><dd>{data.runExample.provider || '—'}</dd></div>
                    <div><dt>Модель</dt><dd>{data.runExample.modelName || '—'}</dd></div>
                    <div>
                      <dt>Теги</dt>
                      <dd>
                        {data.runExample.tags?.length ? (
                          <span className={styles.profileComparisonTagList}>
                            {data.runExample.tags.map((tag) => (
                              <span key={tag} className={badgeClassName('neutral')}>{translateText(tag)}</span>
                            ))}
                          </span>
                        ) : '—'}
                      </dd>
                    </div>
                  </dl>
                ) : (
                  <p className={styles.profileComparisonMuted}>Нет данных для пересчета запуска. Можно указать ID запуска вручную или дождаться карточки оценки с метриками.</p>
                )}
              </section>

              <section className={styles.profileComparisonAsidePanel}>
                <div className={styles.profileComparisonAsideHeader}>
                  <h2>Итоговый балл</h2>
                  <span>0-100</span>
                </div>
                <div className={styles.profileComparisonScoreList}>
                  {selectedScores.map(({ profile, score }) => (
                    <article key={profile.modelVersionId} className={styles.profileComparisonScoreCard}>
                      <div className={styles.profileComparisonScoreTop}>
                        <strong>{profileDisplayName(profile)}</strong>
                        <span className={badgeClassName(score?.statusTone)}>{translateText(score?.verdictLabel) || 'Нет данных'}</span>
                      </div>
                      <div className={styles.profileComparisonScoreValue}>{formatNumber(score?.totalScore, 1)}</div>
                      <div className={styles.profileComparisonScoreTrack}>
                        <span className={cspClassName({ width: `${Math.max(0, Math.min(100, Number(score?.totalScore ?? 0)))}%` })} />
                      </div>
                      {score?.chips?.length ? (
                        <div className={styles.profileComparisonChipGrid}>
                          {score.chips.map((chip) => (
                            <span key={chip.code} className={badgeClassName(chip.tone)}>
                              {badgeLabel(chip.label)} {chip.displayValue}
                            </span>
                          ))}
                        </div>
                      ) : null}
                    </article>
                  ))}
                </div>
              </section>

              <section className={styles.profileComparisonAsidePanel}>
                <div className={styles.profileComparisonAsideHeader}>
                  <h2>Различия по ключевым метрикам</h2>
                  <span>{metricDeltaRows.length}</span>
                </div>
                {metricDeltaRows.length && baselineProfile ? (
                  <div className={styles.profileComparisonMetricTableWrap}>
                    <table className={styles.profileComparisonMetricTable}>
                      <thead>
                        <tr>
                          <th>Метрика</th>
                          {responseProfiles.map((profile) => (
                            <th key={profile.modelVersionId}>{shortProfileCode(profile)}</th>
                          ))}
                          {comparisonProfiles.map((profile) => (
                            <th key={`${profile.modelVersionId}-delta`}>Δ {shortProfileCode(profile)}-{shortProfileCode(baselineProfile)}</th>
                          ))}
                        </tr>
                      </thead>
                      <tbody>
                        {metricDeltaRows.map((row) => (
                          <tr key={row.metricCode}>
                            <td title={row.metricCode}>{translateText(row.metricName)}</td>
                            {responseProfiles.map((profile) => {
                              const metric = row.values.get(profile.modelVersionId);
                              return <td key={profile.modelVersionId}>{metricCellValue(metric)}</td>;
                            })}
                            {comparisonProfiles.map((profile) => {
                              const metric = row.values.get(profile.modelVersionId);
                              return (
                                <td key={`${profile.modelVersionId}-delta`} className={deltaClassName(metric?.deltaDirection)}>
                                  {metricDeltaValue(metric)}
                                </td>
                              );
                            })}
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                ) : (
                  <p className={styles.profileComparisonMuted}>Нет данных для сравнения метрик.</p>
                )}
              </section>

              <section className={styles.profileComparisonAsidePanel}>
                <div className={styles.profileComparisonAsideHeader}>
                  <h2>Блокирующие правила</h2>
                  <span>{hardGateRows.length}</span>
                </div>
                {hardGateRows.length ? (
                  <div className={styles.profileComparisonGateList}>
                    {hardGateRows.map(({ profile, gate }, index) => (
                      <article
                        key={`${profile.modelVersionId}-${gate.code}-${gate.action}-${index}`}
                        className={`${styles.profileComparisonGateItem} ${gate.passed ? '' : styles.profileComparisonGateItemFailed}`}
                      >
                        <span className={badgeClassName(gate.passed ? 'positive' : gate.tone || 'negative')}>
                          {gate.passed ? <CheckCircle size={14} /> : <AlertTriangle size={14} />}
                        </span>
                        <div>
                          <strong>{translateText(gate.label || gate.code || 'Hard gate')}</strong>
                          <span>{profileDisplayName(profile)}</span>
                          {gate.reason ? <p>{translateText(gate.reason)}</p> : null}
                        </div>
                        <em>{translateText(gate.action) || (gate.passed ? 'ОК' : 'Требует действия')}</em>
                      </article>
                    ))}
                  </div>
                ) : (
                  <p className={styles.profileComparisonMuted}>Блокирующих правил нет или запуск не пересчитан.</p>
                )}
              </section>

              {data?.recommendation ? (
                <section className={styles.profileComparisonAsidePanel}>
                  <div className={styles.profileComparisonAsideHeader}>
                    <h2>Рекомендация</h2>
                    <BadgeCheck size={16} />
                  </div>
                  <strong className={styles.profileComparisonRecommendationTitle}>{translateText(data.recommendation.title)}</strong>
                  <p className={styles.profileComparisonMuted}>{translateText(data.recommendation.reason)}</p>
                </section>
              ) : null}

              {data?.warnings?.length ? (
                <section className={styles.profileComparisonWarningPanel}>
                  <AlertTriangle size={16} />
                  <div>
                    {data.warnings.map((warning) => (
                      <p key={warning}>{translateText(warning)}</p>
                    ))}
                  </div>
                </section>
              ) : null}

              {comparison.isError ? (
                <section className={styles.profileComparisonWarningPanel}>
                  <X size={16} />
                  <div>
                    <p>Не удалось загрузить сравнение. Проверьте выбранные версии профилей.</p>
                  </div>
                </section>
              ) : null}
            </aside>
          </div>
        )}
      </div>
    </AgentOpsGovernanceTemplate>
  );
};
