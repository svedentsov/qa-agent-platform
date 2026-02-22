import React, { useState, useEffect, useCallback } from 'react';
import { TestCase, AgentAction } from '../types';
import {
  agentExecutionApi,
  AgentInfo,
  WorkflowResult,
  WorkflowType,
  ExecutionMode,
  WorkflowTypeLabels,
  ExecutionModeLabels,
} from '../api/agentExecutionApi';
import {
  useAgentCollaborationEvents,
  CollaborationEventType,
} from '../hooks/useAgentCollaborationEvents';
import styles from './AgentActionsPanel.module.css';

interface AgentActionsPanelProps {
  testCase: TestCase;
  projectTestCases?: TestCase[];
  onActionComplete?: (action: string, result: unknown) => void;
}

// Маппинг имён агентов для UI
const AGENT_ACTIONS: AgentAction[] = [
  {
    id: 'review',
    name: 'test-case-reviewer',
    displayName: 'AI-ревью',
    description: 'Анализ качества тест-кейса',
    category: 'REVIEW',
    icon: '🔍',
    availableForStatus: ['DRAFT', 'DETAILING', 'EDITING', 'PENDING_APPROVAL', 'APPROVED', 'ACTIVE']
  },
  {
    id: 'similar',
    name: 'test-case-similarity',
    displayName: 'Похожие',
    description: 'Поиск дубликатов',
    category: 'ANALYSIS',
    icon: '🔗',
    availableForStatus: ['DRAFT', 'DETAILING', 'EDITING', 'PENDING_APPROVAL', 'APPROVED', 'ACTIVE']
  },
  {
    id: 'priority',
    name: 'test-case-prioritizer',
    displayName: 'Приоритет',
    description: 'Рекомендация приоритета',
    category: 'ANALYSIS',
    icon: '📊',
    availableForStatus: ['DRAFT', 'DETAILING', 'EDITING', 'PENDING_APPROVAL']
  }
];

// Workflow опции
const WORKFLOW_OPTIONS = [
  {
    type: WorkflowType.FULL_REVIEW,
    label: 'Полный анализ',
    icon: '🎯',
    description: 'Ревью + похожие + приоритет'
  },
  {
    type: WorkflowType.QUICK_CHECK,
    label: 'Быстрая проверка',
    icon: '⚡',
    description: 'Проверка качества'
  },
  {
    type: WorkflowType.DUPLICATE_SCAN,
    label: 'Поиск дубликатов',
    icon: '🔎',
    description: 'Сканирование проекта'
  },
  {
    type: WorkflowType.PRIORITY_ANALYSIS,
    label: 'Анализ приоритета',
    icon: '📈',
    description: 'Рекомендация по приоритету'
  }
];

export const AgentActionsPanel: React.FC<AgentActionsPanelProps> = ({
  testCase,
  projectTestCases = [],
  onActionComplete
}) => {
  const [isOpen, setIsOpen] = useState(false);
  const [activeView, setActiveView] = useState<'main' | 'results'>('main');
  const [loadingAction, setLoadingAction] = useState<string | null>(null);
  const [results, setResults] = useState<Record<string, unknown>>({});
  const [error, setError] = useState<string | null>(null);
  const [availableAgents, setAvailableAgents] = useState<AgentInfo[]>([]);
  const [selectedMode, setSelectedMode] = useState<ExecutionMode>(ExecutionMode.SEMI_AUTO);
  const [workflowResult, setWorkflowResult] = useState<WorkflowResult | null>(null);
  const [hasNewResult, setHasNewResult] = useState(false);

  // WebSocket подписка на события
  const { connectionState } = useAgentCollaborationEvents(
    { testCaseId: testCase.id },
    {
      onEvent: (event) => {
        if (event.eventType === CollaborationEventType.AGENT_COMPLETED) {
          setResults(prev => ({
            ...prev,
            [event.agentName || 'unknown']: event.data?.result
          }));
          setLoadingAction(null);
          setHasNewResult(true);
        }
        if (event.eventType === CollaborationEventType.AGENT_FAILED) {
          setError(event.data?.error as string || 'Agent failed');
          setLoadingAction(null);
        }
      },
    }
  );

  // Загрузка доступных агентов
  useEffect(() => {
    agentExecutionApi.getAgentsForStatus(testCase.status)
      .then(setAvailableAgents)
      .catch(console.error);
  }, [testCase.status]);

  // Сброс флага нового результата при открытии
  useEffect(() => {
    if (isOpen) {
      setHasNewResult(false);
    }
  }, [isOpen]);

  const isActionAvailable = (action: AgentAction): boolean => {
    return action.availableForStatus.includes(testCase.status);
  };

  const handleRunAction = useCallback(async (action: AgentAction) => {
    setLoadingAction(action.id);
    setError(null);

    try {
      const result = await agentExecutionApi.executeAgent(action.name, {
        testCaseId: testCase.id,
        projectId: testCase.projectId,
      });

      setResults(prev => ({
        ...prev,
        [action.id]: result.output
      }));

      onActionComplete?.(action.id, result.output);
      setActiveView('results');
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Failed to run agent');
    } finally {
      setLoadingAction(null);
    }
  }, [testCase.id, testCase.projectId, onActionComplete]);

  const handleRunWorkflow = useCallback(async (workflowType: WorkflowType) => {
    setLoadingAction(`workflow-${workflowType}`);
    setError(null);
    setWorkflowResult(null);

    try {
      const result = await agentExecutionApi.executeWorkflow({
        workflowType,
        testCaseId: testCase.id,
        projectId: testCase.projectId,
        mode: selectedMode,
      });

      setWorkflowResult(result);
      
      if (result.results) {
        setResults(prev => ({
          ...prev,
          ...result.results
        }));
      }

      onActionComplete?.(workflowType, result);
      setActiveView('results');
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Failed to run workflow');
    } finally {
      setLoadingAction(null);
    }
  }, [testCase.id, testCase.projectId, selectedMode, onActionComplete]);

  const totalResults = Object.keys(results).length + (workflowResult ? 1 : 0);

  return (
    <div className={styles.widget}>
      {/* Floating Button */}
      <button
        className={`${styles.fabButton} ${isOpen ? styles.open : ''} ${hasNewResult ? styles.hasNotification : ''}`}
        onClick={() => setIsOpen(!isOpen)}
        title="AI-агенты"
      >
        <span className={styles.fabIconsWrapper}>
          <span className={`${styles.fabIcon} ${styles.iconRobot}`}>🤖</span>
          <span className={`${styles.fabIcon} ${styles.iconClose}`}>✕</span>
        </span>
        {!isOpen && totalResults > 0 && (
          <span className={styles.badge}>{totalResults}</span>
        )}
        {hasNewResult && !isOpen && (
          <span className={styles.notificationDot} />
        )}
      </button>

      {/* Panel */}
      {isOpen && (
        <div className={styles.panel}>
          {/* Header */}
          <div className={styles.panelHeader}>
            <div className={styles.panelTitle}>
              <span className={styles.panelIcon}>🤖</span>
              <span>AI-агенты</span>
            </div>
            <div className={styles.connectionStatus}>
              {connectionState.isConnected ? (
                <span className={styles.connected}>● Подключено</span>
              ) : (
                <span className={styles.disconnected}>● Отключено</span>
              )}
            </div>
          </div>

          {/* View Tabs */}
          <div className={styles.viewTabs}>
            <button
              className={`${styles.viewTab} ${activeView === 'main' ? styles.active : ''}`}
              onClick={() => setActiveView('main')}
            >
              Действия
            </button>
            <button
              className={`${styles.viewTab} ${activeView === 'results' ? styles.active : ''}`}
              onClick={() => setActiveView('results')}
            >
              Результаты {totalResults > 0 && `(${totalResults})`}
            </button>
          </div>

          {/* Content */}
          <div className={styles.panelContent}>
            {error && (
              <div className={styles.error}>
                ⚠️ {error}
                <button onClick={() => setError(null)} className={styles.errorClose}>✕</button>
              </div>
            )}

            {activeView === 'main' && (
              <>
                {/* Mode Selector */}
                <div className={styles.modeSelector}>
                  <label>Режим:</label>
                  <select 
                    value={selectedMode} 
                    onChange={(e) => setSelectedMode(e.target.value as ExecutionMode)}
                    className={styles.modeSelect}
                  >
                    {Object.entries(ExecutionModeLabels).map(([value, label]) => (
                      <option key={value} value={value}>{label}</option>
                    ))}
                  </select>
                </div>

                {/* Workflow Buttons */}
                <div className={styles.section}>
                  <div className={styles.sectionTitle}>Пайплайны</div>
                  <div className={styles.workflowGrid}>
                    {WORKFLOW_OPTIONS.map((option) => (
                      <button
                        key={option.type}
                        className={`${styles.workflowButton} ${loadingAction === `workflow-${option.type}` ? styles.loading : ''}`}
                        onClick={() => handleRunWorkflow(option.type)}
                        disabled={loadingAction !== null}
                        title={option.description}
                      >
                        <span className={styles.workflowIcon}>{option.icon}</span>
                        <span className={styles.workflowLabel}>{option.label}</span>
                      </button>
                    ))}
                  </div>
                </div>

                {/* Agent Actions */}
                <div className={styles.section}>
                  <div className={styles.sectionTitle}>Отдельные действия</div>
                  <div className={styles.actionsList}>
                    {AGENT_ACTIONS.map(action => {
                      const available = isActionAvailable(action);
                      const isLoading = loadingAction === action.id;
                      const hasResult = results[action.id] !== undefined;

                      return (
                        <button
                          key={action.id}
                          className={`${styles.actionButton} ${!available ? styles.disabled : ''} ${hasResult ? styles.hasResult : ''}`}
                          onClick={() => handleRunAction(action)}
                          disabled={!available || isLoading}
                        >
                          <span className={styles.actionIcon}>{action.icon}</span>
                          <div className={styles.actionContent}>
                            <span className={styles.actionName}>{action.displayName}</span>
                            <span className={styles.actionDesc}>{action.description}</span>
                          </div>
                          {isLoading ? (
                            <span className={styles.spinner}>⏳</span>
                          ) : hasResult ? (
                            <span className={styles.checkmark}>✓</span>
                          ) : null}
                        </button>
                      );
                    })}
                  </div>
                </div>
              </>
            )}

            {activeView === 'results' && (
              <div className={styles.resultsView}>
                {totalResults === 0 ? (
                  <div className={styles.emptyResults}>
                    <span className={styles.emptyIcon}>📋</span>
                    <p>Результаты появятся здесь после запуска агентов</p>
                  </div>
                ) : (
                  <>
                    {workflowResult && (
                      <div className={styles.workflowResult}>
                        <div className={styles.resultHeader}>
                          <span className={styles.resultIcon}>🎯</span>
                          <span className={styles.resultTitle}>
                            {WorkflowTypeLabels[workflowResult.workflowType as keyof typeof WorkflowTypeLabels]}
                          </span>
                          <span className={workflowResult.success ? styles.successBadge : styles.failureBadge}>
                            {workflowResult.success ? '✓' : '✗'}
                          </span>
                        </div>
                        <div className={styles.stepsList}>
                          {workflowResult.steps.map((step, index) => (
                            <div key={index} className={styles.stepItem}>
                              <span className={step.status === 'SUCCESS' ? styles.stepSuccess : styles.stepFailure}>
                                {step.status === 'SUCCESS' ? '✓' : '✗'}
                              </span>
                              <span className={styles.stepName}>{step.agentName}</span>
                            </div>
                          ))}
                        </div>
                        {workflowResult.recommendations.length > 0 && (
                          <div className={styles.recommendations}>
                            <strong>💡 Рекомендации:</strong>
                            <ul>
                              {workflowResult.recommendations.slice(0, 3).map((rec, i) => (
                                <li key={i}>{rec}</li>
                              ))}
                            </ul>
                          </div>
                        )}
                      </div>
                    )}

                    {Object.entries(results).map(([actionId, result]) => {
                      const action = AGENT_ACTIONS.find(a => a.id === actionId);
                      return (
                        <div key={actionId} className={styles.resultCard}>
                          <div className={styles.resultHeader}>
                            <span className={styles.resultIcon}>{action?.icon || '📋'}</span>
                            <span className={styles.resultTitle}>{action?.displayName || actionId}</span>
                          </div>
                          <div className={styles.resultContent}>
                            {renderResult(result)}
                          </div>
                        </div>
                      );
                    })}

                    <button 
                      className={styles.clearResultsButton}
                      onClick={() => {
                        setResults({});
                        setWorkflowResult(null);
                      }}
                    >
                      Очистить результаты
                    </button>
                  </>
                )}
              </div>
            )}
          </div>
        </div>
      )}
    </div>
  );
};

// Хелпер для рендеринга результатов
function renderResult(result: unknown): React.ReactNode {
  if (!result) return 'Нет данных';
  
  if (typeof result === 'object' && result !== null) {
    const data = result as Record<string, unknown>;
    
    // Результат ревью
    if ('overallScore' in data) {
      return (
        <div className={styles.reviewResult}>
          <div className={styles.scoreDisplay}>
            <span className={styles.scoreLabel}>Оценка:</span>
            <span className={styles.scoreValue}>{data.overallScore}/10</span>
          </div>
          {Array.isArray(data.issues) && data.issues.length > 0 && (
            <div className={styles.issuesList}>
              {data.issues.slice(0, 3).map((issue: string, i: number) => (
                <div key={i} className={styles.issueItem}>• {issue}</div>
              ))}
            </div>
          )}
        </div>
      );
    }
    
    // Результат поиска похожих
    if ('similarTestCases' in data) {
      const similar = data.similarTestCases as Array<{testCaseTitle: string; overallSimilarity: number; similarityLevel: string}>;
      return (
        <div className={styles.similarityResult}>
          <p>Найдено: {similar?.length || 0}</p>
          {similar && similar.length > 0 && (
            <div className={styles.similarList}>
              {similar.slice(0, 3).map((tc, i) => (
                <div key={i} className={styles.similarItem}>
                  <span className={styles.similarTitle}>{tc.testCaseTitle}</span>
                  <span className={`${styles.similarityBadge} ${styles[`level-${tc.similarityLevel?.toLowerCase()}`]}`}>
                    {Math.round(tc.overallSimilarity * 100)}%
                  </span>
                </div>
              ))}
            </div>
          )}
        </div>
      );
    }
    
    // Результат анализа приоритета
    if ('recommendedPriority' in data) {
      return (
        <div className={styles.priorityResult}>
          <div className={styles.priorityComparison}>
            <span>Текущий: <strong>{data.currentPriority}</strong></span>
            <span className={styles.arrow}>→</span>
            <span>Рекомендуемый: <strong className={styles.recommendedPriority}>{data.recommendedPriority}</strong></span>
          </div>
          {data.changeNeeded && (
            <p className={styles.changeNeeded}>⚠️ Рекомендуется изменить</p>
          )}
        </div>
      );
    }
    
    // Общий рендеринг
    return (
      <pre className={styles.jsonResult}>
        {JSON.stringify(result, null, 2).slice(0, 200)}...
      </pre>
    );
  }
  
  return String(result);
}

export default AgentActionsPanel;