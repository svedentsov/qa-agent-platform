import React, { useState } from 'react';
import {
  FiFileText, FiCheck, FiX, FiChevronDown, FiChevronRight,
  FiPlus, FiSave, FiEye, FiLayers
} from 'react-icons/fi';
import styles from './GeneratedTestCasesResult.module.css';

export interface GeneratedTestCaseStep {
  action: string;
  testData?: string;
  expectedResult?: string;
}

export interface GeneratedTestCase {
  title: string;
  description?: string;
  type: 'POSITIVE' | 'NEGATIVE' | 'EDGE_CASE';
  priority: 'HIGH' | 'MEDIUM' | 'LOW';
  preconditions?: string;
  steps: GeneratedTestCaseStep[];
  expectedResult: string;
  tags?: string[];
  estimatedDuration?: number;
  automationPotential?: 'HIGH' | 'MEDIUM' | 'LOW' | 'NONE';
  relatedRequirements?: string[];
  projectId?: string;
  sourceId?: string;
  generatedBy: string;
  generatedAt: string;
  status: string;
}

interface GeneratedTestCasesResultProps {
  testCases: GeneratedTestCase[];
  onSave?: (testCases: GeneratedTestCase[]) => void;
  onSaveSingle?: (testCase: GeneratedTestCase) => void;
  onViewDetails?: (testCase: GeneratedTestCase) => void;
  onEdit?: (testCase: GeneratedTestCase) => void;
}

const getTypeClass = (type: string): string => {
  switch (type) {
    case 'POSITIVE': return styles.positive;
    case 'NEGATIVE': return styles.negative;
    case 'EDGE_CASE': return styles.edgeCase;
    default: return '';
  }
};

const getTypeLabel = (type: string): string => {
  switch (type) {
    case 'POSITIVE': return 'Позитивный';
    case 'NEGATIVE': return 'Негативный';
    case 'EDGE_CASE': return 'Граничный';
    default: return type;
  }
};

const getPriorityClass = (priority: string): string => {
  switch (priority) {
    case 'HIGH': return styles.high;
    case 'MEDIUM': return styles.medium;
    case 'LOW': return styles.low;
    default: return '';
  }
};

const getPriorityLabel = (priority: string): string => {
  switch (priority) {
    case 'HIGH': return 'Высокий';
    case 'MEDIUM': return 'Средний';
    case 'LOW': return 'Низкий';
    default: return priority;
  }
};

const getAutomationClass = (potential: string): string => {
  switch (potential) {
    case 'HIGH': return styles.automationHigh;
    case 'MEDIUM': return styles.automationMedium;
    case 'LOW': return styles.automationLow;
    case 'NONE': return styles.automationNone;
    default: return '';
  }
};

const getAutomationLabel = (potential: string): string => {
  switch (potential) {
    case 'HIGH': return 'Высокий';
    case 'MEDIUM': return 'Средний';
    case 'LOW': return 'Низкий';
    case 'NONE': return 'Нет';
    default: return potential;
  }
};

export const GeneratedTestCasesResult: React.FC<GeneratedTestCasesResultProps> = ({
  testCases,
  onSave,
  onSaveSingle,
  onViewDetails,
  onEdit
}) => {
  const [expandedTests, setExpandedTests] = useState<Set<number>>(new Set());
  const [selectedTests, setSelectedTests] = useState<Set<number>>(new Set());

  const toggleTest = (index: number) => {
    setExpandedTests(prev => {
      const next = new Set(prev);
      if (next.has(index)) {
        next.delete(index);
      } else {
        next.add(index);
      }
      return next;
    });
  };

  const toggleSelect = (index: number) => {
    setSelectedTests(prev => {
      const next = new Set(prev);
      if (next.has(index)) {
        next.delete(index);
      } else {
        next.add(index);
      }
      return next;
    });
  };

  const selectAll = () => {
    if (selectedTests.size === testCases.length) {
      setSelectedTests(new Set());
    } else {
      setSelectedTests(new Set(testCases.map((_, i) => i)));
    }
  };

  const handleSaveSelected = () => {
    const selected = testCases.filter((_, i) => selectedTests.has(i));
    onSave?.(selected);
  };

  // Summary stats
  const positiveCount = testCases.filter(tc => tc.type === 'POSITIVE').length;
  const negativeCount = testCases.filter(tc => tc.type === 'NEGATIVE').length;
  const edgeCaseCount = testCases.filter(tc => tc.type === 'EDGE_CASE').length;

  return (
    <div className={styles.container}>
      {/* Header Stats */}
      <div className={styles.header}>
        <div className={styles.titleSection}>
          <h3 className={styles.title}>
            <FiFileText /> Сгенерированные тест-кейсы
          </h3>
          <span className={styles.count}>{testCases.length} тест-кейсов</span>
        </div>
        <div className={styles.typeStats}>
          <span className={`${styles.typeStat} ${styles.positive}`}>
            <FiCheck /> {positiveCount} позитивных
          </span>
          <span className={`${styles.typeStat} ${styles.negative}`}>
            <FiX /> {negativeCount} негативных
          </span>
          <span className={`${styles.typeStat} ${styles.edgeCase}`}>
            <FiLayers /> {edgeCaseCount} граничных
          </span>
        </div>
      </div>

      {/* Actions Bar */}
      <div className={styles.actionsBar}>
        <label className={styles.selectAll}>
          <input
            type="checkbox"
            checked={selectedTests.size === testCases.length && testCases.length > 0}
            onChange={selectAll}
          />
          <span>Выбрать все</span>
        </label>
        <span className={styles.selectedCount}>
          Выбрано: {selectedTests.size}
        </span>
        {onSave && selectedTests.size > 0 && (
          <button className={styles.saveButton} onClick={handleSaveSelected}>
            <FiSave /> Сохранить выбранные ({selectedTests.size})
          </button>
        )}
      </div>

      {/* Test Cases List */}
      <div className={styles.testCasesList}>
        {testCases.map((testCase, index) => {
          const isExpanded = expandedTests.has(index);
          const isSelected = selectedTests.has(index);

          return (
            <div 
              key={index} 
              className={`${styles.testCaseCard} ${isSelected ? styles.selected : ''}`}
            >
              <div className={styles.testCaseHeader}>
                <div className={styles.selectColumn}>
                  <input
                    type="checkbox"
                    checked={isSelected}
                    onChange={() => toggleSelect(index)}
                  />
                </div>
                <div 
                  className={styles.testCaseInfo}
                  onClick={() => toggleTest(index)}
                >
                  <span className={styles.expandIcon}>
                    {isExpanded ? <FiChevronDown /> : <FiChevronRight />}
                  </span>
                  <span className={styles.testCaseTitle}>{testCase.title}</span>
                </div>
                <div className={styles.testCaseBadges}>
                  <span className={`${styles.typeBadge} ${getTypeClass(testCase.type)}`}>
                    {getTypeLabel(testCase.type)}
                  </span>
                  <span className={`${styles.priorityBadge} ${getPriorityClass(testCase.priority)}`}>
                    {getPriorityLabel(testCase.priority)}
                  </span>
                  {testCase.automationPotential && (
                    <span className={`${styles.automationBadge} ${getAutomationClass(testCase.automationPotential)}`}>
                      Авто: {getAutomationLabel(testCase.automationPotential)}
                    </span>
                  )}
                </div>
                <div className={styles.testCaseActions}>
                  {onViewDetails && (
                    <button
                      className={styles.actionButton}
                      onClick={() => onViewDetails(testCase)}
                      title="Просмотр"
                    >
                      <FiEye />
                    </button>
                  )}
                  {onSaveSingle && (
                    <button
                      className={styles.actionButton}
                      onClick={() => onSaveSingle(testCase)}
                      title="Сохранить"
                    >
                      <FiSave />
                    </button>
                  )}
                </div>
              </div>

              {isExpanded && (
                <div className={styles.testCaseContent}>
                  {testCase.description && (
                    <div className={styles.section}>
                      <strong>Описание:</strong>
                      <p>{testCase.description}</p>
                    </div>
                  )}

                  {testCase.preconditions && (
                    <div className={styles.section}>
                      <strong>Предусловия:</strong>
                      <p>{testCase.preconditions}</p>
                    </div>
                  )}

                  {testCase.steps.length > 0 && (
                    <div className={styles.section}>
                      <strong>Шаги:</strong>
                      <ol className={styles.stepsList}>
                        {testCase.steps.map((step, stepIndex) => (
                          <li key={stepIndex} className={styles.stepItem}>
                            <div className={styles.stepContent}>
                              <span className={styles.stepNumber}>{stepIndex + 1}.</span>
                              <span className={styles.stepText}>{step.action}</span>
                            </div>
                            {step.testData && (
                              <div className={styles.stepTestData}>
                                <strong>Тестовые данные:</strong> {step.testData}
                              </div>
                            )}
                            {step.expectedResult && (
                              <div className={styles.stepExpected}>
                                <strong>Ожидаемый результат:</strong> {step.expectedResult}
                              </div>
                            )}
                          </li>
                        ))}
                      </ol>
                    </div>
                  )}

                  <div className={styles.section}>
                    <strong>Ожидаемый результат:</strong>
                    <p>{testCase.expectedResult}</p>
                  </div>

                  {testCase.tags && testCase.tags.length > 0 && (
                    <div className={styles.tags}>
                      {testCase.tags.map((tag, tagIndex) => (
                        <span key={tagIndex} className={styles.tag}>{tag}</span>
                      ))}
                    </div>
                  )}

                  <div className={styles.meta}>
                    {testCase.estimatedDuration && (
                      <span>⏱ ~{testCase.estimatedDuration} мин</span>
                    )}
                    <span>🤖 {testCase.generatedBy}</span>
                  </div>
                </div>
              )}
            </div>
          );
        })}
      </div>
    </div>
  );
};

export default GeneratedTestCasesResult;
