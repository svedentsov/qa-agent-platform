import React, { FC, useEffect, useMemo, useRef, useState } from 'react';
import { AlertCircle, BarChart3, BookOpen, Code2, FlaskConical, Loader2, Play, Sparkles, Wrench, X } from 'lucide-react';
import type { LucideIcon } from 'lucide-react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import type { AgentRuntimeJsonObject } from '../../../types';
import type { AgentDefinition, AgentExecutionHistoryDto } from '../types';
import { api } from '../../../api';
import { useRouter } from '../../../hooks/useRouter';
import { DRAFT_TESTBENCH_PATH, hasDraftTestbench } from '../testbench/navigation';
import { isCustomAgentDefinition } from '../customAgents';
import { agentRunArgumentsErrorMessage, parseAgentRunArguments } from '../agentRunArguments';
import { loadSkills, readSkills, SKILLS_CHANGED_EVENT, type SkillRecord } from '../../skills';
import { cspClassName } from '../../../security/cspDynamicStyles';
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

const TABS: Array<{ id: DrawerTab; label: string; icon: LucideIcon }> = [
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

const formatExecutionStatus = (status?: string | null): string => {
  switch (status) {
    case 'COMPLETED':
      return 'Завершен';
    case 'FAILED':
      return 'Ошибка';
    case 'RUNNING':
      return 'Выполняется';
    case 'PENDING':
      return 'Ожидает';
    case 'CANCELLED':
      return 'Отменен';
    default:
      return status || '-';
  }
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
  const isCustomAgent = isCustomAgentDefinition(agent);
  const promptKey = agent.promptTemplateName?.trim() || agent.name;

  const contentQuery = useQuery({
    queryKey: ['agent-drawer-prompt-full', promptKey],
    queryFn: () => api.getPromptContent(promptKey),
    enabled: !isCustomAgent,
    retry: false,
  });

  useEffect(() => {
    if (contentQuery.data !== undefined && !contentQuery.isError) {
      setValue(contentQuery.data);
      setInitialValue(contentQuery.data);
    }
  }, [contentQuery.data, contentQuery.isError]);

  useEffect(() => {
    if (contentQuery.isError) {
      setValue('');
      setInitialValue('');
    }
  }, [contentQuery.isError]);

  const saveMutation = useMutation({
    mutationFn: () => api.savePrompt(promptKey, value),
    onSuccess: () => {
      setInitialValue(value);
      queryClient.invalidateQueries({ queryKey: ['agent-drawer-prompt-full', promptKey] });
    },
  });

  const resetMutation = useMutation({
    mutationFn: () => api.resetPrompt(promptKey),
    onSuccess: () => {
      setValue('');
      setInitialValue('');
      queryClient.invalidateQueries({ queryKey: ['agent-drawer-prompt-full', promptKey] });
    },
  });

  const isDirty = value !== initialValue;

  if (isCustomAgent) {
    return (
      <SectionCard title="Промпт">
        {agent.prompt ? (
          <pre className={styles.promptCode}>{agent.prompt}</pre>
        ) : (
          <div className={styles.emptyText}>Промпт не задан.</div>
        )}
      </SectionCard>
    );
  }

  if (contentQuery.isLoading) {
    return (
      <div className={styles.tabLoading}>
        <Loader2 size={18} className={styles.spinner} />
        <span>Загрузка промпта...</span>
      </div>
    );
  }

  if (contentQuery.isError) {
    return (
      <SectionCard title="Промпт">
        <div className={styles.tabError}>
          <AlertCircle size={16} />
          <span>Не удалось загрузить промпт.</span>
        </div>
        <button
          type="button"
          className={styles.retryButton}
          onClick={() => {
            contentQuery.refetch();
          }}
        >
          Повторить
        </button>
      </SectionCard>
    );
  }

  return (
    <SectionCard title="Промпт">
      <textarea
        className={styles.promptEditor}
        value={value}
        onChange={(event) => setValue(event.target.value)}
        spellCheck={false}
        aria-label="Редактор промпта"
      />
      <div className={styles.promptActions}>
        <button
          type="button"
          className={styles.secondaryButton}
          onClick={() => resetMutation.mutate()}
          disabled={resetMutation.isPending || contentQuery.isError}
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
  const isCustomAgent = isCustomAgentDefinition(agent);
  const statsQuery = useQuery({
    queryKey: ['agent-drawer-stats', agent.name],
    queryFn: () => api.getAgentExecutionStats(agent.name),
    enabled: !isCustomAgent,
  });
  const historyQuery = useQuery({
    queryKey: ['agent-drawer-history', agent.name],
    queryFn: () => api.getAgentExecutionHistory(agent.name, 6),
    enabled: !isCustomAgent,
  });

  if (isCustomAgent) {
    return (
      <SectionCard title="Статистика">
        <div className={styles.emptyText}>Для пользовательских агентов статистика запусков пока не собирается.</div>
      </SectionCard>
    );
  }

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
      <SectionCard title="Статистика">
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
          Повторить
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
                <span className={styles.historyStatus}>{formatExecutionStatus(item.status)}</span>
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
  const { navigate } = useRouter();
  const tools = agent.tags?.filter((tag) => /tool|runner|checker|parser|builder|generator/i.test(tag)) ?? [];
  const isCustomAgent = isCustomAgentDefinition(agent);
  const skillIds = isCustomAgent ? agent.skillIds ?? [] : [];
  const [skills, setSkills] = useState<SkillRecord[]>(() => readSkills());
  const skillsById = useMemo(() => new Map(skills.map((skill) => [skill.id, skill])), [skills]);
  const connectedSkills = skillIds.map((skillId) => ({
    id: skillId,
    skill: skillsById.get(skillId),
  }));

  useEffect(() => {
    if (!isCustomAgent) {
      return undefined;
    }

    const refreshSkills = () => {
      setSkills(readSkills());
      void loadSkills()
        .then(setSkills)
        .catch(() => undefined);
    };

    refreshSkills();
    window.addEventListener(SKILLS_CHANGED_EVENT, refreshSkills);
    window.addEventListener('storage', refreshSkills);
    return () => {
      window.removeEventListener(SKILLS_CHANGED_EVENT, refreshSkills);
      window.removeEventListener('storage', refreshSkills);
    };
  }, [isCustomAgent]);

  return (
    <div className={styles.cardsStack}>
      {isCustomAgent ? (
        <SectionCard title="Подключенные скилы">
          {connectedSkills.length > 0 ? (
            <div className={styles.skillLinkList}>
              {connectedSkills.map(({ id, skill }) => (
                <button
                  key={id}
                  type="button"
                  className={styles.skillLinkButton}
                  data-button-height="auto"
                  onClick={() => navigate(`/skills/${encodeURIComponent(id)}`)}
                  title={skill ? `Открыть скил ${skill.name}` : `Открыть скил ${id}`}
                >
                  <span className={styles.skillLinkName}>{skill?.name ?? `Скил ${id.slice(0, 8)}...`}</span>
                  <span className={styles.skillLinkMeta}>{skill?.description || 'Открыть карточку скила'}</span>
                </button>
              ))}
            </div>
          ) : (
            <div className={styles.emptyText}>Скилы не подключены.</div>
          )}
        </SectionCard>
      ) : null}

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
    </div>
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
  const isCustomAgent = isCustomAgentDefinition(agent);

  const runMutation = useMutation({
    mutationFn: (payload: AgentRuntimeJsonObject) => api.testAgent(agent.name, payload),
    onSuccess: (data) => setResult(JSON.stringify(data, null, 2)),
    onError: (error) => setResult((error as Error).message),
  });

  if (isCustomAgent) {
    return (
      <SectionCard title="Запуск">
        <div className={styles.emptyText}>Запуск пользовательских агентов будет доступен после подключения среды выполнения.</div>
      </SectionCard>
    );
  }

  return (
    <SectionCard title="Запуск">
      <textarea
        className={styles.runInput}
        value={input}
        onChange={(event) => setInput(event.target.value)}
        aria-label="Параметры запуска агента"
      />
      <button
        type="button"
        className={styles.runButton}
        onClick={() => {
          try {
            const payload = parseAgentRunArguments(input);
            runMutation.mutate(payload);
          } catch (error) {
            setResult(agentRunArgumentsErrorMessage(error));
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
  const { navigate } = useRouter();
  const closeButtonRef = useRef<HTMLButtonElement>(null);
  const openerRef = useRef<HTMLElement | null>(null);
  const isCustomAgent = isCustomAgentDefinition(agent);
  const detailsQuery = useQuery({
    queryKey: ['agent-drawer-details', agent?.name],
    queryFn: () => api.getAgent(agent!.name),
    enabled: Boolean(agent && isOpen && !isCustomAgent),
    retry: false,
  });

  useEffect(() => {
    if (!isOpen) return undefined;
    const activeElement = document.activeElement instanceof HTMLElement
      ? document.activeElement
      : null;
    if (activeElement && !activeElement.closest(`.${styles.drawer}`)) {
      openerRef.current = activeElement;
    }
    const focusTimer = window.setTimeout(() => closeButtonRef.current?.focus(), 0);
    return () => {
      window.clearTimeout(focusTimer);
      const focusTarget = openerRef.current;
      openerRef.current = null;
      window.setTimeout(() => {
        if (focusTarget?.isConnected) focusTarget.focus({ preventScroll: true });
      }, 0);
    };
  }, [isOpen]);

  if (!isOpen || !agent) return null;

  const effectiveAgent = isCustomAgent ? agent : detailsQuery.data ?? agent;
  const showDraftTestbenchAction = hasDraftTestbench(effectiveAgent.name);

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
    <aside className={cspClassName({ width: `${width}px` }, styles.drawer)} aria-label="Детали агента">
      <div
        className={styles.resizeHandle}
        onMouseDown={handleResizeStart}
        role="separator"
        aria-orientation="vertical"
        aria-label="Изменить ширину панели деталей"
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
              {showDraftTestbenchAction ? (
                <button
                  type="button"
                  className={styles.testbenchButton}
                  onClick={() => navigate(DRAFT_TESTBENCH_PATH)}
                >
                  <FlaskConical size={15} />
                  Открыть стенд
                </button>
              ) : null}
            </div>
            <button ref={closeButtonRef} type="button" className={styles.closeButton} onClick={onClose} aria-label="Закрыть панель">
              <X size={16} />
            </button>
          </div>
        </div>

        <div className={styles.tabsSticky}>
          <div className={styles.tabsRow} role="tablist" aria-label="Вкладки агента">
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
        {!isCustomAgent && detailsQuery.isLoading ? (
          <div className={styles.cardsStack}>
            <div className={styles.skeletonBlock} />
            <div className={styles.skeletonBlock} />
          </div>
        ) : !isCustomAgent && detailsQuery.isError ? (
          <SectionCard title="Ошибка">
            <div className={styles.tabError}>
              <AlertCircle size={16} />
              <span>Не удалось загрузить детали агента.</span>
            </div>
            <button type="button" className={styles.retryButton} onClick={() => detailsQuery.refetch()}>
              Повторить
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
