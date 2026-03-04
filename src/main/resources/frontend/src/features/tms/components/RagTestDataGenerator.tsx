import React, { useState } from 'react';
import {
  generateRagTestData,
  RagTestScenario,
  RagTestDataRequest,
  GenerationType,
  exportScenariosAsJson,
  exportScenariosAsCsv
} from '../api/ragTestDataApi';
import styles from './RagTestDataGenerator.module.css';

const GENERATION_TYPES: GenerationType[] = [
  {
    id: 'ambiguous_intent',
    name: 'Неоднозначные запросы',
    description: 'Запросы с несколькими возможными интерпретациями',
    icon: '🔀'
  },
  {
    id: 'multi_turn',
    name: 'Multi-turn диалоги',
    description: 'Многоходовые диалоги с контекстом',
    icon: '💬'
  },
  {
    id: 'noisy',
    name: 'Зашумлённые запросы',
    description: 'Запросы с опечатками, сленгом, сокращениями',
    icon: '📡'
  },
  {
    id: 'out_of_domain',
    name: 'Вне knowledge base',
    description: 'Запросы вне области знаний системы',
    icon: '🚫'
  },
  {
    id: 'contradictory',
    name: 'Противоречивые запросы',
    description: 'Запросы с внутренними противоречиями',
    icon: '⚡'
  }
];

const NOISE_LEVELS = [
  { id: 'LOW', name: 'Низкий', description: 'Минимальные искажения' },
  { id: 'MEDIUM', name: 'Средний', description: 'Умеренные искажения' },
  { id: 'HIGH', name: 'Высокий', description: 'Сильные искажения' }
];

interface RagTestDataGeneratorProps {
  projectId?: string;
  onScenariosGenerated?: (scenarios: RagTestScenario[]) => void;
}

export const RagTestDataGenerator: React.FC<RagTestDataGeneratorProps> = ({
  projectId,
  onScenariosGenerated
}) => {
  const [selectedType, setSelectedType] = useState<RagTestDataRequest['generationType']>('ambiguous_intent');
  const [domain, setDomain] = useState('e-commerce');
  const [count, setCount] = useState(10);
  const [language, setLanguage] = useState('ru');
  const [noiseLevel, setNoiseLevel] = useState<'LOW' | 'MEDIUM' | 'HIGH'>('MEDIUM');
  const [turnsCount, setTurnsCount] = useState(3);
  const [knowledgeBaseTopics, setKnowledgeBaseTopics] = useState('');
  const [minDifficulty, setMinDifficulty] = useState(1);
  const [maxDifficulty, setMaxDifficulty] = useState(5);
  
  const [isGenerating, setIsGenerating] = useState(false);
  const [scenarios, setScenarios] = useState<RagTestScenario[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [generationTime, setGenerationTime] = useState<number | null>(null);
  const [showAdvanced, setShowAdvanced] = useState(false);

  const handleGenerate = async () => {
    setIsGenerating(true);
    setError(null);
    setScenarios([]);
    
    try {
      const request: RagTestDataRequest = {
        generationType: selectedType,
        domain,
        count,
        language,
        noiseLevel: selectedType === 'noisy' ? noiseLevel : undefined,
        turnsCount: selectedType === 'multi_turn' ? turnsCount : undefined,
        knowledgeBaseTopics: selectedType === 'out_of_domain' && knowledgeBaseTopics 
          ? knowledgeBaseTopics.split(',').map(t => t.trim()).filter(Boolean)
          : undefined,
        minDifficulty,
        maxDifficulty
      };
      
      const response = await generateRagTestData(request);
      
      if (response.success) {
        setScenarios(response.scenarios);
        setGenerationTime(response.generationTimeMs || null);
        onScenariosGenerated?.(response.scenarios);
      } else {
        setError(response.error || 'Ошибка генерации');
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Неизвестная ошибка');
    } finally {
      setIsGenerating(false);
    }
  };

  const handleExport = (format: 'json' | 'csv') => {
    if (scenarios.length === 0) return;
    
    const content = format === 'json' 
      ? exportScenariosAsJson(scenarios)
      : exportScenariosAsCsv(scenarios);
    
    const blob = new Blob([content], { type: 'text/plain' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `rag-test-scenarios-${selectedType}.${format}`;
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
    URL.revokeObjectURL(url);
  };

  const selectedTypeInfo = GENERATION_TYPES.find(t => t.id === selectedType);

  return (
    <div className={styles.container}>
      {/* Header */}
      <div className={styles.header}>
        <h3>🧪 Генератор тестовых данных для RAG</h3>
        <p className={styles.subtitle}>
          Создание тестовых сценариев для проверки качества RAG-систем
        </p>
      </div>

      {/* Type Selection */}
      <div className={styles.section}>
        <label className={styles.label}>Тип генерации</label>
        <div className={styles.typeGrid}>
          {GENERATION_TYPES.map(type => (
            <button
              key={type.id}
              className={`${styles.typeCard} ${selectedType === type.id ? styles.selected : ''}`}
              onClick={() => setSelectedType(type.id as RagTestDataRequest['generationType'])}
            >
              <span className={styles.typeIcon}>{type.icon}</span>
              <span className={styles.typeName}>{type.name}</span>
              <span className={styles.typeDesc}>{type.description}</span>
            </button>
          ))}
        </div>
      </div>

      {/* Basic Settings */}
      <div className={styles.section}>
        <div className={styles.formRow}>
          <div className={styles.formGroup}>
            <label className={styles.label}>Домен</label>
            <input
              type="text"
              value={domain}
              onChange={e => setDomain(e.target.value)}
              placeholder="e-commerce, healthcare, finance..."
              className={styles.input}
            />
          </div>
          
          <div className={styles.formGroup}>
            <label className={styles.label}>Количество сценариев</label>
            <input
              type="number"
              value={count}
              onChange={e => setCount(Math.max(1, Math.min(100, parseInt(e.target.value) || 1)))}
              min={1}
              max={100}
              className={styles.input}
            />
          </div>
          
          <div className={styles.formGroup}>
            <label className={styles.label}>Язык</label>
            <select
              value={language}
              onChange={e => setLanguage(e.target.value)}
              className={styles.select}
            >
              <option value="ru">Русский</option>
              <option value="en">English</option>
            </select>
          </div>
        </div>
      </div>

      {/* Type-specific Settings */}
      {selectedType === 'noisy' && (
        <div className={styles.section}>
          <label className={styles.label}>Уровень шума</label>
          <div className={styles.noiseLevelGrid}>
            {NOISE_LEVELS.map(level => (
              <button
                key={level.id}
                className={`${styles.noiseLevelBtn} ${noiseLevel === level.id ? styles.selected : ''}`}
                onClick={() => setNoiseLevel(level.id as 'LOW' | 'MEDIUM' | 'HIGH')}
              >
                <span className={styles.noiseLevelName}>{level.name}</span>
                <span className={styles.noiseLevelDesc}>{level.description}</span>
              </button>
            ))}
          </div>
        </div>
      )}

      {selectedType === 'multi_turn' && (
        <div className={styles.section}>
          <div className={styles.formGroup}>
            <label className={styles.label}>Количество шагов в диалоге</label>
            <input
              type="number"
              value={turnsCount}
              onChange={e => setTurnsCount(Math.max(2, Math.min(10, parseInt(e.target.value) || 3)))}
              min={2}
              max={10}
              className={styles.input}
            />
          </div>
        </div>
      )}

      {selectedType === 'out_of_domain' && (
        <div className={styles.section}>
          <div className={styles.formGroup}>
            <label className={styles.label}>Темы в Knowledge Base (через запятую)</label>
            <input
              type="text"
              value={knowledgeBaseTopics}
              onChange={e => setKnowledgeBaseTopics(e.target.value)}
              placeholder="продукты, доставка, оплата, возврат"
              className={styles.input}
            />
            <span className={styles.hint}>
              Система будет генерировать запросы, которые НЕ относятся к этим темам
            </span>
          </div>
        </div>
      )}

      {/* Advanced Settings */}
      <div className={styles.section}>
        <button
          className={styles.advancedToggle}
          onClick={() => setShowAdvanced(!showAdvanced)}
        >
          {showAdvanced ? '▼ Скрыть расширенные настройки' : '▶ Показать расширенные настройки'}
        </button>
        
        {showAdvanced && (
          <div className={styles.advancedPanel}>
            <div className={styles.formRow}>
              <div className={styles.formGroup}>
                <label className={styles.label}>Мин. сложность (1-5)</label>
                <input
                  type="number"
                  value={minDifficulty}
                  onChange={e => setMinDifficulty(Math.max(1, Math.min(5, parseInt(e.target.value) || 1)))}
                  min={1}
                  max={5}
                  className={styles.input}
                />
              </div>
              
              <div className={styles.formGroup}>
                <label className={styles.label}>Макс. сложность (1-5)</label>
                <input
                  type="number"
                  value={maxDifficulty}
                  onChange={e => setMaxDifficulty(Math.max(1, Math.min(5, parseInt(e.target.value) || 5)))}
                  min={1}
                  max={5}
                  className={styles.input}
                />
              </div>
            </div>
          </div>
        )}
      </div>

      {/* Generate Button */}
      <div className={styles.actions}>
        <button
          className={styles.generateButton}
          onClick={handleGenerate}
          disabled={isGenerating || !domain.trim()}
        >
          {isGenerating ? (
            <>
              <span className={styles.spinner}>⏳</span>
              Генерация...
            </>
          ) : (
            <>
              🚀 Сгенерировать {count} сценариев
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
      {scenarios.length > 0 && (
        <div className={styles.results}>
          <div className={styles.resultsHeader}>
            <h4>
              ✅ Сгенерировано {scenarios.length} сценариев
              {generationTime && <span className={styles.genTime}>({generationTime}мс)</span>}
            </h4>
            
            <div className={styles.exportButtons}>
              <button onClick={() => handleExport('json')} className={styles.exportBtn}>
                📄 JSON
              </button>
              <button onClick={() => handleExport('csv')} className={styles.exportBtn}>
                📊 CSV
              </button>
            </div>
          </div>
          
          <div className={styles.scenariosList}>
            {scenarios.map((scenario, index) => (
              <div key={scenario.id} className={styles.scenarioCard}>
                <div className={styles.scenarioHeader}>
                  <span className={styles.scenarioNumber}>#{index + 1}</span>
                  <span className={styles.scenarioType}>{scenario.type}</span>
                  <span className={styles.scenarioDifficulty}>
                    Сложность: {'⭐'.repeat(scenario.difficulty)}
                  </span>
                </div>
                
                <div className={styles.scenarioQuery}>
                  <strong>Запрос:</strong> {scenario.query}
                </div>
                
                <div className={styles.scenarioExpected}>
                  <strong>Ожидаемое поведение:</strong>
                  <ul className={styles.expectedBehaviorList}>
                    {scenario.expectedBehavior?.expectedResponseType && (
                      <li>Тип ответа: {scenario.expectedBehavior.expectedResponseType}</li>
                    )}
                    {scenario.expectedBehavior?.shouldAskClarification && (
                      <li>Требуется уточнение</li>
                    )}
                    {scenario.expectedBehavior?.shouldAcknowledgeUncertainty && (
                      <li>Должен признать неуверенность</li>
                    )}
                    {scenario.expectedBehavior?.expectedClarificationQuestions?.length > 0 && (
                      <li>Вопросы уточнения: {scenario.expectedBehavior.expectedClarificationQuestions.join(', ')}</li>
                    )}
                    {scenario.expectedBehavior?.expectedKeywords?.length > 0 && (
                      <li>Ключевые слова: {scenario.expectedBehavior.expectedKeywords.join(', ')}</li>
                    )}
                  </ul>
                </div>
                
                {scenario.tags.length > 0 && (
                  <div className={styles.scenarioTags}>
                    {scenario.tags.map((tag, i) => (
                      <span key={i} className={styles.tag}>{tag}</span>
                    ))}
                  </div>
                )}
              </div>
            ))}
          </div>
        </div>
      )}
    </div>
  );
};

export default RagTestDataGenerator;