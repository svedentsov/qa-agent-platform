import React, { useState, useEffect } from 'react';
import { AgentExecution, AgentStatus } from '../types';
import { getAgentHistory } from '../api/testCaseApi';
import { Heading } from '../../../components/elements';
import styles from './ExecutionHistoryPanel.module.css';

interface ExecutionHistoryPanelProps {
  testCaseId: string;
  onRerun?: (execution: AgentExecution) => void;
}

export const ExecutionHistoryPanel: React.FC<ExecutionHistoryPanelProps> = ({
  testCaseId,
  onRerun
}) => {
  const [history, setHistory] = useState<AgentExecution[]>([]);
  const [isLoading, setIsLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [expandedId, setExpandedId] = useState<string | null>(null);

  const fetchHistory = async () => {
    try {
      setIsLoading(true);
      setError(null);
      const data = await getAgentHistory(testCaseId);
      setHistory(data);
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Не удалось загрузить историю');
    } finally {
      setIsLoading(false);
    }
  };

  useEffect(() => {
    if (testCaseId) {
      fetchHistory();
    }
  }, [testCaseId]);

  const getStatusLabel = (status: AgentStatus): string => {
    switch (status) {
      case 'PENDING': return 'Ожидает';
      case 'RUNNING': return 'Выполняется';
      case 'COMPLETED': return 'Завершён';
      case 'FAILED': return 'Ошибка';
      default: return status;
    }
  };

  const getStatusClass = (status: AgentStatus): string => {
    switch (status) {
      case 'PENDING': return styles.pending;
      case 'RUNNING': return styles.running;
      case 'COMPLETED': return styles.completed;
      case 'FAILED': return styles.failed;
      default: return '';
    }
  };

  const formatDuration = (ms: number): string => {
    if (ms < 1000) return `${ms}ms`;
    if (ms < 60000) return `${(ms / 1000).toFixed(1)}s`;
    return `${(ms / 60000).toFixed(1)}m`;
  };

  const formatDate = (dateStr: string): string => {
    const date = new Date(dateStr);
    return date.toLocaleString('ru-RU', {
      day: '2-digit',
      month: '2-digit',
      hour: '2-digit',
      minute: '2-digit'
    });
  };

  const getAgentIcon = (agentName: string): string => {
    if (agentName.includes('review')) return '🔍';
    if (agentName.includes('similar')) return '🔗';
    if (agentName.includes('priority')) return '📊';
    if (agentName.includes('tag')) return '🏷️';
    if (agentName.includes('depend')) return '⚙️';
    if (agentName.includes('generat')) return '✨';
    return '🤖';
  };

  const toggleExpand = (id: string) => {
    setExpandedId(expandedId === id ? null : id);
  };

  if (isLoading) {
    return (
      <div className={styles.panel}>
        <div className={styles.loading}>Загрузка истории...</div>
      </div>
    );
  }

  if (error) {
    return (
      <div className={styles.panel}>
        <div className={styles.error}>{error}</div>
        <button className={styles.retryButton} onClick={fetchHistory}>
          Повторить
        </button>
      </div>
    );
  }

  if (history.length === 0) {
    return (
      <div className={styles.panel}>
        <div className={styles.empty}>
          <span className={styles.emptyIcon}>📋</span>
          <span className={styles.emptyText}>История запусков пуста</span>
        </div>
      </div>
    );
  }

  return (
    <div className={styles.panel}>
      <div className={styles.header}>
        <Heading level={3}>История запусков</Heading>
        <span className={styles.count}>{history.length}</span>
      </div>

      <div className={styles.list}>
        {history.map(execution => (
          <div key={execution.executionId} className={styles.item}>
            <div 
              className={styles.itemHeader}
              onClick={() => toggleExpand(execution.executionId)}
            >
              <span className={styles.agentIcon}>
                {getAgentIcon(execution.agentName)}
              </span>
              <div className={styles.itemInfo}>
                <span className={styles.agentName}>{execution.agentName}</span>
                <span className={styles.execTime}>
                  {formatDate(execution.completedAt || new Date().toISOString())}
                </span>
              </div>
              <div className={styles.itemMeta}>
                <span className={`${styles.status} ${getStatusClass(execution.status)}`}>
                  {getStatusLabel(execution.status)}
                </span>
                <span className={styles.duration}>
                  {formatDuration(execution.durationMs)}
                </span>
              </div>
              <span className={styles.expandIcon}>
                {expandedId === execution.executionId ? '▼' : '▶'}
              </span>
            </div>

            {expandedId === execution.executionId && (
              <div className={styles.itemDetails}>
                {execution.summary && (
                  <div className={styles.summary}>
                    <strong>Результат:</strong> {execution.summary}
                  </div>
                )}
                {execution.result && (
                  <div className={styles.result}>
                    <strong>Данные:</strong>
                    <pre>{JSON.stringify(execution.result, null, 2)}</pre>
                  </div>
                )}
                {onRerun && execution.status === 'COMPLETED' && (
                  <button 
                    className={styles.rerunButton}
                    onClick={() => onRerun(execution)}
                  >
                    🔄 Повторить запуск
                  </button>
                )}
              </div>
            )}
          </div>
        ))}
      </div>
    </div>
  );
};

export default ExecutionHistoryPanel;
