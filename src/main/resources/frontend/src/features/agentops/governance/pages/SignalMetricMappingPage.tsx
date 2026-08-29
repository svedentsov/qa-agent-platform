import React, { useMemo, useState } from 'react';
import toast from 'react-hot-toast';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Button, Checkbox, Field, Input, SearchBox, Select } from '../components/GovernanceControls';
import { Edit3, GitBranch, Plus } from 'lucide-react';
import { FilterBar } from '../components/molecules/FilterBar';
import { KpiTile } from '../components/molecules/KpiTile';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import { agentOpsGovernanceApi } from '../api/agentOpsGovernanceApi';
import {
  MetricDefinitionResponse,
  RawSignalSummaryDto,
  SignalMetricMappingRowDto,
  SignalMetricMappingSelectedChainDto,
} from '../types';
import { withChangedBy } from '../utils/currentActor';
import {
  useEvaluationModels,
  useMetricCatalogSearch,
  useRawSignalRegistry,
  useSignalMetricMappingFilters,
  useSignalMetricMappings,
} from '../hooks/useAgentOpsGovernanceQueries';
import { canonicalDomainCode, displayDomainName } from '../utils/metricDomains';
import { GovernanceDataGrid, type GovernanceDataGridColumn } from '../components/GovernanceSurfaces';
import { GovernanceDetailsDrawer } from '../components/GovernanceSurfaces';
import { GovernanceDialog } from '../components/GovernanceSurfaces';
import styles from '../styles/AgentOpsGovernance.module.css';

type MappingModalMode = 'create' | 'edit' | null;

const filterValue = (value: string): string | undefined => {
  const trimmed = value.trim();
  return trimmed && trimmed !== 'all' ? trimmed : undefined;
};

const formatDecimal = (value?: number | null, digits = 4): string => {
  if (value === undefined || value === null || Number.isNaN(value)) {
    return '-';
  }
  return new Intl.NumberFormat('ru-RU', {
    maximumFractionDigits: digits,
  }).format(value);
};

const formatWeight = (value?: number | null): string => {
  if (value === undefined || value === null || Number.isNaN(value)) {
    return '-';
  }
  return value <= 1 ? value.toFixed(2) : (value / 100).toFixed(2);
};

const formatBandRange = (min?: number | null, max?: number | null): string => {
  if (min === undefined || min === null) {
    return `≤ ${formatDecimal(max)}`;
  }
  if (max === undefined || max === null) {
    return `> ${formatDecimal(min)}`;
  }
  return `${formatDecimal(min)} - ${formatDecimal(max)}`;
};

const statusTone = (status?: string | null): string => {
  const normalized = status?.toLowerCase() ?? '';
  if (normalized.includes('fail')) {
    return styles.riskBadgeHigh;
  }
  if (normalized.includes('warn')) {
    return styles.riskBadgeMedium;
  }
  if (normalized.includes('pass')) {
    return styles.riskBadgeLow;
  }
  return styles.relationBadgeNeutral;
};

const statusLabel = (status?: string | null): string => {
  const normalized = status?.toLowerCase() ?? '';
  if (normalized.includes('fail')) {
    return 'Провалено';
  }
  if (normalized.includes('warn')) {
    return 'Требует внимания';
  }
  if (normalized.includes('pass')) {
    return 'Пройдено';
  }
  if (normalized.includes('no_data')) {
    return 'Нет данных';
  }
  return status || 'Нет данных';
};

const impactTone = (level?: string | null): string => {
  if (level === 'high') {
    return styles.riskBadgeHigh;
  }
  if (level === 'medium') {
    return styles.riskBadgeMedium;
  }
  return styles.riskBadgeLow;
};

const METRIC_GROUP_LABELS: Record<string, string> = {
  efficiency: 'Эффективность',
  performance: 'Производительность',
  quality: 'Качество',
  reliability: 'Надежность',
};

const METRIC_LABELS: Record<string, string> = {
  citation_coverage: 'Покрытие цитатами',
  cost_per_run_usd: 'Стоимость запуска',
  determinism: 'Детерминированность',
  hallucination_risk: 'Риск галлюцинаций',
  p95_latency_sec: 'P95 задержка',
  traceability_completeness: 'Полнота трассируемости',
};

const lifecycleStatusLabel = (status?: string | null): string => {
  switch (status?.toLowerCase()) {
    case 'active':
      return 'Активный';
    case 'inactive':
      return 'Неактивный';
    case 'archived':
      return 'Архивный';
    case 'draft':
      return 'Черновик';
    default:
      return status || '-';
  }
};

const localizeByCode = (value: string | undefined | null, dictionary: Record<string, string>): string => {
  if (!value) {
    return '-';
  }
  return dictionary[value.trim().toLowerCase()] ?? value;
};

const domainLabel = (value?: string | null, fallback?: string | null): string => displayDomainName(value, fallback) || '-';

const metricGroupLabel = (value?: string | null): string => localizeByCode(value, METRIC_GROUP_LABELS);

const metricNameLabel = (code?: string | null, name?: string | null): string =>
  code ? (METRIC_LABELS[code.trim().toLowerCase()] ?? name ?? code) : name ?? '-';

const signalOptionLabel = (signal: RawSignalSummaryDto): string =>
  `${signal.displayName || signal.code} · ${signal.code}`;

const metricOptionLabel = (metric: MetricDefinitionResponse): string =>
  `${metricNameLabel(metric.code, metric.name)} · ${metric.code}`;

const chainStepTypeLabel = (type?: string | null): string => {
  switch (type) {
    case 'raw_signal':
      return 'Сырой сигнал';
    case 'derived_signal':
      return 'Производный сигнал';
    case 'final_metric':
      return 'Итоговая метрика';
    default:
      return type || 'Шаг цепочки';
  }
};

const selectedSignalForRow = (row?: SignalMetricMappingRowDto | null): string =>
  row?.derivedSignal?.id ?? row?.rawSignals?.[0]?.id ?? '';

const selectedMetricForRow = (row?: SignalMetricMappingRowDto | null): string =>
  row?.finalMetric?.id ?? '';

export const SignalMetricMappingPage: React.FC = () => {
  const queryClient = useQueryClient();
  const [query, setQuery] = useState('');
  const [metricGroup, setMetricGroup] = useState('all');
  const [domain, setDomain] = useState('all');
  const [status, setStatus] = useState('all');
  const [includeInactive, setIncludeInactive] = useState(false);
  const [modelVersionId, setModelVersionId] = useState('');
  const [selectedMappingId, setSelectedMappingId] = useState('');
  const [detailsDrawerOpen, setDetailsDrawerOpen] = useState(false);
  const [modalMode, setModalMode] = useState<MappingModalMode>(null);
  const [signalSearch, setSignalSearch] = useState('');
  const [metricSearch, setMetricSearch] = useState('');
  const [selectedSignalId, setSelectedSignalId] = useState('');
  const [selectedMetricId, setSelectedMetricId] = useState('');
  const [mappingRole, setMappingRole] = useState('primary');
  const [mappingConfidence, setMappingConfidence] = useState('0.95');

  const mappingQuery = useMemo(
    () => ({
      query: filterValue(query),
      metricGroup: filterValue(metricGroup),
      domain: filterValue(canonicalDomainCode(domain)),
      status: filterValue(status),
      includeInactive,
      modelVersionId: filterValue(modelVersionId),
      selectedMappingId: filterValue(selectedMappingId),
      offset: 0,
      limit: 200,
      sort: 'metric',
    }),
    [domain, includeInactive, metricGroup, modelVersionId, query, selectedMappingId, status]
  );

  const mappingsQuery = useSignalMetricMappings(mappingQuery);
  const filtersQuery = useSignalMetricMappingFilters(filterValue(modelVersionId));
  const modelsQuery = useEvaluationModels();
  const signalOptionsQuery = useRawSignalRegistry({
    query: filterValue(signalSearch),
    status: 'active',
    offset: 0,
    limit: 100,
    sort: 'code',
  });
  const metricOptionsQuery = useMetricCatalogSearch({
    query: filterValue(metricSearch),
    status: 'active',
    offset: 0,
    limit: 100,
    sort: 'code',
  });

  const data = mappingsQuery.data;
  const filters = data?.filters ?? filtersQuery.data;
  const selectedChain = data?.selectedChain ?? null;
  const effectiveSelectedMappingId = selectedMappingId || selectedChain?.mappingId || '';
  const selectedRow = data?.items.find((row) => row.mappingId === effectiveSelectedMappingId) ?? data?.items[0] ?? null;

  const openCreateModal = () => {
    setModalMode('create');
    setSelectedSignalId('');
    setSelectedMetricId('');
    setMappingRole('primary');
    setMappingConfidence('0.95');
  };

  const openEditModal = () => {
    if (!selectedRow) {
      return;
    }
    setModalMode('edit');
    setSelectedSignalId(selectedSignalForRow(selectedRow));
    setSelectedMetricId(selectedMetricForRow(selectedRow));
    setMappingRole('primary');
    setMappingConfidence('0.95');
  };

  const closeModal = () => {
    setModalMode(null);
    setSignalSearch('');
    setMetricSearch('');
  };

  const saveMappingMutation = useMutation({
    mutationFn: async () => {
      const confidence = Number(mappingConfidence);
      const detail = await agentOpsGovernanceApi.getRawSignalDetail(selectedSignalId);
      const links = detail.metrics
        .filter((metric) => metric.metricId && metric.metricId !== selectedMetricId)
        .map((metric) => ({
          metricId: metric.metricId,
          role: metric.role ?? 'primary',
          confidence: metric.confidence ?? null,
        }));
      links.push({
        metricId: selectedMetricId,
        role: mappingRole,
        confidence: Number.isFinite(confidence) ? Math.min(Math.max(confidence, 0), 1) : 0.95,
      });
      await agentOpsGovernanceApi.updateSignalMetricLinks(selectedSignalId, withChangedBy({
        links,
      }));
    },
    onSuccess: async () => {
      toast.success(modalMode === 'edit' ? 'Маппинг обновлен' : 'Маппинг добавлен');
      closeModal();
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'signal-metric-mappings'] }),
        queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'raw-signals'] }),
      ]);
    },
    onError: (error) => {
      toast.error(error instanceof Error ? error.message : 'Не удалось сохранить маппинг');
    },
  });

  const canSaveMapping = Boolean(selectedSignalId && selectedMetricId && mappingRole.trim() && !saveMappingMutation.isPending);
  const signalOptions = signalOptionsQuery.data?.items ?? [];
  const metricOptions = metricOptionsQuery.data?.items ?? [];
  const mappingColumns: GovernanceDataGridColumn<SignalMetricMappingRowDto>[] = [
    {
      columnId: 'signals',
      label: 'Цепочка сигналов',
      minWidth: 230,
      renderCell: (row) => (
        <div className={styles.metricNameCell}>
          <div className={styles.mappingCodeList}>
            {row.rawSignals.map((signal) => (
              <span key={signal.code} className={styles.signalPill}>{signal.code}</span>
            ))}
          </div>
          <span>→ {row.derivedSignal?.code ?? 'без производного сигнала'}</span>
        </div>
      ),
    },
    {
      columnId: 'metric',
      label: 'Итоговая метрика',
      minWidth: 220,
      compare: (a, b) => metricNameLabel(a.finalMetric.code, a.finalMetric.name)
        .localeCompare(metricNameLabel(b.finalMetric.code, b.finalMetric.name), 'ru'),
      renderCell: (row) => (
        <div className={styles.metricNameCell}>
          <strong className={styles.metricName}>{metricNameLabel(row.finalMetric.code, row.finalMetric.name)}</strong>
          <span className={styles.metricCode}>{row.finalMetric.code}</span>
          <small>{metricGroupLabel(row.metricGroup?.name ?? row.metricGroup?.code)}</small>
        </div>
      ),
    },
    {
      columnId: 'calculation',
      label: 'Преобразование',
      minWidth: 230,
      renderCell: (row) => (
        <div className={styles.metricNameCell}>
          <strong>{row.transformation?.label ?? row.transformation?.type ?? 'Без преобразования'}</strong>
          <span className={styles.mappingFormulaCell}>{row.formula ?? 'Формула не задана'}</span>
        </div>
      ),
    },
    {
      columnId: 'scope',
      label: 'Вес и домены',
      minWidth: 180,
      compare: (a, b) => (a.weight ?? 0) - (b.weight ?? 0),
      renderCell: (row) => (
        <div className={styles.metricNameCell}>
          <strong>Вес {formatWeight(row.weight)}</strong>
          <span>{row.domains.map((item) => domainLabel(item)).join(', ') || 'Домены не назначены'}</span>
        </div>
      ),
    },
    {
      columnId: 'impact',
      label: 'Влияние и действия',
      minWidth: 240,
      renderCell: (row) => (
        <div className={styles.metricNameCell}>
          <span className={impactTone(row.hardGateImpact?.level)}>
            {row.hardGateImpact?.label ?? 'Низкое'}
          </span>
          <span>{row.hardGateImpact?.effect ?? 'Нет блокирующего влияния'}</span>
          <Button
            appearance="subtle"
            onClick={() => {
              setSelectedMappingId(row.mappingId);
              setDetailsDrawerOpen(true);
            }}
          >
            Открыть детали «{metricNameLabel(row.finalMetric.code, row.finalMetric.name)}»
          </Button>
        </div>
      ),
    },
  ];

  return (
    <AgentOpsGovernanceTemplate
      title="Маппинг сигналов → метрик"
      subtitle="Как сырые сигналы преобразуются в производные сигналы и итоговые метрики, влияющие на оценку агента."
      toolbar={
        <>
          <Button appearance="secondary" icon={<Edit3 size={16} />} onClick={openEditModal} disabled={!selectedRow}>
            Редактировать
          </Button>
          <Button appearance="primary" icon={<Plus size={16} />} onClick={openCreateModal}>
            Добавить маппинг
          </Button>
        </>
      }
    >
      <FilterBar isRefreshing={mappingsQuery.isFetching} onRefresh={() => void mappingsQuery.refetch()}>
        <Field label="Поиск" className={styles.filterControl}>
          <SearchBox
            aria-label="Поиск"
            value={query}
            onChange={(_, data) => setQuery(data.value)}
            placeholder="Сигнал, метрика, формула"
          />
        </Field>
        <Field label="Модель" className={styles.filterControl}>
          <Select value={modelVersionId} onChange={(event) => setModelVersionId(event.target.value)}>
            <option value="">Авто / опубликованная</option>
            {(modelsQuery.data ?? [])
              .filter((model) => model.publishedVersionId || model.draftVersionId)
              .map((model) => (
                <option key={model.id} value={model.publishedVersionId ?? model.draftVersionId ?? ''}>
                  {model.name}
                </option>
              ))}
          </Select>
        </Field>
        <Field label="Группа метрик" className={styles.filterControl}>
          <Select value={metricGroup} onChange={(event) => setMetricGroup(event.target.value)}>
            <option value="all">Все</option>
            {(filters?.metricGroups ?? []).map((facet) => (
              <option key={facet.value} value={facet.value}>
                {metricGroupLabel(facet.label || facet.value)} ({facet.count})
              </option>
            ))}
          </Select>
        </Field>
        <Field label="Домен" className={styles.filterControl}>
          <Select value={domain} onChange={(event) => setDomain(event.target.value)}>
            <option value="all">Все</option>
            {(filters?.domains ?? []).map((facet) => (
              <option key={canonicalDomainCode(facet.value)} value={canonicalDomainCode(facet.value)}>
                {domainLabel(facet.value, facet.label)} ({facet.count})
              </option>
            ))}
          </Select>
        </Field>
        <Field label="Статус" className={styles.filterControl}>
          <Select value={status} onChange={(event) => setStatus(event.target.value)}>
            <option value="all">Все</option>
            {(filters?.statuses ?? []).map((facet) => (
              <option key={facet.value} value={facet.value}>
                {lifecycleStatusLabel(facet.label || facet.value)} ({facet.count})
              </option>
            ))}
          </Select>
        </Field>
        <Checkbox
            className={styles.metricRelationsToggle}
            checked={includeInactive}
            onChange={(_, data) => setIncludeInactive(Boolean(data.checked))}
            label="Показывать неактивные"
        />
      </FilterBar>

      <div className={styles.kpiGrid}>
        <KpiTile title="Всего строк" value={String(data?.summary.totalMappings ?? 0)} meta="сырой → производный → метрика" />
        <KpiTile title="Активные" value={String(data?.summary.activeMappings ?? 0)} meta="доступны в оценке" />
        <KpiTile title="Блокирующие пороги" value={String(data?.summary.hardGateMappings ?? 0)} meta="могут остановить оценку" />
        <KpiTile title="Суммарный вес" value={formatWeight(data?.summary.totalWeight)} meta="по текущей модели" />
      </div>

      <div>
        <section className={styles.panel}>
          <div className={styles.panelHeader}>
            <div>
              <h2 className={styles.panelTitle}>Цепочки преобразований</h2>
              <p className={styles.panelSubtitle}>
                {data?.pageMeta.total ?? 0} найдено, {data?.pageMeta.returned ?? 0} показано
              </p>
            </div>
          </div>

          {mappingsQuery.error instanceof Error ? (
            <div className={styles.emptyState}>{mappingsQuery.error.message}</div>
          ) : (
            <GovernanceDataGrid
              items={data?.items ?? []}
              columns={mappingColumns}
              getRowId={(row) => row.mappingId}
              getRowLabel={(row) => `${metricNameLabel(row.finalMetric.code, row.finalMetric.name)}: ${row.rawSignals.map((signal) => signal.code).join(', ')}`}
              ariaLabel="Маппинги сигналов и метрик"
              loading={mappingsQuery.isLoading}
              emptyTitle="Маппинги не найдены"
              emptyDescription="Измените фильтры или добавьте новый маппинг."
              onRowClick={(row) => {
                setSelectedMappingId(row.mappingId);
                setDetailsDrawerOpen(true);
              }}
              getRowProps={(row) => ({
                className: effectiveSelectedMappingId === row.mappingId ? styles.selectedTableRow : undefined,
              })}
              pageSize={25}
              pageResetKey={`${query}:${modelVersionId}:${metricGroup}:${domain}:${status}:${includeInactive}`}
              responsiveCards
            />
          )}
        </section>
      </div>

      {detailsDrawerOpen ? (
        <GovernanceDetailsDrawer
          open
          onOpenChange={(open) => {
            if (!open) {
              setDetailsDrawerOpen(false);
              setSelectedMappingId('');
            }
          }}
          title={selectedChain ? `Цепочка ${selectedChain.mappingId}` : 'Детали маппинга'}
          ariaLabel="Детали маппинга сигналов и метрик"
          size="large"
          actions={selectedRow ? (
            <Button
              appearance="primary"
              icon={<Edit3 size={16} />}
              onClick={() => {
                setDetailsDrawerOpen(false);
                window.setTimeout(openEditModal, 0);
              }}
            >
              Редактировать маппинг
            </Button>
          ) : undefined}
        >
          {selectedChain ? (
            <SignalMetricMappingDetails chain={selectedChain} />
          ) : (
            <div className={styles.emptyState}>Загружаем выбранную цепочку…</div>
          )}
        </GovernanceDetailsDrawer>
      ) : null}

      {modalMode ? (
        <GovernanceDialog
          open
          onOpenChange={(open) => !open && !saveMappingMutation.isPending && closeModal()}
          title={modalMode === 'edit' ? 'Редактировать маппинг' : 'Добавить маппинг'}
          width={760}
          actions={(
            <>
              <Button appearance="secondary" onClick={closeModal} disabled={saveMappingMutation.isPending}>
                Отмена
              </Button>
              <Button appearance="primary" type="submit" form="signal-metric-mapping-form" disabled={!canSaveMapping}>
                {saveMappingMutation.isPending ? 'Сохраняем…' : 'Сохранить'}
              </Button>
            </>
          )}
        >
          <p>Свяжите существующий сигнал с финальной метрикой.</p>
          <form
            id="signal-metric-mapping-form"
            className={styles.metricFormGrid}
            onSubmit={(event) => {
              event.preventDefault();
              if (canSaveMapping) {
                saveMappingMutation.mutate();
              }
            }}
          >
              <Field label="Поиск сигнала">
                <SearchBox
                  value={signalSearch}
                  onChange={(_, data) => setSignalSearch(data.value)}
                  placeholder="hallucination_rate"
                />
              </Field>
              <Field label="Сигнал" required>
                <Select value={selectedSignalId} onChange={(event) => setSelectedSignalId(event.target.value)} required>
                  <option value="">Выберите сигнал</option>
                  {signalOptions.map((signal) => (
                    <option key={signal.id} value={signal.id}>
                      {signalOptionLabel(signal)}
                    </option>
                  ))}
                </Select>
              </Field>
              <Field label="Поиск метрики">
                <SearchBox
                  value={metricSearch}
                  onChange={(_, data) => setMetricSearch(data.value)}
                  placeholder="hallucination_risk"
                />
              </Field>
              <Field label="Метрика" required>
                <Select value={selectedMetricId} onChange={(event) => setSelectedMetricId(event.target.value)} required>
                  <option value="">Выберите метрику</option>
                  {metricOptions.map((metric) => (
                    <option key={metric.id} value={metric.id}>
                      {metricOptionLabel(metric)}
                    </option>
                  ))}
                  {selectedRow?.finalMetric.id && !metricOptions.some((metric) => metric.id === selectedRow.finalMetric.id) ? (
                    <option value={selectedRow.finalMetric.id}>{metricNameLabel(selectedRow.finalMetric.code, selectedRow.finalMetric.name)} · {selectedRow.finalMetric.code}</option>
                  ) : null}
                </Select>
              </Field>
              <Field label="Роль" required>
                <Select value={mappingRole} onChange={(event) => setMappingRole(event.target.value)} required>
                  <option value="primary">Основная</option>
                  <option value="supporting">Поддерживающая</option>
                  <option value="derived">Производная</option>
                </Select>
              </Field>
              <Field label="Доверие" hint="Значение от 0 до 1">
                <Input
                  type="number"
                  min="0"
                  max="1"
                  step="0.01"
                  value={mappingConfidence}
                  onChange={(event) => setMappingConfidence(event.target.value)}
                />
              </Field>
          </form>
        </GovernanceDialog>
      ) : null}
    </AgentOpsGovernanceTemplate>
  );
};

interface DetailsProps {
  chain?: SignalMetricMappingSelectedChainDto | null;
}

const SignalMetricMappingDetails: React.FC<DetailsProps> = ({ chain }) => {
  if (!chain) {
    return null;
  }

  const scoreStatus = chain.scoreImpact?.status ?? 'NO_DATA';
  const parameters = Object.entries(chain.runExample?.parameters ?? {});

  return (
    <div>
      <div className={styles.metricDrawerHeader}>
        <div>
          <h2>Выбранная цепочка</h2>
          <span className={styles.metricCode}>{chain.mappingId}</span>
        </div>
        <GitBranch size={18} />
      </div>

      <section className={styles.drawerSection}>
        <h3>Цепочка</h3>
        <div className={styles.mappingChain}>
          {chain.chain.map((step, index) => (
            <React.Fragment key={`${step.type}-${step.code}`}>
              <span className={styles.mappingChainStep}>
                <strong>{step.code}</strong>
                <small>{step.label ?? chainStepTypeLabel(step.type)}</small>
              </span>
              {index < chain.chain.length - 1 ? <span className={styles.mappingArrow}>→</span> : null}
            </React.Fragment>
          ))}
        </div>
      </section>

      <section className={styles.drawerSection}>
        <h3>Точное уравнение</h3>
        <div className={styles.mappingEquation}>{chain.equation ?? '-'}</div>
      </section>

      <section className={styles.drawerSection}>
        <h3>Пример прогона</h3>
        <div className={styles.detailList}>
          {parameters.length === 0 ? (
            <div className={styles.emptyInline}>{chain.runExample?.missingReason ?? 'Нет значений параметров'}</div>
          ) : (
            parameters.map(([key, value]) => (
              <div key={key} className={styles.detailRow}>
                <span>{key}</span>
                <strong>{formatDecimal(value)}</strong>
              </div>
            ))
          )}
          <div className={styles.detailRow}>
            <span>{chain.mappingId.split('__')[0]}</span>
            <strong>
              {formatDecimal(chain.runExample?.value)} {chain.runExample?.unit ?? ''}
            </strong>
          </div>
        </div>
      </section>

      <section className={styles.drawerSection}>
        <h3>Пороги и правила</h3>
        <div className={styles.mappingBandGrid}>
          {chain.thresholdBands.map((band) => (
            <div
              key={band.code}
              className={`${styles.mappingBand} ${band.matched ? styles.mappingBandMatched : ''}`}
            >
              <span>{formatBandRange(band.minInclusive, band.maxInclusive)}</span>
              <strong>{band.label}</strong>
              <small>{band.hardGate ? 'Блокирующий порог' : `${formatDecimal(band.scoreImpactPercent, 0)}% вклада`}</small>
            </div>
          ))}
        </div>
      </section>

      <section className={styles.drawerSection}>
        <h3>Как влияет на итоговый балл</h3>
        <div className={styles.latestMetricScore}>
          <strong>{formatDecimal(chain.scoreImpact?.impactDelta)}</strong>
          <span className={statusTone(scoreStatus)}>{statusLabel(scoreStatus)}</span>
          <small>
            Вклад {formatDecimal(chain.scoreImpact?.contribution)} из {formatDecimal(chain.scoreImpact?.maxContribution)}
          </small>
        </div>
        {chain.meaning ? <p className={styles.relationExplanation}>{chain.meaning}</p> : null}
      </section>

      <section className={styles.drawerSection}>
        <h3>Рекомендации</h3>
        <ul className={styles.relationList}>
          {chain.recommendations.map((item) => (
            <li key={item}>{item}</li>
          ))}
        </ul>
      </section>
    </div>
  );
};
