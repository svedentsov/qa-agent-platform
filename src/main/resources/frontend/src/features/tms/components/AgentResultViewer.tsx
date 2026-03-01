import React, { useState, useMemo } from 'react';
import {
  FiX, FiDownload, FiCopy, FiCheck, FiShare2,
  FiClock, FiUser, FiTag, FiChevronDown, FiChevronRight
} from 'react-icons/fi';
import {
  CoverageAnalysisResult,
  ClusteringResultView,
  DebtAnalysisResult,
  QualityGateResult,
  GeneratedTestCasesResult,
  CoverageAnalysisData,
  ClusteringData,
  DebtAnalysisData,
  QualityGateData,
  GeneratedTestCase
} from './results';
import styles from './AgentResultViewer.module.css';

export type AgentResultType = 
  | 'COVERAGE_ANALYSIS'
  | 'CLUSTERING'
  | 'DEBT_ANALYSIS'
  | 'QUALITY_GATE'
  | 'TEST_CASES'
  | 'SIMILARITY'
  | 'REVIEW'
  | 'GENERIC';

export interface AgentResult {
  id: string;
  agentId: string;
  agentName: string;
  type: AgentResultType;
  status: 'SUCCESS' | 'PARTIAL' | 'ERROR';
  output: unknown;
  metadata?: {
    duration?: number;
    model?: string;
    tokensUsed?: number;
    timestamp?: string;
  };
  executedAt: string;
}

interface AgentResultViewerProps {
  result: AgentResult;
  onClose?: () => void;
  onExport?: (format: 'json' | 'csv' | 'pdf') => void;
  onShare?: () => void;
  onSaveTestCases?: (testCases: GeneratedTestCase[]) => void;
}

const getResultTypeInfo = (type: AgentResultType) => {
  switch (type) {
    case 'COVERAGE_ANALYSIS':
      return { label: 'Анализ покрытия', icon: '📊', color: '#3b82f6' };
    case 'CLUSTERING':
      return { label: 'Кластеризация', icon: '🔮', color: '#8b5cf6' };
    case 'DEBT_ANALYSIS':
      return { label: 'Анализ техдолга', icon: '🔧', color: '#f59e0b' };
    case 'QUALITY_GATE':
      return { label: 'Quality Gate', icon: '🚦', color: '#10b981' };
    case 'TEST_CASES':
      return { label: 'Тест-кейсы', icon: '📝', color: '#6366f1' };
    case 'SIMILARITY':
      return { label: 'Сходство', icon: '🔗', color: '#ec4899' };
    case 'REVIEW':
      return { label: 'Ревью', icon: '👁️', color: '#14b8a6' };
    default:
      return { label: 'Результат', icon: '📄', color: '#6b7280' };
  }
};

const formatDuration = (ms: number): string => {
  if (ms < 1000) return `${ms}мс`;
  if (ms < 60000) return `${(ms / 1000).toFixed(1)}с`;
  return `${Math.floor(ms / 60000)}м ${Math.floor((ms % 60000) / 1000)}с`;
};

export const AgentResultViewer: React.FC<AgentResultViewerProps> = ({
  result,
  onClose,
  onExport,
  onShare,
  onSaveTestCases
}) => {
  const [copied, setCopied] = useState(false);
  const [showRawOutput, setShowRawOutput] = useState(false);
  const [activeTab, setActiveTab] = useState<'result' | 'metadata'>('result');

  const typeInfo = useMemo(() => getResultTypeInfo(result.type), [result.type]);

  const handleCopy = async () => {
    try {
      await navigator.clipboard.writeText(JSON.stringify(result.output, null, 2));
      setCopied(true);
      setTimeout(() => setCopied(false), 2000);
    } catch (err) {
      console.error('Failed to copy:', err);
    }
  };

  const handleExport = (format: 'json' | 'csv' | 'pdf') => {
    onExport?.(format);
  };

  const renderResultContent = () => {
    const output = result.output as Record<string, unknown>;

    switch (result.type) {
      case 'COVERAGE_ANALYSIS':
        return (
          <CoverageAnalysisResult 
            data={output as CoverageAnalysisData} 
          />
        );

      case 'CLUSTERING':
        return (
          <ClusteringResultView 
            data={output as ClusteringData} 
          />
        );

      case 'DEBT_ANALYSIS':
        return (
          <DebtAnalysisResult 
            data={output as DebtAnalysisData} 
          />
        );

      case 'QUALITY_GATE':
        return (
          <QualityGateResult 
            data={output as QualityGateData} 
          />
        );

      case 'TEST_CASES':
        const testCases = (output.testCases || output.generatedTestCases || []) as GeneratedTestCase[];
        return (
          <GeneratedTestCasesResult
            testCases={testCases}
            onSave={onSaveTestCases}
          />
        );

      default:
        return (
          <div className={styles.genericResult}>
            <pre className={styles.jsonOutput}>
              {JSON.stringify(output, null, 2)}
            </pre>
          </div>
        );
    }
  };

  return (
    <div className={styles.container}>
      {/* Header */}
      <div className={styles.header}>
        <div className={styles.headerInfo}>
          <span 
            className={styles.typeIcon} 
            style={{ backgroundColor: `${typeInfo.color}20`, color: typeInfo.color }}
          >
            {typeInfo.icon}
          </span>
          <div className={styles.headerText}>
            <h3 className={styles.title}>{typeInfo.label}</h3>
            <span className={styles.agentName}>{result.agentName}</span>
          </div>
          <span className={`${styles.statusBadge} ${styles[result.status.toLowerCase()]}`}>
            {result.status === 'SUCCESS' && 'Успешно'}
            {result.status === 'PARTIAL' && 'Частично'}
            {result.status === 'ERROR' && 'Ошибка'}
          </span>
        </div>
        <div className={styles.headerActions}>
          <button 
            className={styles.actionButton} 
            onClick={handleCopy}
            title="Копировать JSON"
          >
            {copied ? <FiCheck className={styles.copied} /> : <FiCopy />}
          </button>
          {onExport && (
            <div className={styles.exportDropdown}>
              <button className={styles.actionButton} title="Экспорт">
                <FiDownload />
              </button>
              <div className={styles.exportMenu}>
                <button onClick={() => handleExport('json')}>JSON</button>
                <button onClick={() => handleExport('csv')}>CSV</button>
                <button onClick={() => handleExport('pdf')}>PDF</button>
              </div>
            </div>
          )}
          {onShare && (
            <button className={styles.actionButton} onClick={onShare} title="Поделиться">
              <FiShare2 />
            </button>
          )}
          {onClose && (
            <button className={styles.actionButton} onClick={onClose} title="Закрыть">
              <FiX />
            </button>
          )}
        </div>
      </div>

      {/* Tabs */}
      <div className={styles.tabs}>
        <button 
          className={`${styles.tab} ${activeTab === 'result' ? styles.active : ''}`}
          onClick={() => setActiveTab('result')}
        >
          Результат
        </button>
        <button 
          className={`${styles.tab} ${activeTab === 'metadata' ? styles.active : ''}`}
          onClick={() => setActiveTab('metadata')}
        >
          Метаданные
        </button>
      </div>

      {/* Content */}
      <div className={styles.content}>
        {activeTab === 'result' && (
          <div className={styles.resultContent}>
            {renderResultContent()}

            {/* Raw Output Toggle */}
            <div className={styles.rawOutputSection}>
              <button 
                className={styles.rawOutputToggle}
                onClick={() => setShowRawOutput(!showRawOutput)}
              >
                {showRawOutput ? <FiChevronDown /> : <FiChevronRight />}
                Сырой вывод (JSON)
              </button>
              {showRawOutput && (
                <pre className={styles.rawJson}>
                  {JSON.stringify(result.output, null, 2)}
                </pre>
              )}
            </div>
          </div>
        )}

        {activeTab === 'metadata' && (
          <div className={styles.metadataContent}>
            <div className={styles.metadataGrid}>
              <div className={styles.metadataItem}>
                <FiClock className={styles.metadataIcon} />
                <div className={styles.metadataInfo}>
                  <span className={styles.metadataLabel}>Время выполнения</span>
                  <span className={styles.metadataValue}>
                    {result.metadata?.duration 
                      ? formatDuration(result.metadata.duration) 
                      : '—'}
                  </span>
                </div>
              </div>

              <div className={styles.metadataItem}>
                <FiUser className={styles.metadataIcon} />
                <div className={styles.metadataInfo}>
                  <span className={styles.metadataLabel}>Агент</span>
                  <span className={styles.metadataValue}>{result.agentName}</span>
                </div>
              </div>

              <div className={styles.metadataItem}>
                <FiTag className={styles.metadataIcon} />
                <div className={styles.metadataInfo}>
                  <span className={styles.metadataLabel}>Тип результата</span>
                  <span className={styles.metadataValue}>{result.type}</span>
                </div>
              </div>

              {result.metadata?.model && (
                <div className={styles.metadataItem}>
                  <span className={styles.metadataIcon}>🤖</span>
                  <div className={styles.metadataInfo}>
                    <span className={styles.metadataLabel}>Модель</span>
                    <span className={styles.metadataValue}>{result.metadata.model}</span>
                  </div>
                </div>
              )}

              {result.metadata?.tokensUsed && (
                <div className={styles.metadataItem}>
                  <span className={styles.metadataIcon}>📊</span>
                  <div className={styles.metadataInfo}>
                    <span className={styles.metadataLabel}>Токены</span>
                    <span className={styles.metadataValue}>
                      {result.metadata.tokensUsed.toLocaleString()}
                    </span>
                  </div>
                </div>
              )}

              <div className={styles.metadataItem}>
                <FiClock className={styles.metadataIcon} />
                <div className={styles.metadataInfo}>
                  <span className={styles.metadataLabel}>Выполнено</span>
                  <span className={styles.metadataValue}>
                    {new Date(result.executedAt).toLocaleString('ru-RU')}
                  </span>
                </div>
              </div>
            </div>
          </div>
        )}
      </div>
    </div>
  );
};

export default AgentResultViewer;