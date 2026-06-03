import React, { useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import {
  Table,
  Loader2,
  AlertTriangle,
  FileText,
  CheckCircle,
  XCircle,
  Brain,
  Filter,
  Download,
  RefreshCw,
  ChevronDown,
  ChevronRight
} from 'lucide-react';
import {
  getTraceabilityMatrix,
  getTraceabilityMatrixForProject,
  TraceabilityMatrixDto,
  LinkInfo
} from '../api/knowledgeTraceabilityApi';
import { useRouter } from '../../../hooks/useRouter';
import { getRequirementPriorityLabel, getRequirementTypeLabel } from '../utils/requirementMetadata';
import styles from './TraceabilityMatrix.module.css';

interface TraceabilityMatrixProps {
  projectId?: string;
}

/**
 * Матрица прослеживаемости - отображает связи между документами и тест-кейсами
 */
export const TraceabilityMatrix: React.FC<TraceabilityMatrixProps> = ({
  projectId
}) => {
  const navigate = useRouter().navigate;
  const [filter, setFilter] = useState<'all' | 'covered' | 'uncovered'>('all');
  const [expandedRows, setExpandedRows] = useState<Set<string>>(new Set());

  // Загрузка матрицы
  const {
    data: matrix,
    isLoading,
    error,
    refetch
  } = useQuery<TraceabilityMatrixDto>({
    queryKey: ['traceability-matrix', projectId],
    queryFn: () => {
      if (projectId) {
        return getTraceabilityMatrixForProject(projectId);
      }
      return getTraceabilityMatrix();
    }
  });

  // Фильтрация данных
  const filteredData = useMemo(() => {
    if (!matrix) return { knowledgePages: [], testCases: [], links: {} };

    let filteredPages = matrix.knowledgePages;
    
    if (filter === 'covered') {
      filteredPages = matrix.knowledgePages.filter(page => page.linkedTestCasesCount > 0);
    } else if (filter === 'uncovered') {
      filteredPages = matrix.knowledgePages.filter(page => page.linkedTestCasesCount === 0);
    }

    return {
      knowledgePages: filteredPages,
      testCases: matrix.testCases,
      links: matrix.links
    };
  }, [matrix, filter]);

  // Переключение развернутой строки
  const toggleRow = (pageId: string) => {
    setExpandedRows(prev => {
      const next = new Set(prev);
      if (next.has(pageId)) {
        next.delete(pageId);
      } else {
        next.add(pageId);
      }
      return next;
    });
  };

  // Получение связи для ячейки
  const getLink = (pageId: string, testCaseId: string): LinkInfo | null => {
    return matrix?.links[pageId]?.[testCaseId] || null;
  };

  // Переход к документу
  const goToKnowledgePage = (pageId: string) => {
    navigate(`/knowledge/${pageId}`);
  };

  // Переход к тест-кейсу
  const goToTestCase = (testCaseId: string) => {
    navigate(`/tms/${testCaseId}`);
  };

  // Экспорт в CSV
  const exportToCSV = () => {
    if (!matrix) return;

    const headers = ['Документ', ...matrix.testCases.map(tc => tc.title)];
    const rows = matrix.knowledgePages.map(page => [
      page.title,
      ...matrix.testCases.map(tc => {
        const link = getLink(page.id, tc.id);
        return link ? link.relationType : '';
      })
    ]);

    const csvContent = [
      headers.join(','),
      ...rows.map(row => row.map(cell => `"${cell}"`).join(','))
    ].join('\n');

    const blob = new Blob([csvContent], { type: 'text/csv;charset=utf-8;' });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = 'traceability-matrix.csv';
    link.click();
    URL.revokeObjectURL(url);
  };

  // Рендер типа связи
  const renderRelationType = (type: string) => {
    const typeMap: Record<string, { label: string; className: string }> = {
      'COVERS': { label: 'Покрывает', className: styles.covers },
      'VALIDATES': { label: 'Проверяет', className: styles.validates },
      'REFERENCES': { label: 'Ссылается', className: styles.references },
      'DEPENDS_ON': { label: 'Зависит', className: styles.dependsOn }
    };
    const config = typeMap[type] || { label: type, className: '' };
    return <span className={`${styles.relationBadge} ${config.className}`}>{config.label}</span>;
  };

  if (isLoading) {
    return (
      <div className={styles.loading}>
        <Loader2 className="animate-spin" size={24} />
        <span>Загрузка матрицы...</span>
      </div>
    );
  }

  if (error) {
    return (
      <div className={styles.error}>
        <AlertTriangle size={24} />
        <span>Ошибка загрузки матрицы</span>
        <button onClick={() => refetch()} className={styles.retryBtn}>
          <RefreshCw size={16} />
          Повторить
        </button>
      </div>
    );
  }

  if (!matrix || matrix.knowledgePages.length === 0) {
    return (
      <div className={styles.empty}>
        <Table size={48} />
        <h3>Нет данных для отображения</h3>
        <p>Создайте документы и тест-кейсы для построения матрицы прослеживаемости</p>
      </div>
    );
  }

  return (
    <div className={styles.container}>
      {/* Статистика */}
      <div className={styles.statistics}>
        <div className={styles.statCard}>
          <FileText size={20} />
          <div className={styles.statContent}>
            <span className={styles.statValue}>{matrix.statistics.totalKnowledgePages}</span>
            <span className={styles.statLabel}>Документов</span>
          </div>
        </div>
        <div className={styles.statCard}>
          <CheckCircle size={20} />
          <div className={styles.statContent}>
            <span className={styles.statValue}>{matrix.statistics.totalTestCases}</span>
            <span className={styles.statLabel}>Тест-кейсов</span>
          </div>
        </div>
        <div className={styles.statCard}>
          <Table size={20} />
          <div className={styles.statContent}>
            <span className={styles.statValue}>{matrix.statistics.totalLinks}</span>
            <span className={styles.statLabel}>Связей</span>
          </div>
        </div>
        <div className={styles.statCard}>
          <div className={styles.statContent}>
            <span className={styles.statValue}>{matrix.statistics.coveragePercentage.toFixed(1)}%</span>
            <span className={styles.statLabel}>Покрытие</span>
          </div>
          <div className={styles.progressBar}>
            <div 
              className={styles.progressFill} 
              style={{ width: `${matrix.statistics.coveragePercentage}%` }}
            />
          </div>
        </div>
        <div className={styles.statCard}>
          <XCircle size={20} className={styles.warningIcon} />
          <div className={styles.statContent}>
            <span className={styles.statValue}>{matrix.statistics.pagesWithoutTests}</span>
            <span className={styles.statLabel}>Без тестов</span>
          </div>
        </div>
        <div className={styles.statCard}>
          <Brain size={20} className={styles.aiIcon} />
          <div className={styles.statContent}>
            <span className={styles.statValue}>{matrix.statistics.aiGeneratedLinks}</span>
            <span className={styles.statLabel}>AI-связей</span>
          </div>
        </div>
      </div>

      {/* Панель инструментов */}
      <div className={styles.toolbar}>
        <div className={styles.filterGroup}>
          <Filter size={16} />
          <select 
            value={filter} 
            onChange={(e) => setFilter(e.target.value as 'all' | 'covered' | 'uncovered')}
            className={styles.filterSelect}
          >
            <option value="all">Все документы</option>
            <option value="covered">Покрытые</option>
            <option value="uncovered">Непокрытые</option>
          </select>
        </div>
        <button onClick={exportToCSV} className={styles.exportBtn}>
          <Download size={16} />
          Экспорт CSV
        </button>
        <button onClick={() => refetch()} className={styles.refreshBtn}>
          <RefreshCw size={16} />
        </button>
      </div>

      {/* Матрица */}
      <div className={styles.matrixWrapper}>
        <table className={styles.matrix}>
          <thead>
            <tr>
              <th className={styles.cornerCell}></th>
              <th className={styles.rowHeader}>Документ</th>
              {filteredData.testCases.map(tc => (
                <th 
                  key={tc.id} 
                  className={styles.columnHeader}
                  onClick={() => goToTestCase(tc.id)}
                  title={`${tc.title}\nСтатус: ${tc.status}\nПриоритет: ${tc.priority}`}
                >
                  <span className={styles.testCaseTitle}>{tc.title}</span>
                  <span className={styles.testCaseMeta}>{tc.priority}</span>
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {filteredData.knowledgePages.map(page => {
              const isExpanded = expandedRows.has(page.id);
              
              return (
                <tr key={page.id} className={isExpanded ? styles.expandedRow : ''}>
                  <td className={styles.expandCell}>
                    <button 
                      onClick={() => toggleRow(page.id)}
                      className={styles.expandBtn}
                    >
                      {isExpanded ? <ChevronDown size={14} /> : <ChevronRight size={14} />}
                    </button>
                  </td>
                  <td className={styles.rowHeaderCell}>
                    <div 
                      className={styles.pageInfo}
                      onClick={() => goToKnowledgePage(page.id)}
                    >
                      <FileText size={14} />
                      <span className={styles.pageTitle}>{page.title}</span>
                    </div>
                    {(page.requirementType || page.requirementPriority) && (
                      <span className={styles.requirementMeta}>
                        {[getRequirementTypeLabel(page.requirementType), getRequirementPriorityLabel(page.requirementPriority)]
                          .filter(Boolean)
                          .join(' · ')}
                      </span>
                    )}
                    <span className={styles.linkCount}>
                      {page.linkedTestCasesCount} тестов
                    </span>
                  </td>
                  {filteredData.testCases.map(tc => {
                    const link = getLink(page.id, tc.id);
                    return (
                      <td key={tc.id} className={styles.matrixCell}>
                        {link ? (
                          <div className={styles.cellWithLink}>
                            {renderRelationType(link.relationType)}
                            {link.createdByAi && (
                              <Brain size={12} className={styles.aiBadge} aria-label="Создано AI" />
                            )}
                            {isExpanded && (
                              <div className={styles.linkDetails}>
                                <span>Confidence: {(link.confidenceScore || 0).toFixed(2)}</span>
                                <span>{new Date(link.createdAt).toLocaleDateString('ru-RU')}</span>
                              </div>
                            )}
                          </div>
                        ) : (
                          <span className={styles.emptyCell}>—</span>
                        )}
                      </td>
                    );
                  })}
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>

      {/* Легенда */}
      <div className={styles.legend}>
        <span className={styles.legendTitle}>Типы связей:</span>
        {renderRelationType('COVERS')}
        {renderRelationType('VALIDATES')}
        {renderRelationType('REFERENCES')}
        {renderRelationType('DEPENDS_ON')}
        <span className={styles.legendDivider}>|</span>
        <Brain size={14} />
        <span>— Создано AI</span>
      </div>
    </div>
  );
};

export default TraceabilityMatrix;
