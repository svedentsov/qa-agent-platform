import { useState, useCallback, useEffect, useRef, useMemo } from 'react';
import { TestCase, TestCaseType, Priority, TestCaseStatus, CreateTestCaseRequest, UpdateTestCaseRequest, TestCaseStep } from '../types';

/**
 * Интерфейс данных формы тест-кейса
 */
export interface TestCaseFormData {
  title: string;
  description: string;
  type: TestCaseType;
  priority: Priority;
  status: TestCaseStatus;
  preconditions: string;
  steps: TestCaseStep[];
  expectedResult: string;
}

/**
 * Создать пустой шаг
 */
export const createEmptyStep = (): TestCaseStep => ({
  action: '',
  testData: '',
  expectedResult: '',
});

/**
 * Начальные значения формы
 */
export const initialFormData: TestCaseFormData = {
  title: '',
  description: '',
  type: TestCaseType.POSITIVE,
  priority: Priority.MEDIUM,
  status: TestCaseStatus.DRAFT,
  preconditions: '',
  steps: [createEmptyStep()],
  expectedResult: '',
};

/**
 * Преобразовать TestCase в FormData
 */
const testCaseToFormData = (tc: TestCase | null | undefined): TestCaseFormData => {
  if (!tc) return initialFormData;
  return {
    title: tc.title || '',
    description: tc.description || '',
    type: tc.type || TestCaseType.POSITIVE,
    priority: tc.priority || Priority.MEDIUM,
    status: tc.status || TestCaseStatus.DRAFT,
    preconditions: tc.preconditions || '',
    steps: tc.steps?.length > 0 ? tc.steps : [createEmptyStep()],
    expectedResult: tc.expectedResult || '',
  };
};

/**
 * Правила валидации полей
 */
export interface ValidationRules {
  requireTitle?: boolean;
  requireExpectedResult?: boolean;
  requireSteps?: boolean;
  minSteps?: number;
}

const defaultValidationRules: ValidationRules = {
  requireTitle: true,
  requireExpectedResult: false,
  requireSteps: false,
  minSteps: 0,
};

/**
 * Хук для управления формой тест-кейса
 * @param existingTestCase - существующий тест-кейс для редактирования (опционально)
 * @param validationRules - правила валидации
 */
export const useTestCaseForm = (
  existingTestCase?: TestCase | null,
  validationRules: ValidationRules = defaultValidationRules
) => {
  // Рефы для отслеживания текущего тест-кейса и последней серверной редакции.
  const lastTestCaseIdRef = useRef<string | null>(null);
  const lastServerFingerprintRef = useRef<string | null>(null);
  
  // Инициализируем форму данными сразу при первом рендере
  const [formData, setFormData] = useState<TestCaseFormData>(() => testCaseToFormData(existingTestCase));
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [isDirty, setIsDirty] = useState(false);

  const serverFingerprint = useMemo(() => {
    if (!existingTestCase) return null;
    return JSON.stringify([
      existingTestCase.id,
      existingTestCase.updatedAt,
      testCaseToFormData(existingTestCase),
    ]);
  }, [existingTestCase]);

  // Переключение карточки всегда обновляет форму. Refetch той же карточки
  // синхронизируется только для чистой формы, чтобы не затереть локальный draft.
  useEffect(() => {
    const currentId = existingTestCase?.id || null;
    const switchedTestCase = currentId !== lastTestCaseIdRef.current;
    const cleanServerRevisionChanged = !isDirty
      && serverFingerprint !== lastServerFingerprintRef.current;

    if (switchedTestCase || cleanServerRevisionChanged) {
      lastTestCaseIdRef.current = currentId;
      lastServerFingerprintRef.current = serverFingerprint;
      setFormData(testCaseToFormData(existingTestCase));
      setIsDirty(false);
      setErrors({});
    }
  }, [existingTestCase, isDirty, serverFingerprint]);

  /**
   * Валидация формы
   */
  const validate = useCallback((): boolean => {
    const newErrors: Record<string, string> = {};

    if (validationRules.requireTitle && !formData.title.trim()) {
      newErrors.title = 'Название обязательно';
    }

    if (validationRules.requireExpectedResult && !formData.expectedResult.trim()) {
      newErrors.expectedResult = 'Ожидаемый результат обязателен';
    }

    if (validationRules.requireSteps) {
      const minSteps = validationRules.minSteps ?? 1;
      const validSteps = formData.steps.filter(s => s.action.trim());
      if (validSteps.length < minSteps) {
        newErrors.steps = minSteps === 1 
          ? 'Добавьте хотя бы один шаг' 
          : `Добавьте минимум ${minSteps} шаг(а)`;
      }
    }

    setErrors(newErrors);
    return Object.keys(newErrors).length === 0;
  }, [formData, validationRules]);

  /**
   * Изменение поля формы
   */
  const handleChange = useCallback((field: keyof TestCaseFormData, value: string | boolean | string[] | TestCaseStep[]) => {
    setFormData(prev => ({ ...prev, [field]: value }));
    setIsDirty(true);
    if (errors[field]) {
      setErrors(prev => ({ ...prev, [field]: '' }));
    }
  }, [errors]);

  /**
   * Изменение поля шага по индексу
   */
  const handleStepChange = useCallback((index: number, field: keyof TestCaseStep, value: string) => {
    setFormData(prev => {
      const newSteps = [...prev.steps];
      newSteps[index] = { ...newSteps[index], [field]: value };
      return { ...prev, steps: newSteps };
    });
    setIsDirty(true);
    if (errors.steps) {
      setErrors(prev => ({ ...prev, steps: '' }));
    }
  }, [errors]);

  /**
   * Добавить новый шаг в конец
   */
  const handleAddStep = useCallback(() => {
    setFormData(prev => ({ ...prev, steps: [...prev.steps, createEmptyStep()] }));
    setIsDirty(true);
  }, []);

  /**
   * Добавить новый шаг после указанного индекса
   */
  const handleAddStepAfter = useCallback((index: number) => {
    setFormData(prev => {
      const newSteps = [...prev.steps];
      newSteps.splice(index + 1, 0, createEmptyStep());
      return { ...prev, steps: newSteps };
    });
    setIsDirty(true);
  }, []);

  /**
   * Удалить шаг по индексу
   */
  const handleRemoveStep = useCallback((index: number) => {
    setFormData(prev => {
      if (prev.steps.length <= 1) {
        return { ...prev, steps: [createEmptyStep()] };
      }
      return {
        ...prev,
        steps: prev.steps.filter((_, i) => i !== index),
      };
    });
    setIsDirty(true);
  }, []);

  /**
   * Переместить шаг
   */
  const handleMoveStep = useCallback((index: number, direction: 'up' | 'down') => {
    setFormData(prev => {
      if (direction === 'up' && index === 0) return prev;
      if (direction === 'down' && index === prev.steps.length - 1) return prev;

      const newSteps = [...prev.steps];
      const targetIndex = direction === 'up' ? index - 1 : index + 1;
      [newSteps[index], newSteps[targetIndex]] = [newSteps[targetIndex], newSteps[index]];
      return { ...prev, steps: newSteps };
    });
    setIsDirty(true);
  }, []);

  /**
   * Копировать шаг
   */
  const handleCopyStep = useCallback((index: number) => {
    setFormData(prev => {
      const stepToCopy = prev.steps[index];
      const newStep = { ...stepToCopy };
      const newSteps = [...prev.steps];
      newSteps.splice(index + 1, 0, newStep);
      return { ...prev, steps: newSteps };
    });
    setIsDirty(true);
  }, []);

  /**
   * Сбросить форму к начальным значениям
   */
  const resetForm = useCallback(() => {
    setFormData(initialFormData);
    setErrors({});
    setIsDirty(false);
  }, []);

  /**
   * Сбросить форму к данным существующего тест-кейса
   */
  const resetToOriginal = useCallback(() => {
    if (existingTestCase) {
      setFormData({
        title: existingTestCase.title || '',
        description: existingTestCase.description || '',
        type: existingTestCase.type || TestCaseType.POSITIVE,
        priority: existingTestCase.priority || Priority.MEDIUM,
        status: existingTestCase.status || TestCaseStatus.DRAFT,
        preconditions: existingTestCase.preconditions || '',
        steps: existingTestCase.steps?.length > 0 ? existingTestCase.steps : [createEmptyStep()],
        expectedResult: existingTestCase.expectedResult || '',
      });
    } else {
      setFormData(initialFormData);
    }
    setErrors({});
    setIsDirty(false);
  }, [existingTestCase]);

  /**
   * Получить payload для создания тест-кейса
   */
  const getCreatePayload = (projectId: string): CreateTestCaseRequest => ({
    projectId,
    title: formData.title,
    description: formData.description || undefined,
    type: formData.type,
    priority: formData.priority,
    status: formData.status,
    preconditions: formData.preconditions || undefined,
    steps: formData.steps.filter(s => s.action.trim()),
    expectedResult: formData.expectedResult,
  });

  /**
   * Получить payload для обновления тест-кейса
   */
  const getUpdatePayload = (): UpdateTestCaseRequest => ({
    title: formData.title,
    description: formData.description || undefined,
    type: formData.type,
    priority: formData.priority,
    status: formData.status,
    preconditions: formData.preconditions || undefined,
    steps: formData.steps.filter(s => s.action.trim()),
    expectedResult: formData.expectedResult,
  });

  return {
    // Состояние
    formData,
    errors,
    isDirty,
    
    // Сеттеры
    setFormData,
    setErrors,
    setIsDirty,
    
    // Валидация
    validate,
    
    // Обработчики полей
    handleChange,
    
    // Обработчики шагов
    handleStepChange,
    handleAddStep,
    handleAddStepAfter,
    handleRemoveStep,
    handleMoveStep,
    handleCopyStep,
    
    // Сброс
    resetForm,
    resetToOriginal,
    
    // Payload генераторы
    getCreatePayload,
    getUpdatePayload,
  };
};

export default useTestCaseForm;
