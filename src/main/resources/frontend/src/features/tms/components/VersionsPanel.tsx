import React, { useState } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { History, RotateCcw, GitCompare, Loader2, Clock, User, ChevronDown, ChevronRight, FileText } from 'lucide-react';
import * as api from '../api/testCaseVersionApi';
import { confirmAction } from '@/components/confirmation/confirmAction';
import { TestCaseVersion, TestCaseStatusLabels, PriorityLabels, TestTypeLabels } from '../types';
import styles from './VersionsPanel.module.css';

interface VersionsPanelProps {
  testCaseId: string;
}

export const VersionsPanel: React.FC<VersionsPanelProps> = ({ testCaseId }) => {
  const queryClient = useQueryClient();
  const [selectedVersion, setSelectedVersion] = useState<TestCaseVersion | null>(null);
  const [compareMode, setCompareMode] = useState(false);
  const [compareFrom, setCompareFrom] = useState<number | null>(null);
  const [compareTo, setCompareTo] = useState<number | null>(null);
  const [expandedVersions, setExpandedVersions] = useState<Set<string>>(new Set());

  // Fetch versions
  const { data: versions = [], isLoading } = useQuery({
    queryKey: ['testCaseVersions', testCaseId],
    queryFn: () => api.getVersions(testCaseId),
    enabled: !!testCaseId,
  });

  // Compare versions result
  const { data: comparison, refetch: runComparison, isFetching: isComparing } = useQuery({
    queryKey: ['versionComparison', testCaseId, compareFrom, compareTo],
    queryFn: () => {
      if (compareFrom === null || compareTo === null) return null;
      return api.compareVersions(testCaseId, compareFrom, compareTo);
    },
    enabled: compareFrom !== null && compareTo !== null,
  });

  // Restore version mutation
  const restoreMutation = useMutation({
    mutationFn: (versionNumber: number) => api.restoreVersion(testCaseId, versionNumber),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['testCaseVersions', testCaseId] });
      queryClient.invalidateQueries({ queryKey: ['testCase', testCaseId] });
    },
  });

  const formatDate = (dateStr: string) => {
    return new Date(dateStr).toLocaleDateString('ru-RU', {
      day: '2-digit',
      month: '2-digit',
      year: 'numeric',
      hour: '2-digit',
      minute: '2-digit',
    });
  };

  const toggleVersion = (id: string) => {
    const newExpanded = new Set(expandedVersions);
    if (newExpanded.has(id)) {
      newExpanded.delete(id);
    } else {
      newExpanded.add(id);
    }
    setExpandedVersions(newExpanded);
  };

  const handleCompare = () => {
    if (compareFrom !== null && compareTo !== null) {
      runComparison();
    }
  };

  if (isLoading) {
    return (
      <div className={styles.loading}>
        <Loader2 className={styles.spinner} size={24} />
        <span>Загрузка версий...</span>
      </div>
    );
  }

  return (
    <div className={styles.container}>
      {/* Header */}
      <div className={styles.header}>
        <div className={styles.headerLeft}>
          <History size={20} />
          <h3 className={styles.title}>История версий</h3>
          <span className={styles.count}>{versions.length}</span>
        </div>
        <button
          className={`${styles.compareButton} ${compareMode ? styles.active : ''}`}
          onClick={() => {
            setCompareMode(!compareMode);
            setCompareFrom(null);
            setCompareTo(null);
          }}
        >
          <GitCompare size={16} />
          {compareMode ? 'Отменить сравнение' : 'Сравнить версии'}
        </button>
      </div>

      {/* Compare Mode Controls */}
      {compareMode && (
        <div className={styles.compareControls}>
          <div className={styles.compareSelect}>
            <label>Версия 1:</label>
            <select
              value={compareFrom || ''}
              onChange={(e) => setCompareFrom(Number(e.target.value) || null)}
            >
              <option value="">Выберите...</option>
              {versions.map((v) => (
                <option key={v.id} value={v.versionNumber}>
                  v{v.versionNumber}
                </option>
              ))}
            </select>
          </div>
          <div className={styles.compareSelect}>
            <label>Версия 2:</label>
            <select
              value={compareTo || ''}
              onChange={(e) => setCompareTo(Number(e.target.value) || null)}
            >
              <option value="">Выберите...</option>
              {versions.map((v) => (
                <option key={v.id} value={v.versionNumber}>
                  v{v.versionNumber}
                </option>
              ))}
            </select>
          </div>
          <button
            className={styles.runCompareButton}
            onClick={handleCompare}
            disabled={compareFrom === null || compareTo === null || isComparing}
          >
            {isComparing ? 'Сравнение...' : 'Сравнить'}
          </button>
        </div>
      )}

      {/* Comparison Result */}
      {comparison && (
        <div className={styles.comparisonResult}>
          <h4>Изменения между v{compareFrom} и v{compareTo}</h4>
          <div className={styles.diffList}>
            {comparison.diff?.map((change: { field: string; oldValue: unknown; newValue: unknown }, index: number) => (
              <div key={index} className={styles.diffItem}>
                <span className={styles.diffField}>{change.field}:</span>
                <div className={styles.diffValues}>
                  <span className={styles.oldValue}>{String(change.oldValue)}</span>
                  <span className={styles.arrow}>→</span>
                  <span className={styles.newValue}>{String(change.newValue)}</span>
                </div>
              </div>
            ))}
            {(!comparison.diff || comparison.diff.length === 0) && (
              <p className={styles.noChanges}>Нет различий между версиями</p>
            )}
          </div>
        </div>
      )}

      {/* Versions Timeline */}
      <div className={styles.versionsTimeline}>
        {versions.length === 0 ? (
          <div className={styles.emptyState}>
            <History size={32} className={styles.emptyIcon} />
            <p>Нет версий</p>
            <p className={styles.emptyHint}>История версий появится после редактирования</p>
          </div>
        ) : (
          versions.map((version, index) => (
            <div
              key={version.id}
              className={`${styles.versionItem} ${index === 0 ? styles.current : ''}`}
            >
              {/* Version Header */}
              <div className={styles.versionHeader} onClick={() => toggleVersion(version.id)}>
                <div className={styles.versionIndicator}>
                  {expandedVersions.has(version.id) ? (
                    <ChevronDown size={16} />
                  ) : (
                    <ChevronRight size={16} />
                  )}
                </div>
                <div className={styles.versionNumber}>v{version.versionNumber}</div>
                <div className={styles.versionTitle}>{version.title}</div>
                {index === 0 && <span className={styles.currentBadge}>Текущая</span>}
              </div>

              {/* Version Meta */}
              <div className={styles.versionMeta}>
                <div className={styles.metaItem}>
                  <Clock size={14} />
                  <span>{formatDate(version.changedAt)}</span>
                </div>
                <div className={styles.metaItem}>
                  <User size={14} />
                  <span>{version.changedBy}</span>
                </div>
                {version.changeReason && (
                  <span className={styles.changeReason}>{version.changeReason}</span>
                )}
              </div>

              {/* Expanded Content */}
              {expandedVersions.has(version.id) && (
                <div className={styles.versionContent}>
                  <div className={styles.contentGrid}>
                    <div className={styles.contentItem}>
                      <label>Статус:</label>
                      <span>{TestCaseStatusLabels[version.status]}</span>
                    </div>
                    <div className={styles.contentItem}>
                      <label>Приоритет:</label>
                      <span>{PriorityLabels[version.priority]}</span>
                    </div>
                    <div className={styles.contentItem}>
                      <label>Тип:</label>
                      <span>{TestTypeLabels[version.type]}</span>
                    </div>
                    {version.description && (
                      <div className={styles.contentItemFull}>
                        <label>Описание:</label>
                        <p>{version.description}</p>
                      </div>
                    )}
                    {version.preconditions && (
                      <div className={styles.contentItemFull}>
                        <label>Предусловия:</label>
                        <p>{version.preconditions}</p>
                      </div>
                    )}
                    {version.steps.length > 0 && (
                      <div className={styles.contentItemFull}>
                        <label>Шаги:</label>
                        <ol className={styles.stepsList}>
                          {version.steps.map((step, i) => (
                            <li key={i}>
                              <strong>{step.action}</strong>
                              {step.expectedResult && (
                                <span className={styles.stepResult}>
                                  → {step.expectedResult}
                                </span>
                              )}
                            </li>
                          ))}
                        </ol>
                      </div>
                    )}
                    {version.expectedResult && (
                      <div className={styles.contentItemFull}>
                        <label>Ожидаемый результат:</label>
                        <p>{version.expectedResult}</p>
                      </div>
                    )}
                    {version.tags && version.tags.length > 0 && (
                      <div className={styles.contentItemFull}>
                        <label>Теги:</label>
                        <div className={styles.tagsList}>
                          {version.tags.map((tag, i) => (
                            <span key={i} className={styles.tag}>{tag}</span>
                          ))}
                        </div>
                      </div>
                    )}
                  </div>

                  {/* Actions */}
                  {index !== 0 && (
                    <div className={styles.versionActions}>
                      <button
                        className={styles.restoreButton}
                        onClick={async () => {
                          if (await confirmAction(`Восстановить версию v${version.versionNumber}?`)) {
                            restoreMutation.mutate(version.versionNumber);
                          }
                        }}
                        disabled={restoreMutation.isPending}
                      >
                        <RotateCcw size={14} />
                        {restoreMutation.isPending ? 'Восстановление...' : 'Восстановить'}
                      </button>
                    </div>
                  )}
                </div>
              )}
            </div>
          ))
        )}
      </div>
    </div>
  );
};

export default VersionsPanel;
