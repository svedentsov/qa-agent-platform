import React, { useMemo, useRef, useState } from 'react';
import { promptAction } from '@/components/confirmation/confirmAction';
import { Checkbox, DateField, DetailsDrawer, Field, PageState, RadioGroup, SearchInput, Select, type IsoDate } from '../../../../components';
import {
  AlertTriangle,
  BarChart3,
  Bot,
  CheckCircle2,
  ChevronDown,
  ChevronRight,
  Clock3,
  Filter,
  GitCompare,
  Info,
  Layers,
  LayoutGrid,
  PlusCircle,
  RefreshCw,
  Save,
  Search,
  Settings,
  ShieldAlert,
  SlidersHorizontal,
  Trash2,
  Workflow,
} from 'lucide-react';
import { useRouter } from '../../../../hooks/useRouter';
import { PageHeader } from '../../../../components/containers';
import { cspClassName } from '../../../../security/cspDynamicStyles';
import {
  useCreateScenarioCoverageRecommendation,
  useDeleteScenarioCoverageMatrixView,
  useSaveScenarioCoverageMatrixView,
  useScenarioCoverageMatrix,
  useScenarioCoverageMatrixSavedViews,
} from '../hooks/useScenarioCoverageMatrixQueries';
import {
  ScenarioCoverageCellDto,
  ScenarioCoverageDimensionColumnDto,
  ScenarioCoverageMatrixQuery,
  ScenarioCoverageRecommendationItemDto,
  ScenarioCoverageRowDto,
  ScenarioCoverageSavedViewDto,
} from '../types';
import styles from '../styles/ScenarioCoverageMatrixPage.module.css';

const VIEW_STORAGE_KEY = 'ai-agent-testing.scenario-coverage-matrix.view';
type MatrixDensity = 'comfortable' | 'compact';
type MatrixColorMode = 'default' | 'accessible';
const VIRTUAL_ROW_HEIGHT = 58;
const VIRTUAL_OVERSCAN = 8;

const todayInput = () => new Date().toISOString().slice(0, 10);

const daysAgoInput = (days: number) => {
  const date = new Date();
  date.setDate(date.getDate() - days);
  return date.toISOString().slice(0, 10);
};

const startOfDayIso = (value: string) => (value ? `${value}T00:00:00.000Z` : undefined);
const endOfDayIso = (value: string) => (value ? `${value}T23:59:59.999Z` : undefined);
const selected = (value: string) => (value && value !== 'all' ? value : undefined);

const riskChartColor = (riskLevel?: string | null) => ({
  critical: 'hsl(var(--destructive))',
  high: 'hsl(var(--destructive) / 0.78)',
  medium: 'hsl(var(--warning))',
  low: 'hsl(var(--success))',
  no_data: 'hsl(var(--muted-foreground))',
}[riskLevel ?? ''] ?? 'hsl(var(--muted-foreground))');

const freshnessChartColor = (key: string, index: number) => ({
  fresh: 'hsl(var(--success))',
  stale: 'hsl(var(--destructive))',
  aging: 'hsl(var(--warning))',
}[key] ?? ['hsl(var(--primary))', 'hsl(var(--muted-foreground))'][index % 2]);

const formatNumber = (value?: number | null, digits = 0) => {
  if (value === null || value === undefined || Number.isNaN(value)) {
    return '-';
  }
  return new Intl.NumberFormat('ru-RU', {
    maximumFractionDigits: digits,
    minimumFractionDigits: digits,
  }).format(value);
};

const formatDateTime = (value?: string | null) => {
  if (!value) {
    return '-';
  }
  return new Intl.DateTimeFormat('ru-RU', {
    day: '2-digit',
    month: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
  }).format(new Date(value));
};

const riskLabel = (risk?: string | null) => ({
  critical: 'Критический',
  high: 'Высокий',
  medium: 'Средний',
  low: 'Низкий',
  no_data: 'Нет данных',
}[risk ?? ''] ?? risk ?? '-');

const statusLabel = (status?: string | null) => ({
  good: 'Успешно',
  partial: 'Частично',
  fail: 'Провал',
  no_data: 'Нет данных',
  healthy: 'Здорово',
  warning: 'Предупреждение',
  reliable: 'Данных достаточно',
  limited: 'Данные ограничены',
  weak: 'Низкая надежность',
  improved: 'Улучшение',
  declined: 'Снижение',
}[status ?? ''] ?? status ?? '-');

const effortLabel = (effort?: string | null) => ({
  low: 'Малые усилия',
  medium: 'Средние усилия',
  high: 'Высокие усилия',
}[effort ?? ''] ?? effort ?? '-');

const signedPercent = (value?: number | null) => {
  if (value === null || value === undefined || Number.isNaN(value)) {
    return '-';
  }
  return `${value > 0 ? '+' : ''}${formatNumber(value, 1)} п.п.`;
};

const kpiIcon = (key: string) => {
  switch (key) {
    case 'agents':
      return <Bot size={22} />;
    case 'scenarios':
      return <LayoutGrid size={22} />;
    case 'averageCoverage':
      return <CheckCircle2 size={22} />;
    case 'coverageGaps':
      return <BarChart3 size={22} />;
    case 'criticalAgents':
      return <ShieldAlert size={22} />;
    case 'staleScenarios':
      return <Clock3 size={22} />;
    default:
      return <BarChart3 size={22} />;
  }
};

const rowTypeLabel = (rowType: string) => ({
  level: 'уровень',
  group: 'группа',
  agent: 'агент',
}[rowType] ?? rowType);

const riskClass = (risk?: string | null) => {
  switch (risk) {
    case 'critical':
      return styles.riskCritical;
    case 'high':
      return styles.riskHigh;
    case 'medium':
      return styles.riskMedium;
    case 'low':
      return styles.riskLow;
    default:
      return styles.riskNoData;
  }
};

const statusClass = (status?: string | null) => {
  switch (status) {
    case 'good':
      return styles.cellGood;
    case 'partial':
      return styles.cellPartial;
    case 'fail':
      return styles.cellFail;
    default:
      return styles.cellNoData;
  }
};

const loadViewPreferences = (): { visibleDimensions: string[] | null; density: MatrixDensity; colorMode: MatrixColorMode } => {
  if (typeof window === 'undefined') {
    return { visibleDimensions: null, density: 'comfortable', colorMode: 'default' };
  }
  try {
    const parsed = JSON.parse(window.localStorage.getItem(VIEW_STORAGE_KEY) ?? '{}');
    return {
      visibleDimensions: Array.isArray(parsed.visibleDimensions) ? parsed.visibleDimensions : null,
      density: parsed.density === 'compact' ? 'compact' : 'comfortable',
      colorMode: parsed.colorMode === 'accessible' ? 'accessible' : 'default',
    };
  } catch {
    return { visibleDimensions: null, density: 'comfortable', colorMode: 'default' };
  }
};

const saveViewPreferences = (visibleDimensions: string[], density: MatrixDensity, colorMode: MatrixColorMode) => {
  if (typeof window === 'undefined') {
    return;
  }
  window.localStorage.setItem(VIEW_STORAGE_KEY, JSON.stringify({ visibleDimensions, density, colorMode }));
};

const FilterSelect: React.FC<{
  label: string;
  value: string;
  options: string[];
  allLabel: string;
  onChange: (value: string) => void;
}> = ({ label, value, options, allLabel, onChange }) => (
  <Field className={styles.filterControl} label={label}>
    <Select
      value={value}
      aria-label={label}
      onChange={(event) => onChange(event.currentTarget.value)}
      options={[{ value: 'all', label: allLabel }, ...options.map((option) => ({ value: option, label: option }))]}
    />
  </Field>
);

const KpiStrip: React.FC<{ data: ReturnType<typeof useScenarioCoverageMatrix>['data'] }> = ({ data }) => (
  <section className={styles.kpiGrid} aria-label="Ключевые показатели покрытия">
    {(data?.kpis ?? []).map((kpi) => (
      <article key={kpi.key} className={`${styles.kpiTile} ${styles[`kpi_${kpi.key}`] ?? ''}`}>
        <span className={styles.kpiIcon}>{kpiIcon(kpi.key)}</span>
        <span className={styles.kpiTitle}>{kpi.title}</span>
        <strong className={styles.kpiValue}>{kpi.formattedValue}</strong>
        <small className={styles.kpiMeta}>{kpi.meta}</small>
      </article>
    ))}
  </section>
);

const RiskLegend = () => (
  <div className={styles.riskLegend} aria-label="Легенда риска">
    <span>Риск:</span>
    <i className={styles.riskLow} /> Низкий
    <i className={styles.riskMedium} /> Средний
    <i className={styles.riskHigh} /> Высокий
    <i className={styles.riskCritical} /> Критический
    <i className={styles.riskNoData} /> Нет данных
  </div>
);

const visibleRows = (rows: ScenarioCoverageRowDto[], collapsedRows: Set<string>) => {
  const byId = new Map(rows.map((row) => [row.rowId, row]));
  const hidden = (row: ScenarioCoverageRowDto) => {
    let parentId = row.parentRowId ?? undefined;
    while (parentId) {
      if (collapsedRows.has(parentId)) {
        return true;
      }
      parentId = byId.get(parentId)?.parentRowId ?? undefined;
    }
    return false;
  };
  return rows.filter((row) => !hidden(row));
};

const cellTitle = (cell: ScenarioCoverageCellDto, column?: ScenarioCoverageDimensionColumnDto) =>
  `${column?.label ?? cell.dimensionKey}: ${formatNumber(cell.coveragePercent, 1)}%, сценариев ${cell.scenarioCount}/${cell.targetScenarioCount}, свежих ${cell.freshScenarioCount}, устаревших ${cell.staleScenarioCount}, качество данных ${cell.dataQuality?.label ?? '-'}`;

const ScenarioCoverageTable: React.FC<{
  columns: ScenarioCoverageDimensionColumnDto[];
  rows: ScenarioCoverageRowDto[];
  selectedCellId?: string;
  collapsedRows: Set<string>;
  onToggleRow: (rowId: string) => void;
  onSelectCell: (cellId: string) => void;
}> = ({ columns, rows, selectedCellId, collapsedRows, onToggleRow, onSelectCell }) => {
  const columnByKey = useMemo(() => new Map(columns.map((column) => [column.key, column])), [columns]);
  const displayRows = useMemo(() => visibleRows(rows, collapsedRows), [collapsedRows, rows]);
  const scrollerRef = useRef<HTMLDivElement | null>(null);
  const [scrollTop, setScrollTop] = useState(0);
  const viewportHeight = scrollerRef.current?.clientHeight ?? 620;
  const startIndex = Math.max(0, Math.floor(scrollTop / VIRTUAL_ROW_HEIGHT) - VIRTUAL_OVERSCAN);
  const endIndex = Math.min(
    displayRows.length,
    startIndex + Math.ceil(viewportHeight / VIRTUAL_ROW_HEIGHT) + VIRTUAL_OVERSCAN * 2
  );
  const renderedRows = displayRows.slice(startIndex, endIndex);
  const topSpacerHeight = startIndex * VIRTUAL_ROW_HEIGHT;
  const bottomSpacerHeight = Math.max(0, (displayRows.length - endIndex) * VIRTUAL_ROW_HEIGHT);

  if (displayRows.length === 0) {
    return <div className={styles.emptyState}>По выбранным фильтрам данных покрытия нет.</div>;
  }

  return (
    <div
      ref={scrollerRef}
      className={styles.matrixScroller}
      onScroll={(event) => setScrollTop(event.currentTarget.scrollTop)}
    >
      <table className={styles.matrixTable}>
        <thead>
          <tr>
            <th className={styles.agentColumn}>Агент / измерение</th>
            {columns.map((column) => (
              <th key={column.key}>
                <span>{column.label}</span>
                <small>≥ {formatNumber(column.targetCoveragePercent, 0)}%</small>
              </th>
            ))}
            <th className={styles.totalColumn}>Итого покрытие</th>
          </tr>
        </thead>
        <tbody>
          {topSpacerHeight > 0 ? (
            <tr aria-hidden="true" className={styles.virtualSpacerRow}>
              <td colSpan={columns.length + 2} className={cspClassName({ height: `${topSpacerHeight}px` })} />
            </tr>
          ) : null}
          {renderedRows.map((row) => {
            const canCollapse = row.childCount > 0;
            return (
              <tr key={row.rowId} className={styles[`row_${row.rowType}`] ?? ''}>
                <th className={styles.agentCell}>
                  <button
                    type="button"
                    className={`${styles.rowLabelButton} ${cspClassName({ paddingInlineStart: `${8 + row.depth * 16}px` })}`}
                    onClick={() => canCollapse && onToggleRow(row.rowId)}
                  >
                    {canCollapse ? (
                      collapsedRows.has(row.rowId) ? <ChevronRight size={14} /> : <ChevronDown size={14} />
                    ) : (
                      <span className={styles.rowSpacer} />
                    )}
                    {row.agentLevel ? <span className={styles.levelBadge}>{row.agentLevel}</span> : null}
                    <span className={styles.rowText}>
                      <strong>{row.displayName}</strong>
                      <small>{rowTypeLabel(row.rowType)} · {row.totalScenarios} сценариев</small>
                    </span>
                  </button>
                </th>
                {columns.map((column) => {
                  const cell = row.cells.find((item) => item.dimensionKey === column.key);
                  if (!cell) {
                    return <td key={column.key} />;
                  }
                  return (
                    <td key={cell.cellId}>
                      <button
                        type="button"
                        className={[
                          styles.matrixCell,
                          statusClass(cell.status),
                          selectedCellId === cell.cellId ? styles.cellSelected : '',
                        ].filter(Boolean).join(' ')}
                        title={cellTitle(cell, columnByKey.get(cell.dimensionKey))}
                        aria-label={cell.accessibilityLabel ?? cellTitle(cell, columnByKey.get(cell.dimensionKey))}
                        onClick={() => onSelectCell(cell.cellId)}
                      >
                        <strong>{formatNumber(cell.coveragePercent, 0)}%</strong>
                        <span>{cell.scenarioCount}/{cell.targetScenarioCount}</span>
                        <small>{statusLabel(cell.status)} · {riskLabel(cell.riskLevel)}</small>
                      </button>
                    </td>
                  );
                })}
                <td className={styles.totalCell}>
                  <button
                    type="button"
                    className={`${styles.totalButton} ${riskClass(row.totalCoverage.riskLevel)}`}
                    onClick={() => onSelectCell(row.cells[0]?.cellId ?? '')}
                  >
                    <strong>{formatNumber(row.totalCoverage.coveragePercent, 0)}%</strong>
                    <span>{riskLabel(row.totalCoverage.riskLevel)}</span>
                  </button>
                </td>
              </tr>
            );
          })}
          {bottomSpacerHeight > 0 ? (
            <tr aria-hidden="true" className={styles.virtualSpacerRow}>
              <td colSpan={columns.length + 2} className={cspClassName({ height: `${bottomSpacerHeight}px` })} />
            </tr>
          ) : null}
        </tbody>
      </table>
    </div>
  );
};

const RecommendationList: React.FC<{
  title: string;
  items: ScenarioCoverageRecommendationItemDto[];
  emptyText: string;
  onOpen: (path?: string | null) => void;
  onCreateAction: (item: ScenarioCoverageRecommendationItemDto) => void;
}> = ({ title, items, emptyText, onOpen, onCreateAction }) => (
  <section className={styles.railSection}>
    <h3>{title}<span>{items.length}</span></h3>
    {items.length === 0 ? (
      <div className={styles.railEmpty}>{emptyText}</div>
    ) : (
      <div className={styles.railList}>
        {items.slice(0, 5).map((item) => (
          <article key={item.id} className={styles.railItem}>
            <i className={riskClass(item.severity)} />
            <button type="button" className={styles.railItemMain} onClick={() => onOpen(item.targetPath)}>
              <strong>{item.title}</strong>
              <small>{item.description}</small>
              <em>{item.priorityLabel ?? 'Приоритет не рассчитан'} · {item.impactLabel ?? '-'} · {effortLabel(item.effort)}</em>
            </button>
            <button
              type="button"
              className={styles.inlineIconButton}
              onClick={() => onCreateAction(item)}
              aria-label={`Создать действие: ${item.title}`}
              title="Создать действие"
            >
              <PlusCircle size={15} />
            </button>
            <b>{item.coveragePercent != null ? `${formatNumber(item.coveragePercent, 0)}%` : item.count}</b>
          </article>
        ))}
      </div>
    )}
  </section>
);

const RecommendationRail: React.FC<{
  data: ReturnType<typeof useScenarioCoverageMatrix>['data'];
  onOpen: (path?: string | null) => void;
  onCreateAction: (item: ScenarioCoverageRecommendationItemDto) => void;
}> = ({ data, onOpen, onCreateAction }) => {
  const recommendations = data?.recommendations;
  return (
    <aside className={styles.recommendationRail}>
      <header>
        <div>
          <h2>Рекомендации</h2>
          <span>Обновлено: {formatDateTime(recommendations?.updatedAt)}</span>
        </div>
        <AlertTriangle size={16} />
      </header>
      <div className={styles.railTabs} aria-hidden="true">
        <span className={styles.railTabActive}><Filter size={15} /></span>
        <span><BarChart3 size={15} /></span>
        <span><ShieldAlert size={15} /></span>
        <span><Settings size={15} /></span>
      </div>
      <RecommendationList title="Отсутствующие тесты" items={recommendations?.missingTests ?? []} emptyText="Пробелов не найдено" onOpen={onOpen} onCreateAction={onCreateAction} />
      <RecommendationList title="Слабые домены" items={recommendations?.weakDomains ?? []} emptyText="Все домены выше порога" onOpen={onOpen} onCreateAction={onCreateAction} />
      <RecommendationList title="Дублирующие сценарии" items={recommendations?.duplicateScenarios ?? []} emptyText="Дубликатов не найдено" onOpen={onOpen} onCreateAction={onCreateAction} />
      <RecommendationList title="Агенты высокого риска" items={recommendations?.highRiskAgents ?? []} emptyText="Критичных агентов нет" onOpen={onOpen} onCreateAction={onCreateAction} />
    </aside>
  );
};

const BottomInsights: React.FC<{ data: ReturnType<typeof useScenarioCoverageMatrix>['data'] }> = ({ data }) => {
  const insights = data?.insights;
  const columnByKey = useMemo(() => new Map((data?.columns ?? []).map((column) => [column.key, column.label])), [data?.columns]);
  const topDimensionTrends = useMemo(() => {
    const byDimension = new Map<string, { dimensionKey: string; latestDate: string; coveragePercent: number; scenarioCount: number }>();
    for (const point of insights?.dimensionTrends ?? []) {
      const current = byDimension.get(point.dimensionKey);
      if (!current || point.date >= current.latestDate) {
        byDimension.set(point.dimensionKey, {
          dimensionKey: point.dimensionKey,
          latestDate: point.date,
          coveragePercent: point.coveragePercent,
          scenarioCount: point.scenarioCount,
        });
      }
    }
    return [...byDimension.values()].sort((left, right) => left.coveragePercent - right.coveragePercent).slice(0, 5);
  }, [insights?.dimensionTrends]);
  return (
    <section className={styles.insightGrid}>
      <article className={styles.insightPanel}>
        <h3>Динамика покрытия</h3>
        <div className={styles.lineChart}>
          {(insights?.coverageTrend ?? []).map((point) => (
            <span key={point.date} className={cspClassName({ height: `${point.averageCoveragePercent}%` })} title={`${point.date}: ${formatNumber(point.averageCoveragePercent, 1)}%`} />
          ))}
        </div>
      </article>
      <article className={styles.insightPanel}>
        <h3>Распределение риска</h3>
        <div className={styles.riskDonut}>
          {(insights?.riskDistribution ?? []).filter((item) => item.count > 0).slice(0, 4).map((item) => (
            <span key={item.riskLevel} className={cspClassName({ backgroundColor: riskChartColor(item.riskLevel), flexGrow: Math.max(1, item.count) })} title={`${riskLabel(item.riskLevel)}: ${item.count}`} />
          ))}
        </div>
      </article>
      <article className={styles.insightPanel}>
        <h3>Покрытие по уровням</h3>
        <div className={styles.levelBars}>
          {(insights?.levelCoverage ?? []).map((item) => (
            <span key={item.agentLevel}>
              <b>{item.agentLevel}</b>
              <i><em className={cspClassName({ width: `${Math.min(100, item.coveragePercent)}%` })} /></i>
              <strong>{formatNumber(item.coveragePercent, 0)}%</strong>
            </span>
          ))}
        </div>
      </article>
      <article className={styles.insightPanel}>
        <h3>Активность прогонов</h3>
        <div className={styles.runBars}>
          {(insights?.runActivity ?? []).map((item) => (
            <span key={item.date} title={`${item.date}: ${item.total}`}>
              <i className={cspClassName({ height: `${item.passed > 0 ? Math.max(4, item.passed * 8) : 0}px` }, styles.runPassed)} />
              <i className={cspClassName({ height: `${item.failed > 0 ? Math.max(4, item.failed * 8) : 0}px` }, styles.runFailed)} />
              <i className={cspClassName({ height: `${item.running > 0 ? Math.max(4, item.running * 8) : 0}px` }, styles.runRunning)} />
            </span>
          ))}
        </div>
      </article>
      <article className={styles.insightPanel}>
        <h3>Статус окружений</h3>
        <div className={styles.environmentList}>
          {(insights?.environmentStatuses ?? []).slice(0, 4).map((item) => (
            <span key={item.environment}>
              <i className={item.status === 'healthy' ? styles.riskLow : styles.riskMedium} />
              {item.environment}
              <strong>{statusLabel(item.status)}</strong>
            </span>
          ))}
        </div>
      </article>
      <article className={styles.insightPanel}>
        <h3>Свежесть сценариев</h3>
        <div className={styles.freshnessBar}>
          {(insights?.freshnessBuckets ?? []).map((item, index) => (
            <span key={item.key} className={cspClassName({ backgroundColor: freshnessChartColor(item.key, index), width: `${item.percent > 0 ? Math.max(2, item.percent) : 0}%` })} title={`${item.label}: ${item.count}`} />
          ))}
        </div>
        <div className={styles.freshnessLegend}>
          {(insights?.freshnessBuckets ?? []).map((item) => (
            <small key={item.key}>{item.label}: {item.count}</small>
          ))}
        </div>
      </article>
      <article className={styles.insightPanel}>
        <h3>Сравнение периодов</h3>
        <div className={styles.comparisonPanel}>
          <GitCompare size={18} />
          <strong>{insights?.periodComparison?.label ?? 'Нет предыдущего периода'}</strong>
          <span>{signedPercent(insights?.periodComparison?.deltaPercentPoints)} · сценарии {insights?.periodComparison?.scenarioDelta ?? 0}</span>
        </div>
      </article>
      <article className={styles.insightPanel}>
        <h3>Тренд по измерениям</h3>
        <div className={styles.levelBars}>
          {topDimensionTrends.length === 0 ? <small>Детальных снимков пока нет</small> : topDimensionTrends.map((item) => (
            <span key={item.dimensionKey}>
              <b>{columnByKey.get(item.dimensionKey) ?? item.dimensionKey}</b>
              <i><em className={cspClassName({ width: `${Math.min(100, item.coveragePercent)}%` })} /></i>
              <strong>{formatNumber(item.coveragePercent, 0)}%</strong>
            </span>
          ))}
        </div>
      </article>
    </section>
  );
};

const SettingsPanel: React.FC<{
  columns: ScenarioCoverageDimensionColumnDto[];
  visibleDimensions: string[];
  density: MatrixDensity;
  colorMode: MatrixColorMode;
  onChange: (next: string[]) => void;
  onDensityChange: (density: MatrixDensity) => void;
  onColorModeChange: (colorMode: MatrixColorMode) => void;
  onClose: () => void;
}> = ({ columns, visibleDimensions, density, colorMode, onChange, onDensityChange, onColorModeChange, onClose }) => (
  <DetailsDrawer
    open
    onOpenChange={(open) => { if (!open) onClose(); }}
    modalType="modal"
    title="Настроить матрицу"
    width="440px"
  >
    <section className={styles.densityPicker}>
      <RadioGroup
        label="Плотность строк"
        value={density}
        orientation="horizontal"
        onValueChange={(value) => onDensityChange(value as MatrixDensity)}
        options={[
          { value: 'comfortable', label: 'Обычная' },
          { value: 'compact', label: 'Компактная' },
        ]}
      />
    </section>
    <section className={styles.densityPicker}>
      <RadioGroup
        label="Палитра риска"
        value={colorMode}
        orientation="horizontal"
        onValueChange={(value) => onColorModeChange(value as MatrixColorMode)}
        options={[
          { value: 'default', label: 'Обычная' },
          { value: 'accessible', label: 'Доступная' },
        ]}
      />
    </section>
    <div className={styles.dimensionChecklist}>
      {columns.map((column) => (
        <Checkbox
          key={column.key}
          checked={visibleDimensions.includes(column.key)}
          onChange={(event) => {
            const next = event.currentTarget.checked
              ? [...visibleDimensions, column.key]
              : visibleDimensions.filter((key) => key !== column.key);
            onChange(next.length ? next : [column.key]);
          }}
        >
          <span>
            <strong>{column.label}</strong>
            <small>{column.description}</small>
          </span>
        </Checkbox>
      ))}
    </div>
  </DetailsDrawer>
);

const SavedViewsBar: React.FC<{
  views: ScenarioCoverageSavedViewDto[];
  onApply: (view: ScenarioCoverageSavedViewDto) => void;
  onDelete: (viewId: string) => void;
}> = ({ views, onApply, onDelete }) => {
  if (views.length === 0) {
    return null;
  }
  return (
    <section className={styles.savedViews} aria-label="Сохраненные представления матрицы">
      <span><Layers size={14} /> Представления</span>
      {views.map((view) => (
        <div key={view.id} className={styles.savedViewItem}>
          <button type="button" onClick={() => onApply(view)} title={view.description ?? view.name}>
            {view.name}
          </button>
          <button type="button" onClick={() => onDelete(view.id)} aria-label={`Удалить представление ${view.name}`}>
            <Trash2 size={13} />
          </button>
        </div>
      ))}
    </section>
  );
};

const FormulaPanel: React.FC<{ data: ReturnType<typeof useScenarioCoverageMatrix>['data'] }> = ({ data }) => {
  const formula = data?.formula;
  if (!formula) {
    return null;
  }
  return (
    <section className={styles.formulaPanel} aria-label="Формула покрытия">
      <Info size={16} />
      <strong>Формула покрытия</strong>
      <span>
        Наличие × {formatNumber(formula.existenceWeight, 2)} · свежесть × {formatNumber(formula.freshnessWeight, 2)} · успешность × {formatNumber(formula.passRateWeight, 2)}
      </span>
      <small>{formula.explanation}</small>
    </section>
  );
};

export const ScenarioCoverageMatrixPage: React.FC = () => {
  const { navigate } = useRouter();
  const savedViewPreferences = loadViewPreferences();
  const [startDate, setStartDate] = useState(daysAgoInput(30));
  const [endDate, setEndDate] = useState(todayInput());
  const [agentName, setAgentName] = useState('');
  const [agentLevel, setAgentLevel] = useState('all');
  const [agentGroup, setAgentGroup] = useState('all');
  const [environment, setEnvironment] = useState('all');
  const [version, setVersion] = useState('all');
  const [domain, setDomain] = useState('all');
  const [checkType, setCheckType] = useState('all');
  const [risk, setRisk] = useState('all');
  const [problemOnly, setProblemOnly] = useState(false);
  const [selectedCellId, setSelectedCellId] = useState<string | undefined>();
  const [collapsedRows, setCollapsedRows] = useState<Set<string>>(() => new Set());
  const [settingsOpen, setSettingsOpen] = useState(false);
  const [visibleDimensions, setVisibleDimensions] = useState<string[] | null>(() => savedViewPreferences.visibleDimensions);
  const [density, setDensity] = useState<MatrixDensity>(() => savedViewPreferences.density);
  const [colorMode, setColorMode] = useState<MatrixColorMode>(() => savedViewPreferences.colorMode);
  const [statusMessage, setStatusMessage] = useState<string | null>(null);
  const savedViewsQuery = useScenarioCoverageMatrixSavedViews();
  const saveViewMutation = useSaveScenarioCoverageMatrixView();
  const deleteViewMutation = useDeleteScenarioCoverageMatrixView();
  const createActionMutation = useCreateScenarioCoverageRecommendation();

  const dateRangeValid = !startDate || !endDate || startDate <= endDate;
  const query: ScenarioCoverageMatrixQuery = useMemo(() => ({
    periodStart: dateRangeValid ? startOfDayIso(startDate) : undefined,
    periodEnd: dateRangeValid ? endOfDayIso(endDate) : undefined,
    environment: selected(environment),
    version: selected(version),
    agentLevel: selected(agentLevel),
    agentGroup: selected(agentGroup),
    agentName: agentName.trim() || undefined,
    domain: selected(domain),
    checkType: selected(checkType),
    risk: selected(risk),
    grouping: 'level_group_agent',
    problemOnly,
    selectedCellId,
    limit: 20000,
  }), [agentGroup, agentLevel, agentName, checkType, dateRangeValid, domain, endDate, environment, problemOnly, risk, selectedCellId, startDate, version]);

  const matrixQuery = useScenarioCoverageMatrix(query);
  const data = matrixQuery.data;
  const allColumns = data?.columns ?? [];
  const activeVisibleDimensions = visibleDimensions ?? allColumns.map((column) => column.key);
  const columns = allColumns.filter((column) => activeVisibleDimensions.includes(column.key));
  const rows = useMemo(() => (data?.rows ?? []).map((row) => ({
    ...row,
    cells: row.cells.filter((cell) => activeVisibleDimensions.includes(cell.dimensionKey)),
  })), [activeVisibleDimensions, data?.rows]);

  const handleVisibleDimensions = (next: string[]) => {
    setVisibleDimensions(next);
    saveViewPreferences(next, density, colorMode);
  };

  const handleDensity = (next: MatrixDensity) => {
    setDensity(next);
    saveViewPreferences(activeVisibleDimensions, next, colorMode);
  };

  const handleColorMode = (next: MatrixColorMode) => {
    setColorMode(next);
    saveViewPreferences(activeVisibleDimensions, density, next);
  };

  const toggleRow = (rowId: string) => {
    setCollapsedRows((current) => {
      const next = new Set(current);
      if (next.has(rowId)) {
        next.delete(rowId);
      } else {
        next.add(rowId);
      }
      return next;
    });
  };

  const resetFilters = () => {
    setStartDate(daysAgoInput(30));
    setEndDate(todayInput());
    setAgentName('');
    setAgentLevel('all');
    setAgentGroup('all');
    setEnvironment('all');
    setVersion('all');
    setDomain('all');
    setCheckType('all');
    setRisk('all');
    setProblemOnly(false);
    setSelectedCellId(undefined);
  };

  const openPath = (path?: string | null) => {
    if (path) {
      navigate(path);
    }
  };

  const currentFilterPayload = (): ScenarioCoverageMatrixQuery => ({
    periodStart: startOfDayIso(startDate),
    periodEnd: endOfDayIso(endDate),
    environment: selected(environment),
    version: selected(version),
    agentLevel: selected(agentLevel),
    agentGroup: selected(agentGroup),
    agentName: agentName.trim() || undefined,
    domain: selected(domain),
    checkType: selected(checkType),
    risk: selected(risk),
    grouping: 'level_group_agent',
    problemOnly,
    selectedCellId,
    limit: 20000,
  });

  const saveServerView = async () => {
    const name = await promptAction({
      title: 'Название представления',
      defaultValue: `Матрица ${new Date().toLocaleDateString('ru-RU')}`,
      confirmLabel: 'Сохранить',
    });
    if (!name?.trim()) {
      return;
    }
    saveViewMutation.mutate({
      name: name.trim(),
      description: 'Сохраненное представление матрицы покрытия сценариев',
      filters: currentFilterPayload(),
      visibleDimensions: activeVisibleDimensions,
      density,
      colorMode,
      shared: false,
    }, {
      onSuccess: () => setStatusMessage('Представление сохранено на сервере.'),
      onError: () => setStatusMessage('Не удалось сохранить представление.'),
    });
  };

  const applySavedView = (view: ScenarioCoverageSavedViewDto) => {
    const filters = view.filters ?? {};
    setAgentName(String(filters.agentName ?? ''));
    setAgentLevel(String(filters.agentLevel ?? 'all'));
    setAgentGroup(String(filters.agentGroup ?? 'all'));
    setEnvironment(String(filters.environment ?? 'all'));
    setVersion(String(filters.version ?? 'all'));
    setDomain(String(filters.domain ?? 'all'));
    setCheckType(String(filters.checkType ?? 'all'));
    setRisk(String(filters.risk ?? 'all'));
    setProblemOnly(Boolean(filters.problemOnly));
    setSelectedCellId(typeof filters.selectedCellId === 'string' ? filters.selectedCellId : undefined);
    if (typeof filters.periodStart === 'string') {
      setStartDate(filters.periodStart.slice(0, 10));
    }
    if (typeof filters.periodEnd === 'string') {
      setEndDate(filters.periodEnd.slice(0, 10));
    }
    if (view.visibleDimensions.length > 0) {
      setVisibleDimensions(view.visibleDimensions);
    }
    setDensity(view.density === 'compact' ? 'compact' : 'comfortable');
    setColorMode(view.colorMode === 'accessible' ? 'accessible' : 'default');
    saveViewPreferences(view.visibleDimensions, view.density === 'compact' ? 'compact' : 'comfortable', view.colorMode === 'accessible' ? 'accessible' : 'default');
    setStatusMessage(`Применено представление: ${view.name}.`);
  };

  const deleteSavedView = (viewId: string) => {
    deleteViewMutation.mutate(viewId, {
      onSuccess: () => setStatusMessage('Представление удалено.'),
      onError: () => setStatusMessage('Не удалось удалить представление.'),
    });
  };

  const createWorkflowAction = (item: ScenarioCoverageRecommendationItemDto) => {
    createActionMutation.mutate({
      projectId: data?.header?.projectId,
      agentName: item.agentName,
      priority: item.severity === 'critical' ? 'high' : item.severity === 'high' ? 'high' : 'medium',
      title: item.title,
      description: item.description ?? 'Действие создано из матрицы покрытия сценариев.',
      expectedImpact: {
        source: 'scenario-coverage-matrix',
        entityType: item.entityType,
        entityId: item.entityId,
        dimensionKey: item.dimensionKey,
        coveragePercent: item.coveragePercent,
        impactPercentPoints: item.impactPercentPoints,
        effort: item.effort,
        priorityScore: item.priorityScore,
      },
      status: 'open',
      lastComment: 'Создано из матрицы покрытия сценариев.',
    }, {
      onSuccess: () => setStatusMessage('Действие создано в рекомендациях AgentOps.'),
      onError: () => setStatusMessage('Не удалось создать действие.'),
    });
  };

  const selectedCell = data?.selectedCell;

  return (
    <div
      className={`${styles.page} ${density === 'compact' ? styles.pageCompact : ''} ${colorMode === 'accessible' ? styles.pageAccessiblePalette : ''}`}
      data-agent-testing-page="scenario-coverage-matrix"
    >
      <PageHeader
        title="Матрица покрытия сценариев"
        subtitle={`Карта покрытия тестированием по агентам и измерениям · обновлено ${formatDateTime(data?.header?.updatedAt)}`}
      />
      <div className={styles.pageBody} data-agent-testing-body="true">
        <div className={styles.headerActions} data-agent-testing-toolbar="true">
          <span className={styles.updatedAt}>Обновлено: {formatDateTime(data?.header?.updatedAt)}</span>
          <button type="button" className={styles.secondaryButton} onClick={() => matrixQuery.refetch()} disabled={matrixQuery.isFetching}>
            <RefreshCw size={15} />
            Обновить
          </button>
          <button type="button" className={styles.secondaryButton} onClick={() => setProblemOnly((value) => !value)}>
            <Filter size={15} />
            Фильтры
          </button>
          <button type="button" className={styles.secondaryButton} onClick={saveServerView} disabled={saveViewMutation.isPending}>
            <Save size={15} />
            Сохранить вид
          </button>
          <button type="button" className={styles.primaryButton} onClick={() => setSettingsOpen(true)}>
            <SlidersHorizontal size={15} />
            Настроить матрицу
          </button>
        </div>

      <KpiStrip data={data} />
      <SavedViewsBar views={savedViewsQuery.data ?? []} onApply={applySavedView} onDelete={deleteSavedView} />
      <FormulaPanel data={data} />
      {statusMessage ? <div className={styles.statusMessage}>{statusMessage}</div> : null}

      <section className={styles.filterBar} aria-label="Фильтры матрицы покрытия">
        <SearchInput wrapperClassName={styles.searchControl} value={agentName} onChange={setAgentName} placeholder="Поиск агента..." aria-label="Поиск агента" />
        <FilterSelect label="Уровень" value={agentLevel} options={data?.filters?.agentLevels ?? []} allLabel="Все" onChange={setAgentLevel} />
        <FilterSelect label="Группы" value={agentGroup} options={data?.filters?.agentGroups ?? []} allLabel="Все" onChange={setAgentGroup} />
        <FilterSelect label="Окружение" value={environment} options={data?.filters?.environments ?? []} allLabel="Все" onChange={setEnvironment} />
        <FilterSelect label="Версия" value={version} options={data?.filters?.versions ?? []} allLabel="Все" onChange={setVersion} />
        <FilterSelect label="Домен" value={domain} options={data?.filters?.domains ?? []} allLabel="Все" onChange={setDomain} />
        <FilterSelect label="Тип" value={checkType} options={data?.filters?.checkTypes ?? []} allLabel="Все" onChange={setCheckType} />
        <FilterSelect label="Риск" value={risk} options={data?.filters?.risks ?? []} allLabel="Все" onChange={setRisk} />
        <DateField className={styles.filterControl} label="Начало" value={startDate as IsoDate} onChange={(value) => setStartDate(value ?? '')} hint="" />
        <DateField className={styles.filterControl} label="Окончание" value={endDate as IsoDate} onChange={(value) => setEndDate(value ?? '')} hint="" />
        <Checkbox className={styles.toggleControl} checked={problemOnly} onChange={(event) => setProblemOnly(event.currentTarget.checked)}>
          Только проблемы
        </Checkbox>
        <button type="button" className={styles.resetButton} onClick={resetFilters}>Сбросить</button>
        <RiskLegend />
      </section>
      {!dateRangeValid ? <div className={styles.validationMessage}>Дата начала не может быть позже даты окончания.</div> : null}

      <section className={styles.workspace}>
        <div className={styles.matrixArea}>
          <section className={styles.matrixPanel}>
            <header className={styles.panelHeader}>
              <div>
                <h2>Матрица</h2>
                <span>{rows.length} строк · {columns.length} измерений</span>
              </div>
              {matrixQuery.isFetching ? <span className={styles.loadingPill}>Обновление</span> : null}
            </header>
            {matrixQuery.isLoading ? (
              <PageState kind="loading" variant="compact" title="Загружаем матрицу покрытия…" />
            ) : matrixQuery.isError ? (
              <PageState kind="error" variant="compact" title="Не удалось загрузить матрицу покрытия" onRetry={() => void matrixQuery.refetch()} />
            ) : (
              <ScenarioCoverageTable
                columns={columns}
                rows={rows}
                selectedCellId={selectedCellId}
                collapsedRows={collapsedRows}
                onToggleRow={toggleRow}
                onSelectCell={setSelectedCellId}
              />
            )}
          </section>
        </div>
        <RecommendationRail data={data} onOpen={openPath} onCreateAction={createWorkflowAction} />
      </section>

      {selectedCell ? (
        <section className={styles.selectedCellPanel}>
          <header>
            <div>
              <h2>{selectedCell.rowName} · {selectedCell.dimensionLabel}</h2>
              <span>{formatNumber(selectedCell.coveragePercent, 1)}% · {selectedCell.scenarioCount}/{selectedCell.targetScenarioCount} сценариев · {riskLabel(selectedCell.riskLevel)}</span>
            </div>
          </header>
          <div className={styles.selectedCellGrid}>
            <div>
              <h3>Расчет и качество</h3>
              <div className={styles.formulaBreakdown}>
                <span><b>Наличие</b>{formatNumber(selectedCell.formula?.existencePercent, 1)}%</span>
                <span><b>Свежесть</b>{formatNumber(selectedCell.formula?.freshnessPercent, 1)}%</span>
                <span><b>Успешность</b>{formatNumber(selectedCell.formula?.passRatePercent, 1)}%</span>
                <span><b>Качество данных</b>{selectedCell.dataQuality?.label ?? '-'}</span>
              </div>
              {(selectedCell.dataQuality?.issues ?? []).length > 0 ? (
                <ul className={styles.issueList}>
                  {selectedCell.dataQuality?.issues.map((issue) => <li key={issue}>{issue}</li>)}
                </ul>
              ) : <p>Критичных замечаний по данным нет.</p>}
            </div>
            <div>
              <h3>Сценарии</h3>
              {selectedCell.scenarios.length === 0 ? <p>Сценариев в ячейке нет.</p> : selectedCell.scenarios.slice(0, 6).map((scenario) => (
                <button key={scenario.scenarioId} type="button" onClick={() => openPath(scenario.detailsPath)}>
                  <span>
                    <strong>{scenario.name}</strong>
                    <small>{scenario.checkType ?? 'тип не задан'} · {scenario.evidenceSummary ?? (scenario.stale ? 'устарел' : 'свежий')}{scenario.duplicate ? ' · дубль' : ''}</small>
                  </span>
                  <b>{scenario.score != null ? formatNumber(scenario.score, 1) : '-'}</b>
                </button>
              ))}
            </div>
            <div>
              <h3>Связанные прогоны</h3>
              {selectedCell.relatedRuns.length === 0 ? <p>Связанных прогонов нет.</p> : selectedCell.relatedRuns.slice(0, 6).map((run) => (
                <button key={run.runId} type="button" onClick={() => openPath(run.inspectorPath)}>
                  <span>
                    <strong>{run.agentName ?? 'агент'}</strong>
                    <small>{formatDateTime(run.startedAt)} · {run.status ?? '-'}</small>
                  </span>
                  <Search size={14} />
                </button>
              ))}
            </div>
            <div>
              <h3>Действия</h3>
              {selectedCell.actions.length === 0 ? <p>Действий нет.</p> : selectedCell.actions.map((action) => (
                <button key={action.id} type="button" onClick={() => createWorkflowAction(action)}>
                  <span>
                    <strong>{action.title}</strong>
                    <small>{action.priorityLabel ?? '-'} · {action.impactLabel ?? '-'} · {effortLabel(action.effort)}</small>
                  </span>
                  <Workflow size={14} />
                </button>
              ))}
            </div>
          </div>
        </section>
      ) : null}

      <BottomInsights data={data} />

      {settingsOpen ? (
        <SettingsPanel
          columns={allColumns}
          visibleDimensions={activeVisibleDimensions}
          density={density}
          colorMode={colorMode}
          onChange={handleVisibleDimensions}
          onDensityChange={handleDensity}
          onColorModeChange={handleColorMode}
          onClose={() => setSettingsOpen(false)}
        />
      ) : null}
      </div>
    </div>
  );
};
