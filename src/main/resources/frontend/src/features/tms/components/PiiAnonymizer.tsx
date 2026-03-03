import React, { useState } from 'react';
import {
  anonymizeText,
  PiiDetection,
  AnonymizationMethod,
  PII_TYPES_INFO,
  ANONYMIZATION_METHODS
} from '../api/piiAnonymizerApi';
import styles from './PiiAnonymizer.module.css';

interface PiiAnonymizerProps {
  onAnonymized?: (result: string) => void;
}

export const PiiAnonymizer: React.FC<PiiAnonymizerProps> = ({ onAnonymized }) => {
  const [inputText, setInputText] = useState('');
  const [method, setMethod] = useState<AnonymizationMethod>('REPLACE');
  const [locale, setLocale] = useState('ru');
  
  const [isProcessing, setIsProcessing] = useState(false);
  const [anonymizedText, setAnonymizedText] = useState('');
  const [detections, setDetections] = useState<PiiDetection[]>([]);
  const [error, setError] = useState<string | null>(null);

  const handleAnonymize = async () => {
    if (!inputText.trim()) return;
    
    setIsProcessing(true);
    setError(null);
    setAnonymizedText('');
    setDetections([]);
    
    try {
      const response = await anonymizeText(inputText, method, locale);
      
      if (response.success) {
        setAnonymizedText(response.anonymizedText || '');
        setDetections(response.detections);
        onAnonymized?.(response.anonymizedText || '');
      } else {
        setError(response.error || 'Ошибка анонимизации');
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Неизвестная ошибка');
    } finally {
      setIsProcessing(false);
    }
  };

  const handleCopy = () => {
    if (anonymizedText) {
      navigator.clipboard.writeText(anonymizedText);
    }
  };

  const handleClear = () => {
    setInputText('');
    setAnonymizedText('');
    setDetections([]);
    setError(null);
  };

  // Группировка обнаружений по типу
  const detectionsByType = detections.reduce((acc, d) => {
    if (!acc[d.type]) acc[d.type] = [];
    acc[d.type].push(d);
    return acc;
  }, {} as Record<string, PiiDetection[]>);

  return (
    <div className={styles.container}>
      {/* Header */}
      <div className={styles.header}>
        <h3>🔒 Анонимизатор PII</h3>
        <p className={styles.subtitle}>
          Автоматическое обнаружение и маскирование персональных данных
        </p>
      </div>

      {/* Method Selection */}
      <div className={styles.section}>
        <label className={styles.label}>Метод анонимизации</label>
        <div className={styles.methodGrid}>
          {(Object.keys(ANONYMIZATION_METHODS) as AnonymizationMethod[]).map(m => (
            <button
              key={m}
              className={`${styles.methodCard} ${method === m ? styles.selected : ''}`}
              onClick={() => setMethod(m)}
            >
              <span className={styles.methodName}>{ANONYMIZATION_METHODS[m].name}</span>
              <span className={styles.methodDesc}>{ANONYMIZATION_METHODS[m].description}</span>
            </button>
          ))}
        </div>
      </div>

      {/* Input */}
      <div className={styles.section}>
        <label className={styles.label}>Текст для анонимизации</label>
        <textarea
          value={inputText}
          onChange={e => setInputText(e.target.value)}
          placeholder="Введите текст с персональными данными: email, телефоны, ФИО, адреса, номера документов..."
          className={styles.textarea}
          rows={6}
        />
        <div className={styles.inputActions}>
          <span className={styles.charCount}>{inputText.length} символов</span>
          <button onClick={handleClear} className={styles.clearBtn}>
            Очистить
          </button>
        </div>
      </div>

      {/* Locale */}
      <div className={styles.section}>
        <div className={styles.formRow}>
          <div className={styles.formGroup}>
            <label className={styles.label}>Язык/Локаль</label>
            <select
              value={locale}
              onChange={e => setLocale(e.target.value)}
              className={styles.select}
            >
              <option value="ru">Русский (RU)</option>
              <option value="en">English (EN)</option>
            </select>
          </div>
        </div>
      </div>

      {/* Anonymize Button */}
      <div className={styles.actions}>
        <button
          className={styles.anonymizeButton}
          onClick={handleAnonymize}
          disabled={isProcessing || !inputText.trim()}
        >
          {isProcessing ? (
            <>
              <span className={styles.spinner}>⏳</span>
              Обработка...
            </>
          ) : (
            <>
              🔒 Анонимизировать
            </>
          )}
        </button>
      </div>

      {/* Error */}
      {error && (
        <div className={styles.error}>
          ❌ {error}
        </div>
      )}

      {/* Results */}
      {anonymizedText && (
        <div className={styles.results}>
          {/* Stats */}
          <div className={styles.stats}>
            <div className={styles.statItem}>
              <span className={styles.statValue}>{detections.length}</span>
              <span className={styles.statLabel}>Обнаружено PII</span>
            </div>
            <div className={styles.statItem}>
              <span className={styles.statValue}>{Object.keys(detectionsByType).length}</span>
              <span className={styles.statLabel}>Типов PII</span>
            </div>
          </div>

          {/* Detections by Type */}
          {Object.keys(detectionsByType).length > 0 && (
            <div className={styles.detectionsSection}>
              <h4>Обнаруженные PII</h4>
              <div className={styles.detectionsGrid}>
                {Object.entries(detectionsByType).map(([type, items]) => (
                  <div key={type} className={styles.detectionTypeCard}>
                    <div className={styles.detectionTypeHeader}>
                      <span className={styles.detectionTypeIcon}>
                        {type === 'EMAIL' && '📧'}
                        {type === 'PHONE_RU' && '📱'}
                        {type === 'FULL_NAME' && '👤'}
                        {type === 'ADDRESS' && '🏠'}
                        {type === 'PASSPORT_RU' && '🪪'}
                        {type === 'INN' && '🔢'}
                        {type === 'SNILS' && '📋'}
                        {type === 'CREDIT_CARD' && '💳'}
                        {type === 'DATE_OF_BIRTH' && '🎂'}
                        {type === 'IP_ADDRESS' && '🌐'}
                      </span>
                      <span className={styles.detectionTypeName}>
                        {PII_TYPES_INFO[type as keyof typeof PII_TYPES_INFO]?.name || type}
                      </span>
                      <span className={styles.detectionCount}>{items.length}</span>
                    </div>
                    <div className={styles.detectionExamples}>
                      {items.slice(0, 3).map((item, i) => (
                        <div key={i} className={styles.detectionExample}>
                          <span className={styles.originalValue}>{item.originalValue}</span>
                          <span className={styles.arrow}>→</span>
                          <span className={styles.anonymizedValue}>{item.anonymizedValue}</span>
                        </div>
                      ))}
                      {items.length > 3 && (
                        <span className={styles.moreItems}>+ ещё {items.length - 3}</span>
                      )}
                    </div>
                  </div>
                ))}
              </div>
            </div>
          )}

          {/* Anonymized Text */}
          <div className={styles.outputSection}>
            <div className={styles.outputHeader}>
              <h4>Анонимизированный текст</h4>
              <button onClick={handleCopy} className={styles.copyBtn}>
                📋 Копировать
              </button>
            </div>
            <div className={styles.outputText}>
              {anonymizedText}
            </div>
          </div>
        </div>
      )}

      {/* Supported PII Types */}
      <div className={styles.supportedTypes}>
        <h4>Поддерживаемые типы PII</h4>
        <div className={styles.typesGrid}>
          {Object.entries(PII_TYPES_INFO).map(([type, info]) => (
            <div key={type} className={styles.typeChip} title={info.description}>
              <span className={styles.typeChipName}>{info.name}</span>
            </div>
          ))}
        </div>
      </div>
    </div>
  );
};

export default PiiAnonymizer;