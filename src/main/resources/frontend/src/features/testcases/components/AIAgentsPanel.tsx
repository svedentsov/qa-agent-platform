import React, { useState, useCallback } from 'react';
import {
  FiCpu, FiPlay, FiChevronDown, FiChevronRight, FiCheck, FiX,
  FiAlertTriangle, FiZap, FiLayers, FiTarget, FiGitBranch,
  FiFileText, FiClock, FiShield, FiCheckCircle
} from 'react-icons/fi';
import styles from './AIAgentsPanel.module.css';
import agentExtendedApi, {
  GeneratedTestCase,
  CoverageAnalysis,
  ClusteringResult,
  DebtAnalysis,
  QualityGateResult
} from '../api/agentExtendedApi';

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
}

interface AgentParam {
  key: string;
  label: string;
  type: 'text' | 'textarea' | 'select' | 'number';
  required?: boolean;
  options?: { value: string; label: string }[];
  placeholder?: string;
}

interface AgentResult {
  agentId: string;
  agentName: string;
  status: 'SUCCESS' | 'FAILURE' | 'PENDING';
  data?: unknown;
  metrics?: Record<string, unknown>;
  timestamp: Date;
}

interface AIAgentsPanelProps {
  projectId?: string;
  testCaseId?: string;
  onTestCasesGenerated?: (testCases: GeneratedTestCase[]) => void;
}

// ==================== Agent Configurations ====================

const AGENT_CONFIGS: AgentConfig[] = [
  {
    id: 'adversarial-tester',
    name: 'Adversarial Tester',
    description: 'Генерирует негативные и граничные тесты для упущенных сценариев',
    icon: <FiShield />,
    level: 'L3',
    category: 'Генерация',
    requiresApproval: false,
    params: [
      { key: 'testCaseId', label: 'ID тест-кейса', type: 'text', required: true },
    ]
  },
  {
    id: 'test-coverage-analyzer',
    name: 'Coverage Analyzer',
    description: 'Анализирует покрытие тестами и выявляет пробелы',
    icon: <FiTarget />,
    level: 'L3',
    category: 'Анализ',
    requiresApproval: false,
    params: [
      { key: 'projectId', label: 'ID проекта', type: 'text' },
      { key: 'testCaseId', label: 'ID тест-кейса', type: 'text' },
    ]
  },
  {
    id: 'test-case-generator',
    name: 'Test Case Generator',
    description: 'Генерирует тест-кейсы из текстового описания требований',
    icon: <FiFileText />,
    level: 'L3',
    category: 'Генерация',
    requiresApproval: false,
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
    name: 'Test Designer',
    description: 'Проектирует позитивные happy path тесты',
    icon: <FiZap />,
    level: 'L3',
    category: 'Генерация',
    requiresApproval: false,
    params: [
      { key: 'requirements', label: 'Требования', type: 'textarea', placeholder: 'Описание требований...' },
      { key: 'feature', label: 'Функция', type: 'text', placeholder: 'Название функции' },
      { key: 'userStory', label: 'User Story', type: 'textarea', placeholder: 'Формат: Как <роль>, я хочу <действие>, чтобы <цель>' },
    ]
  },
  {
    id: 'test-case-clustering',
    name: 'Test Clustering',
    description: 'Группирует тест-кейсы по семантической схожести',
    icon: <FiLayers />,
    level: 'L3',
    category: 'Анализ',
    requiresApproval: false,
    params: [
      { key: 'projectId', label: 'ID проекта', type: 'text' },
      { key: 'testCaseId', label: 'ID тест-кейса (для поиска похожих)', type: 'text' },
    ]
  },
  {
    id: 'test-debt-analyzer',
    name: 'Debt Analyzer',
    description: 'Анализирует тестовый технический долг',
    icon: <FiClock />,
    level: 'L3',
    category: 'Анализ',
    requiresApproval: false,
    params: [
      { key: 'projectId', label: 'ID проекта', type: 'text' },
    ]
  },
  {
    id: 'requirement-tracer',
    name: 'Requirement Tracer',
    description: 'Связывает тесты с требованиями и находит пробелы',
    icon: <FiGitBranch />,
    level: 'L3',
    category: 'Трассировка',
    requiresApproval: false,
    params: [
      { key: 'testCaseId', label: 'ID тест-кейса', type: 'text' },
      { key: 'projectId', label: 'ID проекта', type: 'text' },
      { key: 'requirements', label: 'Требования', type: 'textarea', placeholder: 'Список требований для трассировки...' },
    ]
  },
  {
    id: 'test-quality-gate',
    name: 'Quality Gate',
    description: 'Оценивает качество тестирования и готовность к релизу',
    icon: <FiCheckCircle />,
    level: 'L4',
    category: 'Контроль качества',
    requiresApproval: true,
    params: [
      { key: 'projectId', label: 'ID проекта', type: 'text', required: true },
      { key: 'releaseVersion', label: 'Версия релиза', type: 'text', placeholder: 'Например: 1.0.0' },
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
  const [expandedCategories, setExpandedCategories] = useState<Set<string>>(
    new Set(CATEGORY_ORDER)
  );
  const [selectedAgent, setSelectedAgent] = useState<AgentConfig | null>(null);
  const [paramValues, setParamValues] = useState<Record<string, string>>({});
  const [loading, setLoading] = useState(false);
  const [results, setResults] = useState<AgentResult[]>([]);

  // Initialize default values
  React.useEffect(() => {
    if (projectId) {
      setParamValues(prev => ({ ...prev, projectId }));
    }
    if (testCaseId) {
      setParamValues(prev => ({ ...prev, testCaseId }));
    }
  }, [projectId, testCaseId]);

  const toggleCategory = useCallback((category: string) => {
    setExpandedCategories(prev => {
      const next = new Set(prev);
      if (next.has(category)) {
        next.delete(category);
      } else {
        next.add(category);
      }
      return next;
    });
  }, []);

  const openAgentModal = useCallback((agent: AgentConfig) => {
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

    setLoading(true);
    try {
      let result;
      const params = { ...paramValues };

      switch (selectedAgent.id) {
        case 'adversarial-tester':
          result = await agentExtendedApi.executeAdversarialTester({
            testCaseId: params.testCaseId,
            projectId: params.projectId,
          });
          break;
        case 'test-coverage-analyzer':
          result = await agentExtendedApi.executeCoverageAnalyzer({
            projectId: params.projectId,
            testCaseId: params.testCaseId,
          });
          break;
        case 'test-case-generator':
          result = await agentExtendedApi.executeTestCaseGenerator({
            projectId: params.projectId,
            sourceId: params.sourceId,
            requirements: params.requirements,
            targetCount: params.targetCount ? parseInt(params.targetCount) : undefined,
            testType: params.testType,
            priority: params.priority,
          });
          break;
        case 'test-designer':
          result = await agentExtendedApi.executeTestDesigner({
            requirements: params.requirements,
            feature: params.feature,
            userStory: params.userStory,
          });
          break;
        case 'test-case-clustering':
          result = await agentExtendedApi.executeClustering({
            projectId: params.projectId,
            testCaseId: params.testCaseId,
          });
          break;
        case 'test-debt-analyzer':
          result = await agentExtendedApi.executeDebtAnalyzer({
            projectId: params.projectId,
          });
          break;
        case 'requirement-tracer':
          result = await agentExtendedApi.executeRequirementTracer({
            testCaseId: params.testCaseId,
            projectId: params.projectId,
            requirements: params.requirements,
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

      const agentResult: AgentResult = {
        agentId: selectedAgent.id,
        agentName: selectedAgent.name,
        status: result.status as 'SUCCESS' | 'FAILURE' | 'PENDING',
        data: result.output,
        metrics: result.metrics,
        timestamp: new Date(),
      };

      setResults(prev => [agentResult, ...prev]);

      // Handle generated test cases
      if (selectedAgent.id === 'test-case-generator' && result.output) {
        const output = result.output as { generatedTestCases?: GeneratedTestCase[] };
        if (output.generatedTestCases && onTestCasesGenerated) {
          onTestCasesGenerated(output.generatedTestCases);
        }
      }

      closeModal();
    } catch (error) {
      console.error('Agent execution failed:', error);
      const errorResult: AgentResult = {
        agentId: selectedAgent.id,
        agentName: selectedAgent.name,
        status: 'FAILURE',
        data: { error: error instanceof Error ? error.message : 'Unknown error' },
        timestamp: new Date(),
      };
      setResults(prev => [errorResult, ...prev]);
    } finally {
      setLoading(false);
    }
  }, [selectedAgent, paramValues, onTestCasesGenerated, closeModal]);

  const clearResults = useCallback(() => {
    setResults([]);
  }, []);

  // Group agents by category
  const agentsByCategory = React.useMemo(() => {
    const grouped: Record<string, AgentConfig[]> = {};
    AGENT_CONFIGS.forEach(agent => {
      if (!grouped[agent.category]) {
        grouped[agent.category] = [];
      }
      grouped[agent.category].push(agent);
    });
    return grouped;
  }, []);

  return (
    <div className={styles.aiAgentsPanel}>
      <div className={styles.panelHeader}>
        <h3 className={styles.panelTitle}>
          <FiCpu />
          AI Агенты
        </h3>
      </div>

      <div className={styles.agentCategories}>
        {CATEGORY_ORDER.map(category => {
          const agents = agentsByCategory[category];
          if (!agents || agents.length === 0) return null;

          const isExpanded = expandedCategories.has(category);

          return (
            <div key={category} className={styles.category}>
              <div
                className={styles.categoryHeader}
                onClick={() => toggleCategory(category)}
              >
                <span className={styles.categoryTitle}>
                  {category}
                  <span className={styles.categoryBadge}>{agents.length}</span>
                </span>
                <span className={`${styles.categoryToggle} ${isExpanded ? styles.expanded : ''}`}>
                  <FiChevronDown />
                </span>
              </div>

              {isExpanded && (
                <div className={styles.categoryContent}>
                  {agents.map(agent => (
                    <div key={agent.id} className={styles.agentCard}>
                      <div className={styles.agentIcon}>
                        {agent.icon}
                      </div>
                      <div className={styles.agentInfo}>
                        <div className={styles.agentName}>{agent.name}</div>
                        <div className={styles.agentDescription}>{agent.description}</div>
                        <div className={styles.agentMeta}>
                          <span className={`${styles.agentLevel} ${agent.level === 'L4' ? styles.l4 : ''}`}>
                            {agent.level}
                          </span>
                          {agent.requiresApproval && (
                            <span className={`${styles.agentLevel} ${styles.requiresApproval}`}>
                              <FiAlertTriangle /> Требует утверждения
                            </span>
                          )}
                        </div>
                      </div>
                      <div className={styles.agentActions}>
                        <button
                          className={styles.runButton}
                          onClick={() => openAgentModal(agent)}
                        >
                          <FiPlay />
                          Запустить
                        </button>
                      </div>
                    </div>
                  ))}
                </div>
              )}
            </div>
          );
        })}
      </div>

      {/* Results Section */}
      {results.length > 0 && (
        <div className={styles.resultsSection}>
          <div className={styles.resultsHeader}>
            <span className={styles.resultsTitle}>Результаты ({results.length})</span>
            <button className={styles.clearResults} onClick={clearResults}>
              Очистить
            </button>
          </div>

          {results.map((result, index) => (
            <div key={index} className={styles.resultCard}>
              <div className={styles.resultHeader}>
                <span className={styles.resultAgentName}>{result.agentName}</span>
                <span className={`${styles.resultStatus} ${result.status.toLowerCase()}`}>
                  {result.status === 'SUCCESS' && <FiCheck />}
                  {result.status === 'FAILURE' && <FiX />}
                  {result.status === 'PENDING' && <FiAlertTriangle />}
                  {result.status}
                </span>
              </div>
              <div className={styles.resultContent}>
                <pre className={styles.resultData}>
                  {JSON.stringify(result.data, null, 2)}
                </pre>
                {result.metrics && Object.keys(result.metrics).length > 0 && (
                  <div className={styles.resultMetrics}>
                    {Object.entries(result.metrics).map(([key, value]) => (
                      <span key={key} className={styles.metricBadge}>
                        <span className={styles.metricLabel}>{key}:</span>
                        <span className={styles.metricValue}>{String(value)}</span>
                      </span>
                    ))}
                  </div>
                )}
              </div>
            </div>
          ))}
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
                disabled={loading}
              >
                {loading ? (
                  <>
                    <span className={styles.spinner} />
                    Выполняется...
                  </>
                ) : (
                  <>
                    <FiPlay />
                    Запустить
                  </>
                )}
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
};

export default AIAgentsPanel;