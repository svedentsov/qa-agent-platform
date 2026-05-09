import React, { useMemo, useState } from 'react';
import toast from 'react-hot-toast';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Edit3, GitBranch, Plus, Search, X } from 'lucide-react';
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

const DOMAIN_LABELS: Record<string, string> = {
  agent: 'Агенты',
  compliance: 'Комплаенс',
  finops: 'Финансы',
  infra: 'Инфраструктура',
  knowledge: 'Знания',
  qa: 'Тестирование',
  safety: 'Безопасность',
  ux: 'Пользовательский опыт',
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

const domainLabel = (value: string): string => localizeByCode(value, DOMAIN_LABELS);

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
      domain: filterValue(domain),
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
  const effectiveSelectedMappingId = selectedChain?.mappingId ?? selectedMappingId;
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

  return (
    <AgentOpsGovernanceTemplate
      title="Маппинг сигналов → метрик"
      subtitle="Как сырые сигналы преобразуются в производные сигналы и итоговые метрики, влияющие на оценку агента."
      toolbar={
        <>
          <button type="button" className={styles.secondaryButton} onClick={openEditModal} disabled={!selectedRow}>
            <Edit3 size={16} />
            Редактировать
          </button>
          <button type="button" className={styles.primaryButton} onClick={openCreateModal}>
            <Plus size={16} />
            Добавить маппинг
          </button>
        </>
      }
    >
      <FilterBar isRefreshing={mappingsQuery.isFetching} onRefresh={() => void mappingsQuery.refetch()}>
        <label className={styles.filterControl}>
          Поиск
          <span className={styles.inputWithIcon}>
            <Search size={15} />
            <input
              className={styles.input}
              value={query}
              onChange={(event) => setQuery(event.target.value)}
              placeholder="Сигнал, метрика, формула"
            />
          </span>
        </label>
        <label className={styles.filterControl}>
          Модель
          <select className={styles.select} value={modelVersionId} onChange={(event) => setModelVersionId(event.target.value)}>
            <option value="">Авто / опубликованная</option>
            {(modelsQuery.data ?? [])
              .filter((model) => model.publishedVersionId || model.draftVersionId)
              .map((model) => (
                <option key={model.id} value={model.publishedVersionId ?? model.draftVersionId ?? ''}>
                  {model.name}
                </option>
              ))}
          </select>
        </label>
        <label className={styles.filterControl}>
          Группа метрик
          <select className={styles.select} value={metricGroup} onChange={(event) => setMetricGroup(event.target.value)}>
            <option value="all">Все</option>
            {(filters?.metricGroups ?? []).map((facet) => (
              <option key={facet.value} value={facet.value}>
                {metricGroupLabel(facet.label || facet.value)} ({facet.count})
              </option>
            ))}
          </select>
        </label>
        <label className={styles.filterControl}>
          Домен
          <select className={styles.select} value={domain} onChange={(event) => setDomain(event.target.value)}>
            <option value="all">Все</option>
            {(filters?.domains ?? []).map((facet) => (
              <option key={facet.value} value={facet.value}>
                {domainLabel(facet.label || facet.value)} ({facet.count})
              </option>
            ))}
          </select>
        </label>
        <label className={styles.filterControl}>
          Статус
          <select className={styles.select} value={status} onChange={(event) => setStatus(event.target.value)}>
            <option value="all">Все</option>
            {(filters?.statuses ?? []).map((facet) => (
              <option key={facet.value} value={facet.value}>
                {lifecycleStatusLabel(facet.label || facet.value)} ({facet.count})
              </option>
            ))}
          </select>
        </label>
        <label className={`${styles.switchLabel} ${styles.metricRelationsToggle}`}>
          <input
            type="checkbox"
            checked={includeInactive}
            onChange={(event) => setIncludeInactive(event.target.checked)}
          />
          Показывать неактивные
        </label>
      </FilterBar>

      <div className={styles.kpiGrid}>
        <KpiTile title="Всего строк" value={String(data?.summary.totalMappings ?? 0)} meta="сырой → производный → метрика" />
        <KpiTile title="Активные" value={String(data?.summary.activeMappings ?? 0)} meta="доступны в оценке" />
        <KpiTile title="Блокирующие пороги" value={String(data?.summary.hardGateMappings ?? 0)} meta="могут остановить оценку" />
        <KpiTile title="Суммарный вес" value={formatWeight(data?.summary.totalWeight)} meta="по текущей модели" />
      </div>

      <div className={styles.signalMappingLayout}>
        <section className={styles.panel}>
          <div className={styles.panelHeader}>
            <div>
              <h2 className={styles.panelTitle}>Цепочки преобразований</h2>
              <p className={styles.panelSubtitle}>
                {data?.pageMeta.total ?? 0} найдено, {data?.pageMeta.returned ?? 0} показано
              </p>
            </div>
          </div>

          {mappingsQuery.isLoading ? (
            <div className={styles.emptyState}>Загрузка маппингов...</div>
          ) : mappingsQuery.error instanceof Error ? (
            <div className={styles.emptyState}>{mappingsQuery.error.message}</div>
          ) : (
            <div className={styles.tableWrap}>
              <table className={`${styles.dataTable} ${styles.signalMetricMappingTable}`}>
                <thead>
                  <tr>
                    <th>Сырой сигнал</th>
                    <th>Преобразование</th>
                    <th>Производный сигнал</th>
                    <th>Формула</th>
                    <th>Итоговая метрика</th>
                    <th>Группа метрик</th>
                    <th>Вес</th>
                    <th>Домены</th>
                    <th>Влияние блокирующего порога</th>
                  </tr>
                </thead>
                <tbody>
                  {(data?.items ?? []).length === 0 ? (
                    <tr>
                      <td colSpan={9}>
                        <div className={styles.emptyInline}>Маппинги не найдены</div>
                      </td>
                    </tr>
                  ) : (
                    data?.items.map((row) => (
                      <tr
                        key={row.mappingId}
                        className={effectiveSelectedMappingId === row.mappingId ? styles.selectedTableRow : undefined}
                        onClick={() => setSelectedMappingId(row.mappingId)}
                      >
                        <td>
                          <div className={styles.mappingCodeList}>
                            {row.rawSignals.map((signal) => (
                              <span key={signal.code} className={styles.signalPill}>{signal.code}</span>
                            ))}
                          </div>
                        </td>
                        <td>{row.transformation?.label ?? row.transformation?.type ?? '-'}</td>
                        <td>
                          {row.derivedSignal ? (
                            <span className={styles.signalPill}>{row.derivedSignal.code}</span>
                          ) : (
                            <span className={styles.emptyInline}>Без производного сигнала</span>
                          )}
                        </td>
                        <td className={styles.mappingFormulaCell}>{row.formula ?? '-'}</td>
                        <td>
                          <div className={styles.metricNameCell}>
                            <span className={styles.metricName}>{metricNameLabel(row.finalMetric.code, row.finalMetric.name)}</span>
                            <span className={styles.metricCode}>{row.finalMetric.code}</span>
                          </div>
                        </td>
                        <td>{metricGroupLabel(row.metricGroup?.name ?? row.metricGroup?.code)}</td>
                        <td>{formatWeight(row.weight)}</td>
                        <td>
                          <div className={styles.mappingCodeList}>
                            {row.domains.map((item) => (
                              <span key={item} className={styles.signalPill}>{domainLabel(item)}</span>
                            ))}
                          </div>
                        </td>
                        <td>
                          <span className={impactTone(row.hardGateImpact?.level)}>
                            {row.hardGateImpact?.label ?? 'Низкое'}
                          </span>
                          <div className={styles.smallText}>{row.hardGateImpact?.effect ?? '-'}</div>
                        </td>
                      </tr>
                    ))
                  )}
                </tbody>
              </table>
            </div>
          )}
        </section>

        <SignalMetricMappingDetails chain={selectedChain} />
      </div>

      {modalMode ? (
        <div className={styles.modalBackdrop} role="presentation">
          <form
            className={styles.metricFormModal}
            onSubmit={(event) => {
              event.preventDefault();
              if (canSaveMapping) {
                saveMappingMutation.mutate();
              }
            }}
          >
            <div className={styles.modalHeader}>
              <div>
                <h2>{modalMode === 'edit' ? 'Редактировать маппинг' : 'Добавить маппинг'}</h2>
                <p>Свяжите существующий сигнал с финальной метрикой.</p>
              </div>
              <button type="button" className={styles.iconButton} onClick={closeModal} disabled={saveMappingMutation.isPending}>
                <X size={18} />
              </button>
            </div>

            <div className={styles.metricFormGrid}>
              <label>
                Поиск сигнала
                <input
                  value={signalSearch}
                  onChange={(event) => setSignalSearch(event.target.value)}
                  placeholder="hallucination_rate"
                />
              </label>
              <label>
                Сигнал
                <select value={selectedSignalId} onChange={(event) => setSelectedSignalId(event.target.value)} required>
                  <option value="">Выберите сигнал</option>
                  {signalOptions.map((signal) => (
                    <option key={signal.id} value={signal.id}>
                      {signalOptionLabel(signal)}
                    </option>
                  ))}
                </select>
              </label>
              <label>
                Поиск метрики
                <input
                  value={metricSearch}
                  onChange={(event) => setMetricSearch(event.target.value)}
                  placeholder="hallucination_risk"
                />
              </label>
              <label>
                Метрика
                <select value={selectedMetricId} onChange={(event) => setSelectedMetricId(event.target.value)} required>
                  <option value="">Выберите метрику</option>
                  {metricOptions.map((metric) => (
                    <option key={metric.id} value={metric.id}>
                      {metricOptionLabel(metric)}
                    </option>
                  ))}
                  {selectedRow?.finalMetric.id && !metricOptions.some((metric) => metric.id === selectedRow.finalMetric.id) ? (
                    <option value={selectedRow.finalMetric.id}>{metricNameLabel(selectedRow.finalMetric.code, selectedRow.finalMetric.name)} · {selectedRow.finalMetric.code}</option>
                  ) : null}
                </select>
              </label>
              <label>
                Роль
                <select value={mappingRole} onChange={(event) => setMappingRole(event.target.value)} required>
                  <option value="primary">Основная</option>
                  <option value="supporting">Поддерживающая</option>
                  <option value="derived">Производная</option>
                </select>
              </label>
              <label>
                Доверие
                <input
                  type="number"
                  min="0"
                  max="1"
                  step="0.01"
                  value={mappingConfidence}
                  onChange={(event) => setMappingConfidence(event.target.value)}
                />
              </label>
            </div>

            <div className={styles.modalFooter}>
              <button type="button" className={styles.secondaryButton} onClick={closeModal} disabled={saveMappingMutation.isPending}>
                Отмена
              </button>
              <button type="submit" className={styles.primaryButton} disabled={!canSaveMapping}>
                Сохранить
              </button>
            </div>
          </form>
        </div>
      ) : null}
    </AgentOpsGovernanceTemplate>
  );
};

interface DetailsProps {
  chain?: SignalMetricMappingSelectedChainDto | null;
}

const SignalMetricMappingDetails: React.FC<DetailsProps> = ({ chain }) => {
  if (!chain) {
    return (
      <aside className={styles.metricDetailDrawer}>
        <div className={styles.emptyState}>Выберите строку маппинга</div>
      </aside>
    );
  }

  const scoreStatus = chain.scoreImpact?.status ?? 'NO_DATA';
  const parameters = Object.entries(chain.runExample?.parameters ?? {});

  return (
    <aside className={styles.metricDetailDrawer}>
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
    </aside>
  );
};
