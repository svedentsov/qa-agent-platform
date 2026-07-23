import React, { FC, useState, useEffect, useRef, useCallback } from 'react';
import { Button, Tab, TabList, Textarea } from '@fluentui/react-components';
import { Sparkles, Wrench, Book, Loader2, AlertCircle, Send, Bot, CheckCircle, XCircle, Clock, BarChart3 } from 'lucide-react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '../../api';
import type { AgentRuntimeJsonObject } from '../../types';
import type { AgentDefinition, AgentExecutionHistoryDto, AgentExecutionStats, AgentResult } from './types';
import toast from 'react-hot-toast';
import { usePageTitleStore } from '../../state/usePageTitleStore';
import { agentRunArgumentsErrorMessage, parseAgentRunArguments } from './agentRunArguments';
import { AgentDetailsToolbar } from './components/AgentDetailsToolbar';
import { AppDialog } from '../../components/fluent/AppDialog';
import styles from './AgentDetails.module.css';

const PromptView: FC<{
    agent: AgentDefinition;
    onStateChange: (state: { isDirty: boolean; isSaving: boolean; onSave: () => void; onReset: () => void }) => void
}> = ({ agent, onStateChange }) => {
    const queryClient = useQueryClient();
    const [content, setContent] = useState('');
    const [isDirty, setIsDirty] = useState(false);
    const [resetConfirmOpen, setResetConfirmOpen] = useState(false);
    const initialContentRef = useRef('');

    const { data: serverContent, isLoading, isError, refetch } = useQuery({
        queryKey: ['prompt', agent.name],
        queryFn: () => api.getPromptContent(agent.name),
        retry: false
    });

    useEffect(() => {
        if (serverContent !== undefined) {
            setContent(serverContent);
            initialContentRef.current = serverContent;
            setIsDirty(false);
        }
    }, [serverContent]);

    const saveMutation = useMutation({
        mutationFn: () => api.savePrompt(agent.name, content),
        onSuccess: () => {
            toast.success('Сохранено');
            initialContentRef.current = content;
            setIsDirty(false);
            queryClient.invalidateQueries({ queryKey: ['prompt', agent.name] });
        },
        onError: (e: Error) => toast.error(e.message)
    });

    const resetMutation = useMutation({
        mutationFn: () => api.resetPrompt(agent.name),
        onSuccess: () => {
            toast.success('Сброшено');
            refetch();
        }
    });

    const handleSave = useCallback(() => saveMutation.mutate(), [saveMutation]);
    const handleReset = useCallback(() => setResetConfirmOpen(true), []);

    useEffect(() => {
        onStateChange({
            isDirty,
            isSaving: saveMutation.isPending,
            onSave: handleSave,
            onReset: handleReset
        });
    }, [isDirty, saveMutation.isPending, handleSave, handleReset, onStateChange]);

    if (isLoading) return <div className={styles.loadingCenter}><Loader2 className="animate-spin" /></div>;
    if (isError) return (
        <div className={styles.emptyState}>
            <AlertCircle className={styles.emptyIcon} />
            <h3>Конфигурация не найдена</h3>
            <p>Промпт для <code>{agent.name}</code> не настроен.</p>
        </div>
    );

    return (
      <>
        <div className={styles.promptContainer}>
            <div className={styles.editorBox}>
                <Textarea
                    aria-label={`Промпт агента ${agent.name}`}
                    className={styles.codeTextarea}
                    value={content}
                    onChange={(e) => { setContent(e.target.value); setIsDirty(e.target.value !== initialContentRef.current); }}
                    spellCheck={false}
                />
            </div>
        </div>
        {resetConfirmOpen ? (
          <AppDialog
            open
            modalType="alert"
            title="Сбросить промпт?"
            onOpenChange={(open) => !open && !resetMutation.isPending && setResetConfirmOpen(false)}
            actions={(
              <>
                <Button appearance="secondary" onClick={() => setResetConfirmOpen(false)} disabled={resetMutation.isPending}>Отмена</Button>
                <Button
                  appearance="primary"
                  disabled={resetMutation.isPending}
                  onClick={() => resetMutation.mutate(undefined, { onSettled: () => setResetConfirmOpen(false) })}
                >
                  {resetMutation.isPending ? 'Сбрасываем…' : 'Сбросить'}
                </Button>
              </>
            )}
          >
            <p>Текущие изменения промпта будут удалены, а содержимое восстановится из исходной версии.</p>
          </AppDialog>
        ) : null}
      </>
    );
};

const formatDuration = (ms: number | null): string => {
    if (!ms) return '-';
    if (ms < 1000) return `${ms}ms`;
    if (ms < 60000) return `${(ms / 1000).toFixed(2)}s`;
    const minutes = Math.floor(ms / 60000);
    const seconds = Math.floor((ms % 60000) / 1000);
    return `${minutes}m ${seconds}s`;
};

const formatDateTime = (dateStr: string | null): string => {
    if (!dateStr) return '-';
    return new Date(dateStr).toLocaleString('ru-RU', {
        day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit'
    });
};

const StatsView: FC<{ agent: AgentDefinition }> = ({ agent }) => {
    const { data: stats, isLoading: statsLoading } = useQuery({
        queryKey: ['agent-stats', agent.name],
        queryFn: () => api.getAgentExecutionStats(agent.name),
    });

    const { data: history, isLoading: historyLoading } = useQuery({
        queryKey: ['agent-history', agent.name],
        queryFn: () => api.getAgentExecutionHistory(agent.name, 10),
    });

    if (statsLoading || historyLoading) {
        return <div className={styles.loadingCenter}><Loader2 className="animate-spin" /></div>;
    }

    return (
        <div className={styles.statsContainer}>
            {stats && (
                <div className={styles.statsCard}>
                    <div className={styles.statItem}>
                        <BarChart3 size={20} className={styles.statIcon} />
                        <div>
                            <div className={styles.statValue}>{stats.totalRuns}</div>
                            <div className={styles.statLabel}>Всего запусков</div>
                        </div>
                    </div>
                    <div className={styles.statItem}>
                        <CheckCircle size={20} className={styles.statIconSuccess} />
                        <div>
                            <div className={styles.statValueSuccess}>{stats.successCount}</div>
                            <div className={styles.statLabel}>Успешных</div>
                        </div>
                    </div>
                    <div className={styles.statItem}>
                        <XCircle size={20} className={styles.statIconDanger} />
                        <div>
                            <div className={styles.statValueDanger}>{stats.failureCount}</div>
                            <div className={styles.statLabel}>Ошибок</div>
                        </div>
                    </div>
                    <div className={styles.statItem}>
                        <Clock size={20} className={styles.statIcon} />
                        <div>
                            <div className={styles.statValue}>{stats.successRate.toFixed(1)}%</div>
                            <div className={styles.statLabel}>Успешность</div>
                        </div>
                    </div>
                </div>
            )}

            <div className={styles.historySection}>
                <h4 className={styles.sectionTitle}>Последние запуски</h4>
                {history && history.length > 0 ? (
                    <div className={styles.historyList}>
                        {history.map((exec: AgentExecutionHistoryDto) => (
                            <div key={exec.id} className={styles.historyItem}>
                                <div className={styles.historyStatus}>
                                    {exec.status === 'SUCCESS' ? (
                                        <CheckCircle size={14} className={styles.statusSuccess} />
                                    ) : exec.status === 'FAILURE' ? (
                                        <XCircle size={14} className={styles.statusDanger} />
                                    ) : (
                                        <Clock size={14} className={styles.statusRunning} />
                                    )}
                                </div>
                                <div className={styles.historyInfo}>
                                    <span className={styles.historyDuration}>{formatDuration(exec.durationMs)}</span>
                                    <span className={styles.historyTime}>{formatDateTime(exec.startedAt)}</span>
                                </div>
                                {exec.summary && (
                                    <span className={styles.historySummary} title={exec.summary}>
                                        {exec.summary.substring(0, 50)}...
                                    </span>
                                )}
                            </div>
                        ))}
                    </div>
                ) : (
                    <p className={styles.noHistory}>Нет истории запусков</p>
                )}
            </div>
        </div>
    );
};

const ToolsView: FC<{ agent: AgentDefinition }> = ({ agent }) => {
    // Показываем связанные инструменты/агенты
    return (
        <div className={styles.toolsContainer}>
            <div className={styles.sectionHeader}>
                <Wrench size={18} />
                <h4>Инструменты агента</h4>
            </div>
            <p className={styles.sectionDesc}>
                Инструменты, которые может использовать агент <strong>{agent.name}</strong> для выполнения задач.
            </p>
            <div className={styles.emptyState}>
                <p>Инструменты не настроены</p>
                <span className={styles.hint}>Инструменты можно добавить в конфигурации пайплайна</span>
            </div>
        </div>
    );
};

const KnowledgeView: FC<{ agent: AgentDefinition }> = ({ agent }) => {
    // Показываем связи с базой знаний
    return (
        <div className={styles.knowledgeContainer}>
            <div className={styles.sectionHeader}>
                <Book size={18} />
                <h4>База знаний</h4>
            </div>
            <p className={styles.sectionDesc}>
                Документы и знания, которые агент <strong>{agent.name}</strong> использует для контекста.
            </p>
            <div className={styles.emptyState}>
                <p>База знаний не подключена</p>
                <span className={styles.hint}>Подключите источники знаний для обогащения контекста агента</span>
            </div>
        </div>
    );
};

const RunView: FC<{ agent: AgentDefinition }> = ({ agent }) => {
    const [input, setInput] = useState('{}');
    const [history, setHistory] = useState<Array<{role: 'user' | 'ai', content: string | AgentResult}>>([]);

    const testMutation = useMutation<AgentResult, Error, AgentRuntimeJsonObject>({
        mutationFn: (args) => api.testAgent(agent.name, args),
        onSuccess: (data) => setHistory(prev => [...prev, { role: 'ai', content: data }]),
        onError: (e: Error) => toast.error(e.message)
    });

    const handleRun = () => {
        try {
            const args = parseAgentRunArguments(input);
            setHistory(prev => [...prev, { role: 'user', content: input }]);
            testMutation.mutate(args);
        } catch (error) { toast.error(agentRunArgumentsErrorMessage(error)); }
    };

    return (
        <div className={styles.runContainer}>
            <div className={`${styles.chatArea} customScrollbar`}>
                {history.map((msg, i) => (
                    <div key={i} className={`${styles.chatMessage} ${msg.role === 'user' ? styles.user : styles.assistant}`}>
                        <div className={styles.chatBubble}>
                            {typeof msg.content === 'string' ? msg.content : <pre className={styles.jsonResult}>{JSON.stringify(msg.content, null, 2)}</pre>}
                        </div>
                    </div>
                ))}
            </div>
            <div className={styles.inputArea}>
                <div className={styles.inputWrapper}>
                    <Textarea aria-label="Аргументы запуска агента" className={styles.runInput} value={input} onChange={e => setInput(e.target.value)} placeholder="Аргументы..." />
                    <Button
                      appearance="primary"
                      className={styles.runButton}
                      onClick={handleRun}
                      disabled={testMutation.isPending}
                      aria-label="Запустить агента"
                      icon={<Send size={16} />}
                    />
                </div>
            </div>
        </div>
    );
};

export const AgentDetails: FC<{ agent: AgentDefinition; onBack: () => void }> = ({ agent, onBack }) => {
    const [activeTab, setActiveTab] = useState('prompt');
    const [viewMode, setViewMode] = useState<'run' | 'build'>('build');
    const [promptState, setPromptState] = useState({ isDirty: false, isSaving: false, onSave: () => {}, onReset: () => {} });
    const { setToolbar, setTitle } = usePageTitleStore();

    useEffect(() => {
        setTitle(null);
        setToolbar(
            <AgentDetailsToolbar
                agent={agent}
                onBack={onBack}
                viewMode={viewMode}
                setViewMode={setViewMode}
                activeTab={activeTab}
                {...promptState}
            />
        );
        return () => setToolbar(null);
    }, [agent, onBack, viewMode, activeTab, promptState]);

    return (
        <div className={styles.container}>
            {viewMode === 'build' && (
                <div className={styles.sidebar}>
                    <TabList
                        className={styles.menuList}
                        vertical
                        selectedValue={activeTab}
                        onTabSelect={(_, data) => setActiveTab(data.value as string)}
                        aria-label="Раздел настройки агента"
                    >
                        {[
                            { id: 'prompt', label: 'Промпт', icon: Sparkles, desc: 'Логика' },
                            { id: 'stats', label: 'Статистика', icon: BarChart3, desc: 'Метрики' },
                            { id: 'tools', label: 'Инструменты', icon: Wrench, desc: 'Функции' },
                            { id: 'knowledge', label: 'Знания', icon: Book, desc: 'Контекст' }
                        ].map(item => (
                            <Tab key={item.id} value={item.id} className={`${styles.menuItem} ${activeTab === item.id ? styles.active : ''}`} icon={<item.icon className={styles.menuIcon} />}>
                                <div style={{display:'flex', flexDirection:'column'}}>
                                    <span>{item.label}</span>
                                    <span style={{fontSize:'0.7rem', opacity:0.7}}>{item.desc}</span>
                                </div>
                            </Tab>
                        ))}
                    </TabList>
                </div>
            )}
            <div className={styles.content}>
                <div className={`${styles.scrollArea} customScrollbar`} style={{padding: viewMode === 'run' ? 0 : '1.5rem'}}>
                    {viewMode === 'run' ? (
                        <RunView agent={agent} />
                    ) : activeTab === 'prompt' ? (
                        <PromptView agent={agent} onStateChange={setPromptState} />
                    ) : activeTab === 'tools' ? (
                        <ToolsView agent={agent} />
                    ) : activeTab === 'knowledge' ? (
                        <KnowledgeView agent={agent} />
                    ) : activeTab === 'stats' ? (
                        <StatsView agent={agent} />
                    ) : (
                        <div className={styles.emptyState}>Раздел не найден</div>
                    )}
                </div>
            </div>
        </div>
    );
};
