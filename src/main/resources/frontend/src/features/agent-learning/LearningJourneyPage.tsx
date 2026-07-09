import React, { useEffect, useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import {
  Archive,
  ExternalLink,
  FileDiff,
  HelpCircle,
  History,
  RefreshCw,
  RotateCcw,
  Search,
  Undo2,
} from 'lucide-react';
import { api } from '../../api';
import { useRouter } from '../../hooks/useRouter';
import { useUserStore, userAuditActor } from '../../state/useUserStore';
import type {
  LearningJourneyActionRequest,
  LearningJourneyArtifactDetails,
  LearningJourneyItem,
  LearningJourneyQuery,
} from './agentLearningApiTypes';
import styles from './LearningJourneyPage.module.css';

type JourneyAction = 'ARCHIVE' | 'ROLLBACK' | 'CREATE_FOLLOW_UP';

const QUERY_KEY = ['learning-journey'];

const artifactTypeOptions = [
  { value: '', label: 'Все типы' },
  { value: 'MEMORY_RECORD', label: 'Память' },
  { value: 'SKILL_VERSION', label: 'Версия скилла' },
  { value: 'PROMPT_PATCH', label: 'Промпт' },
  { value: 'TEST_MATRIX_UPDATE', label: 'Матрица тестов' },
  { value: 'MODE_POLICY', label: 'Политика режима' },
];

const artifactStatusOptions = [
  { value: '', label: 'Все статусы' },
  { value: 'ACTIVE', label: 'Активно' },
  { value: 'ROLLED_BACK', label: 'Откатано' },
  { value: 'REJECTED', label: 'Отклонено' },
  { value: 'NEEDS_REVIEW', label: 'Нужна проверка' },
  { value: 'ARCHIVED', label: 'Архив' },
];

const gateOptions = [
  { value: '', label: 'Все вердикты' },
  { value: 'PASSED', label: 'Пройден' },
  { value: 'FAILED', label: 'Провален' },
  { value: 'NEEDS_REVIEW', label: 'Нужна проверка' },
  { value: 'BLOCKED', label: 'Заблокирован' },
];

const gateLabels: Record<string, string> = {
  PASSED: 'Пройден',
  FAILED: 'Провален',
  NEEDS_REVIEW: 'Нужна проверка',
  BLOCKED: 'Заблокирован',
};

const eventTypeLabels: Record<string, string> = {
  CANDIDATE_CREATED: 'Кандидат создан',
  EVALUATION_COMPLETED: 'Оценка завершена',
  ARTIFACT_PROMOTED: 'Знание продвинуто',
  CANARY_STARTED: 'Канарейка запущена',
  ARTIFACT_ROLLED_BACK: 'Знание откатано',
  CANDIDATE_REJECTED: 'Кандидат отклонен',
  DRY_RUN_RECORDED: 'Пробный запуск записан',
  ARTIFACT_ARCHIVED: 'Знание архивировано',
  FOLLOW_UP_CREATED: 'Связанная задача создана',
  SKILL_LOADED: 'Скилл загружен',
  MEMORY_RETRIEVED: 'Память извлечена',
};

const artifactTypeLabels: Record<string, string> = {
  MEMORY_RECORD: 'Память',
  SKILL_VERSION: 'Версия скилла',
  PROMPT_PATCH: 'Промпт',
  TEST_MATRIX_UPDATE: 'Матрица тестов',
  MODE_POLICY: 'Политика режима',
  LEARNING_ARTIFACT: 'Артефакт обучения',
};

const statusLabels: Record<string, string> = {
  ACTIVE: 'Активно',
  PROMOTED: 'Продвинуто',
  CANARY: 'Канарейка',
  DRAFT: 'Черновик',
  EVALUATED: 'Оценено',
  ROLLED_BACK: 'Откатано',
  REJECTED: 'Отклонено',
  NEEDS_REVIEW: 'Нужна проверка',
  ARCHIVED: 'Архив',
};

const warningLabels: Record<string, string> = {
  missing_runtime_mode: 'Не указан режим выполнения',
  gate_requires_attention: 'Проверка требует внимания',
  missing_evaluation: 'Нет доказательств оценки',
  rollback_history: 'Есть история отката',
  scope_expansion_requires_review: 'Расширение области требует проверки',
  artifact_not_active: 'Артефакт не активен',
  low_usage: 'Низкое использование',
  stale_usage: 'Есть риск устаревания',
};

const actionLabels: Record<JourneyAction, string> = {
  ARCHIVE: 'Архивировать',
  ROLLBACK: 'Откатить',
  CREATE_FOLLOW_UP: 'Создать связанную задачу',
};

const actionModalTitles: Record<JourneyAction, string> = {
  ARCHIVE: 'Архивировать знание?',
  ROLLBACK: 'Откатить знание?',
  CREATE_FOLLOW_UP: 'Создать связанную задачу',
};

const compactDate = (value?: string | null) => {
  if (!value) return 'нет даты';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return value;
  return date.toLocaleString('ru-RU', {
    day: '2-digit',
    month: 'short',
    hour: '2-digit',
    minute: '2-digit',
  });
};

const emptyFilters = {
  from: '',
  to: '',
  runtimeModeId: '',
  artifactType: '',
  artifactStatus: '',
  gateVerdict: '',
  targetRef: '',
  actor: '',
  sourceAgent: '',
  projectId: '',
  workspaceId: '',
  hasWarnings: false,
  hasRollback: false,
  q: '',
};

type FilterState = typeof emptyFilters;

const filtersFromSearch = (search: string): FilterState => {
  const params = new URLSearchParams(search);
  return {
    from: params.get('from') ?? '',
    to: params.get('to') ?? '',
    runtimeModeId: params.get('runtimeModeId') ?? '',
    artifactType: params.get('artifactType') ?? '',
    artifactStatus: params.get('artifactStatus') ?? '',
    gateVerdict: params.get('gateVerdict') ?? '',
    targetRef: params.get('targetRef') ?? '',
    actor: params.get('actor') ?? '',
    sourceAgent: params.get('sourceAgent') ?? '',
    projectId: params.get('projectId') ?? '',
    workspaceId: params.get('workspaceId') ?? '',
    hasWarnings: params.get('hasWarnings') === 'true',
    hasRollback: params.get('hasRollback') === 'true',
    q: params.get('q') ?? '',
  };
};

const toInstant = (value: string) => {
  if (!value.trim()) return undefined;
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? undefined : date.toISOString();
};

const toJourneyQuery = (filters: FilterState): LearningJourneyQuery => ({
  from: toInstant(filters.from),
  to: toInstant(filters.to),
  runtimeModeId: filters.runtimeModeId || undefined,
  artifactType: filters.artifactType || undefined,
  artifactStatus: filters.artifactStatus || undefined,
  gateVerdict: filters.gateVerdict || undefined,
  targetRef: filters.targetRef || undefined,
  actor: filters.actor || undefined,
  sourceAgent: filters.sourceAgent || undefined,
  projectId: filters.projectId || undefined,
  workspaceId: filters.workspaceId || undefined,
  hasWarnings: filters.hasWarnings ? true : undefined,
  hasRollback: filters.hasRollback ? true : undefined,
  q: filters.q || undefined,
  limit: 100,
});

const filterSearch = (filters: FilterState) => {
  const params = new URLSearchParams();
  Object.entries(filters).forEach(([key, value]) => {
    if (typeof value === 'boolean') {
      if (value) params.set(key, 'true');
      return;
    }
    if (value.trim()) params.set(key, value.trim());
  });
  const query = params.toString();
  return query ? `?${query}` : '';
};

const label = (labels: Record<string, string>, value?: string | null) => (
  value ? labels[value] ?? value : 'нет данных'
);

const prettyJson = (value: Record<string, unknown>) => JSON.stringify(value ?? {}, null, 2);

const selectedStillVisible = (items: LearningJourneyItem[], selectedId?: string | null) => (
  selectedId ? items.some((item) => item.id === selectedId) : false
);

const ActionModal = ({
  action,
  artifactRef,
  onClose,
  onSubmit,
  busy,
}: {
  action: JourneyAction;
  artifactRef: string;
  onClose: () => void;
  onSubmit: (request: LearningJourneyActionRequest) => void;
  busy: boolean;
}) => {
  const currentUser = useUserStore((state) => state.user);
  const [title, setTitle] = useState('');
  const [reason, setReason] = useState('');
  const [error, setError] = useState('');
  const actor = userAuditActor(currentUser);
  const needsTitle = action === 'CREATE_FOLLOW_UP';

  const submit = (event: React.FormEvent) => {
    event.preventDefault();
    if (needsTitle && !title.trim()) {
      setError('Укажите заголовок задачи');
      return;
    }
    if (!reason.trim()) {
      setError('Укажите причину действия');
      return;
    }
    onSubmit({ actor, title, reason });
  };

  const body = action === 'ARCHIVE'
    ? 'Знание перестанет отображаться как активное, но аудит и доказательства сохранятся.'
    : action === 'ROLLBACK'
      ? 'Будет вызван существующий путь отката. Активное поведение агента может измениться.'
      : 'Будет создана задача в доске агентского режима для уточнения или исправления знания.';
  const modalTitleId = `learning-journey-action-${action.toLowerCase()}-title`;

  return (
    <div className={styles.modalBackdrop} role="presentation">
      <form
        className={styles.modal}
        role="dialog"
        aria-modal="true"
        aria-labelledby={modalTitleId}
        onSubmit={submit}
      >
        <div className={styles.modalHeader}>
          <h2 id={modalTitleId}>{actionModalTitles[action]}</h2>
          <button type="button" className={styles.iconButton} onClick={onClose} title="Закрыть окно" aria-label="Закрыть окно">×</button>
        </div>
        <p className={styles.modalText}>{body}</p>
        <code className={styles.artifactCode}>{artifactRef}</code>
        {needsTitle && (
          <label className={styles.formField}>
            <span>Заголовок задачи</span>
            <input
              value={title}
              onChange={(event) => {
                setTitle(event.target.value);
                setError('');
              }}
              placeholder="Уточнить разрешенные режимы выполнения"
            />
          </label>
        )}
        <label className={styles.formField}>
          <span>{action === 'ARCHIVE' ? 'Причина архивирования' : action === 'ROLLBACK' ? 'Причина отката' : 'Причина'}</span>
          <textarea
            rows={4}
            value={reason}
            onChange={(event) => {
              setReason(event.target.value);
              setError('');
            }}
          />
        </label>
        {error && <p className={styles.validationError} role="alert">{error}</p>}
        <div className={styles.modalActions}>
          <button type="submit" className={styles.primaryButton} disabled={busy}>{actionLabels[action]}</button>
          <button type="button" className={styles.secondaryButton} onClick={onClose} disabled={busy}>Отмена</button>
        </div>
      </form>
    </div>
  );
};

const DetailsPanel = ({
  item,
  details,
  isLoading,
  isError,
  onAction,
  onDiff,
}: {
  item?: LearningJourneyItem;
  details?: LearningJourneyArtifactDetails;
  isLoading: boolean;
  isError: boolean;
  onAction: (action: JourneyAction) => void;
  onDiff: () => void;
}) => {
  if (!item) {
    return <div className={styles.empty}>Выберите событие, чтобы увидеть доказательства и действия.</div>;
  }
  if (isLoading) {
    return <div className={styles.empty}>Загружаем детали артефакта...</div>;
  }
  if (isError || !details) {
    return <div className={styles.empty}>Не удалось загрузить детали артефакта.</div>;
  }

  const canDiff = details.diff.available || item.actions.includes('VIEW_DIFF');
  const canArchive = item.actions.includes('ARCHIVE') || details.status === 'ACTIVE';
  const canRollback = item.actions.includes('ROLLBACK') || details.rollback.available;

  return (
    <div className={styles.details}>
      <div className={styles.detailsHeader}>
        <div>
          <p className={styles.kicker}>Артефакт</p>
          <h2>{label(artifactTypeLabels, details.artifactType)}</h2>
        </div>
        <span className={styles.statusPill}>{label(statusLabels, details.status)}</span>
      </div>

      <code className={styles.artifactCode}>{details.artifactRef}</code>

      <div className={styles.actionRow}>
        <a
          className={styles.secondaryButton}
          href={details.source.trajectoryId ? `/agent-history?trajectoryId=${encodeURIComponent(details.source.trajectoryId)}` : '/agent-history'}
          title="Открывает исходную траекторию, кандидата и оценку, на которых основано знание."
        >
          <ExternalLink size={16} /> Открыть доказательства
        </a>
        <button
          type="button"
          className={styles.secondaryButton}
          onClick={onDiff}
          disabled={!canDiff}
          title={canDiff ? 'Показывает безопасные изменения без секретов и сырого вывода инструментов.' : 'Для этого артефакта нет изменений.'}
        >
          <FileDiff size={16} /> Показать изменения
        </button>
        <button
          type="button"
          className={styles.secondaryButton}
          onClick={() => onAction('CREATE_FOLLOW_UP')}
          title="Создает задачу в доске агентского режима для уточнения знания."
        >
          <HelpCircle size={16} /> Создать задачу
        </button>
        <button
          type="button"
          className={styles.secondaryButton}
          onClick={() => onAction('ARCHIVE')}
          disabled={!canArchive}
          title="Архивирует артефакт через существующий сервис и сохраняет аудит."
        >
          <Archive size={16} /> Архивировать
        </button>
        <button
          type="button"
          className={styles.dangerButton}
          onClick={() => onAction('ROLLBACK')}
          disabled={!canRollback}
          title="Откатывает знание через существующий путь отката. Требуется причина."
        >
          <Undo2 size={16} /> Откатить
        </button>
      </div>

      <section className={styles.detailSection}>
        <h3>Почему это знание активно</h3>
        <ul className={styles.cleanList}>
          {details.explanation.map((line) => <li key={line}>{line}</li>)}
        </ul>
      </section>

      <section className={styles.detailSection}>
        <h3>Источник</h3>
        <div className={styles.kvGrid}>
          <span><strong>Кандидат</strong><code>{details.source.candidateId || 'нет данных'}</code></span>
          <span><strong>Траектория</strong><code>{details.source.trajectoryId || 'нет данных'}</code></span>
          <span><strong>Оценка</strong><code>{details.source.evaluationRunId || 'нет данных'}</code></span>
          <span><strong>Режим</strong><code>{details.runtimeModeId || 'нет данных'}</code></span>
        </div>
      </section>

      <section className={styles.detailSection}>
        <h3>Использование</h3>
        <div className={styles.kvGrid}>
          <span><strong>Использований</strong><code>{details.usage.totalUses}</code></span>
          <span><strong>Последнее</strong><code>{compactDate(details.usage.lastUsedAt)}</code></span>
          <span><strong>Rollback ref</strong><code>{details.rollback.rollbackRef || 'нет данных'}</code></span>
        </div>
      </section>

      {details.warnings.length > 0 && (
        <section className={styles.detailSection}>
          <h3>Риски и hygiene</h3>
          <div className={styles.warningList}>
            {details.warnings.map((warning) => (
              <span key={warning} className={styles.warningBadge}>{warningLabels[warning] ?? warning}</span>
            ))}
          </div>
        </section>
      )}

      <section className={styles.detailSection}>
        <h3>Безопасный предпросмотр</h3>
        <pre className={styles.preview}>{details.preview.content || 'Нет безопасного предпросмотра.'}</pre>
      </section>

      <section className={styles.detailSection}>
        <h3>Область действия</h3>
        <pre className={styles.preview}>{prettyJson(details.scope)}</pre>
      </section>

      <section className={styles.detailSection}>
        <h3>Аудит</h3>
        <div className={styles.auditList}>
          {details.events.slice(0, 6).map((event) => (
            <div key={event.id} className={styles.auditRow}>
              <strong>{eventTypeLabels[event.eventType] ?? event.eventType}</strong>
              <span>{compactDate(event.eventTime)}</span>
            </div>
          ))}
          {details.events.length === 0 && <p className={styles.muted}>Событий audit пока нет.</p>}
        </div>
      </section>
    </div>
  );
};

export const LearningJourneyPage: React.FC = () => {
  const { search, navigate } = useRouter();
  const queryClient = useQueryClient();
  const [filters, setFilters] = useState<FilterState>(() => filtersFromSearch(search));
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [action, setAction] = useState<JourneyAction | null>(null);
  const [diffOpen, setDiffOpen] = useState(false);

  useEffect(() => {
    setFilters(filtersFromSearch(search));
  }, [search]);

  useEffect(() => {
    const next = `/agent-learning/journey${filterSearch(filters)}`;
    if (next !== `/agent-learning/journey${search}`) {
      navigate(next);
    }
  }, [filters, navigate, search]);

  const journeyQuery = useMemo(() => toJourneyQuery(filters), [filters]);

  const eventsQuery = useQuery({
    queryKey: [...QUERY_KEY, journeyQuery],
    queryFn: () => api.listLearningJourneyEvents(journeyQuery),
    retry: false,
  });

  const diagnosticsQuery = useQuery({
    queryKey: [...QUERY_KEY, 'diagnostics'],
    queryFn: () => api.getLearningJourneyDiagnostics(),
  });

  const items = eventsQuery.data?.items ?? [];

  useEffect(() => {
    if (items.length === 0) {
      setSelectedId(null);
      return;
    }
    if (!selectedStillVisible(items, selectedId)) {
      setSelectedId(items[0].id);
    }
  }, [items, selectedId]);

  const selectedItem = items.find((item) => item.id === selectedId) ?? items[0];
  const selectedArtifactRef = selectedItem?.artifactRef;

  const detailsQuery = useQuery({
    queryKey: [...QUERY_KEY, 'details', selectedArtifactRef],
    queryFn: () => api.getLearningJourneyArtifactDetails(selectedArtifactRef ?? ''),
    enabled: Boolean(selectedArtifactRef),
  });

  const diffQuery = useQuery({
    queryKey: [...QUERY_KEY, 'diff', selectedArtifactRef],
    queryFn: () => api.getLearningJourneyArtifactDiff(selectedArtifactRef ?? ''),
    enabled: Boolean(diffOpen && selectedArtifactRef),
  });

  const actionMutation = useMutation({
    mutationFn: async (request: LearningJourneyActionRequest) => {
      if (!selectedArtifactRef || !action) {
        throw new Error('Артефакт не выбран');
      }
      if (action === 'ARCHIVE') {
        return api.archiveLearningJourneyArtifact(selectedArtifactRef, request);
      }
      if (action === 'ROLLBACK') {
        return api.rollbackLearningJourneyArtifact(selectedArtifactRef, request);
      }
      return api.createLearningJourneyFollowUp(selectedArtifactRef, request);
    },
    onSuccess: (response) => {
      toast.success(response.message || 'Действие выполнено');
      setAction(null);
      void queryClient.invalidateQueries({ queryKey: QUERY_KEY });
    },
    onError: (error) => {
      toast.error((error as Error).message || 'Не удалось выполнить действие');
    },
  });

  const resetFilters = () => setFilters(emptyFilters);
  const updateFilter = (patch: Partial<FilterState>) => setFilters((current) => ({ ...current, ...patch }));

  const counters = useMemo(() => {
    const diagnostics = diagnosticsQuery.data;
    return {
      total: diagnostics?.totalEvents ?? items.length,
      warnings: diagnostics?.warningEvents ?? items.filter((item) => item.warnings.length > 0).length,
      active: diagnostics?.activeArtifacts ?? items.filter((item) => item.artifactStatus === 'ACTIVE').length,
      usage: diagnostics?.runtimeUsageEvents
        ?? items.filter((item) => item.eventType === 'SKILL_LOADED' || item.eventType === 'MEMORY_RETRIEVED').length,
    };
  }, [diagnosticsQuery.data, items]);

  return (
    <div className={styles.page}>
      <header className={styles.header}>
        <div>
          <p className={styles.kicker}>Контур обучения</p>
          <h1>Путь обучения</h1>
          <p>История того, чему агент научился, с доказательствами, одобрениями и откатом.</p>
        </div>
        <div className={styles.headerActions}>
          <button
            type="button"
            className={styles.secondaryButton}
            onClick={() => {
              void eventsQuery.refetch();
              void diagnosticsQuery.refetch();
            }}
            title="Обновить ленту, детали и события использования"
          >
            <RefreshCw size={16} /> Обновить
          </button>
          <button
            type="button"
            className={styles.secondaryButton}
            onClick={resetFilters}
            title="Сбросить все фильтры и показать полный путь обучения"
          >
            <RotateCcw size={16} /> Сбросить фильтры
          </button>
        </div>
      </header>

      <section className={styles.metrics} aria-label="Сводка пути обучения">
        <div><span>{counters.total}</span><p>Событий</p></div>
        <div><span>{counters.active}</span><p>Активных</p></div>
        <div><span>{counters.usage}</span><p>Использований среды</p></div>
        <div><span>{counters.warnings}</span><p>С предупреждениями</p></div>
      </section>

      <section className={styles.filters} aria-label="Фильтры пути обучения">
        <label title="Фильтр по нижней границе периода события">
          <span>С</span>
          <input type="datetime-local" value={filters.from} onChange={(event) => updateFilter({ from: event.target.value })} />
        </label>
        <label title="Фильтр по верхней границе периода события">
          <span>По</span>
          <input type="datetime-local" value={filters.to} onChange={(event) => updateFilter({ to: event.target.value })} />
        </label>
        <label title="Оставьте пустым, чтобы видеть все режимы выполнения">
          <span>Режим</span>
          <input value={filters.runtimeModeId} onChange={(event) => updateFilter({ runtimeModeId: event.target.value })} placeholder="AGENT_DEFAULT" />
        </label>
        <label title="Тип артефакта: память, скилл, промпт, политика или матрица тестов">
          <span>Тип</span>
          <select value={filters.artifactType} onChange={(event) => updateFilter({ artifactType: event.target.value })}>
            {artifactTypeOptions.map((option) => <option key={option.label} value={option.value}>{option.label}</option>)}
          </select>
        </label>
        <label title="Статус артефакта в пути обучения">
          <span>Статус</span>
          <select value={filters.artifactStatus} onChange={(event) => updateFilter({ artifactStatus: event.target.value })}>
            {artifactStatusOptions.map((option) => <option key={option.label} value={option.value}>{option.label}</option>)}
          </select>
        </label>
        <label title="Вердикт проверки из оценки или пути продвижения">
          <span>Вердикт</span>
          <select value={filters.gateVerdict} onChange={(event) => updateFilter({ gateVerdict: event.target.value })}>
            {gateOptions.map((option) => <option key={option.label} value={option.value}>{option.label}</option>)}
          </select>
        </label>
        <label title="Поиск по targetRef или artifactRef">
          <span>Цель</span>
          <input value={filters.targetRef} onChange={(event) => updateFilter({ targetRef: event.target.value })} placeholder="skill:..." />
        </label>
        <label title="Поиск по описанию, причине, targetRef, artifactRef и ссылкам на доказательства">
          <span>Поиск</span>
          <input value={filters.q} onChange={(event) => updateFilter({ q: event.target.value })} placeholder="траектория, причина..." />
        </label>
        <label title="Фильтр по агенту-источнику, который создал или использовал знание">
          <span>Агент</span>
          <input value={filters.sourceAgent} onChange={(event) => updateFilter({ sourceAgent: event.target.value })} placeholder="agent-learning" />
        </label>
        <label title="Фильтр по автору из события аудита или одобрения">
          <span>Автор</span>
          <input value={filters.actor} onChange={(event) => updateFilter({ actor: event.target.value })} placeholder="qa-owner" />
        </label>
        <label title="Фильтр по projectId из области знания">
          <span>Проект</span>
          <input value={filters.projectId} onChange={(event) => updateFilter({ projectId: event.target.value })} placeholder="UUID" />
        </label>
        <label title="Фильтр по workspaceId из области знания">
          <span>Рабочая область</span>
          <input value={filters.workspaceId} onChange={(event) => updateFilter({ workspaceId: event.target.value })} placeholder="workspace" />
        </label>
        <label title="Показать только события с предупреждениями гигиены или риска">
          <span>Только риски</span>
          <input
            type="checkbox"
            checked={filters.hasWarnings}
            onChange={(event) => updateFilter({ hasWarnings: event.target.checked })}
          />
        </label>
        <label title="Показать только артефакты со ссылкой, действием или историей отката">
          <span>С откатом</span>
          <input
            type="checkbox"
            checked={filters.hasRollback}
            onChange={(event) => updateFilter({ hasRollback: event.target.checked })}
          />
        </label>
      </section>

      <div className={styles.layout}>
        <section className={styles.timelinePanel} aria-label="Лента пути обучения">
          <div className={styles.panelHeader}>
            <h2><History size={18} /> Лента</h2>
            <span>{eventsQuery.isFetching ? 'обновляем...' : `${items.length} событий`}</span>
          </div>
          {eventsQuery.isLoading && <div className={styles.empty}>Загружаем путь обучения...</div>}
          {eventsQuery.isError && <div className={styles.empty}>Не удалось загрузить путь обучения.</div>}
          {!eventsQuery.isLoading && !eventsQuery.isError && items.length === 0 && (
            <div className={styles.empty}>Пока нет событий обучения по выбранным фильтрам.</div>
          )}
          <div className={styles.timelineList}>
            {items.map((item) => (
              <button
                key={item.id}
                type="button"
                className={`${styles.timelineItem} ${selectedItem?.id === item.id ? styles.timelineItemActive : ''}`}
                onClick={() => setSelectedId(item.id)}
                aria-label={`Открыть событие ${eventTypeLabels[item.eventType] ?? item.eventType}`}
              >
                <span className={styles.eventIcon}><Search size={16} /></span>
                <span className={styles.eventBody}>
                  <span className={styles.eventTopline}>
                    <strong>{eventTypeLabels[item.eventType] ?? item.eventType}</strong>
                    <time>{compactDate(item.eventTime)}</time>
                  </span>
                  <span className={styles.eventSummary}>{item.summary}</span>
                  <span className={styles.chips}>
                    <span>{label(statusLabels, item.artifactStatus)}</span>
                    <span>{label(artifactTypeLabels, item.artifactType)}</span>
                    <span>{item.runtimeModeId || 'без режима'}</span>
                    {item.gateVerdict && <span>{label(gateLabels, item.gateVerdict)}</span>}
                    {item.warnings.length > 0 && <span className={styles.warningChip}>риски: {item.warnings.length}</span>}
                  </span>
                  <code>{item.artifactRef}</code>
                </span>
              </button>
            ))}
          </div>
        </section>

        <section className={styles.detailsPanel} aria-label="Детали пути обучения">
          <DetailsPanel
            item={selectedItem}
            details={detailsQuery.data}
            isLoading={detailsQuery.isFetching}
            isError={detailsQuery.isError}
            onAction={setAction}
            onDiff={() => setDiffOpen(true)}
          />
        </section>
      </div>

      {diffOpen && (
        <div className={styles.modalBackdrop} role="presentation">
          <div className={`${styles.modal} ${styles.diffModal}`} role="dialog" aria-modal="true" aria-labelledby="learning-journey-diff-title">
            <div className={styles.modalHeader}>
              <h2 id="learning-journey-diff-title">Безопасные изменения</h2>
              <button type="button" className={styles.iconButton} onClick={() => setDiffOpen(false)} title="Закрыть изменения" aria-label="Закрыть изменения">×</button>
            </div>
            {diffQuery.isLoading && <p className={styles.modalText}>Загружаем изменения...</p>}
            {diffQuery.isError && <p className={styles.validationError}>Не удалось загрузить изменения.</p>}
            {diffQuery.data?.warnings?.length ? (
              <div className={styles.warningList}>{diffQuery.data.warnings.map((warning) => <span key={warning}>{warning}</span>)}</div>
            ) : null}
            <pre className={styles.diffBlock}>{diffQuery.data?.diff || 'Для этого артефакта нет изменений.'}</pre>
          </div>
        </div>
      )}

      {action && selectedArtifactRef && (
        <ActionModal
          action={action}
          artifactRef={selectedArtifactRef}
          busy={actionMutation.isPending}
          onClose={() => setAction(null)}
          onSubmit={(request) => actionMutation.mutate(request)}
        />
      )}
    </div>
  );
};

export default LearningJourneyPage;
