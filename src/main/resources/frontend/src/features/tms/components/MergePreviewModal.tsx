import React, { useState, useEffect, useRef, useCallback } from 'react';
import { X, Loader2, AlertTriangle, CheckCircle, Info, ArrowRight, Link2, MessageSquare } from 'lucide-react';
import {
  previewMerge,
  executeMerge,
  MergePreviewResponse,
  MergedStep,
  MergeConflict,
  MergeSourceStatistics,
  SourceTestCaseInfo,
  SourceStepDto,
  ApprovedMergePreview
} from '../api/mergeApi';
import { MergeProgressIndicator, MergeStageType } from './MergeProgressIndicator';
import { StepCard } from '../../../components/shared/molecules';
import styles from './MergePreviewModal.module.css';

interface Props {
  projectId: string;
  testCaseIds: string[];
  onClose: () => void;
  onMerged: () => void;
  onLoadingStateChange?: (isLoading: boolean) => void;
}

type Step = MergedStep;
type ApprovedMergeType = NonNullable<ApprovedMergePreview['type']>;
type ApprovedMergePriority = NonNullable<ApprovedMergePreview['priority']>;

function mergeErrorMessage(error: unknown, fallback: string): string {
  if (error instanceof Error && error.message) {
    return error.message;
  }
  if (typeof error === 'object' && error !== null && 'message' in error) {
    const message = (error as { message?: unknown }).message;
    if (typeof message === 'string' && message) {
      return message;
    }
  }
  return fallback;
}

function asApprovedMergeType(value: string | undefined): ApprovedMergeType | undefined {
  if (value === 'POSITIVE' || value === 'NEGATIVE' || value === 'EDGE_CASE') {
    return value;
  }
  return undefined;
}

function asApprovedMergePriority(value: string | undefined): ApprovedMergePriority | undefined {
  if (value === 'CRITICAL' || value === 'HIGH' || value === 'MEDIUM' || value === 'LOW') {
    return value;
  }
  return undefined;
}

export const MergePreviewModal: React.FC<Props> = ({
  testCaseIds,
  projectId,
  onClose,
  onMerged,
  onLoadingStateChange
}) => {
  const [loading, setLoading] = useState(false);
  const [executing, setExecuting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [preview, setPreview] = useState<MergePreviewResponse | null>(null);
  const [activeTab, setActiveTab] = useState<'details' | 'steps' | 'tracking'>('details');
  
  // Состояние прогресса
  const [progressStage, setProgressStage] = useState<MergeStageType>('LOADING_TEST_CASES');
  const [progressPercent, setProgressPercent] = useState(0);
  const [progressMessage, setProgressMessage] = useState('');
  
  // Редактируемые поля
  const [editedTitle, setEditedTitle] = useState('');
  const [editedDescription, setEditedDescription] = useState('');
  const [editedSteps, setEditedSteps] = useState<Step[]>([]);
  const [editedPreconditions, setEditedPreconditions] = useState('');
  const [editedExpectedResult, setEditedExpectedResult] = useState('');
  
  // Состояние фокуса для выделения fieldRow
  const [focusedField, setFocusedField] = useState<string | null>(null);
  
  // Ref для защиты от повторных вызовов (React StrictMode)
  const loadedIdsRef = useRef<string>('');
  const isMountedRef = useRef(true);

  // Функция загрузки предпросмотра - определена через useCallback
  const loadPreview = useCallback(async () => {
    setLoading(true);
    onLoadingStateChange?.(true);
    setError(null);
    setPreview(null);
    
    const stages: { stage: MergeStageType; progress: number; message: string }[] = [
      { stage: 'LOADING_TEST_CASES', progress: 20, message: `Загрузка ${testCaseIds.length} тест-кейсов...` },
      { stage: 'ANALYZING_CONTENT', progress: 50, message: 'Анализ содержимого и поиск схожих элементов...' },
      { stage: 'GENERATING_MERGE', progress: 80, message: 'Генерация оптимального объединения...' },
    ];
    
    let stageIndex = 0;
    const progressInterval = setInterval(() => {
      if (stageIndex < stages.length) {
        setProgressStage(stages[stageIndex].stage);
        setProgressPercent(stages[stageIndex].progress);
        setProgressMessage(stages[stageIndex].message);
        stageIndex++;
      }
    }, 800);

    try {
      const result = await previewMerge({
        testCaseIds,
        projectId
      });

      clearInterval(progressInterval);
      setProgressStage('COMPLETED');
      setProgressPercent(100);
      setProgressMessage('Анализ завершён');

      if (result.success) {
        setPreview(result);

        // Резервный вариант: если языковая модель не вернула данные, используем данные из исходных тест-кейсов
        const sourceTestCases = result.sourceStatistics?.testCases || [];
        
        // Для заголовка: если пустой, берём первый исходный
        const title = result.proposedTitle || 
          (sourceTestCases.length > 0 ? sourceTestCases[0].title : 'Объединённый тест-кейс');
        
        // Для описания: объединяем описания исходных ТК, если языковая модель не вернула
        const description = result.proposedDescription || 
          sourceTestCases
            .map(tc => tc.description)
            .filter(Boolean)
            .join('\n\n');
        
        // Для шагов: если языковая модель не вернула данные, берем все шаги из исходных ТК
        // Преобразуем SourceStepDto в MergedStep формат
        const steps = (result.mergedSteps && result.mergedSteps.length > 0) 
          ? result.mergedSteps 
          : sourceTestCases.flatMap((tc, tcIndex) => 
              (tc.steps || []).map(s => ({
                order: s.order,
                action: s.action,
                testData: undefined,
                expectedResult: s.expectedResult,
                sourceTestCases: [tc.title],
                isMerged: false,
                mergeNote: `Из ТК ${tcIndex + 1}`
              }))
            );
        
        // Для предусловий: объединяем, если языковая модель не вернула данные
        const preconditions = result.mergedPreconditions || 
          sourceTestCases
            .map(tc => tc.preconditions)
            .filter(Boolean)
            .join('\n\n');
        
        // Для ожидаемого результата: объединяем, если языковая модель не вернула данные
        const expectedResult = result.mergedExpectedResult || 
          sourceTestCases
            .map(tc => tc.expectedResult)
            .filter(Boolean)
            .join('\n\n');

        setEditedTitle(title);
        setEditedDescription(description);
        setEditedSteps(steps);
        setEditedPreconditions(preconditions);
        setEditedExpectedResult(expectedResult);
      } else {
        setError(result.error || 'Ошибка при анализе тест-кейсов');
      }
    } catch (error) {
      clearInterval(progressInterval);
      setError(mergeErrorMessage(error, 'Ошибка при загрузке предпросмотра'));
    } finally {
      setLoading(false);
      onLoadingStateChange?.(false);
    }
  // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [testCaseIds, projectId]);

  // Загрузка предпросмотра при открытии
  useEffect(() => {
    isMountedRef.current = true;
    
    // Создаём уникальный ключ для текущего набора ID
    const idsKey = [...testCaseIds].sort().join(',');
    
    // Проверяем, не загружали ли мы уже эти ID
    if (testCaseIds.length >= 2 && loadedIdsRef.current !== idsKey) {
      loadedIdsRef.current = idsKey;
      loadPreview();
    }
    
    return () => {
      isMountedRef.current = false;
    };
  // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [testCaseIds]);

  // Закрытие по нажатию Esc - без зависимости от onClose
  useEffect(() => {
    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        onClose();
      }
    };
    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, []); // Пустой массив зависимостей - обработчик не пересоздаётся

  const handleExecute = async () => {
    if (!preview) return;

    setExecuting(true);
    setError(null);

    try {
      const result = await executeMerge({
        testCaseIds,
        projectId,
        approvedPreview: {
          title: editedTitle,
          description: editedDescription,
          steps: editedSteps,
          preconditions: editedPreconditions,
          expectedResult: editedExpectedResult,
          type: asApprovedMergeType(preview.proposedType),
          priority: asApprovedMergePriority(preview.proposedPriority)
        }
      });

      if (result.success && result.mergedTestCaseId) {
        onMerged();
        onClose();
      } else {
        setError(result.error || 'Ошибка при объединении');
      }
    } catch (error) {
      setError(mergeErrorMessage(error, 'Ошибка при выполнении объединения'));
    } finally {
      setExecuting(false);
    }
  };

  const updateStep = (index: number, field: 'step' | 'action' | 'testData' | 'expectedResult', value: string) => {
    setEditedSteps(prev => {
      const updated = [...prev];
      // Маппинг: step -> action
      const targetField = field === 'step' ? 'action' : field;
      updated[index] = { ...updated[index], [targetField]: value };
      return updated;
    });
  };

  // Удаление шага
  const removeStep = (index: number) => {
    setEditedSteps(prev => prev.filter((_, idx) => idx !== index));
  };

  // Перемещение шага вверх
  const moveStepUp = (index: number) => {
    if (index === 0) return;
    setEditedSteps(prev => {
      const updated = [...prev];
      [updated[index - 1], updated[index]] = [updated[index], updated[index - 1]];
      return updated;
    });
  };

  // Перемещение шага вниз
  const moveStepDown = (index: number) => {
    setEditedSteps(prev => {
      if (index >= prev.length - 1) return prev;
      const updated = [...prev];
      [updated[index], updated[index + 1]] = [updated[index + 1], updated[index]];
      return updated;
    });
  };

  // Копирование шага
  const copyStep = (index: number) => {
    setEditedSteps(prev => {
      const stepToCopy = prev[index];
      const updated = [...prev];
      updated.splice(index + 1, 0, { ...stepToCopy });
      return updated;
    });
  };

  // Добавление шага после указанного
  const addStepAfter = (index: number) => {
    setEditedSteps(prev => {
      const updated = [...prev];
      updated.splice(index + 1, 0, {
        order: index + 2,
        action: '',
        testData: '',
        expectedResult: '',
        sourceTestCases: [],
        isMerged: false
      });
      return updated;
    });
  };

  // Auto-resize для textarea
  const autoResize = (element: HTMLTextAreaElement | null) => {
    if (element) {
      element.style.height = 'auto';
      element.style.height = element.scrollHeight + 'px';
    }
  };

  const renderConflicts = (conflicts: MergeConflict[]) => {
    if (!conflicts || conflicts.length === 0) return null;

    return (
      <div className={styles.alertWarning}>
        <AlertTriangle size={20} className={styles.alertIcon} />
        <div className={styles.alertContent}>
          <h4>Обнаружены конфликты</h4>
          <ul>
            {conflicts.map((conflict, idx) => (
              <li key={idx}>
                <strong>{conflict.fieldLabel}</strong>: {conflict.proposedResolution}
                {!conflict.autoResolvable && <span className={styles.badgeDanger}>Требует внимания</span>}
              </li>
            ))}
          </ul>
        </div>
      </div>
    );
  };

  const renderRecommendation = () => {
    if (!preview?.recommendation) return null;

    const { shouldMerge, confidence, reasoning, warnings } = preview.recommendation;

    return (
      <div className={shouldMerge ? styles.alertSuccess : styles.alertWarning}>
        <div className={styles.recommendationHeader}>
          <strong>Рекомендация:</strong>
          <span className={shouldMerge ? styles.badgeSuccess : styles.badgeWarning}>
            {shouldMerge ? 'Объединить' : 'Требует анализа'}
          </span>
          <span className={styles.confidence}>Уверенность: {(confidence * 100).toFixed(0)}%</span>
        </div>
        {reasoning && <p>{reasoning}</p>}
        {warnings && warnings.length > 0 && (
          <ul className={styles.warnings}>
            {warnings.map((w, idx) => <li key={idx}>{w}</li>)}
          </ul>
        )}
      </div>
    );
  };

  const getSourceTestCases = (): SourceTestCaseInfo[] => {
    return preview?.sourceStatistics?.testCases || [];
  };

  // Рендер поля сравнения с тремя колонками
  const renderCompareField = (
    label: string,
    getValues: (tc: SourceTestCaseInfo) => string,
    editedValue: string,
    onChange: (value: string) => void,
    isTextarea = false
  ) => {
    const testCases = getSourceTestCases();
    
    return (
      <div className={styles.compareField}>
        <label className={styles.compareLabel}>{label}</label>
        <div className={styles.compareGrid}>
          {testCases.map((tc, idx) => (
            <div key={tc.id} className={styles.compareSource}>
              <div className={styles.compareSourceHeader}>
                <span className={styles.compareSourceIndex}>ТК {idx + 1}</span>
                <span className={styles.compareSourceTitle}>{tc.title}</span>
              </div>
              <div className={styles.compareValue}>
                {getValues(tc) || <span className={styles.emptyValue}>—</span>}
              </div>
            </div>
          ))}
          <div className={styles.compareResult}>
            <div className={styles.compareResultHeader}>
              <ArrowRight size={16} />
              <span>Объединённый</span>
            </div>
            {isTextarea ? (
                <textarea
                  className={styles.fieldTextarea}
                  value={editedPreconditions}
                  onChange={(e) => setEditedPreconditions(e.target.value)}
                  onInput={(e) => autoResize(e.currentTarget)}
                  ref={(el) => { if (el) autoResize(el); }}
                />
            ) : (
              <input
                type="text"
                className={styles.compareInput}
                value={editedValue}
                onChange={(e) => onChange(e.target.value)}
              />
            )}
          </div>
        </div>
      </div>
    );
  };

  // Рендер вкладки "Подробнее" - поля одно под другим
  const renderDetailsTab = () => {
    const testCases = getSourceTestCases();
    
    return (
      <div className={styles.detailsTab}>
        {/* Название */}
        <div className={styles.fieldGroup}>
          <h4 className={styles.fieldGroupName}>Название</h4>
          <div className={styles.fieldSection}>
            <div className={styles.fieldRows}>
              <div className={`${styles.fieldRowResult} ${focusedField === 'title' ? styles.focused : ''}`}>
                <input
                  type="text"
                  className={styles.fieldInput}
                  value={editedTitle}
                  onChange={(e) => setEditedTitle(e.target.value)}
                  onFocus={() => setFocusedField('title')}
                  onBlur={() => setFocusedField(null)}
                />
              </div>
              {testCases.map((tc, idx) => (
                <div key={tc.id} className={styles.fieldRow}>
                  <span className={styles.fieldSourceTitle}>{tc.title}</span>
                  <span className={styles.fieldSourceIndex}>ТК {idx + 1}</span>
                </div>
              ))}
            </div>
          </div>
        </div>

        {/* Задача тест-кейса */}
        <div className={styles.fieldGroup}>
          <h4 className={styles.fieldGroupName}>Задача тест-кейса</h4>
          <div className={styles.fieldSection}>
            <div className={styles.fieldRows}>
              <div className={`${styles.fieldRowResult} ${focusedField === 'description' ? styles.focused : ''}`}>
                <textarea
                  className={styles.fieldTextarea}
                  value={editedDescription}
                  onChange={(e) => setEditedDescription(e.target.value)}
                  onInput={(e) => autoResize(e.currentTarget)}
                  ref={(el) => { if (el) autoResize(el); }}
                  onFocus={() => setFocusedField('description')}
                  onBlur={() => setFocusedField(null)}
                />
              </div>
              {testCases.map((tc, idx) => (
                <div key={tc.id} className={styles.fieldRow}>
                  <span className={styles.fieldSourceValue}>
                    {tc.description || <span className={styles.emptyValue}>—</span>}
                  </span>
                  <span className={styles.fieldSourceIndex}>ТК {idx + 1}</span>
                </div>
              ))}
            </div>
          </div>
        </div>

        {/* Предварительные действия до начала работы с тест-кейсом */}
        <div className={styles.fieldGroup}>
          <h4 className={styles.fieldGroupName}>Предварительные действия до начала работы с тест-кейсом</h4>
          <div className={styles.fieldSection}>
            <div className={styles.fieldRows}>
              <div className={`${styles.fieldRowResult} ${focusedField === 'preconditions' ? styles.focused : ''}`}>
                <textarea
                  className={styles.fieldTextarea}
                  value={editedPreconditions}
                  onChange={(e) => setEditedPreconditions(e.target.value)}
                  onInput={(e) => autoResize(e.currentTarget)}
                  ref={(el) => { if (el) autoResize(el); }}
                  onFocus={() => setFocusedField('preconditions')}
                  onBlur={() => setFocusedField(null)}
                />
              </div>
              {testCases.map((tc, idx) => (
                <div key={tc.id} className={styles.fieldRow}>
                  <span className={styles.fieldSourceValue}>
                    {tc.preconditions || <span className={styles.emptyValue}>—</span>}
                  </span>
                  <span className={styles.fieldSourceIndex}>ТК {idx + 1}</span>
                </div>
              ))}
            </div>
          </div>
        </div>

        {/* Ожидаемый результат */}
        <div className={styles.fieldGroup}>
          <h4 className={styles.fieldGroupName}>Ожидаемый результат</h4>
          <div className={styles.fieldSection}>
            <div className={styles.fieldRows}>
              <div className={`${styles.fieldRowResult} ${focusedField === 'expectedResult' ? styles.focused : ''}`}>
                <textarea
                  className={styles.fieldTextarea}
                  value={editedExpectedResult}
                  onChange={(e) => setEditedExpectedResult(e.target.value)}
                  onInput={(e) => autoResize(e.currentTarget)}
                  ref={(el) => { if (el) autoResize(el); }}
                  onFocus={() => setFocusedField('expectedResult')}
                  onBlur={() => setFocusedField(null)}
                />
              </div>
              {testCases.map((tc, idx) => (
                <div key={tc.id} className={styles.fieldRow}>
                  <span className={styles.fieldSourceValue}>
                    {tc.expectedResult || <span className={styles.emptyValue}>—</span>}
                  </span>
                  <span className={styles.fieldSourceIndex}>ТК {idx + 1}</span>
                </div>
              ))}
            </div>
          </div>
        </div>

        {/* Тип и Приоритет */}
        <div className={styles.fieldGroup}>
          <h4 className={styles.fieldGroupName}>Тип / Приоритет</h4>
          <div className={styles.fieldSection}>
            <div className={styles.fieldRows}>
              <div className={styles.fieldRowResult}>
                <div className={styles.fieldBadges}>
                  {preview?.proposedType && <span className={styles.badgeSecondary}>{preview.proposedType}</span>}
                  {preview?.proposedPriority && <span className={styles.badgePriority}>{preview.proposedPriority}</span>}
                </div>
              </div>
              {testCases.map((tc, idx) => (
                <div key={tc.id} className={styles.fieldRow}>
                  <div className={styles.fieldBadges}>
                    {tc.type && <span className={styles.badgeSecondary}>{tc.type}</span>}
                    {tc.priority && <span className={styles.badgePriority}>{tc.priority}</span>}
                  </div>
                  <span className={styles.fieldSourceIndex}>ТК {idx + 1}</span>
                </div>
              ))}
            </div>
          </div>
        </div>
      </div>
    );
  };

  // Рендер вкладки "Шаги"
  const renderStepsTab = () => {
    return (
      <div className={styles.stepsTab}>
        <div className={styles.stepsList}>
          {editedSteps.length > 0 ? (
            editedSteps.map((step, idx) => (
              <StepCard
                key={idx}
                stepNumber={idx + 1}
                step={step.action}
                testData={step.testData}
                expectedResult={step.expectedResult}
                onFieldChange={(field, value) => updateStep(idx, field, value)}
                onRemove={() => removeStep(idx)}
                onMoveUp={() => moveStepUp(idx)}
                onMoveDown={() => moveStepDown(idx)}
                onCopy={() => copyStep(idx)}
                onAddAfter={() => addStepAfter(idx)}
                isFirst={idx === 0}
                isLast={idx === editedSteps.length - 1}
                readOnly={false}
                showActions={true}
              />
            ))
          ) : (
            <div className={styles.noSteps}>Нет шагов</div>
          )}
        </div>
      </div>
    );
  };

  // Рендер вкладки "Отслеживание"
  const renderTrackingTab = () => {
    return (
      <div className={styles.trackingTab}>
        {/* Связи */}
        <div className={styles.trackingSection}>
          <h4 className={styles.sectionTitle}>
            <Link2 size={18} />
            Связи с требованиями
            <span className={styles.itemsCount}>{preview?.combinedLinks?.length || 0}</span>
          </h4>
          <div className={styles.trackingList}>
            {preview?.combinedLinks && preview.combinedLinks.length > 0 ? (
              preview.combinedLinks.map((link, idx) => (
                <div key={idx} className={styles.trackingItem}>
                  <div className={styles.trackingItemMain}>
                    <span className={styles.trackingEntityType}>{link.targetEntityType}</span>
                    <span className={styles.trackingTargetTitle}>{link.targetTitle || link.targetEntityId}</span>
                  </div>
                  <span className={styles.badgeSecondary}>{link.linkType}</span>
                </div>
              ))
            ) : (
              <p className={styles.emptyText}>Нет связей</p>
            )}
          </div>
        </div>

        {/* Комментарии */}
        <div className={styles.trackingSection}>
          <h4 className={styles.sectionTitle}>
            <MessageSquare size={18} />
            Комментарии
            <span className={styles.itemsCount}>{preview?.combinedComments?.length || 0}</span>
          </h4>
          <div className={styles.trackingList}>
            {preview?.combinedComments && preview.combinedComments.length > 0 ? (
              preview.combinedComments.map((comment, idx) => (
                <div key={idx} className={styles.commentItem}>
                  <small className={styles.commentSource}>Из: {comment.sourceTestCaseTitle}</small>
                  <p>{comment.content}</p>
                </div>
              ))
            ) : (
              <p className={styles.emptyText}>Нет комментариев</p>
            )}
          </div>
        </div>
      </div>
    );
  };

  return (
    <div className={styles.overlay} role="dialog" aria-modal="true">
      <div className={styles.modal}>
        <div className={styles.header}>
          <h2 className={styles.title}>Объединение тест-кейсов</h2>
          <button className={styles.closeButton} onClick={onClose} aria-label="Закрыть">
            <X size={20} />
          </button>
        </div>

        <div className={styles.body}>
          {loading && (
            <MergeProgressIndicator
              stage={progressStage}
              progress={progressPercent}
              message={progressMessage}
            />
          )}

          {error && <div className={styles.alertDanger}>{error}</div>}

          {preview && !loading && (
            <>
              {renderRecommendation()}
              {preview.conflicts && renderConflicts(preview.conflicts)}

              <div className={styles.tabs}>
                <button 
                  className={`${styles.tab} ${activeTab === 'details' ? styles.tabActive : ''}`}
                  onClick={() => setActiveTab('details')}
                >
                  Подробнее
                </button>
                <button 
                  className={`${styles.tab} ${activeTab === 'steps' ? styles.tabActive : ''}`}
                  onClick={() => setActiveTab('steps')}
                >
                  Шаги
                </button>
                <button 
                  className={`${styles.tab} ${activeTab === 'tracking' ? styles.tabActive : ''}`}
                  onClick={() => setActiveTab('tracking')}
                >
                  Отслеживание
                </button>
              </div>

              <div className={styles.tabContent}>
                {activeTab === 'details' && renderDetailsTab()}
                {activeTab === 'steps' && renderStepsTab()}
                {activeTab === 'tracking' && renderTrackingTab()}
              </div>
            </>
          )}
        </div>

        <div className={styles.footer}>
          <button className={styles.buttonSecondary} onClick={onClose} disabled={executing}>
            Отмена
          </button>
          {preview && !loading && (
            <button 
              className={styles.buttonPrimary} 
              onClick={handleExecute}
              disabled={executing || !editedTitle.trim()}
            >
              {executing ? (
                <>
                  <Loader2 size={16} className={styles.buttonSpinner} />
                  Объединение...
                </>
              ) : (
                'Объединить'
              )}
            </button>
          )}
        </div>
      </div>
    </div>
  );
};

export default MergePreviewModal;
