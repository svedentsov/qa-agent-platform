import React from 'react';
import { useKnowledgeTraceability } from '../api/useKnowledgeTraceability';
import { confirmAction } from '@/components/confirmation/confirmAction';
import styles from './KnowledgeTestCoverageIndicator.module.css';

interface KnowledgeTestCoverageIndicatorProps {
  knowledgePageId: string;
  showDetails?: boolean;
  onViewRelations?: () => void;
}

/**
 * Компонент для отображения индикатора покрытия документа тест-кейсами
 */
export const KnowledgeTestCoverageIndicator: React.FC<KnowledgeTestCoverageIndicatorProps> = ({
  knowledgePageId,
  showDetails = false,
  onViewRelations,
}) => {
  const { testCaseCount, loading, error, refreshTestCaseCount } = useKnowledgeTraceability(knowledgePageId);

  const getCoverageLevel = (count: number): { level: string; color: string } => {
    if (count === 0) return { level: 'no-coverage', color: '#dc3545' };
    if (count <= 2) return { level: 'low', color: '#ffc107' };
    if (count <= 5) return { level: 'medium', color: '#17a2b8' };
    return { level: 'high', color: '#28a745' };
  };

  const coverage = getCoverageLevel(testCaseCount);

  const handleRefresh = (e: React.MouseEvent) => {
    e.stopPropagation();
    refreshTestCaseCount();
  };

  if (loading && testCaseCount === 0) {
    return (
      <div className={styles.container}>
        <span className={styles.loading}>Загрузка...</span>
      </div>
    );
  }

  if (error) {
    return (
      <div className={styles.container}>
        <span className={styles.error}>Ошибка загрузки</span>
        <button onClick={handleRefresh} className={styles.retryButton}>
          Повторить
        </button>
      </div>
    );
  }

  return (
    <div className={styles.container} onClick={onViewRelations}>
      <div className={styles.indicator}>
        <div 
          className={styles.dot} 
          style={{ backgroundColor: coverage.color }}
          title={`Покрытие: ${coverage.level}`}
        />
        <span className={styles.count}>
          {testCaseCount} тест{testCaseCount === 1 ? '' : testCaseCount > 1 && testCaseCount < 5 ? 'а' : 'ов'}
        </span>
      </div>
      
      {showDetails && (
        <div className={styles.details}>
          {testCaseCount === 0 ? (
            <span className={styles.noCoverage}>Нет связанных тестов</span>
          ) : (
            <span className={styles.hasCoverage}>
              Документ покрыт {testCaseCount} тест{testCaseCount === 1 ? 'ом' : 'ами'}
            </span>
          )}
        </div>
      )}
    </div>
  );
};

/**
 * Компонент для отображения детального списка связей
 */
interface KnowledgeTestRelationsListProps {
  knowledgePageId: string;
  onRemoveRelation?: (relationId: string) => void;
}

export const KnowledgeTestRelationsList: React.FC<KnowledgeTestRelationsListProps> = ({
  knowledgePageId,
  onRemoveRelation,
}) => {
  const { linkedTestCases, loading, error, removeRelation } = useKnowledgeTraceability(knowledgePageId);

  const handleRemove = async (relationId: string) => {
    if (await confirmAction('Удалить связь с этим тест-кейсом?')) {
      await removeRelation(relationId);
      onRemoveRelation?.(relationId);
    }
  };

  if (loading) {
    return <div className={styles.loading}>Загрузка связей...</div>;
  }

  if (error) {
    return <div className={styles.error}>Ошибка: {error}</div>;
  }

  if (linkedTestCases.length === 0) {
    return (
      <div className={styles.empty}>
        <p>Нет связанных тест-кейсов</p>
        <p className={styles.hint}>Сгенерируйте тесты из документа или свяжите существующие</p>
      </div>
    );
  }

  return (
    <div className={styles.relationsList}>
      <h4>Связанные тест-кейсы ({linkedTestCases.length})</h4>
      <ul>
        {linkedTestCases.map(({ relation, testCase }) => (
          <li key={relation.id} className={styles.relationItem}>
            <div className={styles.relationInfo}>
              <span className={styles.testCaseTitle}>{testCase.title}</span>
              <span className={styles.relationType}>
                {relation.relationType === 'covers' && '📋 Покрывает'}
                {relation.relationType === 'validates' && '✅ Валидирует'}
                {relation.relationType === 'references' && '📎 Ссылается'}
                {relation.relationType === 'depends_on' && '🔗 Зависит от'}
              </span>
              {relation.createdByAi && (
                <span className={styles.aiBadge} title="Создано ИИ">🤖</span>
              )}
              {relation.confidenceScore > 0 && (
                <span className={styles.confidence}>
                  {Math.round(relation.confidenceScore * 100)}%
                </span>
              )}
            </div>
            <div className={styles.relationActions}>
              <a 
                href={`../tms/${testCase.id}`}
                className={styles.viewLink}
                target="_blank"
                rel="noopener noreferrer"
              >
                Открыть
              </a>
              <button 
                onClick={() => handleRemove(relation.id)}
                className={styles.removeButton}
                title="Удалить связь"
              >
                ✕
              </button>
            </div>
          </li>
        ))}
      </ul>
    </div>
  );
};
