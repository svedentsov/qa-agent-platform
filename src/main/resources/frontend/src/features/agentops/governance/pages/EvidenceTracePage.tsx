import { cspClassName } from '../../../../security/cspDynamicStyles';
import React, { useEffect, useMemo, useState } from 'react';
import {
  Activity,
  AlertTriangle,
  CheckCircle2,
  ChevronLeft,
  ChevronRight,
  Database,
  FileText,
  GitBranch,
  History,
  Link2,
  MessageSquareText,
  RefreshCw,
  ShieldCheck,
  SlidersHorizontal,
  Wrench,
  XCircle,
} from 'lucide-react';
import toast from 'react-hot-toast';
import { useRouter } from '../../../../hooks/useRouter';
import { DetailsDrawer } from '../../../../components/details-drawer';
import { useBulkUpdateEvidenceLinkReview, useEvidenceTrace, useUpdateEvidenceLinkReview } from '../hooks/useAgentOpsGovernanceQueries';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import {
  EvidenceTraceDeepLink,
  EvidenceTraceObjectGraph,
  EvidenceTraceObjectGraphEdge,
  EvidenceTraceObjectGraphNode,
  EvidenceTraceRelatedObject,
  EvidenceTraceResponse,
  EvidenceTraceSummary,
} from '../types';
import { metricNameLabel, translateMetricRelationText } from '../metricRelationLabels';
import styles from '../styles/AgentOpsGovernance.module.css';
import { Button, Input, Label, SearchBox, Select, Textarea } from '../components/GovernanceControls';

const relationOptions = [
  { value: 'all', label: 'Все связи' },
  { value: 'supports', label: 'Поддерживает' },
  { value: 'partial', label: 'Частично' },
  { value: 'missing', label: 'Нет доказательства' },
  { value: 'ambiguous', label: 'Нечетко' },
  { value: 'unverified', label: 'Не проверено' },
  { value: 'irrelevant', label: 'Исключено' },
];

type GraphMode = 'full' | 'problems' | 'metric' | 'path';

const graphModeOptions: Array<{ value: GraphMode; label: string }> = [
  { value: 'full', label: 'Полный' },
  { value: 'problems', label: 'Проблемы' },
  { value: 'metric', label: 'Метрика' },
  { value: 'path', label: 'Путь' },
];

const typeOptions = [
  { value: 'all', label: 'Все типы' },
  { value: 'document', label: 'Документ' },
  { value: 'citation', label: 'Цитата' },
  { value: 'requirement', label: 'Требование' },
  { value: 'test_case', label: 'Тест-кейс' },
  { value: 'scenario_assertion', label: 'Утверждение' },
  { value: 'tool_trace', label: 'Инструмент' },
  { value: 'review_comment', label: 'Ревью' },
  { value: 'security_event', label: 'Безопасность' },
  { value: 'approval_action', label: 'Согласование' },
  { value: 'metric_result', label: 'Метрика' },
  { value: 'trace_event', label: 'Трейс' },
];

const tabPathByCode: Record<string, string> = {
  overview: '/agentops/evaluation-panel',
  metrics: '/agentops/evaluation-panel',
  evidence_trace: '/agentops/evidence-trace',
  traces: '/agentops/run-inspector',
  history: '/agentops/run-lineage',
};

const typeLabels: Record<string, string> = {
  run: 'Запуск',
  document: 'Документ',
  citation: 'Цитата',
  requirement: 'Требование',
  scenario_assertion: 'Утверждение',
  review_comment: 'Ревью',
  tool_trace: 'Инструмент',
  security_event: 'Безопасность',
  approval_action: 'Согласование',
  metric_result: 'Метрика',
  trace_event: 'Трейс',
  test_case: 'Тест-кейс',
};

const statusLabels: Record<string, string> = {
  completed: 'Завершено',
  complete: 'Завершено',
  finished: 'Завершено',
  running: 'Выполняется',
  in_progress: 'Выполняется',
  pending: 'Ожидает',
  queued: 'В очереди',
  failed: 'Ошибка',
  fail: 'Ошибка',
  pass: 'Пройдено',
  passed: 'Пройдено',
  success: 'Успешно',
  warn: 'Требует внимания',
  warning: 'Требует внимания',
  no_data: 'Нет данных',
  available: 'Доступен',
  supports: 'Поддерживает',
  partial: 'Частично',
  missing: 'Нет доказательства',
  ambiguous: 'Нечетко',
  unverified: 'Не проверено',
  irrelevant: 'Исключено',
};

const knownTextRu: Record<string, string> = {
  Run: 'Запуск',
  'Raw Signals': 'Сырые сигналы',
  Derived: 'Производные сигналы',
  Metrics: 'Метрики',
  Metric: 'Метрика',
  Verdict: 'Вердикт',
  Evidence: 'Доказательства',
  Source: 'Источник',
  Sources: 'Источники',
  'Tool Call': 'Вызов инструмента',
  'Tool Calls': 'Вызовы инструментов',
  Review: 'Ревью',
  Reviews: 'Ревью',
  Requirement: 'Требование',
  Requirements: 'Требования',
  'Test Case': 'Тест-кейс',
  'Test Cases': 'Тест-кейсы',
  'Traceability Completeness': 'Полнота трассируемости',
  'Checkout Flow Test Generation': 'Генерация тестов для сценария покупки',
  'Confluence Page': 'Страница Confluence',
  'OpenAPI 3.0': 'Спецификация OpenAPI 3.0',
  'Checkout Team': 'Команда Checkout',
  requirements: 'Требования',
  trace_links: 'Связи трассировки',
  traceability_completeness: 'Полнота трассируемости',
  PASS: 'Пройдено',
};

const reviewerReasonLabels: Record<string, string> = {
  source_confirmed: 'Источник подтвержден',
  unknown_section: 'Неясный раздел',
  outdated_document: 'Устаревший документ',
  missing_source: 'Не хватает источника',
  irrelevant_evidence: 'Нерелевантное доказательство',
};

const display = (value?: string | number | null): string => {
  if (value === undefined || value === null || String(value).trim() === '') {
    return '-';
  }
  return String(value);
};

const normalize = (value?: string | number | null): string =>
  value === undefined || value === null ? '' : String(value).trim().toLowerCase();

const displayStatus = (value?: string | null): string => statusLabels[normalize(value)] ?? display(value);

const translateKnownText = (value?: string | number | null): string => {
  const text = display(value);
  return knownTextRu[text] ?? translateMetricRelationText(text);
};

const displayMetricName = (metricCode?: string | null, fallback?: string | null): string =>
  translateKnownText(metricNameLabel(metricCode, fallback));

const displayReviewerReason = (value?: string | null): string =>
  value ? reviewerReasonLabels[value] ?? translateKnownText(value) : '-';

const parseIntParam = (value: string | null, fallback: number): number => {
  const parsed = Number.parseInt(value ?? '', 10);
  return Number.isFinite(parsed) ? parsed : fallback;
};

const ratioToPercent = (value?: number | null): number | null => {
  if (value === undefined || value === null || Number.isNaN(value)) {
    return null;
  }
  return Math.abs(value) <= 1 ? value * 100 : value;
};

const formatNumber = (value?: number | null, digits = 1): string =>
  value === undefined || value === null || Number.isNaN(value)
    ? '-'
    : new Intl.NumberFormat('ru-RU', {
      maximumFractionDigits: digits,
      minimumFractionDigits: value % 1 === 0 ? 0 : Math.min(digits, 1),
    }).format(value);

const formatPercent = (value?: number | null, digits = 1): string => {
  const percent = ratioToPercent(value);
  return percent === null ? '-' : `${formatNumber(percent, digits)}%`;
};

const formatDateTime = (value?: string | null): string =>
  value ? new Intl.DateTimeFormat('ru-RU', { dateStyle: 'short', timeStyle: 'short' }).format(new Date(value)) : '-';

const formatDuration = (durationMs?: number | null): string => {
  if (durationMs === undefined || durationMs === null) {
    return '-';
  }
  const totalSeconds = Math.max(0, Math.round(durationMs / 1000));
  const minutes = Math.floor(totalSeconds / 60);
  const seconds = totalSeconds % 60;
  return minutes > 0 ? `${minutes} мин ${seconds} с` : `${seconds} с`;
};

const buildSearch = (params: Record<string, string | number | undefined | null>): string => {
  const search = new URLSearchParams();
  Object.entries(params).forEach(([key, value]) => {
    if (value !== undefined && value !== null && String(value).trim() !== '') {
      search.set(key, String(value).trim());
    }
  });
  const query = search.toString();
  return query ? `?${query}` : '';
};

const relationBadgeClass = (status?: string | null): string => {
  const normalized = normalize(status);
  if (normalized === 'supports' || normalized.includes('pass') || normalized.includes('success') || normalized.includes('completed')) {
    return styles.evidenceTraceBadgeSupports;
  }
  if (normalized === 'partial' || normalized.includes('warn')) {
    return styles.evidenceTraceBadgePartial;
  }
  if (normalized === 'missing' || normalized.includes('fail') || normalized.includes('block')) {
    return styles.evidenceTraceBadgeMissing;
  }
  if (normalized === 'ambiguous') {
    return styles.evidenceTraceBadgeAmbiguous;
  }
  return styles.evidenceTraceBadgeNeutral;
};

const coverageClass = (status?: string | null): string => {
  const normalized = normalize(status);
  if (normalized === 'supports' || normalized === 'pass' || normalized === 'success') {
    return styles.evidenceTraceCoverageSupports;
  }
  if (normalized === 'partial' || normalized === 'warn') {
    return styles.evidenceTraceCoveragePartial;
  }
  if (normalized === 'missing' || normalized === 'fail') {
    return styles.evidenceTraceCoverageMissing;
  }
  if (normalized === 'ambiguous') {
    return styles.evidenceTraceCoverageAmbiguous;
  }
  return styles.evidenceTraceCoverageNeutral;
};

const stageToneClass = (tone?: string | null): string => {
  const normalized = normalize(tone);
  if (normalized === 'run') {
    return styles.evidenceTraceStageRun;
  }
  if (normalized === 'signals') {
    return styles.evidenceTraceStageSignals;
  }
  if (normalized === 'derived') {
    return styles.evidenceTraceStageDerived;
  }
  if (normalized === 'metrics') {
    return styles.evidenceTraceStageMetrics;
  }
  if (normalized === 'verdict') {
    return styles.evidenceTraceStageVerdict;
  }
  return styles.evidenceTraceStageEvidence;
};

const objectIcon = (objectType?: string | null) => {
  const normalized = normalize(objectType);
  if (normalized.includes('tool') || normalized.includes('trace')) {
    return <Wrench size={16} />;
  }
  if (normalized.includes('security')) {
    return <ShieldCheck size={16} />;
  }
  if (normalized.includes('metric')) {
    return <Activity size={16} />;
  }
  if (normalized.includes('test_case') || normalized.includes('testcase') || normalized.includes('test case')) {
    return <CheckCircle2 size={16} />;
  }
  if (normalized.includes('requirement')) {
    return <GitBranch size={16} />;
  }
  return <FileText size={16} />;
};

const typeLabel = (objectType?: string | null): string => {
  const normalized = normalize(objectType);
  return typeLabels[normalized] ?? display(objectType);
};

const selectedObjectId = (item?: EvidenceTraceRelatedObject | null): string | undefined =>
  item?.linkId ?? item?.objectId ?? undefined;

const isSelected = (item: EvidenceTraceRelatedObject, selectedEvidenceId?: string): boolean => {
  if (!selectedEvidenceId) {
    return false;
  }
  return item.linkId === selectedEvidenceId || item.objectId === selectedEvidenceId;
};

const evidencePath = (
  runId: string,
  params: Record<string, string | number | undefined | null> = {}
): string => `/agentops/evidence-trace${buildSearch({ runId, ...params })}`;

const shortFormula = (data?: EvidenceTraceResponse): string => {
  const breakdown = data?.selectedMetric?.formulaBreakdown;
  const numerator = formatNumber(breakdown?.numerator, 0);
  const denominator = formatNumber(breakdown?.denominator, 0);
  const result = formatPercent(breakdown?.resultPercent, 1);
  return `${numerator} / ${denominator} × 100 = ${result}`;
};

const confidenceLabel = (value?: string | number | null): string => {
  const normalized = normalize(value);
  if (normalized === 'high') {
    return 'Высокая';
  }
  if (normalized === 'medium') {
    return 'Средняя';
  }
  if (normalized === 'low') {
    return 'Низкая';
  }
  return display(value);
};

const openPath = (path?: string | null): string | null => {
  if (!path || !path.startsWith('/')) {
    return null;
  }
  return path;
};

const metadataText = (metadata: Record<string, unknown> | null | undefined, key: string): string | undefined => {
  const value = metadata?.[key];
  return typeof value === 'string' && value.trim() ? value : undefined;
};

const edgeForNode = (
  edges: EvidenceTraceObjectGraphEdge[],
  node: EvidenceTraceObjectGraphNode
): EvidenceTraceObjectGraphEdge | undefined =>
  edges.find((edge) => edge.linkId && (edge.sourceNodeId === node.id || edge.targetNodeId === node.id))
  ?? edges.find((edge) => edge.sourceNodeId === node.id || edge.targetNodeId === node.id);

const impactLabel = (value?: string | null): string => {
  const normalized = normalize(value);
  if (normalized === 'high') {
    return 'Высокое';
  }
  if (normalized === 'medium') {
    return 'Среднее';
  }
  if (normalized === 'low') {
    return 'Низкое';
  }
  return display(value);
};

const isProblemStatus = (status?: string | null): boolean =>
  ['missing', 'ambiguous', 'partial', 'unverified'].includes(normalize(status));

const healthBadgeClass = (status?: string | null): string => {
  const normalized = normalize(status);
  if (normalized === 'critical') {
    return styles.evidenceTraceBadgeMissing;
  }
  if (normalized === 'warning') {
    return styles.evidenceTraceBadgePartial;
  }
  return styles.evidenceTraceBadgeSupports;
};

const errorDetails = (error: unknown): { reason: string; hint: string } => {
  const anyError = error as { status?: number; message?: string; responseBody?: { message?: string } } | null;
  const message = anyError?.responseBody?.message ?? anyError?.message ?? '';
  if (!message) {
    return {
      reason: 'Нет ответа от API или запрос был прерван.',
      hint: 'Проверьте, что бэкенд запущен и доступен по прокси Vite.',
    };
  }
  if (message.includes('Failed to fetch') || message.includes('NetworkError') || message.includes('Ошибка HTTP')) {
    return {
      reason: message,
      hint: 'Если бэкенд выключен, экран не подставляет моковые данные и остается в честном состоянии ошибки.',
    };
  }
  return {
    reason: message,
    hint: anyError?.status ? `HTTP ${anyError.status}` : 'Проверьте ID запуска и права доступа.',
  };
};

const metadataEntries = (metadata?: Record<string, unknown> | null): Array<[string, string]> =>
  Object.entries(metadata ?? {})
    .filter(([, value]) => value !== undefined && value !== null && String(value).trim() !== '')
    .slice(0, 6)
    .map(([key, value]) => [key, String(value)]);

const ObjectTraceabilityGraph: React.FC<{
  graph?: EvidenceTraceObjectGraph | null;
  selectedEvidenceId?: string;
  graphMode: GraphMode;
  onSelect: (evidenceId?: string, metricCode?: string) => void;
}> = ({ graph, selectedEvidenceId, graphMode, onSelect }) => {
  const columns = graph?.columns ?? [];
  const pathNodeIds = new Set(graph?.selectedPathNodeIds ?? []);
  const pathEdgeIds = new Set(graph?.selectedPathEdgeIds ?? []);
  const sourceNodes = graph?.nodes ?? [];
  const sourceEdges = graph?.edges ?? [];
  const problemNodeIds = new Set<string>();
  sourceEdges
    .filter((edge) => isProblemStatus(edge.relationStatus))
    .forEach((edge) => {
      problemNodeIds.add(edge.sourceNodeId);
      problemNodeIds.add(edge.targetNodeId);
    });
  const selectedMetricCode = sourceNodes
    .map((node) => metadataText(node.metadata, 'metricCode'))
    .find(Boolean);
  const edges = sourceEdges.filter((edge) => {
    if (graphMode === 'problems') {
      return isProblemStatus(edge.relationStatus);
    }
    if (graphMode === 'path') {
      return pathEdgeIds.size === 0 || pathEdgeIds.has(edge.id);
    }
    return true;
  });
  const visibleNodeIds = new Set<string>();
  edges.forEach((edge) => {
    visibleNodeIds.add(edge.sourceNodeId);
    visibleNodeIds.add(edge.targetNodeId);
  });
  const nodes = sourceNodes.filter((node) => {
    if (graphMode === 'problems') {
      return problemNodeIds.has(node.id);
    }
    if (graphMode === 'path') {
      return pathNodeIds.size === 0 || pathNodeIds.has(node.id);
    }
    if (graphMode === 'metric') {
      const metricCode = metadataText(node.metadata, 'metricCode');
      return !metricCode || !selectedMetricCode || metricCode === selectedMetricCode || node.column === 'metric' || node.column === 'run';
    }
    return visibleNodeIds.size === 0 || visibleNodeIds.has(node.id) || node.column === 'run' || node.column === 'metric';
  });
  const maxVisible = graph?.viewport?.maxVisiblePerColumn ?? 8;

  if (!graph || nodes.length === 0) {
    return (
      <div className={styles.evidenceTraceObjectGraphEmpty}>
        Нет сохраненных связей для графа объектов.
      </div>
    );
  }

  return (
    <div className={styles.evidenceTraceObjectGraph} aria-label="Граф объектной трассировки">
      {columns.map((column) => {
        const columnNodes = nodes.filter((node) => node.column === column.code);
        return (
          <div key={column.code} className={styles.evidenceTraceObjectGraphColumn}>
            <div className={styles.evidenceTraceObjectGraphColumnHeader}>
              <span>{translateKnownText(column.label)}</span>
              <strong>{columnNodes.length}</strong>
            </div>
            <div className={styles.evidenceTraceObjectGraphNodeStack}>
              {columnNodes.slice(0, maxVisible).map((node) => {
                const edge = edgeForNode(edges, node);
                const selectId = edge?.linkId ?? node.objectRef ?? node.id;
                const metricCode = metadataText(node.metadata, 'metricCode');
                const selected = Boolean(selectedEvidenceId && (
                  selectedEvidenceId === node.objectRef
                  || selectedEvidenceId === node.id
                  || selectedEvidenceId === edge?.linkId
                ));
                const inPath = pathNodeIds.has(node.id);
                return (
                  <Button
                    type="button"
                    key={node.id}
                    className={`${styles.evidenceTraceObjectGraphNode} ${selected ? styles.evidenceTraceObjectGraphNodeSelected : ''} ${inPath ? styles.evidenceTraceObjectGraphNodePath : ''}`}
                    onClick={() => onSelect(selectId, metricCode)}
                    title={display(node.subtitle ?? node.objectRef)}
                  >
                    <span className={styles.evidenceTraceObjectIcon}>{objectIcon(node.objectType)}</span>
                    <span className={styles.evidenceTraceObjectGraphNodeText}>
                      <strong>{normalize(node.objectType) === 'metric_result'
                        ? displayMetricName(metricCode ?? node.objectRef, node.label ?? node.objectRef)
                        : translateKnownText(node.label ?? node.objectRef)}</strong>
                      <small>{typeLabel(node.objectType)} · {translateKnownText(node.subtitle)}</small>
                    </span>
                    <span className={`${styles.evidenceTraceBadge} ${relationBadgeClass(node.status)}`}>
                      {displayStatus(node.status)}
                    </span>
                    <span className={styles.evidenceTraceNodeIndicators}>
                      {node.synthetic ? <small>разрыв</small> : null}
                      {edge?.verified ? <small>verified</small> : null}
                      {inPath ? <small>путь</small> : null}
                    </span>
                    <span className={styles.evidenceTraceObjectGraphMetrics}>
                      <span className={styles.evidenceTraceCoverageTrack}>
                          <span
                          className={cspClassName({ width: `${Math.max(0, Math.min(100, ratioToPercent(node.coveragePercent) ?? 0))}%` }, `${styles.evidenceTraceCoverageBar} ${coverageClass(node.status)}`)}
                        />
                      </span>
                      <small>{formatPercent(node.coveragePercent, 0)} · уверенность {formatPercent(node.confidence, 0)}</small>
                    </span>
                    {edge ? <em>{translateKnownText(edge.label ?? edge.relationType)}</em> : null}
                  </Button>
                );
              })}
              {columnNodes.length > maxVisible ? (
                <div className={styles.evidenceTraceObjectGraphMore}>+ еще {columnNodes.length - maxVisible}</div>
              ) : null}
            </div>
          </div>
        );
      })}
      <div className={styles.evidenceTraceEdgeList} aria-label="Связи графа">
        {edges.length === 0 ? (
          <span>Связи не попали в текущий режим графа</span>
        ) : edges.slice(0, 18).map((edge) => (
          <Button
            type="button"
            key={edge.id}
            className={`${styles.evidenceTraceEdgeChip} ${pathEdgeIds.has(edge.id) ? styles.evidenceTraceEdgeChipPath : ''}`}
            onClick={() => onSelect(edge.linkId ?? edge.id, metadataText(edge.metadata, 'metricCode'))}
          >
            <span className={`${styles.evidenceTraceEdgeLine} ${coverageClass(edge.relationStatus)}`} />
            <strong>{translateKnownText(edge.label ?? edge.relationType)}</strong>
            <small>{displayStatus(edge.relationStatus)} · {formatPercent(edge.coveragePercent, 0)}</small>
          </Button>
        ))}
      </div>
    </div>
  );
};

const SummaryList: React.FC<{ title: string; items: EvidenceTraceSummary[] }> = ({ title, items }) => (
  <section className={styles.evidenceTraceInspectorGroup}>
    <div className={styles.evidenceTraceInspectorGroupTitle}>
      <span>{title}</span>
      <span>{items.length}</span>
    </div>
    {items.length === 0 ? (
      <div className={styles.evidenceTraceTinyEmpty}>Нет объектов</div>
    ) : (
      items.slice(0, 5).map((item) => (
        <div key={`${item.linkId ?? item.objectId}-${item.relationStatus}`} className={styles.evidenceTraceSummaryItem}>
          <span className={styles.evidenceTraceObjectIcon}>{objectIcon(item.objectType)}</span>
          <span className={styles.evidenceTraceSummaryText}>
            <strong>{translateKnownText(item.label)}</strong>
            <small>{translateKnownText(item.subtitle ?? item.metricCode)}</small>
          </span>
          <span className={`${styles.evidenceTraceBadge} ${relationBadgeClass(item.relationStatus)}`}>
            {item.relationLabel ?? display(item.relationStatus)}
          </span>
        </div>
      ))
    )}
  </section>
);

export const EvidenceTracePage: React.FC = () => {
  const { search, navigate } = useRouter();
  const searchParams = useMemo(() => new URLSearchParams(search), [search]);
  const runId = searchParams.get('runId')?.trim() ?? '';
  const relationStatus = searchParams.get('relationStatus') ?? 'all';
  const objectType = searchParams.get('objectType') ?? 'all';
  const selectedEvidenceId = searchParams.get('selectedEvidenceId') ?? undefined;
  const selectedMetricCode = searchParams.get('selectedMetricCode') ?? undefined;
  const graphMode = (graphModeOptions.some((option) => option.value === searchParams.get('graphMode'))
    ? searchParams.get('graphMode')
    : 'full') as GraphMode;
  const offset = Math.max(0, parseIntParam(searchParams.get('offset'), 0));
  const limit = Math.min(Math.max(50, parseIntParam(searchParams.get('limit'), 50)), 100);
  const query = useMemo(() => ({
    modelVersionId: searchParams.get('modelVersionId') ?? undefined,
    projectId: searchParams.get('projectId') ?? undefined,
    selectedMetricCode,
    selectedEvidenceId,
    relationStatus,
    objectType,
    query: searchParams.get('query') ?? undefined,
    offset,
    limit,
  }), [searchParams, selectedMetricCode, selectedEvidenceId, relationStatus, objectType, offset, limit]);
  const evidenceTraceQuery = useEvidenceTrace(runId || undefined, query);
  const updateEvidenceLink = useUpdateEvidenceLinkReview();
  const bulkUpdateEvidenceLinks = useBulkUpdateEvidenceLinkReview();
  const [reviewNote, setReviewNote] = useState('');
  const [reviewReason, setReviewReason] = useState('');
  const [reviewOwner, setReviewOwner] = useState('');
  const [pendingBulkReview, setPendingBulkReview] = useState<{
    linkIds: string[];
    relationStatus: string;
    verified: boolean;
  } | null>(null);
  const data = evidenceTraceQuery.data;
  const selectedRow = useMemo(() => {
    const rows = data?.relatedObjects ?? [];
    return rows.find((item) => isSelected(item, selectedEvidenceId)) ?? rows[0] ?? null;
  }, [data?.relatedObjects, selectedEvidenceId]);
  const selectedGraphContext = useMemo(() => {
    const graph = data?.objectGraph;
    if (!graph || !selectedEvidenceId) {
      return null;
    }
    const edge = graph.edges.find((item) => item.linkId === selectedEvidenceId || item.id === selectedEvidenceId);
    const node = graph.nodes.find((item) => item.id === selectedEvidenceId || item.objectRef === selectedEvidenceId);
    const sourceNode = edge ? graph.nodes.find((item) => item.id === edge.sourceNodeId) : null;
    const targetNode = edge ? graph.nodes.find((item) => item.id === edge.targetNodeId) : null;
    return { edge, node, sourceNode, targetNode };
  }, [data?.objectGraph, selectedEvidenceId]);

  useEffect(() => {
    setReviewNote(selectedRow?.reviewerNote ?? '');
    setReviewReason(selectedRow?.reviewerReason ?? '');
    setReviewOwner(selectedRow?.owner ?? '');
  }, [selectedRow?.linkId, selectedRow?.objectId, selectedRow?.reviewerNote, selectedRow?.reviewerReason, selectedRow?.owner]);

  const updateQuery = (patch: Record<string, string | number | undefined | null>, resetOffset = true) => {
    if (!runId) {
      return;
    }
    const hasPatch = (key: string): boolean => Object.prototype.hasOwnProperty.call(patch, key);
    const next = {
      runId,
      modelVersionId: query.modelVersionId,
      projectId: query.projectId,
      selectedMetricCode: hasPatch('selectedMetricCode') ? patch.selectedMetricCode : query.selectedMetricCode,
      selectedEvidenceId: hasPatch('selectedEvidenceId') ? patch.selectedEvidenceId : query.selectedEvidenceId,
      graphMode: hasPatch('graphMode') ? patch.graphMode : graphMode,
      relationStatus: hasPatch('relationStatus') ? patch.relationStatus : query.relationStatus,
      objectType: hasPatch('objectType') ? patch.objectType : query.objectType,
      query: hasPatch('query') ? patch.query : query.query,
      offset: resetOffset ? 0 : hasPatch('offset') ? patch.offset : query.offset,
      limit: hasPatch('limit') ? patch.limit : query.limit,
    };
    navigate(`/agentops/evidence-trace${buildSearch(next)}`);
  };

  const runScopedPath = (path: string): string => buildSearch({
    runId,
    modelVersionId: query.modelVersionId,
    projectId: query.projectId,
    selectedMetricCode: data?.pageMeta.selectedMetricCode ?? query.selectedMetricCode,
  }).replace('?', `${path}?`);

  const submitReview = (relationStatusValue: string, verified: boolean) => {
    if (!runId || !selectedRow?.linkId) {
      toast.error('Для этой связи нет сохраненной записи доказательства');
      return;
    }
    updateEvidenceLink.mutate(
      {
        runId,
        linkId: selectedRow.linkId,
        payload: {
          relationStatus: relationStatusValue,
          verified,
          reviewerNote: reviewNote,
          reviewerReason: reviewReason,
          owner: reviewOwner,
          metadata: { source: 'evidence_trace_page' },
        },
      },
      {
        onSuccess: () => toast.success('Статус связи обновлен'),
        onError: () => toast.error('Не удалось обновить связь'),
      }
    );
  };

  const bulkReviewProblems = (relationStatusValue: string, verified: boolean) => {
    if (!runId) {
      return;
    }
    const linkIds = Array.from(new Set([
      ...(data?.selectedMetric?.problemLinks ?? []).map((item) => item.linkId).filter(Boolean),
      ...(data?.relatedObjects ?? [])
      .filter((item) => item.linkId)
      .filter((item) => ['missing', 'ambiguous', 'unverified', 'partial'].includes(normalize(item.relationStatus)))
        .map((item) => item.linkId as string),
    ])) as string[];
    if (linkIds.length === 0) {
      toast.error('Нет сохраненных проблемных связей для массового действия');
      return;
    }
    setPendingBulkReview({ linkIds, relationStatus: relationStatusValue, verified });
  };

  const confirmBulkReview = () => {
    if (!runId || !pendingBulkReview) {
      return;
    }
    bulkUpdateEvidenceLinks.mutate(
      {
        runId,
        payload: {
          linkIds: pendingBulkReview.linkIds,
          relationStatus: pendingBulkReview.relationStatus,
          verified: pendingBulkReview.verified,
          reviewerNote: reviewNote,
          reviewerReason: reviewReason,
          owner: reviewOwner,
          metadata: { source: 'evidence_trace_bulk_action' },
        },
      },
      {
        onSuccess: () => {
          toast.success(`Обновлено связей: ${pendingBulkReview.linkIds.length}`);
          setPendingBulkReview(null);
        },
        onError: () => toast.error('Не удалось массово обновить связи'),
      }
    );
  };

  const sharePage = () => {
    void navigator.clipboard?.writeText(window.location.href)
      .then(() => toast.success('Ссылка скопирована'))
      .catch(() => toast.error('Не удалось скопировать ссылку'));
  };

  if (!runId) {
    return (
      <AgentOpsGovernanceTemplate title="Доказательства и трассировка" subtitle="Трассировка доказательств оценки">
        <div className={styles.evidenceTraceEmptyState}>
          <Database size={28} />
          <h2>Укажите ID запуска</h2>
          <p>Экран открывается для конкретного запуска оценки.</p>
          <Button type="button" className={styles.secondaryButton} onClick={() => navigate('/ai-agent-testing')}>
            Открыть результаты запусков
          </Button>
        </div>
      </AgentOpsGovernanceTemplate>
    );
  }

  if (evidenceTraceQuery.isLoading) {
    return (
      <AgentOpsGovernanceTemplate title="" subtitle="" hideHeader>
        <div className={styles.evidenceTraceShell}>
          <div className={`${styles.evidenceTraceSkeleton} ${styles.evidenceTraceSkeletonHeader}`} />
          <div className={styles.evidenceTraceMainGrid}>
            <div className={styles.evidenceTraceLeftColumn}>
              <div className={`${styles.evidenceTraceSkeleton} ${styles.evidenceTraceSkeletonGraph}`} />
              <div className={`${styles.evidenceTraceSkeleton} ${styles.evidenceTraceSkeletonTable}`} />
            </div>
            <div className={`${styles.evidenceTraceSkeleton} ${styles.evidenceTraceSkeletonInspector}`} />
          </div>
        </div>
      </AgentOpsGovernanceTemplate>
    );
  }

  if (evidenceTraceQuery.isError || !data) {
    const details = errorDetails(evidenceTraceQuery.error);
    return (
      <AgentOpsGovernanceTemplate title="" subtitle="" hideHeader>
        <div className={styles.evidenceTraceErrorState}>
          <AlertTriangle size={22} />
          <div>
            <h2>Не удалось загрузить доказательства</h2>
            <p>Запуск: {runId}</p>
            <p>{details.reason}</p>
            <p>{details.hint}</p>
          </div>
          <Button type="button" className={styles.evidenceTraceButton} onClick={() => void evidenceTraceQuery.refetch()}>
            <RefreshCw size={16} />
            Повторить
          </Button>
        </div>
      </AgentOpsGovernanceTemplate>
    );
  }

  const header = data.header;
  const metric = data.selectedMetric;
  const quality = data.qualityMetrics;
  const pageStart = data.pageMeta.total === 0 ? 0 : data.pageMeta.offset + 1;
  const pageEnd = Math.min(data.pageMeta.offset + data.pageMeta.returned, data.pageMeta.total);
  const canGoPrevious = data.pageMeta.offset > 0;
  const canGoNext = data.pageMeta.offset + data.pageMeta.limit < data.pageMeta.total;

  return (
    <AgentOpsGovernanceTemplate title="" subtitle="" hideHeader>
      <div className={styles.evidenceTraceShell}>
        <header className={styles.evidenceTraceHeader}>
          <div className={styles.evidenceTraceHeaderTop}>
            <div className={styles.evidenceTraceTitleBlock}>
              <div className={styles.evidenceTraceTitleRow}>
                <h1>Оценка: {translateKnownText(header.agentName)} - проверка соответствия и качества</h1>
                <span className={`${styles.evidenceTraceStatusPill} ${relationBadgeClass(header.status ?? header.verdict)}`}>
                  {displayStatus(header.status ?? header.verdict)}
                </span>
              </div>
              <div className={styles.evidenceTraceMetaGrid}>
                <div><span>ID оценки</span><strong>{display(header.displayEvaluationId)}</strong></div>
                <div><span>Запуск</span><strong>{display(header.displayRunId ?? header.runId)}</strong></div>
                <div><span>Модель</span><strong>{display(header.modelName)}</strong></div>
                <div><span>Дата</span><strong>{formatDateTime(header.startedAt ?? header.calculatedAt)}</strong></div>
                <div><span>Длительность</span><strong>{formatDuration(header.durationMs)}</strong></div>
                <div><span>Инициатор</span><strong>{display(header.initiator)}</strong></div>
                <div><span>Версия сценария</span><strong>{display(header.scenarioVersion)}</strong></div>
              </div>
            </div>
            <div className={styles.evidenceTraceHeaderActions}>
              <Button type="button" className={styles.evidenceTraceButton} onClick={sharePage}>
                <MessageSquareText size={16} />
                Поделиться
              </Button>
              <Button type="button" className={styles.evidenceTraceButton} onClick={() => void evidenceTraceQuery.refetch()}>
                <RefreshCw size={16} className={evidenceTraceQuery.isFetching ? styles.spin : undefined} />
                Обновить
              </Button>
              <Button type="button" className={styles.evidenceTraceIconButton} onClick={() => navigate(runScopedPath('/agentops/run-inspector'))} title="Инспектор">
                <Wrench size={16} />
              </Button>
            </div>
          </div>
          <nav className={styles.evidenceTraceTabs}>
            {data.tabs.map((tab) => (
              <Button
                type="button"
                key={tab.code}
                className={tab.active ? styles.evidenceTraceTabActive : undefined}
                onClick={() => navigate(evidencePath(runId, {
                  modelVersionId: query.modelVersionId,
                  projectId: query.projectId,
                  selectedMetricCode: data.pageMeta.selectedMetricCode ?? query.selectedMetricCode,
                  ...(tabPathByCode[tab.code] === '/agentops/evidence-trace' ? {} : { selectedEvidenceId: undefined }),
                }).replace('/agentops/evidence-trace', tabPathByCode[tab.code] ?? '/agentops/evidence-trace'))}
              >
                {tab.label}
              </Button>
            ))}
          </nav>
        </header>

        <div className={styles.evidenceTraceMainGrid}>
          <div className={styles.evidenceTraceLeftColumn}>
            <section className={styles.evidenceTraceGraphPanel}>
              <div className={styles.evidenceTracePanelHeader}>
                <h2>Граф связей доказательств</h2>
                <div className={styles.evidenceTraceGraphControls}>
                  <div className={styles.evidenceTraceGraphModeControl} aria-label="Режим графа">
                    {graphModeOptions.map((option) => (
                      <Button
                        type="button"
                        key={option.value}
                        className={graphMode === option.value ? styles.evidenceTraceTabActive : undefined}
                        onClick={() => updateQuery({ graphMode: option.value }, false)}
                      >
                        {option.label}
                      </Button>
                    ))}
                  </div>
                  <Label>
                    <span>Уровень детализации</span>
                    <Select className={styles.platformEvidenceGraphSelect} value={data.graph.detailLevel ?? 'standard'} onChange={() => undefined}>
                      <option value="standard">Стандартный</option>
                    </Select>
                  </Label>
                  <span className={styles.evidenceTraceSwitchLabel}>
                    <span className={styles.evidenceTraceSwitch} />
                    Только связанные
                  </span>
                </div>
              </div>
              <div className={styles.evidenceTraceStageGrid}>
                {data.graph.stages.map((stage, index) => (
                  <React.Fragment key={stage.code}>
                    <Button
                      type="button"
                      className={`${styles.evidenceTraceStageCard} ${stageToneClass(stage.tone)}`}
                      title={stage.description ?? stage.label}
                      onClick={() => updateQuery({
                        selectedMetricCode: stage.code === 'metrics' ? data.pageMeta.selectedMetricCode ?? metric?.metricCode : query.selectedMetricCode,
                        objectType: stage.filterObjectType && stage.filterObjectType !== 'all' ? stage.filterObjectType : 'all',
                        relationStatus: stage.filterRelationStatus && stage.filterRelationStatus !== 'all' ? stage.filterRelationStatus : 'all',
                      })}
                    >
                      <strong>{translateKnownText(stage.label)}</strong>
                      <span>{stage.count}</span>
                    </Button>
                    {index < data.graph.stages.length - 1 ? <span className={styles.evidenceTraceConnector}>→</span> : null}
                  </React.Fragment>
                ))}
              </div>
              <div className={styles.evidenceTraceQualityGrid} aria-label="Метрики качества трассировки">
                <div><span>Связи</span><strong>{formatNumber(quality?.totalLinks ?? data.pageMeta.total, 0)}</strong></div>
                <div><span>Проверено</span><strong>{formatPercent(quality?.reviewCoveragePercent ?? data.pageMeta.reviewCoveragePercent, 0)}</strong></div>
                <div><span>Проблемы</span><strong>{formatNumber(quality?.unresolvedIssueCount ?? data.pageMeta.unresolvedIssueCount, 0)}</strong></div>
                <div><span>Среднее покрытие</span><strong>{formatPercent(quality?.averageCoveragePercent ?? data.pageMeta.averageCoveragePercent, 0)}</strong></div>
                <div><span>Сохранено</span><strong>{formatNumber(quality?.storedLinkCount ?? data.pageMeta.storedLinkCount, 0)}</strong></div>
                <div><span>Непроверено</span><strong>{formatNumber(data.pageMeta.unverifiedCount, 0)}</strong></div>
              </div>
              <section className={styles.evidenceTraceHealthPanel} aria-label="Здоровье данных трассировки">
                <div className={styles.evidenceTraceInspectorGroupTitle}>
                  <span>Здоровье данных</span>
                  <span className={`${styles.evidenceTraceBadge} ${healthBadgeClass(data.dataHealth?.status)}`}>
                    {data.dataHealth?.label ?? 'Нет диагностики'}
                  </span>
                </div>
                <div className={styles.evidenceTraceHealthGrid}>
                  <div><span>Узлы</span><strong>{formatNumber(data.dataHealth?.graphNodeCount ?? data.objectGraph?.nodes.length ?? 0, 0)}</strong></div>
                  <div><span>Ребра</span><strong>{formatNumber(data.dataHealth?.graphEdgeCount ?? data.objectGraph?.edges.length ?? 0, 0)}</strong></div>
                  <div><span>Без метрики</span><strong>{formatNumber(data.dataHealth?.linksWithoutMetricCount ?? 0, 0)}</strong></div>
                  <div><span>Без источника</span><strong>{formatNumber(data.dataHealth?.linksWithoutSourceRefCount ?? 0, 0)}</strong></div>
                </div>
                {(data.dataHealth?.issues ?? []).length > 0 ? (
                  <div className={styles.evidenceTraceHealthIssues}>
                    {(data.dataHealth?.issues ?? []).slice(0, 4).map((issue) => (
                      <span key={issue.code}>
                        <strong>{issue.count}</strong> {issue.label}. {issue.suggestedAction}
                      </span>
                    ))}
                  </div>
                ) : null}
              </section>
              <ObjectTraceabilityGraph
                graph={data.objectGraph}
                selectedEvidenceId={selectedEvidenceId}
                graphMode={graphMode}
                onSelect={(evidenceId, metricCode) => updateQuery({
                  selectedEvidenceId: evidenceId,
                  selectedMetricCode: metricCode ?? data.pageMeta.selectedMetricCode ?? query.selectedMetricCode,
                }, false)}
              />
              <div className={styles.evidenceTraceStageDetails}>
                {data.graph.stages.map((stage) => (
                  <div key={`${stage.code}-details`}>
                    <strong>{translateKnownText(stage.description)}</strong>
                    <span>{stage.examples?.slice(0, 2).map(translateKnownText).join(' · ') || '-'}</span>
                  </div>
                ))}
              </div>
            </section>

            <section className={styles.evidenceTraceTablePanel}>
              <div className={styles.evidenceTraceTableToolbar}>
                <h2>Связанные объекты ({data.pageMeta.total})</h2>
                <div className={styles.evidenceTraceTableControls}>
                  <Select className={styles.platformEvidenceObjectTypeSelect} value={objectType} onChange={(event) => updateQuery({ objectType: event.target.value })}>
                    {typeOptions.map((option) => <option key={option.value} value={option.value}>{option.label}</option>)}
                  </Select>
                  <Select className={styles.platformEvidenceTableSelect} value={relationStatus} onChange={(event) => updateQuery({ relationStatus: event.target.value })}>
                    {relationOptions.map((option) => <option key={option.value} value={option.value}>{option.label}</option>)}
                  </Select>
                  <SearchBox
                    className={styles.evidenceTraceSearch}
                    size="medium"
                    value={query.query ?? ''}
                    placeholder="Поиск по таблице..."
                    aria-label="Поиск по таблице доказательств"
                    onChange={(event) => updateQuery({ query: event.target.value })}
                  />
                  <Button
                    type="button"
                    className={styles.evidenceTraceButton}
                    onClick={() => updateQuery({ relationStatus: data.pageMeta.missingCount > 0 ? 'missing' : 'ambiguous' })}
                  >
                    <SlidersHorizontal size={16} />
                    Проблемы
                  </Button>
                  <Button
                    type="button"
                    className={styles.evidenceTraceButton}
                    onClick={() => bulkReviewProblems('supports', true)}
                    disabled={bulkUpdateEvidenceLinks.isPending}
                  >
                    <CheckCircle2 size={16} />
                    Проверить проблемы
                  </Button>
                </div>
              </div>

              {pendingBulkReview ? (
                <div className={styles.evidenceTraceBulkPreview}>
                  <AlertTriangle size={16} />
                  <span>
                    Будут обновлены видимые проблемные связи: <strong>{pendingBulkReview.linkIds.length}</strong>.
                    Статус станет {displayStatus(pendingBulkReview.relationStatus)}.
                  </span>
                  <Button type="button" className={styles.evidenceTraceButton} onClick={confirmBulkReview} disabled={bulkUpdateEvidenceLinks.isPending}>
                    Подтвердить массовое ревью
                  </Button>
                  <Button type="button" className={styles.evidenceTraceIconButton} onClick={() => setPendingBulkReview(null)} title="Отменить массовое действие">
                    <XCircle size={16} />
                  </Button>
                </div>
              ) : null}

              {data.relatedObjects.length === 0 ? (
                <div className={styles.evidenceTraceEmptyState}>
                  <FileText size={24} />
                  <h2>Доказательства для выбранной метрики не найдены</h2>
                  <Button type="button" className={styles.evidenceTraceButton} onClick={() => navigate(runScopedPath('/agentops/run-inspector'))}>
                    Открыть инспектор
                  </Button>
                </div>
              ) : (
                <>
                  <div className={styles.evidenceTraceTableWrap}>
                    <table className={styles.evidenceTraceTable}>
                      <thead>
                        <tr>
                          <th>Объект</th>
                          <th>Тип</th>
                          <th>Источник</th>
                          <th>Связанная метрика</th>
                          <th>Покрытие доказательствами</th>
                          <th>Проверено</th>
                          <th>Основание</th>
                          <th>Обновлено</th>
                        </tr>
                      </thead>
                      <tbody>
                        {data.relatedObjects.map((item) => (
                          <tr
                            key={`${item.linkId ?? item.objectId}-${item.metricCode ?? 'metric'}`}
                            className={isSelected(item, selectedEvidenceId) ? styles.evidenceTraceRowSelected : undefined}
                            tabIndex={0}
                            onClick={() => updateQuery({
                              selectedEvidenceId: selectedObjectId(item),
                              selectedMetricCode: item.metricCode ?? query.selectedMetricCode,
                            }, false)}
                            onKeyDown={(event) => {
                              if (event.key === 'Enter') {
                                updateQuery({
                                  selectedEvidenceId: selectedObjectId(item),
                                  selectedMetricCode: item.metricCode ?? query.selectedMetricCode,
                                }, false);
                              }
                            }}
                          >
                            <td>
                              <div className={styles.evidenceTraceObjectCell}>
                                <span className={styles.evidenceTraceObjectIcon}>{objectIcon(item.objectType)}</span>
                                <span>
                                  <strong>{translateKnownText(item.objectLabel ?? item.objectId)}</strong>
                                  <small>{translateKnownText(item.objectSubtitle)}</small>
                                </span>
                              </div>
                            </td>
                            <td><span className={styles.evidenceTraceTypeBadge}>{typeLabel(item.objectType)}</span></td>
                            <td>
                              <div className={styles.evidenceTraceTableStack}>
                                <strong>{translateKnownText(item.source)}</strong>
                                <small>{display(item.evidenceSourceLabel)}</small>
                              </div>
                            </td>
                            <td>
                              <Button
                                type="button"
                                className={styles.evidenceTraceMetricLink}
                                onClick={(event) => {
                                  event.stopPropagation();
                                  updateQuery({ selectedMetricCode: item.metricCode, selectedEvidenceId: selectedObjectId(item) }, false);
                                }}
                              >
                                {displayMetricName(item.metricCode, item.metricName)}
                              </Button>
                            </td>
                            <td>
                              <div className={styles.evidenceTraceCoverageCell}>
                                <span className={`${styles.evidenceTraceBadge} ${relationBadgeClass(item.relationStatus)}`}>
                                  {item.relationLabel ?? display(item.relationStatus)}
                                </span>
                                <span className={styles.evidenceTraceCoverageTrack}>
                                    <span
                                    className={cspClassName({ width: `${Math.max(0, Math.min(100, ratioToPercent(item.coveragePercent) ?? 0))}%` }, `${styles.evidenceTraceCoverageBar} ${coverageClass(item.relationStatus)}`)}
                                  />
                                </span>
                                <small>{formatPercent(item.coveragePercent, 0)}</small>
                              </div>
                            </td>
                            <td>
                              <span className={item.verified ? styles.evidenceTraceVerified : styles.evidenceTraceNotVerified}>
                                {item.verified ? <CheckCircle2 size={15} /> : <XCircle size={15} />}
                                {item.verified ? 'Да' : 'Нет'}
                              </span>
                            </td>
                            <td>
                              <div className={styles.evidenceTraceTableStack}>
                                <strong>{displayReviewerReason(item.reviewerReason) !== '-' ? displayReviewerReason(item.reviewerReason) : translateKnownText(item.reviewerNote)}</strong>
                                <small>{translateKnownText(item.owner ?? item.reviewerId)}</small>
                              </div>
                            </td>
                            <td>{formatDateTime(item.lastUpdated)}</td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                  <div className={styles.evidenceTraceCards}>
                    {data.relatedObjects.map((item) => (
                      <Button
                        type="button"
                        key={`${item.linkId ?? item.objectId}-card`}
                        className={`${styles.evidenceTraceObjectCard} ${isSelected(item, selectedEvidenceId) ? styles.evidenceTraceObjectCardSelected : ''}`}
                        onClick={() => updateQuery({ selectedEvidenceId: selectedObjectId(item), selectedMetricCode: item.metricCode ?? query.selectedMetricCode }, false)}
                      >
                        <span className={styles.evidenceTraceObjectIcon}>{objectIcon(item.objectType)}</span>
                        <span>
                          <strong>{translateKnownText(item.objectLabel ?? item.objectId)}</strong>
                          <small>{typeLabel(item.objectType)} · {translateKnownText(item.source)}</small>
                        </span>
                        <span className={`${styles.evidenceTraceBadge} ${relationBadgeClass(item.relationStatus)}`}>
                          {item.relationLabel ?? display(item.relationStatus)}
                        </span>
                      </Button>
                    ))}
                  </div>
                </>
              )}

              <footer className={styles.evidenceTracePagination}>
                <span>{pageStart}-{pageEnd} из {data.pageMeta.total}</span>
                <div>
                  <Button type="button" className={styles.evidenceTraceIconButton} disabled={!canGoPrevious} onClick={() => updateQuery({ offset: Math.max(0, offset - limit) }, false)}>
                    <ChevronLeft size={16} />
                  </Button>
                  <Button type="button" className={styles.evidenceTraceIconButton} disabled={!canGoNext} onClick={() => updateQuery({ offset: offset + limit }, false)}>
                    <ChevronRight size={16} />
                  </Button>
                  <Select value={limit} onChange={(event) => updateQuery({ limit: Number(event.target.value) })}>
                    <option value={50}>50 / стр.</option>
                    <option value={100}>100 / стр.</option>
                  </Select>
                </div>
              </footer>
            </section>
          </div>

          <DetailsDrawer
            open
            inline
            modalType="non-modal"
            semanticRole="complementary"
            ariaLabel="Инспектор доказательств"
            title={(
              <div>
                <span className={styles.evidenceTraceEyebrow}>Выбрана метрика</span>
                <h2>{displayMetricName(metric?.metricCode, metric?.metricName)}</h2>
              </div>
            )}
            closeLabel="Закрыть выбор"
            closeButtonClassName={styles.evidenceTraceIconButton}
            headerClassName={`${styles.evidenceTraceInspectorTop} ${styles.evidenceTraceInspectorHeader}`}
            drawerClassName={styles.evidenceTraceInspector}
            onOpenChange={(open) => {
              if (!open) updateQuery({ selectedEvidenceId: undefined }, false);
            }}
            manageFocus={false}
            dismissOnEscape={false}
          >
            <div className={styles.evidenceTraceInspectorContent}>
            <div className={styles.evidenceTraceMetricScore}>
              <span className={styles.evidenceTraceMetricIcon}><GitBranch size={20} /></span>
              <div>
                <strong>{formatNumber(metric?.scorePercent ?? header.scorePercent, 1)}</strong>
                <small>/100</small>
              </div>
              <span className={`${styles.evidenceTraceBadge} ${relationBadgeClass(metric?.status)}`}>
                {metric?.statusLabel ?? display(metric?.status)}
              </span>
            </div>

            <div className={styles.evidenceTraceFormulaCard}>
              <h3>Как рассчитывается</h3>
              <p>{metric?.formulaBreakdown?.explanation ?? 'Метрика показывает покрытие обязательных связей доказательствами.'}</p>
              <strong>{shortFormula(data)}</strong>
              <span className={styles.evidenceTraceSourceLabel}>{metric?.formulaBreakdown?.sourceLabel ?? 'Источник не указан'}</span>
              <span className={styles.evidenceTraceSourceLabel}>Уверенность: {formatPercent(metric?.confidence ?? header.confidence, 0)}</span>
            </div>

            <section className={styles.evidenceTraceInspectorGroup}>
              <div className={styles.evidenceTraceInspectorGroupTitle}>
                <span>Покрытие по типам связей</span>
                <span>{metric?.relationCoverage?.length ?? 0}</span>
              </div>
              {(metric?.relationCoverage ?? []).length === 0 ? (
                <div className={styles.evidenceTraceTinyEmpty}>Нет связей для агрегации</div>
              ) : (
                (metric?.relationCoverage ?? []).map((item) => (
                  <div key={item.relationType} className={styles.evidenceTraceRelationCoverageItem}>
                    <div>
                      <strong>{translateKnownText(item.label)}</strong>
                      <small>{item.supports} / {item.partial} / {item.missing} из {item.total}</small>
                    </div>
                    <span className={`${styles.evidenceTraceBadge} ${relationBadgeClass(item.status)}`}>
                      {formatPercent(item.coveragePercent, 0)}
                    </span>
                    <span className={styles.evidenceTraceCoverageTrack}>
                        <span
                        className={cspClassName({ width: `${Math.max(0, Math.min(100, ratioToPercent(item.coveragePercent) ?? 0))}%` }, `${styles.evidenceTraceCoverageBar} ${coverageClass(item.status)}`)}
                      />
                    </span>
                  </div>
                ))
              )}
            </section>

            <section className={styles.evidenceTraceInspectorGroup}>
              <div className={styles.evidenceTraceInspectorGroupTitle}>
                <span>Слабые и отсутствующие связи</span>
                <span>{metric?.problemLinks?.length ?? 0}</span>
              </div>
              {(metric?.problemLinks ?? []).length === 0 ? (
                <div className={styles.evidenceTraceTinyEmpty}>Критичных разрывов не найдено</div>
              ) : (
                (metric?.problemLinks ?? []).slice(0, 6).map((item) => (
                  <Button
                    type="button"
                    key={`${item.linkId ?? item.targetRef}-${item.relationStatus}`}
                    className={styles.evidenceTraceProblemLink}
                    onClick={() => item.linkId && updateQuery({ selectedEvidenceId: item.linkId }, false)}
                  >
                    <span className={`${styles.evidenceTraceBadge} ${relationBadgeClass(item.relationStatus)}`}>
                      {impactLabel(item.impact)}
                    </span>
                    <span>
                      <strong>{display(item.targetRef)}</strong>
                      <small>{translateKnownText(item.sourceRef)} · {displayReviewerReason(item.reason) !== '-' ? displayReviewerReason(item.reason) : translateKnownText(item.reason)}</small>
                      <small>{display(item.suggestedAction)}</small>
                    </span>
                  </Button>
                ))
              )}
            </section>

            <section className={styles.evidenceTraceInspectorGroup}>
              <div className={styles.evidenceTraceInspectorGroupTitle}>
                <span>Источники расчета</span>
                <span>{metric?.calculationSources?.length ?? 0}</span>
              </div>
              {(metric?.calculationSources ?? []).map((source) => (
                <div key={source.code} className={styles.evidenceTraceSourceItem}>
                  <span>
                    <strong>{source.label}</strong>
                    <small>{source.sourceLabel}</small>
                  </span>
                  <span>
                    <strong>{display(source.value)}</strong>
                    <small>{confidenceLabel(source.confidence)}</small>
                  </span>
                </div>
              ))}
            </section>

            <div className={styles.evidenceTraceInspectorTabs}>
              <Button type="button" className={styles.evidenceTraceTabActive}>Обзор</Button>
              <Button type="button">Доказательства ({metric?.supportedCount ?? 0})</Button>
              <Button type="button">Проблемы ({(metric?.missingCount ?? 0) + (metric?.ambiguousCount ?? 0)})</Button>
            </div>

            <SummaryList title="Доказательства" items={metric?.supportedEvidence ?? []} />
            <SummaryList title="Отсутствующие связи" items={metric?.missingLinks ?? []} />
            <SummaryList title="Неоднозначности" items={metric?.ambiguities ?? []} />

            <section className={styles.evidenceTraceGraphContext}>
              <div className={styles.evidenceTraceInspectorGroupTitle}>
                <span>Контекст графа</span>
                {selectedGraphContext?.edge ? (
                  <span className={`${styles.evidenceTraceBadge} ${relationBadgeClass(selectedGraphContext.edge.relationStatus)}`}>
                    {displayStatus(selectedGraphContext.edge.relationStatus)}
                  </span>
                ) : null}
              </div>
              {selectedGraphContext?.edge ? (
                <>
                  <div className={styles.evidenceTraceContextRow}>
                    <span>Источник</span>
                    <strong>{translateKnownText(selectedGraphContext.sourceNode?.label ?? selectedGraphContext.edge.sourceNodeId)}</strong>
                  </div>
                  <div className={styles.evidenceTraceContextRow}>
                    <span>Цель</span>
                    <strong>{translateKnownText(selectedGraphContext.targetNode?.label ?? selectedGraphContext.edge.targetNodeId)}</strong>
                  </div>
                  <div className={styles.evidenceTraceContextRow}>
                    <span>Связь</span>
                    <strong>{translateKnownText(selectedGraphContext.edge.label ?? selectedGraphContext.edge.relationType)}</strong>
                  </div>
                  <div className={styles.evidenceTraceContextRow}>
                    <span>Покрытие</span>
                    <strong>{formatPercent(selectedGraphContext.edge.coveragePercent, 0)}</strong>
                  </div>
                  {metadataEntries(selectedGraphContext.edge.metadata).map(([key, value]) => (
                    <div key={key} className={styles.evidenceTraceContextRow}>
                      <span>{key}</span>
                      <strong>{translateKnownText(value)}</strong>
                    </div>
                  ))}
                </>
              ) : selectedGraphContext?.node ? (
                <>
                  <div className={styles.evidenceTraceContextRow}>
                    <span>Узел</span>
                    <strong>{translateKnownText(selectedGraphContext.node.label ?? selectedGraphContext.node.objectRef)}</strong>
                  </div>
                  <div className={styles.evidenceTraceContextRow}>
                    <span>Тип</span>
                    <strong>{typeLabel(selectedGraphContext.node.objectType)}</strong>
                  </div>
                  <div className={styles.evidenceTraceContextRow}>
                    <span>Статус</span>
                    <strong>{displayStatus(selectedGraphContext.node.status)}</strong>
                  </div>
                </>
              ) : (
                <div className={styles.evidenceTraceTinyEmpty}>Выберите узел или связь в графе</div>
              )}
            </section>

            <section className={styles.evidenceTraceSelectedObject}>
              <div className={styles.evidenceTraceInspectorGroupTitle}>
                <span>Выбранный объект</span>
                {selectedRow ? <span className={`${styles.evidenceTraceBadge} ${relationBadgeClass(selectedRow.relationStatus)}`}>{selectedRow.relationLabel}</span> : null}
              </div>
              {selectedRow ? (
                <>
                  <div className={styles.evidenceTraceSelectedObjectHead}>
                    <span className={styles.evidenceTraceObjectIcon}>{objectIcon(selectedRow.objectType)}</span>
                    <div>
                      <strong>{translateKnownText(selectedRow.objectLabel ?? selectedRow.objectId)}</strong>
                      <small>{typeLabel(selectedRow.objectType)} · {translateKnownText(selectedRow.source)}</small>
                    </div>
                  </div>
                  <Textarea
                    value={reviewNote}
                    onChange={(event) => setReviewNote(event.target.value)}
                    placeholder="Комментарий ревьюера"
                  />
                  <Select
                    value={reviewReason}
                    onChange={(event) => setReviewReason(event.target.value)}
                    className={styles.platformEvidenceReviewSelect}
                    aria-label="Причина ревью"
                  >
                    <option value="">Причина не указана</option>
                    <option value="source_confirmed">Источник подтвержден</option>
                    <option value="unknown_section">Неясный раздел</option>
                    <option value="outdated_document">Устаревший документ</option>
                    <option value="missing_source">Не хватает источника</option>
                    <option value="irrelevant_evidence">Нерелевантное доказательство</option>
                  </Select>
                  <Input
                    value={reviewOwner}
                    onChange={(event) => setReviewOwner(event.target.value)}
                    className={styles.evidenceTraceReviewInput}
                    placeholder="Владелец или команда"
                    aria-label="Владелец связи"
                  />
                  <div className={styles.evidenceTraceReviewActions}>
                    <Button type="button" onClick={() => submitReview('supports', true)} disabled={!selectedRow.linkId || updateEvidenceLink.isPending}>Проверено</Button>
                    <Button type="button" onClick={() => submitReview('ambiguous', false)} disabled={!selectedRow.linkId || updateEvidenceLink.isPending}>Нечетко</Button>
                    <Button type="button" onClick={() => submitReview('missing', false)} disabled={!selectedRow.linkId || updateEvidenceLink.isPending}>Нет доказательства</Button>
                    <Button type="button" onClick={() => submitReview('irrelevant', false)} disabled={!selectedRow.linkId || updateEvidenceLink.isPending}>Исключить</Button>
                  </div>
                </>
              ) : (
                <div className={styles.evidenceTraceTinyEmpty}>Объект не выбран</div>
              )}
            </section>

            <section className={styles.evidenceTraceInspectorGroup}>
              <div className={styles.evidenceTraceInspectorGroupTitle}>
                <span>Переходы</span>
                <span>{data.deepLinks.length}</span>
              </div>
              <div className={styles.evidenceTraceDeepLinks}>
                {data.deepLinks.map((link: EvidenceTraceDeepLink) => {
                  const path = openPath(link.path);
                  return (
                    <Button
                      type="button"
                      key={link.code}
                      onClick={() => path && navigate(path)}
                      disabled={!path}
                    >
                      <Link2 size={14} />
                      <span>
                        <strong>{link.label}</strong>
                        <small>{translateKnownText(link.description)}</small>
                      </span>
                    </Button>
                  );
                })}
              </div>
            </section>

            <section className={styles.evidenceTraceInspectorGroup}>
              <div className={styles.evidenceTraceInspectorGroupTitle}>
                <span>История ревью</span>
                <span>{data.reviewHistory.length}</span>
              </div>
              {data.reviewHistory.length === 0 ? (
                <div className={styles.evidenceTraceTinyEmpty}>История изменений пока пуста</div>
              ) : (
                <div className={styles.evidenceTraceHistoryList}>
                  {data.reviewHistory.slice(0, 5).map((event) => (
                    <div key={event.eventId ?? `${event.linkId}-${event.createdAt}`} className={styles.evidenceTraceHistoryItem}>
                      <History size={14} />
                      <span>
                        <strong>{display(event.objectRef ?? event.metricCode)}</strong>
                        <small>{translateKnownText(event.actor)} · {displayStatus(event.previousStatus)} → {displayStatus(event.newStatus)}</small>
                        <small>{formatDateTime(event.createdAt)} · {displayReviewerReason(event.reason)}</small>
                        {(event.previousReviewerNote || event.newReviewerNote) ? (
                          <small>{display(event.previousReviewerNote)} → {display(event.newReviewerNote)}</small>
                        ) : null}
                      </span>
                    </div>
                  ))}
                </div>
              )}
            </section>

            <section className={styles.evidenceTraceAudit}>
              {normalize(data.auditStatus.status) === 'verified' ? <ShieldCheck size={18} /> : <AlertTriangle size={18} />}
              <div>
                <strong>{data.auditStatus.label ?? 'Требует проверки'}</strong>
                <span>Последняя проверка: {formatDateTime(data.auditStatus.lastReviewedAt)}</span>
                <span>Ревьюер: {display(data.auditStatus.reviewerName ?? data.auditStatus.reviewerId)}</span>
                <span>Покрытие ревью: {formatPercent(data.auditStatus.reviewCoveragePercent ?? quality?.reviewCoveragePercent, 0)}</span>
              </div>
              <Button type="button" className={styles.evidenceTraceButton} onClick={() => navigate(`/agentops/runs/${encodeURIComponent(runId)}/review`)}>
                Открыть ревью
              </Button>
            </section>
            </div>
          </DetailsDrawer>
        </div>
      </div>
    </AgentOpsGovernanceTemplate>
  );
};
