import React, { useState, useCallback, useMemo } from 'react';
import {
  FiCpu, FiPlay, FiChevronDown, FiX,
  FiAlertTriangle, FiZap, FiLayers, FiTarget, FiGitBranch,
  FiFileText, FiClock, FiCheckCircle, FiSettings,
  FiRepeat, FiTrendingUp, FiMoreVertical
} from 'react-icons/fi';
import styles from './AIAgentsPanel.module.css';
import agentExtendedApi from '../api/agentExtendedApi';
import {
  AgentExecutionProgress,
  AgentResultViewer,
  AgentResult,
  TestCaseGeneratorModal,
  GeneratedTestCase
} from './';

// ==================== Types ====================

interface AgentConfig {
  id: string;
  name: string;
  description: string;
  icon: React.ReactNode;
  level: 'L3' | 'L4';
  category: string;
  requiresApproval: boolean;
  params: AgentParam[];
  resultType: AgentResult['type'];
}

interface AgentParam {
  key: string;
  label: string;
  type: 'text' | 'textarea' | 'select' | 'number';
  required?: boolean;
  options?: { value: string; label: string }[];
  placeholder?: string;
}

interface ExecutionRecord {
  id: string;
  agentId: string;
  agentName: string;
  status: 'pending' | 'running' | 'success' | 'error';
  progress: number;
  currentStep?: string;
  result?: AgentResult;
  startedAt: string;
  completedAt?: string;
  error?: string;
}

interface AIAgentsPanelProps {
  projectId?: string;
  testCaseId?: string;
  onTestCasesGenerated?: (testCases: GeneratedTestCase[]) => void;
}

// ==================== Agent Configurations ====================

const AGENT_CONFIGS: AgentConfig[] = [
  {
    id: 'test-coverage-analyzer',
    name: 'Анализатор покрытия',
    description: 'Анализирует покрытие тестами и выявляет пробелы',
    icon: <FiTarget />,
    level: 'L3',
    category: 'Анализ',
    requiresApproval: false,
    resultType: 'COVERAGE_ANALYSIS',
    params: [
      { key: 'projectId', label: 'ID проекта', type: 'text' },
      { key: 'testCaseId', label: 'ID тест-кейса', type: 'text' },
    ]
  },
  {
    id: 'test-case-generator',
    name: 'Генератор тест-кейсов',
    description: 'Генерирует тест-кейсы из текстового описания требований',
    icon: <FiFileText />,
    level: 'L3',
    category: 'Генерация',
    requiresApproval: false,
    resultType: 'TEST_CASES',
    params: [
      { key: 'requirements', label: 'Требования', type: 'textarea', required: true, placeholder: 'Введите описание требований...' },
      { key: 'targetCount', label: 'Количество тестов', type: 'number', placeholder: 'Оставьте пустым для автоматического определения' },
      { key: 'testType', label: 'Тип тестов', type: 'select', options: [
        { value: '', label: 'Все типы' },
        { value: 'POSITIVE', label: 'Позитивные' },
        { value: 'NEGATIVE', label: 'Негативные' },
        { value: 'EDGE_CASE', label: 'Граничные' },
      ]},
      { key: 'priority', label: 'Приоритет', type: 'select', options: [
        { value: '', label: 'Автоматически' },
        { value: 'HIGH', label: 'Высокий' },
        { value: 'MEDIUM', label: 'Средний' },
        { value: 'LOW', label: 'Низкий' },
      ]},
    ]
  },
  {
    id: 'test-designer',
    name: 'Проектировщик тестов',
    description: 'Проектирует позитивные happy path тесты',
    icon: <FiZap />,
    level: 'L3',
    category: 'Генерация',
    requiresApproval: false,
    resultType: 'TEST_CASES',
    params: [
      { key: 'requirements', label: 'Требования', type: 'textarea', placeholder: 'Описание требований...' },
      { key: 'feature', label: 'Функция', type: 'text', placeholder: 'Название функции' },
      { key: 'userStory', label: 'User Story', type: 'textarea', placeholder: 'Формат: Как <роль>, я хочу <действие>, чтобы <цель>' },
    ]
  },
  {
    id: 'test-debt-analyzer',
    name: 'Анализатор тестового долга',
    description: 'Анализирует тестовый технический долг',
    icon: <FiClock />,
    level: 'L3',
    category: 'Анализ',
    requiresApproval: false,
    resultType: 'DEBT_ANALYSIS',
    params: [
      { key: 'projectId', label: 'ID проекта', type: 'text' },
    ]
  },
  {
    id: 'test-quality-gate',
    name: 'Контроль качества',
    description: 'Оценивает качество тестирования и готовность к релизу',
    icon: <FiCheckCircle />,
    level: 'L4',
    category: 'Контроль качества',
    requiresApproval: true,
    resultType: 'QUALITY_GATE',
    params: [
      { key: 'projectId', label: 'ID проекта', type: 'text', required: true },
      { key: 'releaseVersion', label: 'Версия релиза', type: 'text', placeholder: 'Например: 1.0.0' },
    ]
  },
  // ==================== Traceability Agents ====================
  {
    id: 'requirement-extractor',
    name: 'Извлекатель требований',
    description: 'Извлекает требования из текста документа или спецификации',
    icon: <FiFileText />,
    level: 'L3',
    category: 'Трассировка',
    requiresApproval: false,
    resultType: 'REQUIREMENTS',
    params: [
      { key: 'documentContent', label: 'Содержимое документа', type: 'textarea', required: true, placeholder: 'Вставьте текст документа или спецификации...' },
      { key: 'projectId', label: 'ID проекта', type: 'text', required: true },
    ]
  },
  {
    id: 'requirement-matcher',
    name: 'Сопоставитель требований',
    description: 'Сопоставляет требования с существующими тест-кейсами',
    icon: <FiGitBranch />,
    level: 'L3',
    category: 'Трассировка',
    requiresApproval: false,
    resultType: 'TRACEABILITY_MATRIX',
    params: [
      { key: 'projectId', label: 'ID проекта', type: 'text', required: true },
      { key: 'requirementIds', label: 'ID требований (через запятую)', type: 'text', placeholder: 'Оставьте пустым для всех требований' },
      { key: 'testCaseIds', label: 'ID тест-кейсов (через запятую)', type: 'text', placeholder: 'Оставьте пустым для всех тест-кейсов' },
    ]
  },
  {
    id: 'coverage-analyzer',
    name: 'Анализатор покрытия',
    description: 'Анализирует покрытие требований тестами',
    icon: <FiTarget />,
    level: 'L3',
    category: 'Трассировка',
    requiresApproval: false,
    resultType: 'COVERAGE_ANALYSIS',
    params: [
      { key: 'projectId', label: 'ID проекта', type: 'text', required: true },
    ]
  },
  {
    id: 'traceability-agent',
    name: 'Агент трассировки',
    description: 'Полный анализ трассировки: извлечение требований и сопоставление с тестами',
    icon: <FiLayers />,
    level: 'L4',
    category: 'Трассировка',
    requiresApproval: false,
    resultType: 'TRACEABILITY_MATRIX',
    params: [
      { key: 'projectId', label: 'ID проекта', type: 'text', required: true },
      { key: 'documentContent', label: 'Содержимое документа', type: 'textarea', placeholder: 'Опционально: вставьте текст для извлечения требований' },
    ]
  },
];

const CATEGORY_ORDER = ['Генерация', 'Анализ', 'Трассировка', 'Контроль качества'];

// ==================== Component ====================

const AIAgentsPanel: React.FC<AIAgentsPanelProps> = ({
  projectId,
  testCaseId,
  onTestCasesGenerated
}) => {
  const [selectedAgent, setSelectedAgent] = useState<AgentConfig | null>(null);
  const [paramValues, setParamValues] = useState<Record<string, string>>({});
  const [executions, setExecutions] = useState<ExecutionRecord[]>([]);
  const [selectedResult, setSelectedResult] = useState<AgentResult | null>(null);
  const [showGeneratorModal, setShowGeneratorModal] = useState(false);
  const [activeView, setActiveView] = useState<'agents' | 'history'>('agents');
  const [filterCategory, setFilterCategory] = useState<string>('');

  // Initialize default values
  React.useEffect(() => {
    if (projectId) {
      setParamValues(prev => ({ ...prev, projectId }));
    }
    if (testCaseId) {
      setParamValues(prev => ({ ...prev, testCaseId }));
    }
  }, [projectId, testCaseId]);

  const openAgentModal = useCallback((agent: AgentConfig) => {
    // Для генератора тест-кейсов открываем специальный модал
    if (agent.id === 'test-case-generator') {
      setShowGeneratorModal(true);
      return;
    }
    
    setSelectedAgent(agent);
    // Pre-fill params
    const defaultValues: Record<string, string> = {};
    agent.params.forEach(param => {
      if (param.key === 'projectId' && projectId) {
        defaultValues[param.key] = projectId;
      } else if (param.key === 'testCaseId' && testCaseId) {
        defaultValues[param.key] = testCaseId;
      } else {
        defaultValues[param.key] = paramValues[param.key] || '';
      }
    });
    setParamValues(defaultValues);
  }, [projectId, testCaseId, paramValues]);

  const closeModal = useCallback(() => {
    setSelectedAgent(null);
  }, []);

  const handleParamChange = useCallback((key: string, value: string) => {
    setParamValues(prev => ({ ...prev, [key]: value }));
  }, []);

  const executeAgent = useCallback(async () => {
    if (!selectedAgent) return;

    const executionId = `${selectedAgent.id}-${Date.now()}`;
    const execution: ExecutionRecord = {
      id: executionId,
      agentId: selectedAgent.id,
      agentName: selectedAgent.name,
      status: 'running',
      progress: 0,
      startedAt: new Date().toISOString(),
    };

    setExecutions(prev => [execution, ...prev]);
    closeModal();

    // Simulate progress updates
    const progressInterval = setInterval(() => {
      setExecutions(prev => prev.map(e => 
        e.id === executionId 
          ? { ...e, progress: Math.min(e.progress + 10, 90) }
          : e
      ));
    }, 500);

    try {
      let result;
      const params = { ...paramValues };

      switch (selectedAgent.id) {
        case 'test-coverage-analyzer':
          result = await agentExtendedApi.executeCoverageAnalyzer({
            projectId: params.projectId,
            testCaseId: params.testCaseId,
          });
          break;
        case 'test-designer':
          result = await agentExtendedApi.executeTestDesigner({
            requirements: params.requirements,
            feature: params.feature,
            userStory: params.userStory,
          });
          break;
        case 'test-debt-analyzer':
          result = await agentExtendedApi.executeDebtAnalyzer({
            projectId: params.projectId,
          });
          break;
        case 'test-quality-gate':
          result = await agentExtendedApi.executeQualityGate({
            projectId: params.projectId!,
            releaseVersion: params.releaseVersion,
          });
          break;
        default:
          throw new Error(`Unknown agent: ${selectedAgent.id}`);
      }

      clearInterval(progressInterval);

      const agentResult: AgentResult = {
        id: executionId,
        agentId: selectedAgent.id,
        agentName: selectedAgent.name,
        type: selectedAgent.resultType,
        status: result.status === 'SUCCESS' ? 'SUCCESS' : 'ERROR',
        output: result.output,
        metadata: {
          duration: result.metrics?.duration,
          model: result.metrics?.model,
          tokensUsed: result.metrics?.tokensUsed,
        },
        executedAt: new Date().toISOString(),
      };

      setExecutions(prev => prev.map(e => 
        e.id === executionId 
          ? { 
              ...e, 
              status: 'success', 
              progress: 100, 
              result: agentResult,
              completedAt: new Date().toISOString()
            }
          : e
      ));

      // Handle generated test cases
      if (result.output) {
        const output = result.output as { generatedTestCases?: GeneratedTestCase[]; testCases?: GeneratedTestCase[] };
        const testCases = output.generatedTestCases || output.testCases;
        if (testCases && onTestCasesGenerated) {
          onTestCasesGenerated(testCases);
        }
      }

    } catch (error) {
      clearInterval(progressInterval);
      
      setExecutions(prev => prev.map(e => 
        e.id === executionId 
          ? { 
              ...e, 
              status: 'error', 
              progress: 100,
              error: error instanceof Error ? error.message : 'Неизвестная ошибка',
              completedAt: new Date().toISOString()
            }
          : e
      ));
    }
  }, [selectedAgent, paramValues, onTestCasesGenerated]);

  const clearHistory = useCallback(() => {
    setExecutions([]);
  }, []);

  const runningExecutions = useMemo(() => 
    executions.filter(e => e.status === 'running'), 
    [executions]
  );

  const completedExecutions = useMemo(() => 
    executions.filter(e => e.status !== 'running'), 
    [executions]
  );

  // Filter agents by category
  const filteredAgents = useMemo(() => {
    if (!filterCategory) return AGENT_CONFIGS;
    return AGENT_CONFIGS.filter(agent => agent.category === filterCategory);
  }, [filterCategory]);

  // Get category badge color
  const getCategoryColor = (category: string): string => {
    switch (category) {
      case 'Генерация': return 'hsl(142, 76%, 36%)';
      case 'Анализ': return 'hsl(221, 83%, 53%)';
      case 'Трассировка': return 'hsl(262, 83%, 58%)';
      case 'Контроль качества': return 'hsl(25, 95%, 53%)';
      default: return 'hsl(var(--primary))';
    }
  };

  return (
    <div className={styles.aiAgentsPanel}>
      {/* Header */}
      <div className={styles.panelHeader}>
        <div className={styles.panelTabsRow}>
          <button 
            className={`${styles.panelTab} ${activeView === 'agents' ? styles.active : ''}`}
            onClick={() => setActiveView('agents')}
          >
            <FiSettings />
            Агенты
          </button>
          <button 
            className={`${styles.panelTab} ${activeView === 'history' ? styles.active : ''}`}
            onClick={() => setActiveView('history')}
          >
            <FiRepeat />
            История
            {executions.length > 0 && (
              <span className={styles.badge}>{executions.length}</span>
            )}
          </button>
        </div>
      </div>

      {/* Running Executions */}
      {runningExecutions.length > 0 && (
        <div className={styles.runningSection}>
          {runningExecutions.map(execution => (
            <AgentExecutionProgress
              key={execution.id}
              agentName={execution.agentName}
              status="running"
              progress={execution.progress}
              currentStep={execution.currentStep}
              startedAt={execution.startedAt}
            />
          ))}
        </div>
      )}

      {/* Agents View - Table */}
      {activeView === 'agents' && (
        <div className={styles.tableContainer}>
          {/* Filter Bar */}
          <div className={styles.filterBar}>
            <div className={styles.filterChips}>
              <button
                className={`${styles.filterChip} ${!filterCategory ? styles.active : ''}`}
                onClick={() => setFilterCategory('')}
              >
                Все
              </button>
              {CATEGORY_ORDER.map(category => (
                <button
                  key={category}
                  className={`${styles.filterChip} ${filterCategory === category ? styles.active : ''}`}
                  onClick={() => setFilterCategory(category)}
                >
                  {category}
                </button>
              ))}
            </div>
          </div>

          {/* Table */}
          <div className={styles.tableWrapper}>
            <div className={styles.grid} style={{ gridTemplateColumns: '180px 1fr 100px 80px 60px' }}>
              {/* Header */}
              <div className={styles.headerRow}>
                <div className={styles.headerCell}>Название</div>
                <div className={styles.headerCell}>Описание</div>
                <div className={styles.headerCell}>Категория</div>
                <div className={styles.headerCell}>Уровень</div>
                <div className={styles.headerCell}></div>
              </div>

              {/* Rows */}
              {filteredAgents.map(agent => (
                <div key={agent.id} className={styles.tableRow}>
                  <div className={styles.cell}>
                    <div className={styles.agentNameCell}>
                      <span className={styles.agentIconSmall}>{agent.icon}</span>
                      <span className={styles.agentNameText}>{agent.name}</span>
                    </div>
                  </div>
                  <div className={styles.cell}>
                    <span className={styles.descriptionText}>{agent.description}</span>
                  </div>
                  <div className={styles.cell}>
                    <span 
                      className={styles.categoryBadge}
                      style={{ backgroundColor: getCategoryColor(agent.category) }}
                    >
                      {agent.category}
                    </span>
                  </div>
                  <div className={styles.cell}>
                    <span className={`${styles.levelBadge} ${agent.level === 'L4' ? styles.l4 : ''}`}>
                      {agent.level}
                    </span>
                  </div>
                  <div className={styles.cell}>
                    <button
                      className={styles.runButtonSmall}
                      onClick={() => openAgentModal(agent)}
                      title="Запустить"
                    >
                      <FiPlay />
                    </button>
                  </div>
                </div>
              ))}
            </div>
          </div>
        </div>
      )}

      {/* History View */}
      {activeView === 'history' && (
        <div className={styles.historySection}>
          {completedExecutions.length === 0 ? (
            <div className={styles.emptyHistory}>
              <FiRepeat className={styles.emptyIcon} />
              <p>История выполнений пуста</p>
            </div>
          ) : (
            <>
              <div className={styles.historyHeader}>
                <span>Выполнения ({completedExecutions.length})</span>
                <button className={styles.clearButton} onClick={clearHistory}>
                  Очистить
                </button>
              </div>
              <div className={styles.tableWrapper}>
                <div className={styles.grid} style={{ gridTemplateColumns: '1fr 100px 120px 60px' }}>
                  {/* Header */}
                  <div className={styles.headerRow}>
                    <div className={styles.headerCell}>Агент</div>
                    <div className={styles.headerCell}>Статус</div>
                    <div className={styles.headerCell}>Время</div>
                    <div className={styles.headerCell}></div>
                  </div>

                  {/* Rows */}
                  {completedExecutions.map(execution => (
                    <div 
                      key={execution.id} 
                      className={`${styles.tableRow} ${styles[execution.status]}`}
                      onClick={() => execution.result && setSelectedResult(execution.result)}
                    >
                      <div className={styles.cell}>
                        <span className={styles.agentNameText}>{execution.agentName}</span>
                      </div>
                      <div className={styles.cell}>
                        <span className={`${styles.statusBadge} ${styles[execution.status]}`}>
                          {execution.status === 'success' && 'Успешно'}
                          {execution.status === 'error' && 'Ошибка'}
                        </span>
                      </div>
                      <div className={styles.cell}>
                        <span className={styles.timeText}>
                          {new Date(execution.startedAt).toLocaleTimeString('ru-RU')}
                        </span>
                      </div>
                      <div className={styles.cell}>
                        {execution.result && (
                          <button className={styles.viewButton} title="Просмотр">
                            <FiMoreVertical />
                          </button>
                        )}
                      </div>
                    </div>
                  ))}
                </div>
              </div>
            </>
          )}
        </div>
      )}

      {/* Agent Modal */}
      {selectedAgent && (
        <div className={styles.modalOverlay} onClick={closeModal}>
          <div className={styles.modal} onClick={e => e.stopPropagation()}>
            <div className={styles.modalHeader}>
              <h4 className={styles.modalTitle}>
                {selectedAgent.icon}
                {selectedAgent.name}
              </h4>
              <button className={styles.modalClose} onClick={closeModal}>
                <FiX />
              </button>
            </div>

            <div className={styles.modalBody}>
              {selectedAgent.params.map(param => (
                <div key={param.key} className={styles.formGroup}>
                  <label className={styles.formLabel}>
                    {param.label}
                    {param.required && ' *'}
                  </label>
                  {param.type === 'textarea' ? (
                    <textarea
                      className={styles.formTextarea}
                      value={paramValues[param.key] || ''}
                      onChange={e => handleParamChange(param.key, e.target.value)}
                      placeholder={param.placeholder}
                    />
                  ) : param.type === 'select' ? (
                    <select
                      className={styles.formSelect}
                      value={paramValues[param.key] || ''}
                      onChange={e => handleParamChange(param.key, e.target.value)}
                    >
                      {param.options?.map(opt => (
                        <option key={opt.value} value={opt.value}>
                          {opt.label}
                        </option>
                      ))}
                    </select>
                  ) : (
                    <input
                      type={param.type === 'number' ? 'number' : 'text'}
                      className={styles.formInput}
                      value={paramValues[param.key] || ''}
                      onChange={e => handleParamChange(param.key, e.target.value)}
                      placeholder={param.placeholder}
                    />
                  )}
                </div>
              ))}
            </div>

            <div className={styles.modalFooter}>
              <button className={styles.cancelButton} onClick={closeModal}>
                Отмена
              </button>
              <button
                className={styles.submitButton}
                onClick={executeAgent}
              >
                <FiPlay />
                Запустить
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Test Case Generator Modal */}
      <TestCaseGeneratorModal
        isOpen={showGeneratorModal}
        onClose={() => setShowGeneratorModal(false)}
        projectId={projectId}
        onTestCasesGenerated={onTestCasesGenerated}
      />

      {/* Result Viewer Modal */}
      {selectedResult && (
        <div className={styles.modalOverlay} onClick={() => setSelectedResult(null)}>
          <div className={styles.resultModal} onClick={e => e.stopPropagation()}>
            <AgentResultViewer
              result={selectedResult}
              onClose={() => setSelectedResult(null)}
              onSaveTestCases={onTestCasesGenerated}
            />
          </div>
        </div>
      )}
    </div>
  );
};

export default AIAgentsPanel;
