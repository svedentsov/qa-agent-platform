import React, { FC, useEffect, useState } from 'react';
import { AlertCircle, BarChart3, BookOpen, Code2, Loader2, Play, Sparkles, Wrench, X } from 'lucide-react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { AgentDefinition, AgentExecutionHistoryDto } from '../../../types';
import { api } from '../../../api';
import styles from './AgentDetailsDrawer.module.css';

export type DrawerTab = 'prompt' | 'stats' | 'tools' | 'knowledge' | 'run';

type AgentDetailsDrawerProps = {
  agent: AgentDefinition | null;
  isOpen: boolean;
  activeTab: DrawerTab;
  width: number;
  categoryLabel?: string;
  onClose: () => void;
  onTabChange: (tab: DrawerTab) => void;
  onResize: (width: number) => void;
};

const TABS: Array<{ id: DrawerTab; label: string; icon: React.ComponentType<{ size?: number }> }> = [
  { id: 'prompt', label: 'Промпт', icon: Sparkles },
  { id: 'stats', label: 'Статистика', icon: BarChart3 },
  { id: 'tools', label: 'Инструменты', icon: Wrench },
  { id: 'knowledge', label: 'Знания', icon: BookOpen },
  { id: 'run', label: 'Запуск', icon: Play },
];

const formatDateTime = (value?: string): string => {
  if (!value) return '-';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return value;
  return date.toLocaleString('ru-RU', {
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  });
};

const formatDuration = (ms: number | null): string => {
  if (!ms) return '-';
  if (ms < 1000) return `${ms}ms`;
  if (ms < 60000) return `${(ms / 1000).toFixed(2)}s`;
  const minutes = Math.floor(ms / 60000);
  const seconds = Math.floor((ms % 60000) / 1000);
  return `${minutes}m ${seconds}s`;
};

const buildDescription = (agent: AgentDefinition): string => {
  const approvalSuffix = agent.requiresApproval
    ? ' Требует подтверждения перед критическими действиями.'
    : ' Выполняется без дополнительного подтверждения.';
  return `${agent.description}${approvalSuffix}`;
};

const SectionCard: FC<{ title: string; children: React.ReactNode }> = ({ title, children }) => (
  <section className={styles.sectionCard}>
    <h4 className={styles.sectionTitle}>{title}</h4>
    {children}
  </section>
);

const PromptTabContent: FC<{ agent: AgentDefinition }> = ({ agent }) => {
  const queryClient = useQueryClient();
  const [value, setValue] = useState('');
  const [initialValue, setInitialValue] = useState('');
  const [hasPromptOnServer, setHasPromptOnServer] = useState(false);

  const promptsListQuery = useQuery({
    queryKey: ['agent-drawer-prompts-list'],
    queryFn: () => api.getPromptsList(),
    retry: false,
  });

  useEffect(() => {
    if (!promptsListQuery.data) return;
    const exists = promptsListQuery.data.some((prompt) => prompt.name === agent.name);
    setHasPromptOnServer(exists);
    if (!exists) {
      setValue('');
      setInitialValue('');
    }
  }, [agent.name, promptsListQuery.data]);

  const contentQuery = useQuery({
    queryKey: ['agent-drawer-prompt-full', agent.name],
    queryFn: () => api.getPromptContent(agent.name),
    enabled: hasPromptOnServer,
    retry: false,
  });

  useEffect(() => {
    if (contentQuery.data !== undefined) {
      setValue(contentQuery.data);
      setInitialValue(contentQuery.data);
    }
  }, [contentQuery.data]);

  const saveMutation = useMutation({
    mutationFn: () => api.savePrompt(agent.name, value),
    onSuccess: () => {
      setHasPromptOnServer(true);
      setInitialValue(value);
      queryClient.invalidateQueries({ queryKey: ['agent-drawer-prompts-list'] });
      queryClient.invalidateQueries({ queryKey: ['agent-drawer-prompt-full', agent.name] });
    },
  });

  const resetMutation = useMutation({
    mutationFn: () => api.resetPrompt(agent.name),
    onSuccess: () => {
      setHasPromptOnServer(false);
      setValue('');
      setInitialValue('');
      queryClient.invalidateQueries({ queryKey: ['agent-drawer-prompts-list'] });
      queryClient.invalidateQueries({ queryKey: ['agent-drawer-prompt-full', agent.name] });
    },
  });

  const isDirty = value !== initialValue;

  if (promptsListQuery.isLoading || (hasPromptOnServer && contentQuery.isLoading)) {
    return (
      <div className={styles.tabLoading}>
        <Loader2 size={18} className={styles.spinner} />
        <span>Загрузка prompt...</span>
      </div>
    );
  }

  if (promptsListQuery.isError || contentQuery.isError) {
    return (
      <SectionCard title="Prompt">
        <div className={styles.tabError}>
          <AlertCircle size={16} />
          <span>Не удалось загрузить prompt.</span>
        </div>
        <button
          type="button"
          className={styles.retryButton}
          onClick={() => {
            promptsListQuery.refetch();
            if (hasPromptOnServer) {
              contentQuery.refetch();
            }
          }}
        >
          Retry
        </button>
      </SectionCard>
    );
  }

  return (
    <SectionCard title="Prompt">
      <textarea
        className={styles.promptEditor}
        value={value}
        onChange={(event) => setValue(event.target.value)}
        spellCheck={false}
        aria-label="Prompt editor"
      />
      <div className={styles.promptActions}>
        <button
          type="button"
          className={styles.secondaryButton}
          onClick={() => resetMutation.mutate()}
          disabled={resetMutation.isPending || !hasPromptOnServer}
        >
          Сбросить
        </button>
        <button
          type="button"
          className={styles.runButton}
          onClick={() => saveMutation.mutate()}
          disabled={!isDirty || saveMutation.isPending}
        >
          {saveMutation.isPending ? 'Сохранение...' : 'Сохранить'}
        </button>
      </div>
    </SectionCard>
  );
};

const StatsTabContent: FC<{ agent: AgentDefinition }> = ({ agent }) => {
  const statsQuery = useQuery({
    queryKey: ['agent-drawer-stats', agent.name],
    queryFn: () => api.getAgentExecutionStats(agent.name),
  });
  const historyQuery = useQuery({
    queryKey: ['agent-drawer-history', agent.name],
    queryFn: () => api.getAgentExecutionHistory(agent.name, 6),
  });

  if (statsQuery.isLoading || historyQuery.isLoading) {
    return (
      <div className={styles.tabLoading}>
        <Loader2 size={18} className={styles.spinner} />
        <span>Загрузка статистики...</span>
      </div>
    );
  }

  if (statsQuery.isError || historyQuery.isError) {
    return (
      <SectionCard title="Stats">
        <div className={styles.tabError}>
          <AlertCircle size={16} />
          <span>Не удалось загрузить статистику.</span>
        </div>
        <button
          type="button"
          className={styles.retryButton}
          onClick={() => {
            statsQuery.refetch();
            historyQuery.refetch();
          }}
        >
          Retry
        </button>
      </SectionCard>
    );
  }

  const history = historyQuery.data ?? [];

  return (
    <div className={styles.cardsStack}>
      <SectionCard title="Ключевые метрики">
        <div className={styles.statsGrid}>
          <div className={styles.statCard}>
            <span className={styles.statValue}>{statsQuery.data?.totalRuns ?? 0}</span>
            <span className={styles.statLabel}>Всего запусков</span>
          </div>
          <div className={styles.statCard}>
            <span className={styles.statValue}>{(statsQuery.data?.successRate ?? 0).toFixed(1)}%</span>
            <span className={styles.statLabel}>Успешность</span>
          </div>
          <div className={styles.statCard}>
            <span className={styles.statValue}>{statsQuery.data?.failureCount ?? 0}</span>
            <span className={styles.statLabel}>Ошибок</span>
          </div>
          <div className={styles.statCard}>
            <span className={styles.statValue}>{formatDuration(statsQuery.data?.averageDurationMs ?? null)}</span>
            <span className={styles.statLabel}>Средняя длительность</span>
          </div>
        </div>
      </SectionCard>

      <SectionCard title="Последние запуски">
        {history.length > 0 ? (
          <div className={styles.historyList}>
            {history.map((item: AgentExecutionHistoryDto) => (
              <div key={item.id} className={styles.historyRow}>
                <span className={styles.historyStatus}>{item.status}</span>
                <span className={styles.historyTime}>{formatDateTime(item.startedAt)}</span>
                <span className={styles.historyDuration}>{formatDuration(item.durationMs)}</span>
              </div>
            ))}
          </div>
        ) : (
          <div className={styles.emptyText}>Нет истории запусков.</div>
        )}
      </SectionCard>
    </div>
  );
};

const ToolsTabContent: FC<{ agent: AgentDefinition }> = ({ agent }) => {
  const tools = agent.tags?.filter((tag) => /tool|runner|checker|parser|builder|generator/i.test(tag)) ?? [];

  return (
    <SectionCard title="Инструменты">
      {tools.length > 0 ? (
        <div className={styles.pillsWrap}>
          {tools.map((tool) => (
            <span key={tool} className={styles.pillMuted}>
              {tool}
            </span>
          ))}
        </div>
      ) : (
        <div className={styles.emptyText}>Инструменты не заданы.</div>
      )}
    </SectionCard>
  );
};

const KnowledgeTabContent: FC<{ agent: AgentDefinition }> = ({ agent }) => (
  <SectionCard title="База знаний">
    <p className={styles.paragraph}>
      Агент <strong>{agent.name}</strong> использует контекст платформы и документы базы знаний для принятия решений.
    </p>
  </SectionCard>
);

const RunTabContent: FC<{ agent: AgentDefinition }> = ({ agent }) => {
  const [input, setInput] = useState('{}');
  const [result, setResult] = useState('');

  const runMutation = useMutation({
    mutationFn: (payload: Record<string, unknown>) => api.testAgent(agent.name, payload),
    onSuccess: (data) => setResult(JSON.stringify(data, null, 2)),
    onError: (error) => setResult((error as Error).message),
  });

  return (
    <SectionCard title="Запуск">
      <textarea
        className={styles.runInput}
        value={input}
        onChange={(event) => setInput(event.target.value)}
        aria-label="Agent run payload"
      />
      <button
        type="button"
        className={styles.runButton}
        onClick={() => {
          try {
            const payload = JSON.parse(input);
            runMutation.mutate(payload);
          } catch {
            setResult('Некорректный JSON.');
          }
        }}
      >
        Запустить агента
      </button>

      {runMutation.isPending ? (
        <div className={styles.tabLoading}>
          <Loader2 size={16} className={styles.spinner} />
          <span>Выполнение...</span>
        </div>
      ) : null}

      {result ? <pre className={styles.promptCode}>{result}</pre> : null}
    </SectionCard>
  );
};

export const AgentDetailsDrawer: FC<AgentDetailsDrawerProps> = ({
  agent,
  isOpen,
  activeTab,
  width,
  onClose,
  onTabChange,
  onResize,
}) => {
  const detailsQuery = useQuery({
    queryKey: ['agent-drawer-details', agent?.name],
    queryFn: () => api.getAgent(agent!.name),
    enabled: Boolean(agent && isOpen),
    retry: false,
  });

  if (!isOpen || !agent) return null;

  const effectiveAgent = detailsQuery.data ?? agent;

  const handleResizeStart = (event: React.MouseEvent<HTMLDivElement>) => {
    event.preventDefault();
    const startX = event.clientX;
    const startWidth = width;
    const minWidth = 360;
    const maxWidth = 760;

    const onMouseMove = (moveEvent: MouseEvent) => {
      const nextWidth = startWidth + (startX - moveEvent.clientX);
      const clamped = Math.max(minWidth, Math.min(maxWidth, nextWidth));
      onResize(clamped);
    };

    const onMouseUp = () => {
      window.removeEventListener('mousemove', onMouseMove);
      window.removeEventListener('mouseup', onMouseUp);
    };

    window.addEventListener('mousemove', onMouseMove);
    window.addEventListener('mouseup', onMouseUp);
  };

  return (
    <aside className={styles.drawer} style={{ width: `${width}px` }} aria-label="Agent details drawer">
      <div
        className={styles.resizeHandle}
        onMouseDown={handleResizeStart}
        role="separator"
        aria-orientation="vertical"
        aria-label="Resize details panel"
      />
      <div className={styles.stickyStack}>
        <div className={styles.headerSticky}>
          <div className={styles.headerTop}>
            <div className={styles.avatarTile}>
              <Code2 size={22} />
            </div>
            <div className={styles.titleBlock}>
              <h3 className={styles.agentName}>{effectiveAgent.name}</h3>
              <p className={styles.shortDescription}>{buildDescription(effectiveAgent)}</p>
            </div>
            <button type="button" className={styles.closeButton} onClick={onClose} aria-label="Close drawer">
              <X size={16} />
            </button>
          </div>
        </div>

        <div className={styles.tabsSticky}>
          <div className={styles.tabsRow} role="tablist" aria-label="Agent tabs">
            {TABS.map((tab) => (
              <button
                key={tab.id}
                type="button"
                role="tab"
                aria-selected={activeTab === tab.id}
                className={`${styles.tabButton} ${activeTab === tab.id ? styles.tabButtonActive : ''}`}
                onClick={() => onTabChange(tab.id)}
              >
                <tab.icon size={14} />
                {tab.label}
              </button>
            ))}
          </div>
        </div>
      </div>

      <div className={styles.contentScroll}>
        {detailsQuery.isLoading ? (
          <div className={styles.cardsStack}>
            <div className={styles.skeletonBlock} />
            <div className={styles.skeletonBlock} />
          </div>
        ) : detailsQuery.isError ? (
          <SectionCard title="Ошибка">
            <div className={styles.tabError}>
              <AlertCircle size={16} />
              <span>Не удалось загрузить детали агента.</span>
            </div>
            <button type="button" className={styles.retryButton} onClick={() => detailsQuery.refetch()}>
              Retry
            </button>
          </SectionCard>
        ) : activeTab === 'prompt' ? (
          <PromptTabContent agent={effectiveAgent} />
        ) : activeTab === 'stats' ? (
          <StatsTabContent agent={effectiveAgent} />
        ) : activeTab === 'tools' ? (
          <ToolsTabContent agent={effectiveAgent} />
        ) : activeTab === 'knowledge' ? (
          <KnowledgeTabContent agent={effectiveAgent} />
        ) : (
          <RunTabContent agent={effectiveAgent} />
        )}
      </div>
    </aside>
  );
};

