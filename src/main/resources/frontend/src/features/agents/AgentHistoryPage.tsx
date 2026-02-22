import React, { FC, useEffect, useState } from 'react';
import { X, CheckCircle, XCircle, Clock, Bot, Play, Search, ExternalLink, FileText } from 'lucide-react';
import { AgentExecutionHistoryDto } from '../../types';
import { useAgentHistoryStore } from './useAgentHistoryStore';
import { useThemeStore } from '../../state/useThemeStore';
import { usePageTitleStore } from '../../state/usePageTitleStore';
import { useDebounce } from '../../hooks/useDebounce';
import { SearchInput } from '../../components/SearchInput';
import { useRouter } from '../../hooks/useRouter';
import sharedStyles from '../knowledge/styles/shared.module.css';
import styles from './AgentHistoryPage.module.css';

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
    const date = new Date(dateStr);
    return date.toLocaleString('ru-RU', {
        day: '2-digit',
        month: '2-digit',
        year: 'numeric',
        hour: '2-digit',
        minute: '2-digit'
    });
};

const StatusBadge: FC<{ status: string }> = ({ status }) => {
    const statusClasses: Record<string, string> = {
        SUCCESS: styles.statusSuccess,
        FAILURE: styles.statusFailure,
        RUNNING: styles.statusRunning
    };

    const icons: Record<string, React.ReactNode> = {
        SUCCESS: <CheckCircle size={12} />,
        FAILURE: <XCircle size={12} />,
        RUNNING: <Clock size={12} />
    };

    return (
        <span className={`${styles.status} ${statusClasses[status] || ''}`}>
            {icons[status]}
            {status}
        </span>
    );
};

const ExecutionDetailModal: FC<{
    execution: AgentExecutionHistoryDto;
    onClose: () => void;
}> = ({ execution, onClose }) => {
    return (
        <div className={styles.detailOverlay} onClick={onClose}>
            <div className={styles.detailModal} onClick={e => e.stopPropagation()}>
                <div className={styles.detailHeader}>
                    <h3 className={styles.detailTitle}>
                        <Bot size={18} style={{ marginRight: '0.5rem' }} />
                        {execution.agentName}
                    </h3>
                    <button className={styles.closeButton} onClick={onClose}>
                        <X size={20} />
                    </button>
                </div>
                <div className={styles.detailBody}>
                    <div className={styles.detailSection}>
                        <div className={styles.sectionTitle}>Основная информация</div>
                        <div className={styles.infoGrid}>
                            <div className={styles.infoItem}>
                                <span className={styles.infoLabel}>Статус</span>
                                <StatusBadge status={execution.status} />
                            </div>
                            <div className={styles.infoItem}>
                                <span className={styles.infoLabel}>Длительность</span>
                                <span className={styles.infoValue}>{formatDuration(execution.durationMs)}</span>
                            </div>
                            <div className={styles.infoItem}>
                                <span className={styles.infoLabel}>Начало</span>
                                <span className={styles.infoValue}>{formatDateTime(execution.startedAt)}</span>
                            </div>
                            <div className={styles.infoItem}>
                                <span className={styles.infoLabel}>Завершение</span>
                                <span className={styles.infoValue}>{formatDateTime(execution.completedAt)}</span>
                            </div>
                            {execution.pipelineName && (
                                <div className={styles.infoItem}>
                                    <span className={styles.infoLabel}>Пайплайн</span>
                                    <span className={styles.infoValue}>{execution.pipelineName}</span>
                                </div>
                            )}
                        </div>
                    </div>

                    {execution.summary && (
                        <div className={styles.detailSection}>
                            <div className={styles.sectionTitle}>Результат</div>
                            <div className={styles.summary}>{execution.summary}</div>
                        </div>
                    )}

                    {execution.errorMessage && (
                        <div className={styles.detailSection}>
                            <div className={styles.sectionTitle}>Ошибка</div>
                            <div className={styles.errorMessage}>{execution.errorMessage}</div>
                        </div>
                    )}

                    {execution.inputPayload && Object.keys(execution.inputPayload).length > 0 && (
                        <div className={styles.detailSection}>
                            <div className={styles.sectionTitle}>Входные данные</div>
                            <pre className={styles.jsonBlock}>
                                {JSON.stringify(execution.inputPayload, null, 2)}
                            </pre>
                        </div>
                    )}

                    {execution.outputResult && Object.keys(execution.outputResult).length > 0 && (
                        <div className={styles.detailSection}>
                            <div className={styles.sectionTitle}>Выходные данные</div>
                            <pre className={styles.jsonBlock}>
                                {JSON.stringify(execution.outputResult, null, 2)}
                            </pre>
                        </div>
                    )}
                </div>
            </div>
        </div>
    );
};

export const AgentHistoryPage: FC = () => {
    const {
        executions,
        isLoading,
        error,
        page,
        hasMore,
        searchTerm,
        testCaseId,
        fetchExecutions,
        fetchExecutionsByTestCase,
        searchExecutions,
        reset
    } = useAgentHistoryStore();

    const [selectedExecution, setSelectedExecution] = useState<AgentExecutionHistoryDto | null>(null);
    const [localSearch, setLocalSearch] = useState('');
    const debouncedSearch = useDebounce(localSearch, 300);

    const { navigate } = useRouter();
    
    // Получаем test_case_id из URL параметров
    const [testCaseIdParam, setTestCaseIdParam] = useState<string | null>(() => {
        const params = new URLSearchParams(window.location.search);
        return params.get('test_case_id');
    });

    const contentLayout = useThemeStore(state => state.contentLayout);
    const setTitle = usePageTitleStore(state => state.setTitle);

    useEffect(() => {
        // Если есть test_case_id в URL, загружаем выполнения для этого тест-кейса
        if (testCaseIdParam) {
            fetchExecutionsByTestCase(testCaseIdParam, 0);
        } else {
            fetchExecutions(0);
        }
        return () => {
            reset();
            setTitle(null);
        };
    }, [fetchExecutions, fetchExecutionsByTestCase, reset, setTitle, testCaseIdParam]);

    useEffect(() => {
        if (testCaseIdParam) {
            setTitle(`История агентов: Тест-кейс ${testCaseIdParam.substring(0, 8)}...`);
        } else {
            setTitle(null);
        }
    }, [setTitle, testCaseIdParam]);

    useEffect(() => {
        if (debouncedSearch !== searchTerm) {
            if (debouncedSearch.trim()) {
                searchExecutions(debouncedSearch);
            } else {
                // При сбросе поиска возвращаемся к соответствующему режиму
                if (testCaseIdParam) {
                    fetchExecutionsByTestCase(testCaseIdParam, 0);
                } else {
                    fetchExecutions(0);
                }
            }
        }
    }, [debouncedSearch, searchTerm, searchExecutions, fetchExecutions, fetchExecutionsByTestCase, testCaseIdParam]);

    const handleLoadMore = () => {
        if (!isLoading && hasMore) {
            if (testCaseIdParam) {
                fetchExecutionsByTestCase(testCaseIdParam, page + 1);
            } else {
                fetchExecutions(page + 1);
            }
        }
    };

    // Переход к странице тест-кейса
    const goToTestCase = (tcId: string) => {
        navigate(`/testcases/${tcId}`);
    };

    // Сброс фильтра по тест-кейсу
    const clearTestCaseFilter = () => {
        navigate('/agent-history');
    };

    const renderContent = () => {
        if (isLoading && executions.length === 0) {
            return (
                <div className={styles.centered}>
                    <div className={styles.spinner} />
                </div>
            );
        }

        if (error) {
            return (
                <div className={styles.centered}>
                    <div className={styles.errorAlert}>
                        Не удалось загрузить историю: {error.message}
                    </div>
                </div>
            );
        }

        if (executions.length === 0) {
            return (
                <div className={styles.centered}>
                    <p>Нет записей о запусках агентов</p>
                </div>
            );
        }

        return (
            <div className={styles.listContainer}>
                <div className={styles.listHeader}>
                    <span>Агент</span>
                    <span>Пайплайн</span>
                    <span>Статус</span>
                    <span>Длительность</span>
                    <span>Начало</span>
                    <span>Завершение</span>
                </div>
                <div className={styles.listBody}>
                    {executions.map(execution => (
                        <div
                            key={execution.id}
                            className={styles.executionRow}
                            onClick={() => setSelectedExecution(execution)}
                        >
                            <div className={styles.agentName}>
                                <Bot size={16} />
                                {execution.agentName}
                            </div>
                            <div className={styles.pipelineName}>
                                {execution.pipelineName || '-'}
                            </div>
                            <StatusBadge status={execution.status} />
                            <div className={styles.duration}>
                                {formatDuration(execution.durationMs)}
                            </div>
                            <div className={styles.startedAt}>
                                {formatDateTime(execution.startedAt)}
                            </div>
                            <div className={styles.completedAt}>
                                {formatDateTime(execution.completedAt)}
                            </div>
                        </div>
                    ))}
                </div>
                {hasMore && (
                    <div className={styles.loadMore}>
                        <button
                            className={styles.loadMoreButton}
                            onClick={handleLoadMore}
                            disabled={isLoading}
                        >
                            {isLoading ? 'Загрузка...' : 'Загрузить ещё'}
                        </button>
                    </div>
                )}
            </div>
        );
    };

    const containerClass = `${sharedStyles.pageContainer} ${contentLayout === 'centered' ? sharedStyles.centeredLayout : ''}`;

    return (
        <div className={containerClass}>
            <div className={sharedStyles.layout}>
                <div className={sharedStyles.content}>
                    <div className={sharedStyles.contentInner}>
                        {/* Page Header */}
                        <div className={sharedStyles.pageHeader}>
                            <h1 className={sharedStyles.pageTitle}>
                                {testCaseIdParam ? 'История агентов для тест-кейса' : 'История запусков агентов'}
                            </h1>
                            <div className={sharedStyles.pageHeaderActions}>
                                {testCaseIdParam && (
                                    <button
                                        className={styles.clearFilterButton}
                                        onClick={clearTestCaseFilter}
                                        title="Сбросить фильтр"
                                    >
                                        <X size={14} />
                                        Сбросить фильтр
                                    </button>
                                )}
                                <div className={sharedStyles.searchInputSmall} style={{ width: '240px' }}>
                                    <SearchInput
                                        value={localSearch}
                                        onChange={setLocalSearch}
                                        placeholder="Поиск по имени агента..."
                                    />
                                </div>
                            </div>
                        </div>

                        {/* TestCase Filter Info */}
                        {testCaseIdParam && (
                            <div className={styles.filterInfo}>
                                <FileText size={16} />
                                <span>Фильтр по тест-кейсу: </span>
                                <code>{testCaseIdParam}</code>
                                <button
                                    className={styles.goToTestCaseButton}
                                    onClick={() => goToTestCase(testCaseIdParam)}
                                    title="Перейти к тест-кейсу"
                                >
                                    <ExternalLink size={14} />
                                    Перейти
                                </button>
                            </div>
                        )}

                        {renderContent()}
                    </div>
                </div>
            </div>

            {selectedExecution && (
                <ExecutionDetailModal
                    execution={selectedExecution}
                    onClose={() => setSelectedExecution(null)}
                />
            )}
        </div>
    );
};
