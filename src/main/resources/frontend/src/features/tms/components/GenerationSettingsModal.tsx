import React, { useState } from 'react';
import { X, Sparkles, Settings2 } from 'lucide-react';
import { TestCaseType, TestCaseTypeType, Priority, PriorityType } from '../types';
import styles from './shared/SourceTraceability.module.css';

interface GenerationSettingsModalProps {
  isOpen: boolean;
  onClose: () => void;
  onGenerate: (settings: GenerationSettings) => void;
  sourceTitle: string;
  isGenerating: boolean;
}

export interface GenerationSettings {
  testTypes: TestCaseTypeType[];
  count: number;
  priority: 'AUTO' | PriorityType;
}

const TEST_TYPE_OPTIONS: { value: TestCaseTypeType; label: string; description: string }[] = [
  { value: TestCaseType.POSITIVE, label: 'Позитивные', description: 'Проверка корректной работы функционала' },
  { value: TestCaseType.NEGATIVE, label: 'Негативные', description: 'Проверка обработки ошибок и некорректных данных' },
  { value: TestCaseType.EDGE_CASE, label: 'Граничные', description: 'Проверка пограничных значений и условий' },
];

const PRIORITY_OPTIONS: { value: 'AUTO' | PriorityType; label: string; description: string }[] = [
  { value: 'AUTO', label: 'Автоматический', description: 'Языковая модель сама определит приоритет для каждого тест-кейса' },
  { value: Priority.HIGH, label: 'Высокий', description: 'Все тест-кейсы с высоким приоритетом' },
  { value: Priority.MEDIUM, label: 'Средний', description: 'Все тест-кейсы со средним приоритетом' },
  { value: Priority.LOW, label: 'Низкий', description: 'Все тест-кейсы с низким приоритетом' },
];

export const GenerationSettingsModal: React.FC<GenerationSettingsModalProps> = ({
  isOpen,
  onClose,
  onGenerate,
  sourceTitle,
  isGenerating,
}) => {
  const [selectedTypes, setSelectedTypes] = useState<TestCaseTypeType[]>([
    TestCaseType.POSITIVE,
    TestCaseType.NEGATIVE,
    TestCaseType.EDGE_CASE,
  ]);
  const [count, setCount] = useState(12);
  const [priority, setPriority] = useState<'AUTO' | PriorityType>('AUTO');

  const handleTypeToggle = (type: TestCaseTypeType) => {
    setSelectedTypes(prev => 
      prev.includes(type) 
        ? prev.filter(t => t !== type)
        : [...prev, type]
    );
  };

  const handleGenerate = () => {
    if (selectedTypes.length === 0) {
      return;
    }
    onGenerate({
      testTypes: selectedTypes,
      count,
      priority,
    });
  };

  if (!isOpen) return null;

  return (
    <div className={styles.modalOverlay}>
      <div className={styles.modalContent}>
        <div className={styles.modalHeader}>
          <div className={styles.modalTitleRow}>
            <Settings2 size={20} />
            <h3 className={styles.modalTitle}>Настройки генерации</h3>
          </div>
          <button 
            className={styles.closeBtn}
            onClick={onClose}
            disabled={isGenerating}
          >
            <X size={18} />
          </button>
        </div>

        <div className={styles.modalBody}>
          <div className={styles.sourceInfo}>
            <span className={styles.sourceLabel}>Источник:</span>
            <span className={styles.sourceValue}>{sourceTitle}</span>
          </div>

          {/* Типы тестов */}
          <div className={styles.section}>
            <label className={styles.sectionLabel}>Типы тестов</label>
            <div className={styles.typeOptions}>
              {TEST_TYPE_OPTIONS.map((option) => (
                <label
                  key={option.value}
                  className={`${styles.typeOption} ${selectedTypes.includes(option.value) ? styles.typeOptionActive : ''}`}
                >
                  <input
                    type="checkbox"
                    checked={selectedTypes.includes(option.value)}
                    onChange={() => handleTypeToggle(option.value)}
                    disabled={isGenerating}
                  />
                  <div className={styles.typeInfo}>
                    <span className={styles.typeLabel}>{option.label}</span>
                    <span className={styles.typeDesc}>{option.description}</span>
                  </div>
                </label>
              ))}
            </div>
          </div>

          {/* Приоритет */}
          <div className={styles.section}>
            <label className={styles.sectionLabel}>Приоритет</label>
            <div className={styles.priorityOptions}>
              {PRIORITY_OPTIONS.map((option) => (
                <button
                  key={option.value}
                  className={`${styles.priorityOption} ${priority === option.value ? styles.priorityOptionActive : ''}`}
                  onClick={() => setPriority(option.value)}
                  disabled={isGenerating}
                >
                  <span className={styles.priorityLabel}>{option.label}</span>
                  <span className={styles.priorityDesc}>{option.description}</span>
                </button>
              ))}
            </div>
          </div>

          {/* Количество */}
          <div className={styles.section}>
            <label className={styles.sectionLabel}>
              Максимальное количество: <strong>{count}</strong>
            </label>
            <input
              type="range"
              min="3"
              max="30"
              value={count}
              onChange={(e) => setCount(parseInt(e.target.value))}
              className={styles.countSlider}
              disabled={isGenerating}
            />
            <div className={styles.countLabels}>
              <span>3</span>
              <span>30</span>
            </div>
          </div>
        </div>

        <div className={styles.modalFooter}>
          <button
            className={styles.cancelBtn}
            onClick={onClose}
            disabled={isGenerating}
          >
            Отмена
          </button>
          <button
            className={styles.generateBtn}
            onClick={handleGenerate}
            disabled={isGenerating || selectedTypes.length === 0}
          >
            {isGenerating ? (
              <>
                <span className={styles.spinner} />
                Генерация...
              </>
            ) : (
              <>
                <Sparkles size={16} />
                Сгенерировать
              </>
            )}
          </button>
        </div>
      </div>
    </div>
  );
};
