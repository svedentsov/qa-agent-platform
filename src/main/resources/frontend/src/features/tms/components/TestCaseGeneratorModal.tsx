import React, { useState, useCallback } from 'react';
import {
  FiX, FiPlay, FiLoader, FiCheck, FiAlertCircle,
  FiFileText, FiSettings, FiZap
} from 'react-icons/fi';
import agentExtendedApi from '../api/agentExtendedApi';
import { GeneratedTestCasesResult, GeneratedTestCase } from './results';
import styles from './TestCaseGeneratorModal.module.css';

interface TestCaseGeneratorModalProps {
  isOpen: boolean;
  onClose: () => void;
  projectId?: string;
  sourceId?: string;
  onTestCasesGenerated?: (testCases: GeneratedTestCase[]) => void;
}

type GenerationStep = 'input' | 'generating' | 'results';

const TEST_TYPE_OPTIONS = [
  { value: '', label: 'Все типы' },
  { value: 'POSITIVE', label: 'Позитивные' },
  { value: 'NEGATIVE', label: 'Негативные' },
  { value: 'EDGE_CASE', label: 'Граничные' },
];

const PRIORITY_OPTIONS = [
  { value: '', label: 'Автоматически' },
  { value: 'HIGH', label: 'Высокий' },
  { value: 'MEDIUM', label: 'Средний' },
  { value: 'LOW', label: 'Низкий' },
];

export const TestCaseGeneratorModal: React.FC<TestCaseGeneratorModalProps> = ({
  isOpen,
  onClose,
  projectId,
  sourceId,
  onTestCasesGenerated
}) => {
  const [step, setStep] = useState<GenerationStep>('input');
  const [requirements, setRequirements] = useState('');
  const [targetCount, setTargetCount] = useState<number>(5);
  const [testType, setTestType] = useState('');
  const [priority, setPriority] = useState('');
  const [isGenerating, setIsGenerating] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [generatedTestCases, setGeneratedTestCases] = useState<GeneratedTestCase[]>([]);
  const [savedCount, setSavedCount] = useState(0);

  const handleGenerate = useCallback(async () => {
    if (!requirements.trim()) {
      setError('Введите описание требований');
      return;
    }

    setIsGenerating(true);
    setError(null);
    setStep('generating');

    try {
      const result = await agentExtendedApi.executeTestCaseGenerator({
        projectId,
        sourceId,
        requirements: requirements.trim(),
        targetCount,
        testType: testType || undefined,
        priority: priority || undefined,
      });

      if (result.status === 'SUCCESS' && result.output) {
        const output = result.output as { testCases?: GeneratedTestCase[]; generatedTestCases?: GeneratedTestCase[] };
        const testCases = output.testCases || output.generatedTestCases || [];
        setGeneratedTestCases(testCases);
        setStep('results');
      } else {
        setError(result.error || 'Ошибка генерации тест-кейсов');
        setStep('input');
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Ошибка генерации');
      setStep('input');
    } finally {
      setIsGenerating(false);
    }
  }, [requirements, targetCount, testType, priority, projectId, sourceId]);

  const handleSaveTestCases = useCallback((testCases: GeneratedTestCase[]) => {
    onTestCasesGenerated?.(testCases);
    setSavedCount(prev => prev + testCases.length);
  }, [onTestCasesGenerated]);

  const handleBack = useCallback(() => {
    setStep('input');
    setGeneratedTestCases([]);
    setError(null);
  }, []);

  const handleClose = useCallback(() => {
    setStep('input');
    setRequirements('');
    setTargetCount(5);
    setTestType('');
    setPriority('');
    setGeneratedTestCases([]);
    setError(null);
    setSavedCount(0);
    onClose();
  }, [onClose]);

  if (!isOpen) return null;

  return (
    <div className={styles.overlay} onClick={handleClose}>
      <div className={styles.modal} onClick={e => e.stopPropagation()}>
        {/* Header */}
        <div className={styles.header}>
          <div className={styles.headerTitle}>
            <FiFileText className={styles.headerIcon} />
            <h3>Генерация тест-кейсов</h3>
          </div>
          <button className={styles.closeButton} onClick={handleClose}>
            <FiX />
          </button>
        </div>

        {/* Progress Steps */}
        <div className={styles.progressSteps}>
          <div className={`${styles.progressStep} ${step === 'input' ? styles.active : ''} ${step !== 'input' ? styles.completed : ''}`}>
            <span className={styles.stepNumber}>1</span>
            <span className={styles.stepLabel}>Требования</span>
          </div>
          <div className={styles.progressLine} />
          <div className={`${styles.progressStep} ${step === 'generating' ? styles.active : ''} ${step === 'results' ? styles.completed : ''}`}>
            <span className={styles.stepNumber}>2</span>
            <span className={styles.stepLabel}>Генерация</span>
          </div>
          <div className={styles.progressLine} />
          <div className={`${styles.progressStep} ${step === 'results' ? styles.active : ''}`}>
            <span className={styles.stepNumber}>3</span>
            <span className={styles.stepLabel}>Результат</span>
          </div>
        </div>

        {/* Content */}
        <div className={styles.content}>
          {error && (
            <div className={styles.error}>
              <FiAlertCircle />
              <span>{error}</span>
              <button onClick={() => setError(null)} className={styles.errorClose}>
                <FiX />
              </button>
            </div>
          )}

          {/* Step 1: Input */}
          {step === 'input' && (
            <div className={styles.inputStep}>
              <div className={styles.formGroup}>
                <label className={styles.label}>
                  Требования <span className={styles.required}>*</span>
                </label>
                <textarea
                  className={styles.textarea}
                  value={requirements}
                  onChange={e => setRequirements(e.target.value)}
                  placeholder="Опишите требования или функциональность для тестирования..."
                  rows={8}
                />
                <span className={styles.hint}>
                  Опишите максимально подробно: пользовательские сценарии, бизнес-логику, граничные случаи
                </span>
              </div>

              <div className={styles.optionsRow}>
                <div className={styles.formGroup}>
                  <label className={styles.label}>Количество тестов</label>
                  <input
                    type="number"
                    className={styles.input}
                    value={targetCount}
                    onChange={e => setTargetCount(parseInt(e.target.value) || 5)}
                    min={1}
                    max={20}
                  />
                </div>

                <div className={styles.formGroup}>
                  <label className={styles.label}>Тип тестов</label>
                  <select
                    className={styles.select}
                    value={testType}
                    onChange={e => setTestType(e.target.value)}
                  >
                    {TEST_TYPE_OPTIONS.map(opt => (
                      <option key={opt.value} value={opt.value}>{opt.label}</option>
                    ))}
                  </select>
                </div>

                <div className={styles.formGroup}>
                  <label className={styles.label}>Приоритет</label>
                  <select
                    className={styles.select}
                    value={priority}
                    onChange={e => setPriority(e.target.value)}
                  >
                    {PRIORITY_OPTIONS.map(opt => (
                      <option key={opt.value} value={opt.value}>{opt.label}</option>
                    ))}
                  </select>
                </div>
              </div>

              <div className={styles.quickActions}>
                <span className={styles.quickLabel}>Быстрые шаблоны:</span>
                <button
                  className={styles.quickButton}
                  onClick={() => setRequirements('Проверить авторизацию пользователя с валидными и невалидными данными')}
                >
                  Авторизация
                </button>
                <button
                  className={styles.quickButton}
                  onClick={() => setRequirements('Проверить CRUD операции: создание, чтение, обновление, удаление сущности')}
                >
                  CRUD
                </button>
                <button
                  className={styles.quickButton}
                  onClick={() => setRequirements('Проверить валидацию полей формы: обязательные поля, форматы данных, ограничения')}
                >
                  Валидация
                </button>
              </div>
            </div>
          )}

          {/* Step 2: Generating */}
          {step === 'generating' && (
            <div className={styles.generatingStep}>
              <div className={styles.spinnerContainer}>
                <FiLoader className={styles.spinner} />
              </div>
              <h4 className={styles.generatingTitle}>Генерация тест-кейсов...</h4>
              <p className={styles.generatingText}>
                ИИ анализирует требования и создает структурированные тест-кейсы
              </p>
              <div className={styles.generatingProgress}>
                <div className={styles.progressBar}>
                  <div className={styles.progressFill} />
                </div>
              </div>
            </div>
          )}

          {/* Step 3: Results */}
          {step === 'results' && (
            <div className={styles.resultsStep}>
              {savedCount > 0 && (
                <div className={styles.savedNotice}>
                  <FiCheck className={styles.savedIcon} />
                  Сохранено тест-кейсов: {savedCount}
                </div>
              )}
              <GeneratedTestCasesResult
                testCases={generatedTestCases}
                onSave={handleSaveTestCases}
              />
            </div>
          )}
        </div>

        {/* Footer */}
        <div className={styles.footer}>
          {step === 'input' && (
            <>
              <button className={styles.cancelButton} onClick={handleClose}>
                Отмена
              </button>
              <button
                className={styles.generateButton}
                onClick={handleGenerate}
                disabled={!requirements.trim() || isGenerating}
              >
                <FiZap />
                Сгенерировать
              </button>
            </>
          )}

          {step === 'results' && (
            <>
              <button className={styles.backButton} onClick={handleBack}>
                Новая генерация
              </button>
              <button className={styles.closeResultButton} onClick={handleClose}>
                Закрыть
              </button>
            </>
          )}
        </div>
      </div>
    </div>
  );
};

export default TestCaseGeneratorModal;
