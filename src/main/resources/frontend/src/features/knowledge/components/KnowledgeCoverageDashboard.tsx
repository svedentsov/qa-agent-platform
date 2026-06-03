                                                                                                                                                                                                   import React from 'react';
import { useQuery } from '@tanstack/react-query';
import {
  BarChart3,
  AlertTriangle,
  CheckCircle,
  XCircle,
  TrendingUp,
  Loader2,
  RefreshCw,
  FileText,
  Brain,
  Target,
  AlertCircle
} from 'lucide-react';
import {
  getCoverageReport,
  findCoverageGaps,
  prioritizeByRisk,
  CoverageReport,
  CoverageGap,
  PrioritizedPage,
  CoverageBreakdown
} from '../api/knowledgeTraceabilityApi';
import { useRouter } from '../../../hooks/useRouter';
import { getRequirementPriorityLabel, getRequirementTypeLabel } from '../utils/requirementMetadata';
import styles from './KnowledgeCoverageDashboard.module.css';

/**
 * Дашборд покрытия документации тестами
 */
export const KnowledgeCoverageDashboard: React.FC = () => {
  const navigate = useRouter().navigate;

  // Загрузка отчёта о покрытии
  const {
    data: coverageReport,
    isLoading: reportLoading,
    error: reportError,
    refetch: refetchReport
  } = useQuery<CoverageReport>({
    queryKey: ['coverage-report'],
    queryFn: getCoverageReport
  });

  // Загрузка пробелов в покрытии
  const {
    data: coverageGaps,
    isLoading: gapsLoading
  } = useQuery<CoverageGap[]>({
    queryKey: ['coverage-gaps'],
    queryFn: findCoverageGaps
  });

  // Загрузка приоритизации
  const {
    data: prioritizedPages,
    isLoading: prioritiesLoading
  } = useQuery<PrioritizedPage[]>({
    queryKey: ['coverage-priorities'],
    queryFn: prioritizeByRisk
  });

  const isLoading = reportLoading || gapsLoading || prioritiesLoading;

  // Рендер уровня покрытия
  const renderCoverageLevel = (level: string) => {
    const config: Record<string, { label: string; className: string; icon: React.ReactNode }> = {
      'HIGH': { label: 'Высокое', className: styles.levelHigh, icon: <CheckCircle size={16} /> },
      'MEDIUM': { label: 'Среднее', className: styles.levelMedium, icon: <Target size={16} /> },
      'LOW': { label: 'Низкое', className: styles.levelLow, icon: <AlertCircle size={16} /> },
      'NONE': { label: 'Нет', className: styles.levelNone, icon: <XCircle size={16} /> }
    };
    const c = config[level] || config['NONE'];
    return (
      <span className={`${styles.coverageLevel} ${c.className}`}>
        {c.icon}
        {c.label}
      </span>
    );
  };

  // Рендер приоритета
  const renderPriority = (priority: number) => {
    if (priority >= 3) {
      return <span className={`${styles.priority} ${styles.priorityHigh}`}>Критический</span>;
    } else if (priority >= 2) {
      return <span className={`${styles.priority} ${styles.priorityMedium}`}>Высокий</span>;
    } else if (priority >= 1) {
      <span className={`${styles.priority} ${styles.priorityLow}`}>Средний</span>;
    }
    return <span className={`${styles.priority} ${styles.priorityNone}`}>Низкий</span>;
  };

  const renderMetadataBadges = (requirementType?: string, requirementPriority?: string) => (
    <div className={styles.metadataBadges}>
      {requirementType && <span>{getRequirementTypeLabel(requirementType)}</span>}
      {requirementPriority && <span>{getRequirementPriorityLabel(requirementPriority)}</span>}
    </div>
  );

  const renderBreakdown = (items: CoverageBreakdown[] | undefined, labelForKey: (key: string) => string) => {
    const data = items || [];
    if (data.length === 0) {
      return (
        <div className={styles.emptySection}>
          <p>Нет классифицированных фрагментов</p>
        </div>
      );
    }

    return (
      <div className={styles.breakdownList}>
        {data.map(item => (
          <div key={item.key} className={styles.breakdownItem}>
            <div className={styles.breakdownHeader}>
              <span>{labelForKey(item.key)}</span>
              <strong>{(item.coverage * 100).toFixed(0)}%</strong>
            </div>
            <div className={styles.breakdownTrack}>
              <div className={styles.breakdownFill} style={{ width: `${item.coverage * 100}%` }} />
            </div>
            <div className={styles.breakdownMeta}>
              <span>{item.covered}/{item.total} покрыто</span>
              <span>{item.uncovered} без тестов</span>
            </div>
          </div>
        ))}
      </div>
    );
  };

  if (isLoading) {
    return (
      <div className={styles.loading}>
        <Loader2 className="animate-spin" size={24} />
        <span>Загрузка аналитики...</span>
      </div>
    );
  }

  if (reportError) {
    return (
      <div className={styles.error}>
        <AlertTriangle size={24} />
        <span>Ошибка загрузки данных</span>
        <button onClick={() => refetchReport()} className={styles.retryBtn}>
          <RefreshCw size={16} />
          Повторить
        </button>
      </div>
    );
  }

  const report = coverageReport;

  return (
    <div className={styles.dashboard}>
      {/* Заголовок */}
      <div className={styles.header}>
        <div className={styles.titleRow}>
          <BarChart3 size={24} />
          <h2 className={styles.title}>Аналитика покрытия</h2>
        </div>
        <button onClick={() => refetchReport()} className={styles.refreshBtn}>
          <RefreshCw size={16} />
          Обновить
        </button>
      </div>

      {/* Карточки статистики */}
      <div className={styles.statsGrid}>
        <div className={styles.statCard}>
          <div className={styles.statIcon}>
            <FileText size={20} />
          </div>
          <div className={styles.statContent}>
            <span className={styles.statValue}>{report?.totalPages || 0}</span>
            <span className={styles.statLabel}>Всего документов</span>
          </div>
        </div>

        <div className={styles.statCard}>
          <div className={styles.statIcon}>
            <CheckCircle size={20} className={styles.iconSuccess} />
          </div>
          <div className={styles.statContent}>
            <span className={styles.statValue}>{report?.coveredPages || 0}</span>
            <span className={styles.statLabel}>Покрыто тестами</span>
          </div>
        </div>

        <div className={styles.statCard}>
          <div className={styles.statIcon}>
            <XCircle size={20} className={styles.iconDanger} />
          </div>
          <div className={styles.statContent}>
            <span className={styles.statValue}>{report?.uncoveredPages || 0}</span>
            <span className={styles.statLabel}>Без покрытия</span>
          </div>
        </div>

        <div className={styles.statCard}>
          <div className={styles.statIcon}>
            <TrendingUp size={20} className={styles.iconInfo} />
          </div>
          <div className={styles.statContent}>
            <span className={styles.statValue}>
              {((report?.overallCoverage || 0) * 100).toFixed(1)}%
            </span>
            <span className={styles.statLabel}>Общее покрытие</span>
          </div>
          <div className={styles.progressBar}>
            <div
              className={styles.progressFill}
              style={{ width: `${(report?.overallCoverage || 0) * 100}%` }}
            />
          </div>
        </div>

        <div className={styles.statCard}>
          <div className={styles.statIcon}>
            <Brain size={20} className={styles.iconAi} />
          </div>
          <div className={styles.statContent}>
            <span className={styles.statValue}>
              {(report?.pageMetrics || [])
                .reduce((sum, m) => sum + m.aiGeneratedTestCases, 0)}
            </span>
            <span className={styles.statLabel}>AI-тестов</span>
          </div>
        </div>

        <div className={styles.statCard}>
          <div className={styles.statIcon}>
            <Target size={20} className={styles.iconWarning} />
          </div>
          <div className={styles.statContent}>
            <span className={styles.statValue}>
              {(report?.averageTestsPerPage || 0).toFixed(1)}
            </span>
            <span className={styles.statLabel}>Тестов/документ</span>
          </div>
        </div>
      </div>

      {/* Основной контент */}
      <div className={styles.contentGrid}>
        <div className={styles.section}>
          <h3 className={styles.sectionTitle}>
            <Target size={18} />
            Покрытие по типам требований
          </h3>
          <div className={styles.sectionContent}>
            {renderBreakdown(report?.coverageByRequirementType, getRequirementTypeLabel)}
          </div>
        </div>

        {/* Непокрытые документы */}
        <div className={styles.section}>
          <h3 className={styles.sectionTitle}>
            <XCircle size={18} />
            Непокрытые документы
          </h3>
          <div className={styles.sectionContent}>
            {coverageGaps && coverageGaps.length > 0 ? (
              <div className={styles.gapList}>
                {coverageGaps.slice(0, 10).map(gap => (
                  <div
                    key={gap.pageId}
                    className={styles.gapItem}
                    onClick={() => navigate(`/knowledge/${gap.pageId}`)}
                  >
                    <div className={styles.gapInfo}>
                      <span className={styles.gapTitle}>{gap.pageTitle}</span>
                      {renderMetadataBadges(gap.requirementType, gap.requirementPriority)}
                      <span className={styles.gapReason}>{gap.reason}</span>
                    </div>
                    {renderPriority(gap.priority)}
                  </div>
                ))}
              </div>
            ) : (
              <div className={styles.emptySection}>
                <CheckCircle size={32} />
                <p>Все документы покрыты тестами!</p>
              </div>
            )}
          </div>
        </div>

        {/* Приоритизация по рискам */}
        <div className={styles.section}>
          <h3 className={styles.sectionTitle}>
            <AlertCircle size={18} />
            Приоритизация по рискам
          </h3>
          <div className={styles.sectionContent}>
            {prioritizedPages && prioritizedPages.length > 0 ? (
              <div className={styles.priorityList}>
                {prioritizedPages.slice(0, 10).map(page => (
                  <div
                    key={page.pageId}
                    className={styles.priorityItem}
                    onClick={() => navigate(`/knowledge/${page.pageId}`)}
                  >
                    <div className={styles.priorityInfo}>
                      <span className={styles.priorityTitle}>{page.pageTitle}</span>
                      {renderMetadataBadges(page.requirementType, page.requirementPriority)}
                      <div className={styles.riskFactors}>
                        {page.riskFactors.map((factor, i) => (
                          <span key={i} className={styles.riskFactor}>{factor}</span>
                        ))}
                      </div>
                    </div>
                    <div className={styles.priorityRight}>
                      <div className={styles.riskScore}>
                        Риск: {(page.riskScore * 100).toFixed(0)}%
                      </div>
                      {renderPriority(page.priority)}
                    </div>
                  </div>
                ))}
              </div>
            ) : (
              <div className={styles.emptySection}>
                <CheckCircle size={32} />
                <p>Риски не выявлены</p>
              </div>
            )}
          </div>
        </div>
      </div>

      {/* Документы с низким покрытием */}
      {report?.topLowCoveragePages && report.topLowCoveragePages.length > 0 && (
        <div className={styles.lowCoverageSection}>
          <h3 className={styles.sectionTitle}>
            <TrendingUp size={18} />
            Документы с низким покрытием
          </h3>
          <div className={styles.lowCoverageGrid}>
            {report.topLowCoveragePages.map(page => (
              <div
                key={page.pageId}
                className={styles.lowCoverageCard}
                onClick={() => navigate(`/knowledge/${page.pageId}`)}
              >
                <div className={styles.lowCoverageHeader}>
                  <span className={styles.lowCoverageTitle}>{page.pageTitle}</span>
                  {renderCoverageLevel(page.coverageLevel)}
                </div>
                {renderMetadataBadges(page.requirementType, page.requirementPriority)}
                <div className={styles.lowCoverageStats}>
                  <span>{page.totalTestCases} тестов</span>
                  <span>{(page.coverageScore * 100).toFixed(0)}% покрытие</span>
                </div>
              </div>
            ))}
          </div>
        </div>
      )}
    </div>
  );
};

export default KnowledgeCoverageDashboard;
