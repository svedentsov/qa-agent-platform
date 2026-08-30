import React, { useEffect, useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  AlertTriangle,
  Bell,
  Braces,
  CheckCircle2,
  ChevronRight,
  Clock3,
  Copy,
  ExternalLink,
  FileText,
  GitCompare,
  HelpCircle,
  Play,
  RefreshCw,
  ShieldCheck,
  UserCircle,
} from 'lucide-react';
import { getProjects, testCaseExists } from '../../tms/api/testCaseApi';
import { getProjectRequirements, RequirementDto } from '../../tms/api/requirementsApi';
import { TestCaseProject } from '../../tms/types';
import { useTestCasesStore } from '../../tms/useTestCasesStore';
import { useRouter } from '../../../hooks/useRouter';
import {
  Button,
  Checkbox,
  Field,
  Input,
  SearchInput,
  Select,
  Tabs,
  Textarea,
  ToggleButton,
  platformToast,
} from '../../../components';
import {
  compareDraftGenerationRuns,
  createDraftGenerationRun,
  getDraftGenerationRuns,
  retryDraftGenerationRun,
} from './api';
import {
  DraftGenerationRunResponse,
  DraftItemResultDto,
  DraftPriority,
  DraftTestType,
  QualityCheckDto,
  TraceabilityLinkResultDto,
} from './types';
import { useDraftGenerationRun } from './useDraftGenerationRun';
import styles from './AgentDraftTestbenchPage.module.css';

const AGENT_NAME = 'test-case-draft-generator';
const TEST_TYPES: DraftTestType[] = ['POSITIVE', 'NEGATIVE', 'EDGE_CASE'];
const PRIORITIES: DraftPriority[] = ['AUTO', 'HIGH', 'MEDIUM', 'LOW'];
const HISTORY_LIMIT = 8;
const INITIAL_REQUIREMENTS_LIMIT = 6;
const INITIAL_DRAFTS_LIMIT = 5;

const typeLabels: Record<string, string> = {
  POSITIVE: 'Позитивный',
  NEGATIVE: 'Негативный',
  EDGE_CASE: 'Граничный',
};

const priorityLabels: Record<string, string> = {
  AUTO: 'Авто',
  HIGH: 'Высокий',
  MEDIUM: 'Средний',
  LOW: 'Низкий',
  CRITICAL: 'Критический',
  OPTIONAL: 'Опциональный',
};

const verdictLabels: Record<string, string> = {
  PASS: 'ПРОЙДЕН',
  WARNING: 'ПРЕДУПРЕЖДЕНИЕ',
  FAIL: 'ПРОВАЛЕН',
};

const qualityStatusLabels: Record<string, string> = {
  PASS: 'ПРОЙДЕНО',
  WARNING: 'ВНИМАНИЕ',
  FAIL: 'ОШИБКА',
};

const statusLabels: Record<string, string> = {
  QUEUED: 'В очереди',
  RUNNING: 'Выполняется',
  COMPLETED: 'Завершен',
  FAILED: 'Ошибка',
  CANCELLED: 'Отменен',
};

const stageLabels: Record<string, string> = {
  QUEUED: 'Ожидание',
  LOAD_REQUIREMENTS: 'Загрузка требований',
  COMPILE_CONTEXT: 'Сборка источника',
  BUILD_PROMPT: 'Подготовка настроек',
  CALL_LLM: 'Генерация черновиков',
  PARSE_JSON: 'Извлечение JSON',
  QUALITY_CHECKS: 'Проверки качества',
  SAVE_DRAFTS: 'Сохранение черновиков',
  CREATE_TRACEABILITY: 'Трассируемость',
  FINALIZE: 'Финализация',
  FAILED: 'Ошибка',
};

const qualityLabels: Record<string, string> = {
  JSON_SCHEMA: 'Схема JSON',
  DRAFT_ITEMS_KEY: 'Ключ draftItems',
  RUSSIAN_LANGUAGE: 'Русский язык',
  TYPE_FILTER_MATCH: 'Типы соответствуют фильтрам',
  NO_DUPLICATES: 'Нет дублей',
  NO_EMPTY_DESCRIPTIONS: 'Нет пустых описаний',
  SAVED_AS_DRAFT: 'Сохранено как черновик',
  EMPTY_STEPS: 'Пустые шаги',
  TRACEABILITY_CREATED: 'Связи трассируемости созданы',
  RUN_EXECUTION: 'Выполнение прогона',
};

const numberFormatter = new Intl.NumberFormat('ru-RU');
const moneyFormatter = new Intl.NumberFormat('ru-RU', {
  style: 'currency',
  currency: 'USD',
  minimumFractionDigits: 4,
  maximumFractionDigits: 4,
});

function formatDateTime(value?: string): string {
  if (!value) {
    return '-';
  }
  return new Intl.DateTimeFormat('ru-RU', {
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  }).format(new Date(value));
}

function formatDuration(ms?: number): string {
  if (!ms) {
    return '-';
  }
  if (ms < 1000) {
    return `${ms} мс`;
  }
  return `${(ms / 1000).toFixed(1)} сек`;
}

function statusClass(status?: string): string {
  if (status === 'COMPLETED') {
    return styles.statusCompleted;
  }
  if (status === 'RUNNING' || status === 'QUEUED') {
    return styles.statusRunning;
  }
  if (status === 'FAILED' || status === 'CANCELLED') {
    return styles.statusFailed;
  }
  return '';
}

function verdictClass(verdict?: string): string {
  if (verdict === 'PASS') {
    return styles.verdictPass;
  }
  if (verdict === 'WARNING') {
    return styles.verdictWarning;
  }
  if (verdict === 'FAIL') {
    return styles.verdictFail;
  }
  return '';
}

function qualityClass(status?: string): string {
  if (status === 'PASS') {
    return styles.checkPass;
  }
  if (status === 'WARNING') {
    return styles.checkWarning;
  }
  if (status === 'FAIL') {
    return styles.checkFail;
  }
  return styles.checkNeutral;
}

function buildCompiledPreview(requirements: RequirementDto[]): string {
  if (requirements.length === 0) {
    return 'Требования не выбраны.';
  }
  return requirements
    .map((requirement, index) => {
      const title = requirement.title || 'Без названия';
      const description = requirement.description || 'Описание отсутствует.';
      return `${index + 1}  ${requirementCode(index)}: ${title}\n   ${description}`;
    })
    .join('\n\n');
}

function requirementCode(index: number): string {
  return `REQ-${String(index + 1).padStart(3, '0')}`;
}

function stringifyJson(value: unknown): string {
  if (!value || (typeof value === 'object' && Object.keys(value as Record<string, unknown>).length === 0)) {
    return '{\n  "draftItems": [],\n  "summary": {}\n}';
  }
  return JSON.stringify(value, null, 2);
}

function codeLines(text: string): string[] {
  return text.split('\n');
}

function parseSummaryNumber(summary: Record<string, unknown> | undefined, key: string): number {
  const value = summary?.[key];
  return typeof value === 'number' ? value : 0;
}

function getRunTitle(run?: DraftGenerationRunResponse): string {
  if (!run) {
    return 'Прогон не выбран';
  }
  return `Прогон: ${run.runId.slice(0, 13)}`;
}

function getProgress(run?: DraftGenerationRunResponse, eventProgress?: number): number {
  return Math.max(0, Math.min(100, eventProgress ?? run?.progress ?? 0));
}

function verdictDescription(verdict?: string): string {
  if (verdict === 'PASS') {
    return 'Качество ответа удовлетворяет всем обязательным критериям.';
  }
  if (verdict === 'WARNING') {
    return 'Обязательные критерии пройдены, но есть предупреждения для ревью.';
  }
  if (verdict === 'FAIL') {
    return 'Есть блокирующие проблемы, требуется повторная генерация или корректировка входных данных.';
  }
  return 'Вердикт появится после проверок качества.';
}

function localizeMessage(message?: string): string | undefined {
  if (!message) {
    return undefined;
  }
  const messages: Record<string, string> = {
    'LLM unavailable': 'Модель недоступна',
    'Unknown error': 'Неизвестная ошибка',
  };
  return messages[message] || message;
}

function metricCards(run?: DraftGenerationRunResponse) {
  const metrics = run?.result?.metrics;
  return [
    { label: 'Входные токены', value: numberFormatter.format(metrics?.inputTokens ?? 0) },
    { label: 'Выходные токены', value: numberFormatter.format(metrics?.outputTokens ?? 0) },
    { label: 'Всего токенов', value: numberFormatter.format(metrics?.totalTokens ?? 0) },
    { label: 'Длительность', value: formatDuration(metrics?.durationMs ?? run?.durationMs) },
    { label: 'Оценочная стоимость', value: moneyFormatter.format(metrics?.estimatedCostUsd ?? 0) },
    { label: 'Сгенерировано', value: numberFormatter.format(metrics?.generated ?? 0) },
    { label: 'Отфильтровано', value: numberFormatter.format(metrics?.filtered ?? 0) },
  ];
}

async function copyText(text: string, label: string) {
  try {
    await navigator.clipboard.writeText(text);
    platformToast.success(`${label} скопирован`);
  } catch {
    const textarea = document.createElement('textarea');
    textarea.value = text;
    textarea.className = styles.clipboardFallback;
    document.body.appendChild(textarea);
    textarea.select();
    const copied = document.execCommand('copy');
    document.body.removeChild(textarea);
    copied ? platformToast.success(`${label} скопирован`) : platformToast.error('Не удалось скопировать');
  }
}

function EmptyState({ text }: { text: string }) {
  return <div className={styles.emptyState}>{text}</div>;
}

function CodePanel({ text }: { text: string }) {
  return (
    <div className={styles.codePanel}>
      {codeLines(text).map((line, index) => (
        <div className={styles.codeLine} key={`${index}-${line}`}>
          <span className={styles.lineNumber}>{index + 1}</span>
          <code>{line || ' '}</code>
        </div>
      ))}
    </div>
  );
}

function PriorityBadge({ priority }: { priority: string }) {
  return <span className={`${styles.priorityBadge} ${styles[`priority${priority}`] || ''}`}>{priorityLabels[priority] || priority}</span>;
}

function TypeBadge({ type }: { type: string }) {
  return <span className={`${styles.typeBadge} ${styles[`type${type}`] || ''}`}>{typeLabels[type] || type}</span>;
}

function DraftsTable({
  drafts,
  visibleCount,
  openingDraftId,
  onOpenDraft,
  onShowMore,
}: {
  drafts: DraftItemResultDto[];
  visibleCount: number;
  openingDraftId: string | null;
  onOpenDraft: (id: string) => void;
  onShowMore: () => void;
}) {
  if (drafts.length === 0) {
    return <EmptyState text="Черновики появятся после завершения прогона." />;
  }

  const visibleDrafts = drafts.slice(0, visibleCount);
  const hiddenCount = Math.max(0, drafts.length - visibleDrafts.length);

  return (
    <>
      <div className={styles.tableShell}>
        <table className={styles.draftsTable}>
          <thead>
            <tr>
              <th>Название</th>
              <th>Описание</th>
              <th>Тип</th>
              <th>Приоритет</th>
              <th>testCaseId</th>
              <th />
            </tr>
          </thead>
          <tbody>
            {visibleDrafts.map((draft, index) => (
              <tr key={draft.id || draft.testCaseId || index}>
                <td>
                  <span className={styles.rowIndex}>{index + 1}</span>
                  {draft.title || 'Без названия'}
                </td>
                <td>{draft.description || 'Описание отсутствует'}</td>
                <td>
                  <TypeBadge type={draft.type} />
                </td>
                <td>
                  <PriorityBadge priority={draft.priority} />
                </td>
                <td className={styles.monoCell}>{draft.testCaseId || draft.id}</td>
                <td>
                  {draft.testCaseId && (
                    <Button
                      appearance="subtle"
                      size="small"
                      className={styles.iconButton}
                      onClick={() => onOpenDraft(draft.testCaseId as string)}
                      disabled={openingDraftId === draft.testCaseId}
                      loading={openingDraftId === draft.testCaseId}
                      iconOnly
                      title="Открыть черновик"
                      type="button"
                      aria-label={`Открыть черновик ${draft.title || draft.testCaseId}`}
                      icon={<ExternalLink size={15} />}
                    />
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {hiddenCount > 0 && (
        <Button appearance="transparent" className={styles.linkButton} type="button" onClick={onShowMore}>
          Показать еще {hiddenCount} из {drafts.length}
        </Button>
      )}
    </>
  );
}

function QualityList({ checks }: { checks: QualityCheckDto[] }) {
  if (checks.length === 0) {
    return <EmptyState text="Проверки появятся после запуска." />;
  }

  return (
    <div className={styles.qualityList}>
      {checks.map((check) => (
        <div className={styles.qualityRow} key={check.code}>
          <span className={`${styles.checkIcon} ${qualityClass(check.status)}`}>
            {check.status === 'WARNING' ? <AlertTriangle size={14} /> : <CheckCircle2 size={14} />}
          </span>
          <span>{qualityLabels[check.code] || check.title}</span>
          <span className={`${styles.checkStatus} ${qualityClass(check.status)}`}>{qualityStatusLabels[check.status] || check.status}</span>
        </div>
      ))}
    </div>
  );
}

function MetricsGrid({ run }: { run?: DraftGenerationRunResponse }) {
  return (
    <div className={styles.metricsGrid}>
      {metricCards(run).map((metric) => (
        <div className={styles.metricCard} key={metric.label}>
          <span>{metric.label}</span>
          <strong>{metric.value}</strong>
        </div>
      ))}
    </div>
  );
}

function HistoryTable({
  runs,
  activeRunId,
  onSelectRun,
}: {
  runs: DraftGenerationRunResponse[];
  activeRunId: string | null;
  onSelectRun: (runId: string) => void;
}) {
  if (runs.length === 0) {
    return <EmptyState text="История прогонов пока пуста." />;
  }

  return (
    <div className={styles.historyShell}>
      <table className={styles.historyTable}>
        <thead>
          <tr>
            <th>Дата и время</th>
            <th>Прогон</th>
            <th>Вердикт</th>
            <th>Черновиков</th>
          </tr>
        </thead>
        <tbody>
          {runs.map((run) => (
            <tr
              key={run.runId}
              className={run.runId === activeRunId ? styles.activeHistoryRow : undefined}
              onClick={() => onSelectRun(run.runId)}
            >
              <td>{formatDateTime(run.startedAt)}</td>
              <td className={styles.runLink}>{run.runId.slice(0, 13)}</td>
              <td>
                <span className={`${styles.verdictMini} ${verdictClass(run.verdict)}`}>
                  {run.verdict ? verdictLabels[run.verdict] || run.verdict : statusLabels[run.status] || run.status}
                </span>
              </td>
              <td>{run.result?.draftItems?.length ?? parseSummaryNumber(run.result?.summary, 'totalDrafts')}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

function TraceabilityGraph({
  requirements,
  drafts,
  links,
}: {
  requirements: RequirementDto[];
  drafts: DraftItemResultDto[];
  links: TraceabilityLinkResultDto[];
}) {
  const linkedRequirementIds = new Set(links.map((link) => link.requirementId));
  const linkedTestCaseIds = new Set(links.map((link) => link.testCaseId));
  const orderedRequirements = [
    ...requirements.filter((requirement) => linkedRequirementIds.has(requirement.id)),
    ...requirements.filter((requirement) => !linkedRequirementIds.has(requirement.id)),
  ];
  const orderedDrafts = [
    ...drafts.filter((draft) => draft.testCaseId && linkedTestCaseIds.has(draft.testCaseId)),
    ...drafts.filter((draft) => !draft.testCaseId || !linkedTestCaseIds.has(draft.testCaseId)),
  ];
  const visibleRequirements = orderedRequirements.slice(0, 4);
  const visibleDrafts = orderedDrafts.slice(0, 4);
  const requirementIndexById = new Map(requirements.map((requirement, index) => [requirement.id, index]));

  if (visibleRequirements.length === 0 || visibleDrafts.length === 0) {
    return <EmptyState text="Граф трассируемости появится после создания связей." />;
  }

  return (
    <div className={styles.traceGraph}>
      <div className={styles.traceColumn}>
        <span className={styles.traceTitle}>Требования ({requirements.length})</span>
        {visibleRequirements.map((requirement, index) => (
          <div className={styles.traceNode} key={requirement.id} title={requirement.title}>
            {requirementCode(requirementIndexById.get(requirement.id) ?? index)}
          </div>
        ))}
      </div>
      <svg className={styles.traceLines} viewBox="0 0 160 128" preserveAspectRatio="none" aria-hidden="true">
        {links.slice(0, 8).map((link, index) => {
          const leftIndex = visibleRequirements.findIndex((item) => item.id === link.requirementId);
          const rightIndex = visibleDrafts.findIndex((item) => item.testCaseId === link.testCaseId);
          if (leftIndex < 0 || rightIndex < 0) {
            return null;
          }
          const y1 = 18 + leftIndex * 28;
          const y2 = 18 + rightIndex * 28;
          return <path key={`${link.requirementId}-${link.testCaseId}-${index}`} d={`M0 ${y1} C54 ${y1}, 106 ${y2}, 160 ${y2}`} />;
        })}
      </svg>
      <div className={styles.traceColumn}>
        <span className={styles.traceTitle}>Черновики ({drafts.length})</span>
        {visibleDrafts.map((draft) => (
          <div className={styles.traceNode} key={draft.id} title={draft.title}>
            {draft.testCaseId || draft.id}
          </div>
        ))}
      </div>
    </div>
  );
}

export const AgentDraftTestbenchPage: React.FC = () => {
  const queryClient = useQueryClient();
  const { navigate } = useRouter();
  const selectedProjectId = useTestCasesStore((state) => state.selectedProjectId);
  const setSelectedProjectId = useTestCasesStore((state) => state.setSelectedProjectId);

  const [selectedRequirementIds, setSelectedRequirementIds] = useState<string[]>([]);
  const [requirementSearch, setRequirementSearch] = useState('');
  const [additionalContext, setAdditionalContext] = useState('');
  const [testTypes, setTestTypes] = useState<DraftTestType[]>(TEST_TYPES);
  const [maxCount, setMaxCount] = useState(20);
  const [priority, setPriority] = useState<DraftPriority>('AUTO');
  const [activeRunId, setActiveRunId] = useState<string | null>(null);
  const [activeTab, setActiveTab] = useState<'raw' | 'json' | 'drafts'>('json');
  const [openingDraftId, setOpeningDraftId] = useState<string | null>(null);
  const [visibleRequirementCount, setVisibleRequirementCount] = useState(INITIAL_REQUIREMENTS_LIMIT);
  const [visibleDraftCount, setVisibleDraftCount] = useState(INITIAL_DRAFTS_LIMIT);

  const projectsQuery = useQuery({
    queryKey: ['testCaseProjects'],
    queryFn: getProjects,
  });

  const projects = projectsQuery.data ?? [];
  const activeProjects = projects.filter((project) => project.status === 'ACTIVE');

  useEffect(() => {
    if (!selectedProjectId && activeProjects.length > 0) {
      setSelectedProjectId(activeProjects[0].id);
    }
  }, [activeProjects, selectedProjectId, setSelectedProjectId]);

  useEffect(() => {
    setSelectedRequirementIds([]);
    setActiveRunId(null);
    setVisibleRequirementCount(INITIAL_REQUIREMENTS_LIMIT);
  }, [selectedProjectId]);

  useEffect(() => {
    setVisibleRequirementCount(INITIAL_REQUIREMENTS_LIMIT);
  }, [requirementSearch]);

  useEffect(() => {
    setVisibleDraftCount(INITIAL_DRAFTS_LIMIT);
  }, [activeRunId]);

  const requirementsQuery = useQuery({
    queryKey: ['requirements', selectedProjectId],
    queryFn: () => getProjectRequirements(selectedProjectId as string),
    enabled: !!selectedProjectId,
  });

  const historyQuery = useQuery({
    queryKey: ['draft-generation-runs', selectedProjectId],
    queryFn: () => getDraftGenerationRuns({ projectId: selectedProjectId, agentName: AGENT_NAME, limit: HISTORY_LIMIT }),
    enabled: !!selectedProjectId,
    refetchInterval: 8000,
  });

  const historyRuns = historyQuery.data ?? [];

  useEffect(() => {
    if (!activeRunId && historyRuns.length > 0) {
      setActiveRunId(historyRuns[0].runId);
    }
  }, [activeRunId, historyRuns]);

  const runQuery = useDraftGenerationRun(activeRunId);
  const activeRun = runQuery.run || historyRuns.find((run) => run.runId === activeRunId);
  const progress = getProgress(activeRun, runQuery.progressEvent?.progress);
  const currentStage = runQuery.progressEvent?.stage || activeRun?.currentStage || 'QUEUED';
  const currentStageLabel = stageLabels[currentStage] || currentStage;
  const progressMessage = localizeMessage(runQuery.progressEvent?.message);
  const runError = localizeMessage(activeRun?.errorMessage || (runQuery.error instanceof Error ? runQuery.error.message : undefined));

  const requirements = requirementsQuery.data ?? [];
  const filteredRequirements = useMemo(() => {
    const term = requirementSearch.trim().toLowerCase();
    if (!term) {
      return requirements;
    }
    return requirements.filter((requirement) => {
      const text = `${requirement.title} ${requirement.description}`.toLowerCase();
      return text.includes(term);
    });
  }, [requirementSearch, requirements]);

  const visibleRequirements = filteredRequirements.slice(0, visibleRequirementCount);
  const hiddenRequirements = Math.max(0, filteredRequirements.length - visibleRequirements.length);

  const selectedRequirements = useMemo(
    () => requirements.filter((requirement) => selectedRequirementIds.includes(requirement.id)),
    [requirements, selectedRequirementIds]
  );

  const projectById = useMemo(
    () => projects.reduce<Record<string, TestCaseProject>>((acc, project) => {
      acc[project.id] = project;
      return acc;
    }, {}),
    [projects]
  );

  const compiledPreview = useMemo(() => buildCompiledPreview(selectedRequirements), [selectedRequirements]);
  const result = activeRun?.result;
  const drafts = result?.draftItems ?? [];
  const qualityChecks = result?.qualityChecks ?? [];
  const traceabilityLinks = result?.traceabilityLinks ?? [];
  const rawResponse = result?.rawLlmResponse || (runError ? `Ошибка выполнения прогона:\n${runError}` : 'Сырой ответ появится после выполнения прогона.');
  const extractedJson = stringifyJson(result?.extractedJson);
  const isRunActive = activeRun?.status === 'RUNNING' || activeRun?.status === 'QUEUED';

  const createRunMutation = useMutation({
    mutationFn: () =>
      createDraftGenerationRun({
        projectId: selectedProjectId as string,
        requirementIds: selectedRequirementIds,
        additionalContext: additionalContext.trim() || undefined,
        testTypes,
        maxCount,
        priority,
      }),
    onSuccess: (run) => {
      setActiveRunId(run.runId);
      setActiveTab('json');
      platformToast.success('Прогон запущен');
      queryClient.invalidateQueries({ queryKey: ['draft-generation-runs'] });
    },
    onError: (error: Error) => platformToast.error(`Не удалось запустить прогон: ${error.message}`),
  });

  const retryMutation = useMutation({
    mutationFn: (runId: string) => retryDraftGenerationRun(runId),
    onSuccess: (run) => {
      setActiveRunId(run.runId);
      platformToast.success('Повторный прогон запущен');
      queryClient.invalidateQueries({ queryKey: ['draft-generation-runs'] });
    },
    onError: (error: Error) => platformToast.error(`Не удалось повторить прогон: ${error.message}`),
  });

  const compareMutation = useMutation({
    mutationFn: () => compareDraftGenerationRuns({ leftRunId: historyRuns[0].runId, rightRunId: historyRuns[1].runId }),
    onSuccess: () => platformToast.success('Сравнение прогонов выполнено'),
    onError: (error: Error) => platformToast.error(`Не удалось сравнить прогоны: ${error.message}`),
  });

  const canRun = !!selectedProjectId && selectedRequirementIds.length > 0 && testTypes.length > 0 && !createRunMutation.isPending;
  const canCompare = historyRuns.length >= 2 && !compareMutation.isPending;

  const toggleRequirement = (id: string) => {
    setSelectedRequirementIds((current) =>
      current.includes(id) ? current.filter((item) => item !== id) : [...current, id]
    );
  };

  const toggleAllVisibleRequirements = () => {
    const visibleIds = visibleRequirements.map((requirement) => requirement.id);
    const allVisibleSelected = visibleIds.every((id) => selectedRequirementIds.includes(id));
    setSelectedRequirementIds((current) =>
      allVisibleSelected ? current.filter((id) => !visibleIds.includes(id)) : Array.from(new Set([...current, ...visibleIds]))
    );
  };

  const toggleTestType = (type: DraftTestType) => {
    setTestTypes((current) => {
      if (current.includes(type)) {
        return current.length === 1 ? current : current.filter((item) => item !== type);
      }
      return [...current, type];
    });
  };

  const openDraft = async (testCaseId: string) => {
    setOpeningDraftId(testCaseId);
    try {
      const exists = await testCaseExists(testCaseId);
      if (!exists) {
        platformToast.error('Черновик тест-кейса уже не найден. Обновите прогон или запустите генерацию повторно.');
        await queryClient.invalidateQueries({ queryKey: ['draft-generation-run', activeRunId] });
        await queryClient.invalidateQueries({ queryKey: ['draft-generation-runs', selectedProjectId] });
        return;
      }
      navigate(`/tms/${testCaseId}/edit`);
    } catch (error) {
      if ((error as { status?: number }).status === 404) {
        navigate(`/tms/${testCaseId}/edit`);
        return;
      }
      platformToast.error(`Не удалось открыть черновик: ${(error as Error).message}`);
    } finally {
      setOpeningDraftId(null);
    }
  };

  const activeProject = selectedProjectId ? projectById[selectedProjectId] : undefined;

  return (
    <div className={styles.root}>
      <header className={styles.topBar}>
        <div className={styles.brandArea}>
          <div className={styles.logoMark}>АИ</div>
          <div>
            <div className={styles.brandName}>АГЕНТЫ</div>
            <div className={styles.brandSubtitle}>Платформа ИИ-агентов</div>
          </div>
        </div>
        <nav className={styles.breadcrumb}>
          <span>Агенты</span>
          <ChevronRight size={15} />
          <span>L3: Генератор черновиков тест-кейсов из требований</span>
          <ChevronRight size={15} />
          <strong>Стенд</strong>
        </nav>
        <div className={styles.topActions}>
          <Button appearance="subtle" className={styles.iconButton} iconOnly title="Справка" aria-label="Справка" type="button" icon={<HelpCircle size={17} />} />
          <Button appearance="subtle" className={styles.iconButton} iconOnly title="Уведомления" aria-label="Уведомления" type="button" icon={<Bell size={17} />} />
          <div className={styles.avatar}><UserCircle size={18} /></div>
        </div>
      </header>

      <div className={styles.workspace}>
        <aside className={styles.leftPanel}>
          <section className={styles.panelSection}>
            <div className={styles.sectionHeader}>
              <h2>Входные требования</h2>
              <span>{selectedRequirementIds.length} выбрано</span>
            </div>

            <Field className={styles.fieldLabel} label="Проект">
            <Select
              className={styles.select}
              value={selectedProjectId || ''}
              onChange={(event) => setSelectedProjectId(event.target.value || null)}
              placeholder="Выберите проект"
              options={activeProjects.map((project) => ({ value: project.id, label: project.name }))}
            />
            </Field>

            <SearchInput
              wrapperClassName={styles.searchBox}
              value={requirementSearch}
              onChange={setRequirementSearch}
              placeholder="Поиск требований..."
              aria-label="Поиск требований"
            />

            <Button appearance="transparent" className={styles.linkButton} onClick={toggleAllVisibleRequirements} disabled={visibleRequirements.length === 0} type="button">
              {visibleRequirements.every((requirement) => selectedRequirementIds.includes(requirement.id))
                ? 'Снять выбор'
                : 'Выбрать видимые'}
            </Button>

            <div className={styles.requirementList}>
              {requirementsQuery.isLoading && <EmptyState text="Загрузка требований..." />}
              {!requirementsQuery.isLoading && filteredRequirements.length === 0 && <EmptyState text="Требования не найдены." />}
              {visibleRequirements.map((requirement, index) => (
                <Checkbox
                  className={styles.requirementRow}
                  key={requirement.id}
                  checked={selectedRequirementIds.includes(requirement.id)}
                  onChange={() => toggleRequirement(requirement.id)}
                >
                    <>
                      <span className={styles.requirementCode}>{requirementCode(index)}</span>
                      <span className={styles.requirementTitle}>{requirement.title}</span>
                      <PriorityBadge priority={requirement.priority} />
                    </>
                </Checkbox>
              ))}
            </div>
            {hiddenRequirements > 0 && (
              <Button
                appearance="transparent"
                className={styles.linkButton}
                type="button"
                onClick={() => setVisibleRequirementCount((count) => Math.min(filteredRequirements.length, count + INITIAL_REQUIREMENTS_LIMIT))}
              >
                Показать больше требований ({hiddenRequirements})
              </Button>
            )}
          </section>

          <section className={styles.panelSection}>
            <div className={styles.sectionHeader}>
              <h3>Скомпилированный источник (превью)</h3>
              <span>Из {selectedRequirements.length} требований</span>
            </div>
            <pre className={styles.previewBox}>{compiledPreview}</pre>
          </section>

          <section className={styles.panelSection}>
            <h3>Дополнительный контекст</h3>
            <Textarea
              aria-label="Дополнительный контекст"
              className={styles.contextArea}
              maxLength={1000}
              value={additionalContext}
              onChange={(event) => setAdditionalContext(event.target.value)}
              placeholder="Фокус на веб-приложении. Роли: Admin, User. Язык интерфейса: русский."
            />
            <div className={styles.charCount}>{additionalContext.length} / 1000</div>
          </section>

          <section className={styles.panelSection}>
            <h3>Настройки генерации</h3>
            <span className={styles.fieldLabel}>Типы тестов</span>
            <div className={styles.chipGroup}>
              {TEST_TYPES.map((type) => (
                <ToggleButton
                  key={type}
                  id={`test-type-${type}`}
                  label={typeLabels[type] || type}
                  isActive={testTypes.includes(type)}
                  className={`${styles.chip} ${testTypes.includes(type) ? styles.chipActive : ''}`}
                  onClick={() => toggleTestType(type)}
                />
              ))}
            </div>

            <Field className={styles.fieldLabel} label="Максимальное количество">
            <Input
              className={styles.numberInput}
              type="number"
              min={1}
              max={50}
              value={String(maxCount)}
              onChange={(event) => setMaxCount(Math.max(1, Math.min(50, Number(event.target.value) || 1)))}
            />
            </Field>

            <span className={styles.fieldLabel}>Приоритет</span>
            <div className={styles.segmented}>
              {PRIORITIES.map((item) => (
                <ToggleButton
                  key={item}
                  id={`priority-${item}`}
                  label={priorityLabels[item] || item}
                  isActive={priority === item}
                  className={priority === item ? styles.segmentActive : undefined}
                  onClick={() => setPriority(item)}
                />
              ))}
            </div>

            <div className={styles.actionRow}>
              <Button
                appearance="primary"
                className={styles.primaryButton}
                disabled={!canRun || createRunMutation.isPending}
                loading={createRunMutation.isPending}
                onClick={() => createRunMutation.mutate()}
                type="button"
                icon={<Play size={15} />}
              >
                Запустить
              </Button>
              <Button
                appearance="secondary"
                className={styles.secondaryButton}
                disabled={!activeRunId || retryMutation.isPending}
                onClick={() => activeRunId && retryMutation.mutate(activeRunId)}
                type="button"
                icon={<RefreshCw size={15} />}
              >
                Повторить
              </Button>
              <Button
                appearance="secondary"
                className={styles.secondaryButton}
                disabled={!canCompare}
                onClick={() => compareMutation.mutate()}
                type="button"
                icon={<GitCompare size={15} />}
              >
                Сравнить
              </Button>
            </div>
          </section>
        </aside>

        <section className={styles.centerPanel}>
          <div className={styles.runHeader}>
            <div>
              <div className={styles.runTitle}>
                <span>{getRunTitle(activeRun)}</span>
                {activeRun && <span className={`${styles.statusBadge} ${statusClass(activeRun.status)}`}>{statusLabels[activeRun.status] || activeRun.status}</span>}
              </div>
              <div className={styles.runMeta}>
                <span>{activeProject?.name || 'Проект не выбран'} · {currentStageLabel} · {progress}%</span>
                {progressMessage && <span className={styles.runMessage}>{progressMessage}</span>}
              </div>
            </div>
            <div className={styles.runTiming}>
              <Clock3 size={15} />
              {formatDuration(activeRun?.durationMs)}
            </div>
          </div>
          <progress className={styles.progressTrack} value={progress} max={100} aria-label="Ход генерации черновиков">{progress}%</progress>

          <Tabs
            id="draft-testbench-tabs"
            className={styles.tabs}
            activeTab={activeTab}
            onChange={(value) => setActiveTab(value as 'raw' | 'json' | 'drafts')}
            ariaLabel="Результаты генерации"
            tabs={[
              { id: 'raw', label: 'Сырой ответ модели', icon: <FileText size={14} />, panelId: 'draft-testbench-panel' },
              { id: 'json', label: 'Извлеченный JSON', icon: <Braces size={14} />, panelId: 'draft-testbench-panel' },
              { id: 'drafts', label: 'Черновики', icon: <FileText size={14} />, panelId: 'draft-testbench-panel' },
            ]}
          />

          <div
            id="draft-testbench-panel"
            role="tabpanel"
            aria-labelledby={`draft-testbench-tabs-tab-${activeTab}-${activeTab === 'raw' ? 0 : activeTab === 'json' ? 1 : 2}`}
            className={styles.resultArea}
          >
            <div className={styles.resultToolbar}>
              <span>{activeTab === 'raw' ? 'Сырой ответ модели' : activeTab === 'json' ? 'Извлеченный JSON' : 'Черновики'}</span>
              {activeTab === 'json' && (
                <Button appearance="secondary" className={styles.smallButton} type="button" onClick={() => copyText(extractedJson, 'JSON')} icon={<Copy size={14} />}>
                  Копировать
                </Button>
              )}
            </div>
            {runError && (
              <div className={styles.runError}>
                <AlertTriangle size={14} />
                <span>{runError}</span>
              </div>
            )}
            {runQuery.isLoading && <EmptyState text="Загрузка прогона..." />}
            {!runQuery.isLoading && activeTab === 'raw' && <CodePanel text={rawResponse} />}
            {!runQuery.isLoading && activeTab === 'json' && <CodePanel text={extractedJson} />}
            {!runQuery.isLoading && activeTab === 'drafts' && (
              <DraftsTable
                drafts={drafts}
                visibleCount={visibleDraftCount}
                openingDraftId={openingDraftId}
                onOpenDraft={openDraft}
                onShowMore={() => setVisibleDraftCount((count) => Math.min(drafts.length, count + INITIAL_DRAFTS_LIMIT))}
              />
            )}
          </div>

          <div className={styles.draftsBlock}>
            <div className={styles.sectionHeader}>
              <h3>Извлеченные черновики тест-кейсов ({drafts.length})</h3>
              {isRunActive && <span className={styles.liveHint}>обновляется</span>}
            </div>
            <DraftsTable
              drafts={drafts}
              visibleCount={visibleDraftCount}
              openingDraftId={openingDraftId}
              onOpenDraft={openDraft}
              onShowMore={() => setVisibleDraftCount((count) => Math.min(drafts.length, count + INITIAL_DRAFTS_LIMIT))}
            />
          </div>
        </section>

        <aside className={styles.rightPanel}>
          <section className={styles.panelSection}>
            <h3>Проверки качества</h3>
            <QualityList checks={qualityChecks} />
          </section>

          <section className={styles.panelSection}>
            <MetricsGrid run={activeRun} />
          </section>

          <section className={styles.panelSection}>
            <div className={styles.sectionHeader}>
              <h3>История прогонов</h3>
              <Button
                appearance="secondary"
                className={styles.smallButton}
                disabled={!canCompare}
                onClick={() => compareMutation.mutate()}
                type="button"
              >
                Сравнить
              </Button>
            </div>
            <HistoryTable runs={historyRuns} activeRunId={activeRunId} onSelectRun={setActiveRunId} />
            {compareMutation.data && (
              <pre className={styles.compareBox}>{stringifyJson(compareMutation.data.differences)}</pre>
            )}
          </section>

          <section className={styles.panelSection}>
            <div className={styles.sectionHeader}>
              <h3>Трассируемость</h3>
              <span>{traceabilityLinks.length} связей</span>
            </div>
            <TraceabilityGraph requirements={selectedRequirements.length ? selectedRequirements : requirements} drafts={drafts} links={traceabilityLinks} />
          </section>

          <section className={`${styles.finalVerdict} ${verdictClass(activeRun?.verdict)}`}>
            <div>
              <strong>{activeRun?.verdict ? verdictLabels[activeRun.verdict] || activeRun.verdict : '-'}</strong>
              <span>{verdictDescription(activeRun?.verdict)}</span>
            </div>
            <ShieldCheck size={44} />
          </section>
        </aside>
      </div>
    </div>
  );
};
