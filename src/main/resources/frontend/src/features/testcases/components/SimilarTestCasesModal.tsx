import React from 'react';
import { X, AlertTriangle, Copy, GitMerge, ExternalLink } from 'lucide-react';
import { Button } from './shared';
import { SimilarTestCase } from '../api/testCaseApi';
import sharedStyles from '../pages/styles/shared.module.css';
import styles from './SimilarTestCasesModal.module.css';

interface SimilarTestCasesModalProps {
  isOpen: boolean;
  onClose: () => void;
  similarCases: SimilarTestCase[];
  currentTestCaseTitle: string;
  onViewTestCase: (id: string) => void;
  onMergeTestCases?: (sourceId: string, targetId: string) => void;
  isLoading?: boolean;
}

const getCategoryLabel = (category: string): string => {
  switch (category) {
    case 'EXACT_DUPLICATE': return 'Точная копия';
    case 'SEMANTIC_DUPLICATE': return 'Семантический дубликат';
    case 'HIGHLY_SIMILAR': return 'Высокая схожесть';
    case 'SIMILAR': return 'Похожий';
    case 'RELATED': return 'Связанный';
    default: return category;
  }
};

const getCategoryClass = (category: string): string => {
  switch (category) {
    case 'EXACT_DUPLICATE': return styles.exactDuplicate;
    case 'SEMANTIC_DUPLICATE': return styles.semanticDuplicate;
    case 'HIGHLY_SIMILAR': return styles.highlySimilar;
    case 'SIMILAR': return styles.similar;
    case 'RELATED': return styles.related;
    default: return '';
  }
};

export const SimilarTestCasesModal: React.FC<SimilarTestCasesModalProps> = ({
  isOpen,
  onClose,
  similarCases,
  currentTestCaseTitle,
  onViewTestCase,
  onMergeTestCases,
  isLoading
}) => {
  if (!isOpen) return null;

  const duplicates = similarCases.filter(
    c => c.category === 'EXACT_DUPLICATE' || c.category === 'SEMANTIC_DUPLICATE'
  );

  return (
    <div className={styles.overlay} onClick={onClose}>
      <div className={styles.modal} onClick={e => e.stopPropagation()}>
        {/* Header */}
        <div className={styles.header}>
          <div>
            <h3 className={styles.title}>
              <AlertTriangle size={20} className={styles.warningIcon} />
              Похожие тест-кейсы
            </h3>
            <p className={styles.subtitle}>
              Для: <strong>{currentTestCaseTitle}</strong>
            </p>
          </div>
          <Button variant="ghost" size="small" onClick={onClose} icon={<X size={18} />}>
            Закрыть
          </Button>
        </div>

        {/* Stats */}
        <div className={styles.stats}>
          <div className={styles.statItem}>
            <span className={styles.statValue}>{similarCases.length}</span>
            <span className={styles.statLabel}>Найдено</span>
          </div>
          <div className={`${styles.statItem} ${duplicates.length > 0 ? styles.duplicateStat : ''}`}>
            <span className={styles.statValue}>{duplicates.length}</span>
            <span className={styles.statLabel}>Дубликатов</span>
          </div>
        </div>

        {/* Warning for duplicates */}
        {duplicates.length > 0 && (
          <div className={styles.duplicateWarning}>
            <AlertTriangle size={16} />
            <span>Обнаружены потенциальные дубликаты. Рекомендуется проверить и объединить.</span>
          </div>
        )}

        {/* List */}
        <div className={styles.list}>
          {isLoading ? (
            <div className={styles.loading}>Поиск похожих тест-кейсов...</div>
          ) : similarCases.length === 0 ? (
            <div className={styles.empty}>
              Похожие тест-кейсы не найдены
            </div>
          ) : (
            similarCases.map((testCase, index) => (
              <div
                key={testCase.id}
                className={`${styles.item} ${getCategoryClass(testCase.category)}`}
              >
                <div className={styles.itemHeader}>
                  <div className={styles.itemNumber}>#{index + 1}</div>
                  <div className={styles.itemScore}>
                    {Math.round(testCase.similarityScore * 100)}%
                  </div>
                  <div className={`${styles.itemCategory} ${getCategoryClass(testCase.category)}`}>
                    {getCategoryLabel(testCase.category)}
                  </div>
                </div>

                <div className={styles.itemTitle}>{testCase.title}</div>

                {testCase.reasoning && (
                  <div className={styles.itemReasoning}>
                    {testCase.reasoning}
                  </div>
                )}

                <div className={styles.itemActions}>
                  <Button
                    variant="ghost"
                    size="small"
                    onClick={() => onViewTestCase(testCase.id)}
                    icon={<ExternalLink size={14} />}
                  >
                    Открыть
                  </Button>

                  {(testCase.category === 'EXACT_DUPLICATE' || testCase.category === 'SEMANTIC_DUPLICATE') && onMergeTestCases && (
                    <Button
                      variant="secondary"
                      size="small"
                      onClick={() => onMergeTestCases?.(testCase.id, testCase.id)}
                      icon={<GitMerge size={14} />}
                    >
                      Объединить
                    </Button>
                  )}

                  <Button
                    variant="ghost"
                    size="small"
                    icon={<Copy size={14} />}
                    title="Копировать ID"
                    onClick={() => navigator.clipboard.writeText(testCase.id)}
                  >
                    ID
                  </Button>
                </div>
              </div>
            ))
          )}
        </div>

        {/* Footer */}
        <div className={styles.footer}>
          <Button variant="secondary" onClick={onClose}>
            Закрыть
          </Button>
        </div>
      </div>
    </div>
  );
};

export default SimilarTestCasesModal;
