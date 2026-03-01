import React, { useState } from 'react';
import {
  FiLayers, FiCopy, FiGitMerge, FiEye, FiChevronDown,
  FiChevronRight, FiAlertCircle, FiCheckCircle
} from 'react-icons/fi';
import styles from './ClusteringResultView.module.css';

export interface Cluster {
  clusterId: string;
  clusterName: string;
  clusterTheme: string;
  testCaseIds: string[];
  representativeTestId: string;
  similarityScore: number;
  recommendation: string;
}

export interface PotentialDuplicate {
  testCaseId1: string;
  testCaseId2: string;
  similarityScore: number;
  reason: string;
  action: 'MERGE' | 'KEEP_BOTH' | 'REVIEW';
}

export interface ClusteringData {
  clusters: Cluster[];
  potentialDuplicates: PotentialDuplicate[];
  clustersCount: number;
  potentialDuplicatesCount: number;
  optimizationPotential: number;
  recommendations: string[];
}

interface ClusteringResultViewProps {
  data: ClusteringData;
  onViewTestCase?: (id: string) => void;
  onMergeTestCases?: (id1: string, id2: string) => void;
  onReviewDuplicate?: (id1: string, id2: string) => void;
}

const getActionIcon = (action: string) => {
  switch (action) {
    case 'MERGE': return <FiGitMerge />;
    case 'KEEP_BOTH': return <FiCheckCircle />;
    case 'REVIEW': return <FiEye />;
    default: return null;
  }
};

const getActionLabel = (action: string): string => {
  switch (action) {
    case 'MERGE': return 'Объединить';
    case 'KEEP_BOTH': return 'Оставить оба';
    case 'REVIEW': return 'Требует проверки';
    default: return action;
  }
};

const getActionClass = (action: string): string => {
  switch (action) {
    case 'MERGE': return styles.merge;
    case 'KEEP_BOTH': return styles.keepBoth;
    case 'REVIEW': return styles.review;
    default: return '';
  }
};

export const ClusteringResultView: React.FC<ClusteringResultViewProps> = ({
  data,
  onViewTestCase,
  onMergeTestCases,
  onReviewDuplicate
}) => {
  const [expandedClusters, setExpandedClusters] = useState<Set<string>>(new Set());
  const [activeTab, setActiveTab] = useState<'clusters' | 'duplicates'>('clusters');

  const toggleCluster = (clusterId: string) => {
    setExpandedClusters(prev => {
      const next = new Set(prev);
      if (next.has(clusterId)) {
        next.delete(clusterId);
      } else {
        next.add(clusterId);
      }
      return next;
    });
  };

  const getSimilarityColor = (score: number): string => {
    if (score >= 0.8) return styles.highSimilarity;
    if (score >= 0.6) return styles.mediumSimilarity;
    return styles.lowSimilarity;
  };

  return (
    <div className={styles.container}>
      {/* Header Stats */}
      <div className={styles.header}>
        <div className={styles.statCard}>
          <div className={styles.statIcon}>
            <FiLayers />
          </div>
          <div className={styles.statContent}>
            <span className={styles.statValue}>{data.clustersCount}</span>
            <span className={styles.statLabel}>Кластеров</span>
          </div>
        </div>
        <div className={styles.statCard}>
          <div className={styles.statIcon}>
            <FiCopy />
          </div>
          <div className={styles.statContent}>
            <span className={styles.statValue}>{data.potentialDuplicatesCount}</span>
            <span className={styles.statLabel}>Дубликатов</span>
          </div>
        </div>
        <div className={styles.statCard}>
          <div className={styles.statIcon}>
            <FiCheckCircle />
          </div>
          <div className={styles.statContent}>
            <span className={styles.statValue}>{data.optimizationPotential}%</span>
            <span className={styles.statLabel}>Оптимизация</span>
          </div>
        </div>
      </div>

      {/* Tabs */}
      <div className={styles.tabs}>
        <button
          className={`${styles.tab} ${activeTab === 'clusters' ? styles.active : ''}`}
          onClick={() => setActiveTab('clusters')}
        >
          <FiLayers /> Кластеры ({data.clusters.length})
        </button>
        <button
          className={`${styles.tab} ${activeTab === 'duplicates' ? styles.active : ''}`}
          onClick={() => setActiveTab('duplicates')}
        >
          <FiCopy /> Дубликаты ({data.potentialDuplicates.length})
        </button>
      </div>

      {/* Clusters Tab */}
      {activeTab === 'clusters' && (
        <div className={styles.clustersList}>
          {data.clusters.map((cluster) => {
            const isExpanded = expandedClusters.has(cluster.clusterId);
            
            return (
              <div key={cluster.clusterId} className={styles.clusterCard}>
                <div 
                  className={styles.clusterHeader}
                  onClick={() => toggleCluster(cluster.clusterId)}
                >
                  <div className={styles.clusterTitle}>
                    <span className={styles.expandIcon}>
                      {isExpanded ? <FiChevronDown /> : <FiChevronRight />}
                    </span>
                    <span className={styles.clusterName}>{cluster.clusterName}</span>
                    <span className={styles.clusterCount}>
                      {cluster.testCaseIds.length} тест-кейсов
                    </span>
                  </div>
                  <div className={styles.clusterScore}>
                    <div 
                      className={`${styles.similarityBar} ${getSimilarityColor(cluster.similarityScore)}`}
                      style={{ width: `${cluster.similarityScore * 100}%` }}
                    />
                    <span className={styles.similarityValue}>
                      {Math.round(cluster.similarityScore * 100)}%
                    </span>
                  </div>
                </div>
                
                {isExpanded && (
                  <div className={styles.clusterContent}>
                    <div className={styles.clusterTheme}>
                      <strong>Тема:</strong> {cluster.clusterTheme}
                    </div>
                    <div className={styles.clusterRecommendation}>
                      <FiAlertCircle /> {cluster.recommendation}
                    </div>
                    <div className={styles.testCasesList}>
                      <strong>Тест-кейсы:</strong>
                      <div className={styles.testCaseIds}>
                        {cluster.testCaseIds.map((id) => (
                          <button
                            key={id}
                            className={`${styles.testCaseId} ${id === cluster.representativeTestId ? styles.representative : ''}`}
                            onClick={() => onViewTestCase?.(id)}
                            title={id === cluster.representativeTestId ? 'Представитель кластера' : ''}
                          >
                            {id.slice(0, 8)}
                            {id === cluster.representativeTestId && (
                              <span className={styles.representativeBadge}>★</span>
                            )}
                          </button>
                        ))}
                      </div>
                    </div>
                  </div>
                )}
              </div>
            );
          })}
        </div>
      )}

      {/* Duplicates Tab */}
      {activeTab === 'duplicates' && (
        <div className={styles.duplicatesList}>
          {data.potentialDuplicates.length === 0 ? (
            <div className={styles.emptyState}>
              <FiCheckCircle className={styles.emptyIcon} />
              <p>Потенциальные дубликаты не найдены</p>
            </div>
          ) : (
            data.potentialDuplicates.map((dup, index) => (
              <div key={index} className={styles.duplicateCard}>
                <div className={styles.duplicateHeader}>
                  <div className={styles.duplicateScore}>
                    <div 
                      className={`${styles.scoreBar} ${getSimilarityColor(dup.similarityScore)}`}
                      style={{ width: `${dup.similarityScore * 100}%` }}
                    />
                    <span>{Math.round(dup.similarityScore * 100)}% схожести</span>
                  </div>
                  <span className={`${styles.actionBadge} ${getActionClass(dup.action)}`}>
                    {getActionIcon(dup.action)}
                    {getActionLabel(dup.action)}
                  </span>
                </div>
                
                <div className={styles.duplicateTestCases}>
                  <button
                    className={styles.testCaseButton}
                    onClick={() => onViewTestCase?.(dup.testCaseId1)}
                  >
                    {dup.testCaseId1.slice(0, 8)}
                  </button>
                  <span className={styles.arrow}>↔</span>
                  <button
                    className={styles.testCaseButton}
                    onClick={() => onViewTestCase?.(dup.testCaseId2)}
                  >
                    {dup.testCaseId2.slice(0, 8)}
                  </button>
                </div>
                
                <div className={styles.duplicateReason}>
                  {dup.reason}
                </div>
                
                <div className={styles.duplicateActions}>
                  {dup.action === 'MERGE' && onMergeTestCases && (
                    <button
                      className={styles.actionButton}
                      onClick={() => onMergeTestCases(dup.testCaseId1, dup.testCaseId2)}
                    >
                      <FiGitMerge /> Объединить
                    </button>
                  )}
                  {dup.action === 'REVIEW' && onReviewDuplicate && (
                    <button
                      className={styles.actionButton}
                      onClick={() => onReviewDuplicate(dup.testCaseId1, dup.testCaseId2)}
                    >
                      <FiEye /> Проверить
                    </button>
                  )}
                </div>
              </div>
            ))
          )}
        </div>
      )}

      {/* Recommendations */}
      {data.recommendations.length > 0 && (
        <div className={styles.recommendations}>
          <h4 className={styles.recommendationsTitle}>Рекомендации</h4>
          <ul className={styles.recommendationsList}>
            {data.recommendations.map((rec, index) => (
              <li key={index}>{rec}</li>
            ))}
          </ul>
        </div>
      )}
    </div>
  );
};

export default ClusteringResultView;