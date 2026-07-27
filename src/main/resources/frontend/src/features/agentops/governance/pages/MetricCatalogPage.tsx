import React, { useEffect, useMemo, useState } from 'react';
import toast from 'react-hot-toast';
import { useQueryClient } from '@tanstack/react-query';
import {
  Button,
  Checkbox,
  Field,
  Input,
  SearchBox,
  Select,
  Tab,
  TabList,
  Text,
  Textarea,
} from '@fluentui/react-components';
import {
  Add20Regular,
  Archive20Regular,
  ArrowClockwise20Regular,
  ArrowRight20Regular,
  CheckmarkCircle20Regular,
  Edit20Regular,
  Open20Regular,
} from '@fluentui/react-icons';
import { ArrowUpRight, Layers, X } from 'lucide-react';
import { AppDataGrid, type AppDataGridColumn } from '../../../../components/fluent/AppDataGrid';
import { AppDialog } from '../../../../components/fluent/AppDialog';
import { AppDetailsDrawer } from '../../../../components/fluent/AppDetailsDrawer';
import { AppFilterBar } from '../../../../components/fluent/AppFilterBar';
import { AppPageState } from '../../../../components/fluent/AppPageState';
import { agentOpsGovernanceApi } from '../api/agentOpsGovernanceApi';
import {
  MetricCatalogQuery,
  MetricDefinitionResponse,
  MetricDetailResponse,
  MetricDomainGroupAssignmentDto,
  MetricDomainInspectorDto,
  MetricDomainOverviewQuery,
} from '../types';
import { useMetricCatalogSearch, useMetricDetail, useMetricDomainsOverview } from '../hooks/useAgentOpsGovernanceQueries';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import { StatusPill } from '../components/atoms/StatusPill';
import { formatDateTime, formatScore } from '../utils';
import { withChangedBy } from '../utils/currentActor';
import {
  buildMetricDomainOptions,
  canonicalDomainCode,
  canonicalDomainCodes,
  displayDomainName,
  MetricDomainOption,
} from '../utils/metricDomains';
import { useDebounce } from '../../../../hooks/useDebounce';
import { useRouter } from '../../../../hooks/useRouter';
import { MetricStatusBadge } from '../../metrics/components';
import styles from '../styles/AgentOpsGovernance.module.css';
import pageStyles from './MetricCatalogPage.module.css';

const threshold = (value?: number | null, digits = 2): string => {
  if (value === undefined || value === null || Number.isNaN(value)) {
    return '-';
  }
  return value < 10 ? value.toFixed(digits) : value.toFixed(0);
};

const displayGroup = (groupName?: string | null): string => groupName || 'Без группы';

const displayMetricName = (metric: MetricDefinitionResponse): string => metric.shortName || metric.name;

const PROFILE_LABELS: Record<string, string> = {
  'cost-sensitive': 'Контроль стоимости',
  'prod-quality': 'Продакшен-качество',
  'rag-quality': 'RAG качество',
  'release-readiness': 'Готовность релиза',
  'security-critical': 'Критичная безопасность',
  'support-eval': 'Оценка поддержки',
};

const DOMAIN_STATUS_LABELS: Record<string, string> = {
  active: 'Активен',
  draft: 'Черновик',
  inactive: 'Неактивен',
  archived: 'В архиве',
  published: 'Опубликован',
};

const displayCatalogTag = (value: string, labels: Record<string, string>): string => labels[value] ?? value;

const displayMetricPurpose = (
  metric: MetricDefinitionResponse,
  formatDomain: (code: string) => string = (code) => displayDomainName(code)
): string => {
  const profiles = (metric.profiles ?? []).map((item) => displayCatalogTag(item, PROFILE_LABELS));
  const domains = canonicalDomainCodes(metric.domains).map((item) => formatDomain(item));
  if (!profiles.length && !domains.length) {
    return 'Используется в моделях оценки AgentOps для контроля качества и рисков.';
  }
  const profileText = profiles.length ? `профили: ${profiles.join(', ')}` : '';
  const domainText = domains.length ? `домены: ${domains.join(', ')}` : '';
  return `Используется для принятия решений в AgentOps (${[profileText, domainText].filter(Boolean).join('; ')}).`;
};

const filterValue = (value: string): string | undefined => {
  const trimmed = value.trim();
  return trimmed && trimmed !== 'all' ? trimmed : undefined;
};

const firstScenarioText = (metric?: MetricDefinitionResponse | null): string => {
  const example = metric?.examples?.[0];
  if (!example) {
    return 'Сценарий пока не задан';
  }
  return String(example.request ?? example.name ?? 'Сценарий оценки');
};

const detailScenarioText = (scenario?: MetricDetailResponse['scenarios'][number]): string | null => {
  if (!scenario) {
    return null;
  }
  const inputExample = scenario.inputExample;
  const request = inputExample && typeof inputExample === 'object'
    ? inputExample.request
    : undefined;
  return String(request ?? scenario.description ?? scenario.name ?? scenario.code ?? '');
};

const normalizeLabel = (value?: string | null): string => value?.trim().toLowerCase() ?? '';

const compactLabel = (value?: string | null): string => value?.trim() || '-';

const formatPercentValue = (value?: number | null): string => {
  if (value === undefined || value === null || Number.isNaN(Number(value))) {
    return '-';
  }
  return `${threshold(Number(value), 1)}%`;
};

const domainStatusTone = (status?: string | null): string => {
  const normalized = normalizeLabel(status);
  if (normalized === 'active' || normalized === 'published') {
    return styles.metricDomainsPillSuccess;
  }
  if (normalized === 'draft') {
    return styles.metricDomainsPillWarning;
  }
  if (normalized === 'inactive' || normalized === 'archived') {
    return styles.metricDomainsPillDanger;
  }
  return styles.metricDomainsPillNeutral;
};

type MetricFormState = {
  code: string;
  name: string;
  groupCode: string;
  description: string;
  whatMeasures: string;
  unit: string;
  direction: string;
  sourceType: string;
  signalSource: string;
  formula: string;
  normalization: string;
  passThreshold: string;
  warnThreshold: string;
  failThreshold: string;
  defaultHardGate: boolean;
  status: string;
  domains: string;
  profiles: string;
  tags: string;
};

const csvToList = (value: string): string[] =>
  value
    .split(',')
    .map((item) => item.trim())
    .filter(Boolean);

const numberOrUndefined = (value: string): number | undefined => {
  const trimmed = value.trim();
  if (!trimmed) {
    return undefined;
  }
  const parsed = Number(trimmed);
  return Number.isFinite(parsed) ? parsed : undefined;
};

const CatalogDomainGroupsList: React.FC<{ groups: MetricDomainGroupAssignmentDto[] }> = ({ groups }) => {
  if (!groups.length) {
    return <p className={styles.metricDomainsEmptyText}>Группы метрик пока не назначены.</p>;
  }

  return (
    <div className={styles.metricDomainsGroupList}>
      {groups.map((group) => {
        const includedMetrics = group.metrics.filter((metric) => metric.included);
        const weightPercent = Math.max(2, Math.min(Number(group.weightPercent ?? 0), 100));
        return (
          <div key={group.groupId ?? group.groupCode ?? group.groupName} className={styles.metricDomainsGroupRow}>
            <div className={styles.metricDomainsGroupHeader}>
              <span
                className={styles.metricDomainsGroupSwatch}
                style={{ background: group.groupColor ?? '#2563eb' }}
                aria-hidden="true"
              />
              <strong>{group.groupName || group.groupCode || 'Группа метрик'}</strong>
              <b>{formatPercentValue(group.weightPercent)}</b>
            </div>
            <div className={styles.metricDomainsBarTrack}>
              <span style={{ width: `${weightPercent}%` }} />
            </div>
            <small>{group.metricCount} метрик</small>
            {includedMetrics.length ? (
              <div className={styles.catalogDomainMetricList}>
                {includedMetrics.slice(0, 4).map((metric) => (
                  <div key={metric.metricId ?? metric.metricCode ?? metric.metricName} className={styles.catalogDomainMetricItem}>
                    <strong>{metric.metricName || metric.metricCode || 'Метрика'}</strong>
                    <small>
                      {formatPercentValue(metric.weightPercent)}
                      {metric.hardGate ? ' · жесткое правило' : ''}
                    </small>
                  </div>
                ))}
                {includedMetrics.length > 4 ? (
                  <small className={styles.metricDomainsMuted}>Еще {includedMetrics.length - 4} метрик</small>
                ) : null}
              </div>
            ) : null}
          </div>
        );
      })}
    </div>
  );
};

const CatalogDomainInspector: React.FC<{
  domainCode: string;
  inspector?: MetricDomainInspectorDto | null;
  isLoading: boolean;
  error?: string | null;
  onClose: () => void;
  onOpenFull: () => void;
}> = ({ domainCode, inspector, isLoading, error, onClose, onOpenFull }) => {
  if (isLoading && !inspector) {
    return (
      <div className={styles.metricDomainsInspector}>
        <div className={styles.metricDomainsInspectorHeader}>
          <div className={styles.metricDomainsInspectorTitle}>
            <Layers size={18} />
            <div>
              <h2>Информация о домене</h2>
              <p>{domainCode}</p>
            </div>
          </div>
          <Button type="button" className={styles.iconButton} onClick={onClose} title="Закрыть" aria-label="Закрыть информацию о домене">
            <X size={16} />
          </Button>
        </div>
        <div className={styles.metricDomainsInspectorLoading}>
          <strong>Загружаем информацию о домене...</strong>
          <span />
          <span />
          <span />
        </div>
      </div>
    );
  }

  if (error) {
    return (
      <div className={styles.metricDomainsInspector}>
        <div className={styles.metricDomainsInspectorHeader}>
          <div className={styles.metricDomainsInspectorTitle}>
            <Layers size={18} />
            <div>
              <h2>Информация о домене</h2>
              <p>{domainCode}</p>
            </div>
          </div>
          <Button type="button" className={styles.iconButton} onClick={onClose} title="Закрыть" aria-label="Закрыть информацию о домене">
            <X size={16} />
          </Button>
        </div>
        <div className={styles.errorState}>Не удалось загрузить домен: {error}</div>
      </div>
    );
  }

  if (!inspector) {
    return (
      <div className={styles.metricDomainsInspector}>
        <div className={styles.metricDomainsInspectorHeader}>
          <div className={styles.metricDomainsInspectorTitle}>
            <Layers size={18} />
            <div>
              <h2>Информация о домене</h2>
              <p>{domainCode}</p>
            </div>
          </div>
          <Button type="button" className={styles.iconButton} onClick={onClose} title="Закрыть" aria-label="Закрыть информацию о домене">
            <X size={16} />
          </Button>
        </div>
        <div className={styles.emptyState}>Данные домена пока не найдены.</div>
      </div>
    );
  }

  const { domain } = inspector;
  const supportedAgents = inspector.supportedAgentTypes.filter((agent) => agent.supported);
  const scoringModel = inspector.scoringModel;
  const latestRun = scoringModel?.latestSimulation ?? scoringModel?.latestScorecard;
  const statusLabel = DOMAIN_STATUS_LABELS[normalizeLabel(domain.status)] ?? compactLabel(domain.status);

  return (
    <div className={styles.metricDomainsInspector}>
      <div className={styles.metricDomainsInspectorHeader}>
        <div className={styles.metricDomainsInspectorTitle}>
          <Layers size={18} />
          <div>
            <h2>{displayDomainName(domain.domainCode, domain.domainName)}</h2>
            <p>Информация о домене · {domain.domainCode}</p>
          </div>
        </div>
        <div className={styles.metricDomainsInspectorActions}>
          <Button type="button" className={styles.secondaryButton} onClick={onOpenFull}>
            <ArrowUpRight size={16} />
            Открыть раздел домена
          </Button>
          <Button type="button" className={styles.iconButton} onClick={onClose} title="Закрыть" aria-label="Закрыть информацию о домене">
            <X size={16} />
          </Button>
        </div>
      </div>

      <div className={styles.metricDomainsInspectorBody}>
        <section className={styles.metricDomainsSection}>
          <div className={styles.metricDomainsSectionHeader}>
            <h3>Обзор</h3>
            <span className={`${styles.metricDomainsPill} ${domainStatusTone(domain.status)}`}>{statusLabel}</span>
          </div>
          <p className={styles.metricDomainsMuted}>{domain.description || 'Описание домена пока не задано.'}</p>
          <div className={styles.drawerThresholdGrid}>
            <div><span>Активные метрики</span><strong>{domain.activeMetricCount}</strong></div>
            <div><span>Профили</span><strong>{inspector.relatedProfiles.length}</strong></div>
            <div><span>Конфликты</span><strong>{domain.conflictCount}</strong></div>
            <div><span>Переопределения</span><strong>{domain.overrideCount}</strong></div>
          </div>
        </section>

        <section className={styles.metricDomainsSection}>
          <div className={styles.metricDomainsSectionHeader}>
            <h3>Связанные профили</h3>
            <span>{inspector.relatedProfiles.length}</span>
          </div>
          <div className={styles.metricDomainsProfileList}>
            {inspector.relatedProfiles.length ? inspector.relatedProfiles.map((profile) => (
              <div key={profile.id} className={styles.metricDomainsProfileRow}>
                <div>
                  <strong>{profile.name}</strong>
                  <small>{compactLabel(profile.profileCode)} · {DOMAIN_STATUS_LABELS[normalizeLabel(profile.status)] ?? compactLabel(profile.status)}</small>
                </div>
                <span className={`${styles.metricDomainsPill} ${profile.baseProfile ? styles.metricDomainsPillSuccess : styles.metricDomainsPillNeutral}`}>
                  {profile.baseProfile ? 'Основной' : 'Профиль'}
                </span>
              </div>
            )) : <p className={styles.metricDomainsEmptyText}>Профили оценки не найдены.</p>}
          </div>
        </section>

        <section className={styles.metricDomainsSection}>
          <div className={styles.metricDomainsSectionHeader}>
            <h3>Типы агентов</h3>
            <span>{supportedAgents.length}</span>
          </div>
          <div className={styles.metricDomainsChipList}>
            {supportedAgents.length ? supportedAgents.map((agent) => (
              <span key={agent.name} className={styles.metricDomainsChip}>
                {agent.name}
              </span>
            )) : <span className={styles.metricDomainsMuted}>Нет включенных типов агентов</span>}
          </div>
        </section>

        <section className={styles.metricDomainsSection}>
          <div className={styles.metricDomainsSectionHeader}>
            <h3>Назначенные группы метрик</h3>
            <span>{inspector.metricGroups.length}</span>
          </div>
          <CatalogDomainGroupsList groups={inspector.metricGroups} />
        </section>

        <section className={styles.metricDomainsSection}>
          <div className={styles.metricDomainsSectionHeader}>
            <h3>Модель оценки</h3>
            <span>{formatPercentValue(scoringModel?.totalWeightPercent)}</span>
          </div>
          <div className={styles.metricDomainsFormulaBox}>
            <strong>{domain.scoringModelLabel || (scoringModel?.version ? `Версия ${scoringModel.version}` : 'Модель не выбрана')}</strong>
            <p>{scoringModel?.formula || 'Итоговый балл = взвешенная сумма нормализованных метрик'}</p>
          </div>
          <div className={styles.metricDomainsThresholdLegend}>
            <span><i data-kind="pass" />≥ {threshold(domain.thresholds?.pass, 1)}</span>
            <span><i data-kind="warn" />{threshold(domain.thresholds?.warn, 1)} – {threshold(domain.thresholds?.pass, 1)}</span>
            <span><i data-kind="fail" />&lt; {threshold(domain.thresholds?.warn, 1)}</span>
          </div>
          {latestRun ? (
            <div className={styles.detailList}>
              <div className={styles.detailRow}>
                <span>Последний расчет</span>
                <strong>{'verdict' in latestRun ? compactLabel(latestRun.verdict) : 'Расчет'}</strong>
              </div>
            </div>
          ) : null}
        </section>

        <section className={styles.metricDomainsSection}>
          <div className={styles.metricDomainsSectionHeader}>
            <h3>Наследование</h3>
            <span>{domain.inheritance?.enabled ? 'Включено' : 'Локально'}</span>
          </div>
          <div className={styles.drawerThresholdGrid}>
            <div><span>Унаследовано</span><strong>{domain.inheritance?.inheritedCount ?? 0}</strong></div>
            <div><span>Локально</span><strong>{domain.inheritance?.localCount ?? 0}</strong></div>
            <div><span>Переопределено</span><strong>{domain.inheritance?.overriddenCount ?? 0}</strong></div>
            <div><span>Доля</span><strong>{formatPercentValue(domain.inheritance?.inheritedPercent)}</strong></div>
          </div>
        </section>

        <section className={styles.metricDomainsSection}>
          <div className={styles.metricDomainsSectionHeader}>
            <h3>Жесткие правила</h3>
            <span>{inspector.hardGates.length}</span>
          </div>
          <div className={styles.detailList}>
            {inspector.hardGates.length ? inspector.hardGates.slice(0, 4).map((gate) => (
              <div key={gate.ruleId ?? gate.name ?? gate.ruleKind} className={styles.detailRow}>
                <span>{gate.name || gate.ruleKind}</span>
                <strong>{compactLabel(gate.severity)} · {compactLabel(gate.action)}</strong>
              </div>
            )) : <div className={styles.emptyInline}>Жесткие правила не настроены</div>}
          </div>
        </section>

        <section className={styles.metricDomainsSection}>
          <div className={styles.metricDomainsSectionHeader}>
            <h3>История</h3>
            <span>{domain.lastChangedAt ? formatDateTime(domain.lastChangedAt) : '-'}</span>
          </div>
          <div className={styles.eventList}>
            {inspector.history.length ? inspector.history.slice(0, 3).map((event) => (
              <article className={styles.formulaBox} key={event.id}>
                <strong>{event.label || event.action || 'Изменение домена'}</strong>
                <div>{compactLabel(event.actor)} · {formatDateTime(event.createdAt)}</div>
              </article>
            )) : <div className={styles.emptyInline}>История изменений пока пустая</div>}
          </div>
        </section>
      </div>
    </div>
  );
};

const defaultMetricForm = (groupCode: string): MetricFormState => ({
  code: '',
  name: '',
  groupCode,
  description: '',
  whatMeasures: '',
  unit: 'ratio',
  direction: 'higher_is_better',
  sourceType: 'evaluation',
  signalSource: 'manual',
  formula: '',
  normalization: 'min_max',
  passThreshold: '',
  warnThreshold: '',
  failThreshold: '',
  defaultHardGate: false,
  status: 'active',
  domains: '',
  profiles: '',
  tags: '',
});

const metricToForm = (metric: MetricDefinitionResponse): MetricFormState => ({
  code: metric.code,
  name: metric.name,
  groupCode: metric.groupCode,
  description: metric.description || '',
  whatMeasures: metric.whatMeasures || '',
  unit: metric.unit || 'ratio',
  direction: String(metric.direction || 'higher_is_better').toLowerCase(),
  sourceType: metric.sourceType || 'evaluation',
  signalSource: metric.signalSource || 'manual',
  formula: metric.formula || metric.code,
  normalization: metric.normalization || 'min_max',
  passThreshold: metric.passThreshold == null ? '' : String(metric.passThreshold),
  warnThreshold: metric.warnThreshold == null ? '' : String(metric.warnThreshold),
  failThreshold: metric.failThreshold == null ? '' : String(metric.failThreshold),
  defaultHardGate: Boolean(metric.defaultHardGate),
  status: String(metric.status || (metric.active ? 'active' : 'archived')).toLowerCase(),
  domains: canonicalDomainCodes(metric.domains).join(', '),
  profiles: (metric.profiles ?? []).join(', '),
  tags: (metric.tags ?? []).join(', '),
});

export const MetricCatalogPage: React.FC = () => {
  const queryClient = useQueryClient();
  const { navigate } = useRouter();
  const [searchInput, setSearchInput] = useState('');
  const search = useDebounce(searchInput.trim(), 350);
  const [groupCode, setGroupCode] = useState('all');
  const [status, setStatus] = useState('active');
  const [hardGate, setHardGate] = useState<'all' | 'true' | 'false'>('all');
  const [domain, setDomain] = useState('all');
  const [profile, setProfile] = useState('all');
  const [selectedMetricId, setSelectedMetricId] = useState('');
  const [selectedDomainCode, setSelectedDomainCode] = useState('');
  const [detailsDrawerOpen, setDetailsDrawerOpen] = useState(false);
  const [drawerTab, setDrawerTab] = useState<'overview' | 'thresholds' | 'examples' | 'history' | 'usage'>('overview');
  const [metricModalMode, setMetricModalMode] = useState<'create' | 'edit' | null>(null);
  const [metricForm, setMetricForm] = useState<MetricFormState>(() => defaultMetricForm('quality'));
  const [savingMetric, setSavingMetric] = useState(false);

  const query = useMemo<MetricCatalogQuery>(
    () => ({
      query: search,
      groupCode: filterValue(groupCode),
      status: filterValue(status),
      hardGate: hardGate === 'all' ? undefined : hardGate === 'true',
      domain: filterValue(domain),
      profile: filterValue(profile),
      offset: 0,
      limit: 200,
      sort: 'group',
    }),
    [domain, groupCode, hardGate, profile, search, status]
  );

  const allMetricsCountQueryParams = useMemo<MetricCatalogQuery>(
    () => ({
      query: search,
      status: filterValue(status),
      hardGate: hardGate === 'all' ? undefined : hardGate === 'true',
      domain: filterValue(domain),
      profile: filterValue(profile),
      offset: 0,
      limit: 1,
      sort: 'group',
    }),
    [domain, hardGate, profile, search, status]
  );

  const catalogQuery = useMetricCatalogSearch(query);
  const allMetricsCountQuery = useMetricCatalogSearch(allMetricsCountQueryParams);
  const metricDomainsQuery = useMetricDomainsOverview({ limit: 200 });
  const selectedDomainQuery = useMemo<MetricDomainOverviewQuery>(
    () => ({
      domainCode: selectedDomainCode || undefined,
      limit: 100,
    }),
    [selectedDomainCode]
  );
  const selectedDomainOverviewQuery = useMetricDomainsOverview(selectedDomainQuery, { enabled: Boolean(selectedDomainCode) });
  const catalog = catalogQuery.data;
  const metrics = catalog?.items ?? [];
  const fallbackAllMetricsCount = (catalog?.groups ?? []).reduce((sum, group) => sum + (group.metricCount ?? 0), 0);
  const allMetricsCount =
    allMetricsCountQuery.data?.pageMeta.total ??
    (groupCode === 'all' ? catalog?.pageMeta.total : fallbackAllMetricsCount) ??
    0;
  const selectedMetric = metrics.find((metric) => metric.id === selectedMetricId) ?? null;
  const detailQuery = useMetricDetail(selectedMetric?.id);
  const selectedDetail = detailQuery.data?.metric.id === selectedMetric?.id ? detailQuery.data : undefined;
  const selectedScenario = selectedDetail?.scenarios?.[0];
  const profileOptions = catalog?.facets.profiles ?? [];
  const domainLabelByCode = useMemo(() => {
    const labels = new Map<string, string>();
    (metricDomainsQuery.data?.domains ?? []).forEach((item) => {
      const code = canonicalDomainCode(item.domainCode);
      if (code) {
        labels.set(code, displayDomainName(code, item.domainName));
      }
    });
    (selectedDetail?.domains ?? []).forEach((item) => {
      const code = canonicalDomainCode(item.code);
      const name = item.name?.trim();
      if (code && name) {
        labels.set(code, name);
      }
    });
    return labels;
  }, [metricDomainsQuery.data?.domains, selectedDetail?.domains]);
  const domainLabel = (code?: string | null, fallback?: string | null): string => {
    const normalizedCode = canonicalDomainCode(code);
    return fallback?.trim() || domainLabelByCode.get(normalizedCode) || displayDomainName(normalizedCode);
  };
  const domainOptions = useMemo<MetricDomainOption[]>(
    () => buildMetricDomainOptions(metricDomainsQuery.data?.domains ?? [], catalog?.facets.domains ?? []),
    [catalog?.facets.domains, metricDomainsQuery.data?.domains]
  );
  const registeredDomainOptions = useMemo<MetricDomainOption[]>(
    () => buildMetricDomainOptions(metricDomainsQuery.data?.domains ?? [], [], { includeFacetOnly: false }),
    [metricDomainsQuery.data?.domains]
  );
  const metricFormDomainCodes = useMemo(() => canonicalDomainCodes(csvToList(metricForm.domains)), [metricForm.domains]);
  const defaultGroupCode = groupCode !== 'all' ? groupCode : catalog?.groups?.[0]?.code ?? 'quality';
  const groupOptions = useMemo(
    () => [
      {
        value: 'all',
        label: 'Все метрики',
        count: allMetricsCount,
      },
      ...(catalog?.groups ?? []).map((group) => ({
        value: group.code,
        label: group.displayNameRu || group.name,
        count: group.metricCount ?? 0,
      })),
    ],
    [allMetricsCount, catalog?.groups]
  );
  const showGroupCounts =
    !searchInput.trim() &&
    status === 'active' &&
    hardGate === 'all' &&
    profile === 'all' &&
    domain === 'all';
  const hasActiveFilters =
    Boolean(searchInput.trim()) ||
    groupCode !== 'all' ||
    status !== 'active' ||
    hardGate !== 'all' ||
    profile !== 'all' ||
    domain !== 'all';
  const isRefreshing =
    catalogQuery.isFetching ||
    allMetricsCountQuery.isFetching ||
    metricDomainsQuery.isFetching;

  useEffect(() => {
    if (selectedMetricId && !metrics.some((metric) => metric.id === selectedMetricId)) {
      setSelectedMetricId('');
      setDetailsDrawerOpen(false);
    }
  }, [metrics, selectedMetricId]);

  const resetFilters = () => {
    setSearchInput('');
    setGroupCode('all');
    setStatus('active');
    setHardGate('all');
    setProfile('all');
    setDomain('all');
  };

  const refreshCatalog = () => {
    void Promise.all([
      catalogQuery.refetch(),
      allMetricsCountQuery.refetch(),
      metricDomainsQuery.refetch(),
    ]);
  };

  const openCreateMetric = () => {
    setDetailsDrawerOpen(false);
    setMetricForm(defaultMetricForm(defaultGroupCode));
    setMetricModalMode('create');
  };

  const openEditMetric = () => {
    if (!selectedMetric) {
      return;
    }
    setDetailsDrawerOpen(false);
    setMetricForm(metricToForm(selectedMetric));
    // Let the drawer action click finish before mounting the next modal.
    // This prevents Fluent from treating it as an outside click on the
    // newly mounted dialog and closing the dialog immediately.
    window.setTimeout(() => setMetricModalMode('edit'), 50);
  };

  const closeMetricModal = () => {
    if (!savingMetric) {
      setMetricModalMode(null);
    }
  };

  const invalidateMetricCatalog = async () => {
    await Promise.all([
      queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'metric-catalog-search'] }),
      queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'metric-detail'] }),
      queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'metric-catalog'] }),
      queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'metric-domains-overview'] }),
    ]);
  };

  const handleSaveMetric = async (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!metricForm.code.trim() || !metricForm.name.trim() || !metricForm.groupCode.trim()) {
      toast.error('Код, название и группа обязательны');
      return;
    }

    const payload = withChangedBy({
      code: metricForm.code.trim(),
      name: metricForm.name.trim(),
      groupCode: metricForm.groupCode.trim(),
      description: metricForm.description.trim() || metricForm.name.trim(),
      whatMeasures: metricForm.whatMeasures.trim() || metricForm.description.trim() || metricForm.name.trim(),
      unit: metricForm.unit.trim() || 'ratio',
      direction: metricForm.direction,
      defaultAggregation: 'average',
      sourceType: metricForm.sourceType.trim() || 'evaluation',
      signalSource: metricForm.signalSource.trim() || metricForm.sourceType.trim() || 'manual',
      formula: metricForm.formula.trim() || metricForm.code.trim(),
      normalization: metricForm.normalization.trim() || 'min_max',
      passThreshold: numberOrUndefined(metricForm.passThreshold),
      warnThreshold: numberOrUndefined(metricForm.warnThreshold),
      failThreshold: numberOrUndefined(metricForm.failThreshold),
      defaultHardGate: metricForm.defaultHardGate,
      status: metricForm.status,
      domains: canonicalDomainCodes(csvToList(metricForm.domains)),
      profiles: csvToList(metricForm.profiles),
      tags: csvToList(metricForm.tags || metricForm.code),
      active: metricForm.status !== 'archived',
    });

    setSavingMetric(true);
    try {
      const metric = metricModalMode === 'edit' && selectedMetric
        ? (await agentOpsGovernanceApi.updateMetricDetail(selectedMetric.id, withChangedBy({
          metric: payload,
          domains: canonicalDomainCodes(csvToList(metricForm.domains)).map((code) => ({ code, name: domainLabel(code) })),
          profiles: csvToList(metricForm.profiles).map((code) => ({ code, name: displayCatalogTag(code, PROFILE_LABELS) })),
        }))).metric
        : await agentOpsGovernanceApi.createMetricDefinition(payload);
      setGroupCode(metric.groupCode || metricForm.groupCode.trim());
      setSelectedMetricId(metric.id);
      setMetricModalMode(null);
      window.setTimeout(() => setDetailsDrawerOpen(true), 0);
      await invalidateMetricCatalog();
      toast.success(metricModalMode === 'edit' ? 'Метрика обновлена' : 'Метрика создана');
    } catch (error) {
      toast.error(error instanceof Error ? error.message : 'Не удалось сохранить метрику');
    } finally {
      setSavingMetric(false);
    }
  };

  const handleMetricStatus = async (nextStatus: string) => {
    if (!selectedMetric) {
      return;
    }
    try {
      const metric = await agentOpsGovernanceApi.updateMetricStatus(selectedMetric.id, withChangedBy({
        status: nextStatus,
      }));
      setSelectedMetricId(metric.id);
      await invalidateMetricCatalog();
      toast.success('Статус метрики обновлен');
    } catch (error) {
      toast.error(error instanceof Error ? error.message : 'Не удалось обновить статус');
    }
  };

  const openRiskDashboard = (metricCode?: string | null) => {
    if (!metricCode) {
      return;
    }
    navigate(`/agentops/metrics/${encodeURIComponent(metricCode)}/risk-dashboard`);
  };

  const openMetricDetails = (metric: MetricDefinitionResponse) => {
    setSelectedMetricId(metric.id);
    setSelectedDomainCode('');
    setDetailsDrawerOpen(true);
  };

  const openMetricDomain = (domainCode?: string | null) => {
    const code = canonicalDomainCode(domainCode);
    if (!code) {
      return;
    }
    setSelectedDomainCode(code);
    setDetailsDrawerOpen(true);
  };

  const openMetricDomainWorkspace = (domainCode?: string | null) => {
    const code = canonicalDomainCode(domainCode);
    if (!code) {
      return;
    }
    navigate(`/agentops/metric-domains?domainCode=${encodeURIComponent(code)}`);
  };

  const toggleMetricFormDomain = (domainCode: string) => {
    const next = metricFormDomainCodes.includes(domainCode)
      ? metricFormDomainCodes.filter((item) => item !== domainCode)
      : [...metricFormDomainCodes, domainCode];
    setMetricForm({ ...metricForm, domains: next.join(', ') });
  };

  const catalogColumns: AppDataGridColumn<MetricDefinitionResponse>[] = [
    {
      columnId: 'metric',
      label: 'Метрика',
      minWidth: 180,
      idealWidth: 240,
      compare: (left, right) => displayMetricName(left).localeCompare(displayMetricName(right), 'ru'),
      renderCell: (metric) => (
        <div className={pageStyles.metricIdentity}>
          <Button
            appearance="transparent"
            size="small"
            className={pageStyles.metricButton}
            title={`Открыть ${displayMetricName(metric)}`}
            onClick={() => openMetricDetails(metric)}
          >
            {displayMetricName(metric)}
          </Button>
          <Text size={200} className={pageStyles.metricCode} title={metric.code}>
            {metric.code}
          </Text>
        </div>
      ),
    },
    {
      columnId: 'group',
      label: 'Группа',
      minWidth: 125,
      idealWidth: 170,
      renderCell: (metric) => (
        <MetricStatusBadge
          status={metric.groupCode}
          label={displayGroup(metric.groupName)}
          showRawStatusInTitle={false}
        />
      ),
    },
    {
      columnId: 'domains',
      label: 'Домены',
      minWidth: 140,
      idealWidth: 200,
      renderCell: (metric) => {
        const metricDomains = canonicalDomainCodes(metric.domains);
        if (!metricDomains.length) {
          return <Text size={200} className={pageStyles.mutedCellText}>Без доменов</Text>;
        }
        return (
          <div
            className={pageStyles.domainList}
            title={metricDomains.map((domainCode) => domainLabel(domainCode)).join(', ')}
          >
            {metricDomains.slice(0, 1).map((domainCode) => (
              <Button
                appearance="transparent"
                size="small"
                className={pageStyles.domainButton}
                key={domainCode}
                onClick={() => openMetricDomain(domainCode)}
                aria-label={`Показать информацию о домене ${domainLabel(domainCode)}`}
              >
                {domainLabel(domainCode)}
              </Button>
            ))}
            {metricDomains.length > 1 ? (
              <Text size={200}>+{metricDomains.length - 1}</Text>
            ) : null}
          </div>
        );
      },
    },
    {
      columnId: 'purpose',
      label: 'Назначение',
      minWidth: 185,
      idealWidth: 320,
      renderCell: (metric) => {
        const purpose = metric.whatMeasures || metric.description || 'Описание не задано';
        const source = metric.signalSource || metric.sourceType || 'Источник не задан';
        return (
          <Text
            className={pageStyles.purposeCell}
            title={`${purpose} · Источник: ${source}`}
            aria-label={`${purpose}. Источник: ${source}`}
          >
            {purpose}
          </Text>
        );
      },
    },
    {
      columnId: 'thresholds',
      label: 'Пороги',
      minWidth: 210,
      idealWidth: 250,
      renderCell: (metric) => (
        <div
          className={pageStyles.thresholdsCell}
          role="group"
          aria-label={`Проход: ${threshold(metric.passThreshold)}; предупреждение: ${threshold(metric.warnThreshold)}; критический порог: ${threshold(metric.failThreshold)}`}
          title={`Проход: ${threshold(metric.passThreshold)} · Предупреждение: ${threshold(metric.warnThreshold)} · Критический: ${threshold(metric.failThreshold)}`}
        >
          <span><i data-tone="pass" aria-hidden="true" /><b>Прох.</b>{threshold(metric.passThreshold)}</span>
          <span><i data-tone="warn" aria-hidden="true" /><b>Пред.</b>{threshold(metric.warnThreshold)}</span>
          <span><i data-tone="fail" aria-hidden="true" /><b>Крит.</b>{threshold(metric.failThreshold)}</span>
        </div>
      ),
    },
    {
      columnId: 'status',
      label: 'Статус',
      minWidth: 105,
      idealWidth: 145,
      compare: (left, right) => String(left.status ?? '').localeCompare(String(right.status ?? ''), 'ru'),
      renderCell: (metric) => (
        <div className={pageStyles.statusCell}>
          <MetricStatusBadge status={metric.status || (metric.active ? 'active' : 'archived')} />
          {metric.defaultHardGate ? (
            <Text size={200} className={pageStyles.hardGateLabel} title="Жесткое правило">Жесткое</Text>
          ) : null}
        </div>
      ),
    },
    {
      columnId: 'action',
      label: 'Риск',
      minWidth: 56,
      renderCell: (metric) => (
        <Button
          appearance="subtle"
          icon={<ArrowRight20Regular />}
          onClick={() => openRiskDashboard(metric.code)}
          aria-label={`Открыть дашборд риска для ${displayMetricName(metric)}`}
        />
      ),
    },
  ];

  return (
    <AgentOpsGovernanceTemplate
      title="Каталог метрик"
      subtitle="Единый реестр метрик оценки, порогов, источников сигналов и профилей применения."
      toolbarInHeader
      toolbar={(
        <Button appearance="primary" icon={<Add20Regular />} onClick={openCreateMetric}>
          Новая метрика
        </Button>
      )}
    >
      <AppFilterBar
        label="Фильтры каталога метрик"
        className={pageStyles.filters}
        actions={(
          <>
            {hasActiveFilters ? (
              <Button appearance="subtle" onClick={resetFilters}>
                Сбросить
              </Button>
            ) : null}
            <Button
              appearance="secondary"
              icon={<ArrowClockwise20Regular />}
              onClick={refreshCatalog}
              disabled={isRefreshing}
            >
              Обновить
            </Button>
          </>
        )}
      >
        <Field label="Поиск">
          <SearchBox
            className={pageStyles.searchBox}
            value={searchInput}
            onChange={(_, data) => setSearchInput(data.value)}
            placeholder="Название, код или описание"
          />
        </Field>
        <Field label="Группа" className={pageStyles.groupField}>
          <Select value={groupCode} onChange={(_, data) => setGroupCode(data.value)}>
            {groupOptions.map((option) => (
              <option key={option.value} value={option.value}>
                {option.label}{showGroupCounts ? ` (${option.count})` : ''}
              </option>
            ))}
          </Select>
        </Field>
        <Field label="Статус">
          <Select value={status} onChange={(_, data) => setStatus(data.value)}>
            <option value="active">Активна</option>
            <option value="draft">Черновик</option>
            <option value="deprecated">Устарела</option>
            <option value="archived">Архив</option>
            <option value="all">Все</option>
          </Select>
        </Field>
        <Field label="Жесткое правило">
          <Select value={hardGate} onChange={(_, data) => setHardGate(data.value as typeof hardGate)}>
            <option value="all">Все</option>
            <option value="true">Да</option>
            <option value="false">Нет</option>
          </Select>
        </Field>
        <Field label="Профиль">
          <Select value={profile} onChange={(_, data) => setProfile(data.value)}>
            <option value="all">Все</option>
            {profileOptions.map((facet) => (
              <option key={facet.value} value={facet.value}>
                {displayCatalogTag(facet.value, PROFILE_LABELS)}
              </option>
            ))}
          </Select>
        </Field>
        <Field label="Домен">
          <Select value={domain} onChange={(_, data) => setDomain(data.value)}>
            <option value="all">Все</option>
            {domainOptions.map((option) => (
              <option key={option.value} value={option.value}>
                {option.label}{option.count === undefined ? '' : ` (${option.count})`}
              </option>
            ))}
          </Select>
        </Field>
      </AppFilterBar>

      <div className={pageStyles.content}>
        {catalogQuery.error instanceof Error ? (
            <AppPageState
              kind="error"
              title="Не удалось загрузить каталог"
              description={catalogQuery.error.message}
              actionLabel="Повторить"
              onAction={() => void catalogQuery.refetch()}
            />
          ) : (
            <AppDataGrid
              className={pageStyles.grid}
              items={metrics}
              columns={catalogColumns}
              getRowId={(metric) => metric.id}
              getRowLabel={(metric) => `${displayMetricName(metric)}, ${metric.status}`}
              ariaLabel="Каталог метрик"
              loading={(catalogQuery.isLoading && !catalog) || (catalogQuery.isFetching && !metrics.length)}
              emptyTitle="Метрики не найдены"
              emptyDescription="Измените поисковый запрос, группу или фильтры каталога."
              onRowClick={openMetricDetails}
              pageSize={25}
              pageResetKey={`${search}:${groupCode}:${status}:${hardGate}:${profile}:${domain}`}
              responsiveCards
            />
          )}
      </div>

      <AppDetailsDrawer
        open={detailsDrawerOpen && Boolean(selectedDomainCode || selectedMetric)}
        onOpenChange={(open) => {
          if (!open) {
            setDetailsDrawerOpen(false);
            setSelectedDomainCode('');
            setSelectedMetricId('');
          }
        }}
        title={selectedDomainCode ? `Домен: ${domainLabel(selectedDomainCode)}` : selectedMetric?.name ?? 'Детали метрики'}
        ariaLabel="Детали каталога метрик"
        size="large"
      >
          {selectedDomainCode ? (
            <CatalogDomainInspector
              domainCode={selectedDomainCode}
              inspector={selectedDomainOverviewQuery.data?.inspector}
              isLoading={selectedDomainOverviewQuery.isLoading || selectedDomainOverviewQuery.isFetching}
              error={selectedDomainOverviewQuery.error instanceof Error ? selectedDomainOverviewQuery.error.message : null}
              onClose={() => {
                setDetailsDrawerOpen(false);
                setSelectedDomainCode('');
              }}
              onOpenFull={() => openMetricDomainWorkspace(selectedDomainCode)}
            />
          ) : selectedMetric ? (
            <>
              <div className={styles.metricDrawerHeader}>
                <div className={styles.cardMeta}>
                  <StatusPill value={selectedMetric.status || 'active'} />
                  <MetricStatusBadge status={selectedMetric.groupCode} label={selectedMetric.groupName} showRawStatusInTitle={false} />
                </div>
                <div className={styles.drawerActions}>
                  <Button
                    appearance="secondary"
                    icon={<Open20Regular />}
                    onClick={() => openRiskDashboard(selectedMetric.code)}
                    aria-label="Открыть дашборд риска"
                  >
                    Риск
                  </Button>
                  <Button appearance="secondary" icon={<Edit20Regular />} onClick={openEditMetric} aria-label="Редактировать метрику">
                    Изменить
                  </Button>
                  {selectedMetric.status === 'archived' || !selectedMetric.active ? (
                    <Button appearance="secondary" icon={<CheckmarkCircle20Regular />} onClick={() => handleMetricStatus('active')} aria-label="Активировать метрику">Активировать</Button>
                  ) : (
                    <Button appearance="secondary" icon={<Archive20Regular />} onClick={() => handleMetricStatus('archived')} aria-label="Архивировать метрику">Архивировать</Button>
                  )}
                </div>
              </div>

              <TabList
                selectedValue={drawerTab}
                onTabSelect={(_, data) => setDrawerTab(data.value as typeof drawerTab)}
                aria-label="Вкладки деталей метрики"
              >
                {[
                  ['overview', 'Обзор'],
                  ['thresholds', 'Пороги'],
                  ['examples', 'Примеры'],
                  ['history', 'История'],
                  ['usage', 'Использование'],
                ].map(([tab, label]) => (
                  <Tab key={tab} value={tab}>
                    {label}
                  </Tab>
                ))}
              </TabList>

              <div hidden={drawerTab !== 'overview'}>
              <section className={styles.drawerSection}>
                <h3>Описание</h3>
                <p>{selectedMetric.description || 'Описание пока не задано'}</p>
              </section>

              <section className={styles.drawerSection}>
                <h3>Что измеряет</h3>
                <p>{selectedMetric.whatMeasures || selectedMetric.description}</p>
              </section>

              <section className={styles.drawerSection}>
                <h3>Для чего используется</h3>
                <p>{displayMetricPurpose(selectedMetric, domainLabel)}</p>
              </section>

              <section className={styles.drawerSection}>
                <h3>Источники сигнала</h3>
                <p>{selectedMetric.signalSource || selectedMetric.sourceType || '-'}</p>
                {(selectedDetail?.sources ?? []).length ? (
                  <div className={styles.detailList}>
                    {selectedDetail?.sources?.map((source) => (
                      <div className={styles.detailRow} key={`${source.role}-${source.sourceCode}`}>
                        <span>{source.sourceName || source.sourceCode || source.role}</span>
                        <strong>{source.confidence == null ? source.role : `${source.role} · ${threshold(source.confidence)}`}</strong>
                      </div>
                    ))}
                  </div>
                ) : null}
              </section>

              <section className={styles.drawerSection}>
                <h3>Формула</h3>
                <div className={styles.formulaBox}>{selectedMetric.formula || selectedMetric.code}</div>
              </section>

              <div className={styles.drawerThresholdGrid}>
                <div>
                  <span>Нормализация</span>
                  <strong>{selectedMetric.normalization || '-'}</strong>
                </div>
                <div>
                  <span>Ед.</span>
                  <strong>{selectedMetric.unit || '-'}</strong>
                </div>
                <div>
                  <span>Проходной порог</span>
                  <strong className={styles.passValue}>{threshold(selectedMetric.passThreshold)}</strong>
                </div>
                <div>
                  <span>Порог предупреждения</span>
                  <strong className={styles.warnValue}>{threshold(selectedMetric.warnThreshold)}</strong>
                </div>
                <div>
                  <span>Критический порог</span>
                  <strong className={styles.failValue}>{threshold(selectedMetric.failThreshold)}</strong>
                </div>
                <div>
                  <span>Жесткое правило</span>
                  <strong>{selectedMetric.defaultHardGate ? 'Да' : 'Нет'}</strong>
                </div>
              </div>

              <section className={styles.drawerSection}>
                <h3>Используется в доменах</h3>
                <div className={styles.cardMeta}>
                  {canonicalDomainCodes(selectedMetric.domains).length ? canonicalDomainCodes(selectedMetric.domains).map((domainCode) => (
                    <Button
                      type="button"
                      className={styles.domainLinkPill}
                      key={domainCode}
                      onClick={() => openMetricDomain(domainCode)}
                      title={`Показать информацию о домене ${domainLabel(domainCode)}`}
                    >
                      <span>{domainLabel(domainCode)}</span>
                    </Button>
                  )) : <span className={styles.emptyInline}>Домены не назначены</span>}
                </div>
                {(selectedDetail?.domains ?? []).length ? (
                  <div className={styles.detailList}>
                    {selectedDetail?.domains?.map((domain) => {
                      const domainCode = canonicalDomainCode(domain.code);
                      const domainName = domainLabel(domainCode, domain.name);
                      return (
                      <div className={styles.detailRow} key={domainCode}>
                        <span>{domainName}</span>
                        <Button
                          type="button"
                          className={styles.domainInlineButton}
                          onClick={() => openMetricDomain(domainCode)}
                          title={`Показать информацию о домене ${domainName}`}
                        >
                          <span>{domainCode}</span>
                        </Button>
                      </div>
                    );
                    })}
                  </div>
                ) : null}
              </section>

              <section className={styles.drawerSection}>
                <h3>Используется в профилях</h3>
                <div className={styles.cardMeta}>
                  {(selectedMetric.profiles ?? []).slice(0, 8).map((item) => (
                    <span className={styles.groupPill} key={item}>{displayCatalogTag(item, PROFILE_LABELS)}</span>
                  ))}
                </div>
                {(selectedDetail?.profiles ?? []).length ? (
                  <div className={styles.detailList}>
                    {selectedDetail?.profiles?.map((profile) => (
                      <div className={styles.detailRow} key={profile.code}>
                        <span>{profile.name || profile.code}</span>
                        <strong>
                          {profile.weightHint == null ? '' : `${threshold(profile.weightHint, 1)}%`}
                          {profile.hardGateHint ? ' · жесткое' : ''}
                        </strong>
                      </div>
                    ))}
                  </div>
                ) : null}
                {(selectedDetail?.thresholdProfiles ?? []).length ? (
                  <div className={styles.detailList}>
                    {selectedDetail?.thresholdProfiles?.map((profile) => (
                      <div className={styles.thresholdProfileRow} key={profile.profileCode}>
                        <span>{profile.profileCode}</span>
                        <strong className={styles.passValue}>{threshold(profile.passThreshold)}</strong>
                        <strong className={styles.warnValue}>{threshold(profile.warnThreshold)}</strong>
                        <strong className={styles.failValue}>{threshold(profile.failThreshold)}</strong>
                      </div>
                    ))}
                  </div>
                ) : null}
              </section>

              <section className={styles.drawerSection}>
                <h3>Пример сценария</h3>
                <div className={styles.formulaBox}>{detailScenarioText(selectedScenario) || firstScenarioText(selectedMetric)}</div>
              </section>

              <section className={styles.drawerSection}>
                <h3>Последняя оценка</h3>
                {selectedDetail?.latestResult ? (
                  <>
                    <div className={styles.latestMetricScore}>
                      <strong>{formatScore(selectedDetail.latestResult.normalizedScore, 2)}</strong>
                      <span>{selectedDetail.latestResult.status}</span>
                      <small>{formatDateTime(selectedDetail.latestResult.calculatedAt)}</small>
                    </div>
                    <div className={styles.detailList}>
                      <div className={styles.detailRow}>
                        <span>Сборщик</span>
                        <strong>{selectedDetail.latestResult.collectorType || 'Неизвестно'}</strong>
                      </div>
                      <div className={styles.detailRow}>
                        <span>Доверие</span>
                        <strong>{threshold(selectedDetail.latestResult.sourceConfidence)}</strong>
                      </div>
                      {selectedDetail.latestResult.missingDataReason ? (
                        <div className={styles.formulaBox}>{selectedDetail.latestResult.missingDataReason}</div>
                      ) : null}
                    </div>
                  </>
                ) : (
                  <div className={styles.emptyInline}>Нет сохраненных результатов</div>
                )}
              </section>

              <section className={styles.drawerSection}>
                <h3>Тренд</h3>
                <div className={styles.drawerTrend}>
                  {(selectedDetail?.trend ?? []).map((point, index) => (
                    <span
                      key={`${point.calculatedAt ?? index}`}
                      style={{ height: `${Math.max(8, Math.min(54, Number(point.normalizedScore ?? 0) * 54))}px` }}
                      title={`${formatDateTime(point.calculatedAt)}: ${formatScore(point.normalizedScore, 2)}`}
                    />
                  ))}
                  {!selectedDetail?.trend?.length ? <div className={styles.emptyInline}>История прогонов отсутствует</div> : null}
                </div>
              </section>

              <section className={styles.drawerSection}>
                <h3>Последние изменения</h3>
                <div className={styles.eventList}>
                  {(selectedDetail?.auditHistory ?? []).slice(0, 3).map((event) => (
                    <article className={styles.formulaBox} key={event.id}>
                      {event.action} · {event.actor} · {formatDateTime(event.createdAt)}
                    </article>
                  ))}
                  {!selectedDetail?.auditHistory?.length ? <div className={styles.emptyInline}>История изменений пока пустая</div> : null}
                </div>
              </section>
              </div>

              <div hidden={drawerTab !== 'thresholds'}>
                <section className={styles.drawerSection}>
                  <h3>Эффективные пороги</h3>
                  <div className={styles.detailList}>
                    {(selectedDetail?.effectiveThresholds ?? []).map((item) => (
                      <div className={styles.thresholdProfileRow} key={`${item.profileCode}-${item.source}`}>
                        <span>{item.profileCode}</span>
                        <strong className={styles.passValue}>{threshold(item.passThreshold)}</strong>
                        <strong className={styles.warnValue}>{threshold(item.warnThreshold)}</strong>
                        <strong className={styles.failValue}>{threshold(item.failThreshold)}</strong>
                        <strong>{item.hardGate ? 'Жесткое' : item.source}</strong>
                      </div>
                    ))}
                    {!selectedDetail?.effectiveThresholds?.length ? <div className={styles.emptyInline}>Эффективные пороги пока не рассчитаны</div> : null}
                  </div>
                </section>
              </div>

              <div hidden={drawerTab !== 'examples'}>
                <section className={styles.drawerSection}>
                  <h3>Примеры</h3>
                  <div className={styles.eventList}>
                    {(selectedDetail?.examples ?? []).map((example) => (
                      <article className={styles.formulaBox} key={example.id}>
                        <strong>{example.name || example.id}</strong>
                        <div>{String(example.request ?? '')}</div>
                        <div>{String(example.expectedAnswer ?? '')}</div>
                        <small>{example.source} · {formatScore(example.score, 2)}</small>
                      </article>
                    ))}
                    {!selectedDetail?.examples?.length ? <div className={styles.emptyInline}>Примеров пока нет</div> : null}
                  </div>
                </section>
                <section className={styles.drawerSection}>
                  <h3>Сценарии</h3>
                  <div className={styles.eventList}>
                    {(selectedDetail?.scenarios ?? []).map((scenario) => (
                      <article className={styles.formulaBox} key={scenario.id || scenario.code}>
                        <strong>{scenario.name || scenario.code}</strong>
                        <div>{detailScenarioText(scenario)}</div>
                        <small>{scenario.source} · {formatScore(scenario.observedScore ?? scenario.sampleScore, 2)}</small>
                      </article>
                    ))}
                    {!selectedDetail?.scenarios?.length ? <div className={styles.emptyInline}>Сценариев пока нет</div> : null}
                  </div>
                </section>
              </div>

              <div hidden={drawerTab !== 'history'}>
                <section className={styles.drawerSection}>
                  <h3>История изменений</h3>
                  <div className={styles.eventList}>
                    {(selectedDetail?.changeHistory ?? selectedDetail?.auditHistory ?? []).map((event) => (
                      <article className={styles.formulaBox} key={event.id}>
                        <strong>{event.action}</strong>
                        <div>{event.actor} · {formatDateTime(event.createdAt)}</div>
                        {'changedFields' in event ? <small>{event.changedFields.join(', ')}</small> : null}
                      </article>
                    ))}
                    {!(selectedDetail?.changeHistory?.length || selectedDetail?.auditHistory?.length) ? <div className={styles.emptyInline}>Изменений пока нет</div> : null}
                  </div>
                </section>
              </div>

              <div hidden={drawerTab !== 'usage'}>
                <section className={styles.drawerSection}>
                  <h3>Использование</h3>
                  {selectedDetail?.usage ? (
                    <div className={styles.drawerThresholdGrid}>
                      <div><span>Модели</span><strong>{selectedDetail.usage.evaluationModelCount}</strong></div>
                      <div><span>Версии</span><strong>{selectedDetail.usage.modelVersionCount}</strong></div>
                      <div><span>Опубликовано</span><strong>{selectedDetail.usage.publishedModelVersionCount}</strong></div>
                      <div><span>Скоркарды</span><strong>{selectedDetail.usage.scorecardCount}</strong></div>
                      <div><span>Результаты</span><strong>{selectedDetail.usage.metricResultCount}</strong></div>
                      <div><span>Жесткое правило</span><strong>{selectedDetail.usage.hasHardGate ? 'Да' : 'Нет'}</strong></div>
                    </div>
                  ) : (
                    <div className={styles.emptyInline}>Данных об использовании пока нет</div>
                  )}
                </section>
                <section className={styles.drawerSection}>
                  <h3>Связанные запуски</h3>
                  <div className={styles.detailList}>
                    {(selectedDetail?.relatedRuns ?? []).map((run) => (
                      <div className={styles.detailRow} key={run.metricResultId || run.scorecardId || run.runId || run.calculatedAt}>
                        <span>{run.agentName || run.modelName || run.runId || 'Запуск'}</span>
                        <strong>{run.status} · {formatScore(run.normalizedScore, 2)}</strong>
                      </div>
                    ))}
                    {!selectedDetail?.relatedRuns?.length ? <div className={styles.emptyInline}>Связанных запусков пока нет</div> : null}
                  </div>
                </section>
              </div>
            </>
          ) : null}
      </AppDetailsDrawer>

      {metricModalMode ? (
        <AppDialog
          open
          onOpenChange={(open) => !open && closeMetricModal()}
          title={metricModalMode === 'edit' ? 'Редактировать метрику' : 'Новая метрика'}
          width={900}
          actions={(
            <>
              <Button appearance="secondary" onClick={closeMetricModal} disabled={savingMetric}>Отмена</Button>
              <Button appearance="primary" type="submit" form="metric-catalog-form" disabled={savingMetric}>
                {savingMetric ? 'Сохраняем…' : 'Сохранить'}
              </Button>
            </>
          )}
        >
          <Text>Настройте определение, источники, пороги и области применения.</Text>
          <form
            id="metric-catalog-form"
            className={`${styles.metricFormGrid} ${pageStyles.metricFormGrid}`}
            onSubmit={handleSaveMetric}
          >
              <Field label="Код" required>
                <Input value={metricForm.code} onChange={(_, data) => setMetricForm({ ...metricForm, code: data.value })} required />
              </Field>
              <Field label="Название" required>
                <Input value={metricForm.name} onChange={(_, data) => setMetricForm({ ...metricForm, name: data.value })} required />
              </Field>
              <Field label="Группа" required>
                <Select value={metricForm.groupCode} onChange={(_, data) => setMetricForm({ ...metricForm, groupCode: data.value })}>
                  {(catalog?.groups ?? []).map((group) => (
                    <option key={group.id} value={group.code}>{group.displayNameRu || group.name}</option>
                  ))}
                </Select>
              </Field>
              <Field label="Статус">
                <Select value={metricForm.status} onChange={(_, data) => setMetricForm({ ...metricForm, status: data.value })}>
                  <option value="draft">Черновик</option>
                  <option value="active">Активна</option>
                  <option value="deprecated">Устарела</option>
                  <option value="archived">Архив</option>
                </Select>
              </Field>
              <Field label="Описание" className={styles.formWide}>
                <Textarea resize="vertical" value={metricForm.description} onChange={(_, data) => setMetricForm({ ...metricForm, description: data.value })} />
              </Field>
              <Field label="Что измеряет" className={styles.formWide}>
                <Textarea resize="vertical" value={metricForm.whatMeasures} onChange={(_, data) => setMetricForm({ ...metricForm, whatMeasures: data.value })} />
              </Field>
              <Field label="Направление">
                <Select value={metricForm.direction} onChange={(_, data) => setMetricForm({ ...metricForm, direction: data.value })}>
                  <option value="higher_is_better">Чем выше, тем лучше</option>
                  <option value="lower_is_better">Чем ниже, тем лучше</option>
                </Select>
              </Field>
              <Field label="Единица">
                <Input value={metricForm.unit} onChange={(_, data) => setMetricForm({ ...metricForm, unit: data.value })} />
              </Field>
              <Field label="Источник">
                <Input value={metricForm.signalSource} onChange={(_, data) => setMetricForm({ ...metricForm, signalSource: data.value })} />
              </Field>
              <Field label="Формула">
                <Input value={metricForm.formula} onChange={(_, data) => setMetricForm({ ...metricForm, formula: data.value })} />
              </Field>
              <Field label="Проходной порог">
                <Input type="number" step="any" value={metricForm.passThreshold} onChange={(_, data) => setMetricForm({ ...metricForm, passThreshold: data.value })} />
              </Field>
              <Field label="Порог предупреждения">
                <Input type="number" step="any" value={metricForm.warnThreshold} onChange={(_, data) => setMetricForm({ ...metricForm, warnThreshold: data.value })} />
              </Field>
              <Field label="Критический порог">
                <Input type="number" step="any" value={metricForm.failThreshold} onChange={(_, data) => setMetricForm({ ...metricForm, failThreshold: data.value })} />
              </Field>
              <Field label="Нормализация">
                <Input value={metricForm.normalization} onChange={(_, data) => setMetricForm({ ...metricForm, normalization: data.value })} />
              </Field>
              <Field label="Домены" className={styles.formWide}>
                {registeredDomainOptions.length ? (
                  <div className={styles.domainPickerGrid}>
                    {registeredDomainOptions.map((option) => {
                      const selected = metricFormDomainCodes.includes(option.value);
                      return (
                        <Button
                          appearance={selected ? 'primary' : 'secondary'}
                          size="small"
                          key={option.value}
                          aria-pressed={selected}
                          onClick={() => toggleMetricFormDomain(option.value)}
                        >
                          <span>{option.label}</span>
                          <small>{option.value}</small>
                        </Button>
                      );
                    })}
                  </div>
                ) : null}
                <Input
                  aria-label="Коды доменов"
                  value={metricForm.domains}
                  onChange={(_, data) => setMetricForm({ ...metricForm, domains: data.value })}
                  placeholder="customer-support, security"
                />
              </Field>
              <Field label="Профили" className={styles.formWide}>
                <Input value={metricForm.profiles} onChange={(_, data) => setMetricForm({ ...metricForm, profiles: data.value })} />
              </Field>
              <Field label="Теги" className={styles.formWide}>
                <Input value={metricForm.tags} onChange={(_, data) => setMetricForm({ ...metricForm, tags: data.value })} />
              </Field>
              <Checkbox
                className={styles.formWide}
                checked={metricForm.defaultHardGate}
                onChange={(_, data) => setMetricForm({ ...metricForm, defaultHardGate: data.checked === true })}
                label="Жесткое правило"
              />
          </form>
        </AppDialog>
      ) : null}
    </AgentOpsGovernanceTemplate>
  );
};
