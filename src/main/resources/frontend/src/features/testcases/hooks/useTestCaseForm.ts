import { useState, useCallback, useEffect } from 'react';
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
  tags: string[];
}

/**
 * Создать пустой шаг
 */
export const createEmptyStep = (): TestCaseStep => ({
  step: '',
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
  tags: [],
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
  const [formData, setFormData] = useState<TestCaseFormData>(initialFormData);
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [isDirty, setIsDirty] = useState(false);

  // Инициализация формы данными существующего тест-кейса
  useEffect(() => {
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
        tags: existingTestCase.tags || [],
      });
      setIsDirty(false);
    }
  }, [existingTestCase]);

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
      const validSteps = formData.steps.filter(s => s.step.trim());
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
   * Добавить новый шаг
   */
  const handleAddStep = useCallback(() => {
    setFormData(prev => ({ ...prev, steps: [...prev.steps, createEmptyStep()] }));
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
   * Добавить тег
   */
  const handleAddTag = useCallback((tag: string): boolean => {
    const normalizedTag = tag.trim();
    if (!normalizedTag) return false;
    
    if (formData.tags.includes(normalizedTag)) {
      return false;
    }

    setFormData(prev => ({ ...prev, tags: [...prev.tags, normalizedTag] }));
    setIsDirty(true);
    return true;
  }, [formData.tags]);

  /**
   * Удалить тег
   */
  const handleRemoveTag = useCallback((tagToRemove: string) => {
    setFormData(prev => ({
      ...prev,
      tags: prev.tags.filter(tag => tag !== tagToRemove),
    }));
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
        tags: existingTestCase.tags || [],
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
    steps: formData.steps.filter(s => s.step.trim()),
    expectedResult: formData.expectedResult,
    tags: formData.tags.length > 0 ? formData.tags : undefined,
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
    steps: formData.steps.filter(s => s.step.trim()),
    expectedResult: formData.expectedResult,
    tags: formData.tags.length > 0 ? formData.tags : undefined,
  });

  return {
    // Состояние
    formData,
    errors,
    isDirty,
    
    // Сеттеры
    setFormData,
    setErrors,
    
    // Валидация
    validate,
    
    // Обработчики полей
    handleChange,
    
    // Обработчики шагов
    handleStepChange,
    handleAddStep,
    handleRemoveStep,
    handleMoveStep,
    handleCopyStep,
    
    // Обработчики тегов
    handleAddTag,
    handleRemoveTag,
    
    // Сброс
    resetForm,
    resetToOriginal,
    
    // Payload генераторы
    getCreatePayload,
    getUpdatePayload,
  };
};

export default useTestCaseForm;
