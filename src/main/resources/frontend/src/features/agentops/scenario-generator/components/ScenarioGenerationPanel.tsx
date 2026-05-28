import { Save, Sparkles } from 'lucide-react';
import { ScenarioGenerationEstimate, ScenarioGenerationPreset, ScenarioGenerationPreview, ScenarioGeneratorWorkspace } from '../types';
import styles from '../styles/ScenarioGeneratorPage.module.css';

interface ScenarioGenerationPanelProps {
  workspace?: ScenarioGeneratorWorkspace;
  agentId: string;
  domainCode: string;
  goal: string;
  selectedKnowledgeIds: string[];
  checkTypes: string[];
  generationLevel: string;
  scenarioCount: number;
  creativity: number;
  maxCostUsd: number | null;
  language: string;
  feedback: string;
  reviewMode: boolean;
  qualityGateEnabled: boolean;
  generating: boolean;
  estimate?: ScenarioGenerationEstimate;
  estimateLoading?: boolean;
  estimateError?: boolean;
  preview?: ScenarioGenerationPreview;
  previewLoading?: boolean;
  previewError?: boolean;
  selectedCount: number;
  onAgentChange: (value: string) => void;
  onDomainChange: (value: string) => void;
  onGoalChange: (value: string) => void;
  onKnowledgeChange: (value: string[]) => void;
  onCheckTypesChange: (value: string[]) => void;
  onGenerationLevelChange: (value: string) => void;
  onScenarioCountChange: (value: number) => void;
  onCreativityChange: (value: number) => void;
  onMaxCostUsdChange: (value: number | null) => void;
  onLanguageChange: (value: string) => void;
  onFeedbackChange: (value: string) => void;
  onReviewModeChange: (value: boolean) => void;
  onQualityGateEnabledChange: (value: boolean) => void;
  onPresetApply: (preset: ScenarioGenerationPreset) => void;
  onSavePreset: () => void;
  onPreview: () => void;
  onGenerate: () => void;
}

export function ScenarioGenerationPanel({
  workspace,
  agentId,
  domainCode,
  goal,
  selectedKnowledgeIds,
  checkTypes,
  generationLevel,
  scenarioCount,
  creativity,
  maxCostUsd,
  language,
  feedback,
  reviewMode,
  qualityGateEnabled,
  generating,
  estimate,
  estimateLoading,
  estimateError,
  preview,
  previewLoading,
  previewError,
  selectedCount,
  onAgentChange,
  onDomainChange,
  onGoalChange,
  onKnowledgeChange,
  onCheckTypesChange,
  onGenerationLevelChange,
  onScenarioCountChange,
  onCreativityChange,
  onMaxCostUsdChange,
  onLanguageChange,
  onFeedbackChange,
  onReviewModeChange,
  onQualityGateEnabledChange,
  onPresetApply,
  onSavePreset,
  onPreview,
  onGenerate,
}: ScenarioGenerationPanelProps) {
  if (!workspace) {
    return (
      <aside className={styles.generationPanel}>
        <header>
          <div>
            <h2>Параметры генерации</h2>
            <p>Загрузка рабочего контекста</p>
          </div>
          <button className={styles.iconButton} type="button" title="Сохранить пресет" disabled>
            <Save size={16} />
          </button>
        </header>
        <section className={styles.panelSection}>
          <h3>Данные недоступны</h3>
          <p>Параметры появятся после ответа API оценки.</p>
        </section>
      </aside>
    );
  }

  const limits = workspace.limits;
  const canGenerate = workspace.agents.length > 0 && goal.trim().length > 0 && checkTypes.length > 0 && !generating;

  const toggleCheckType = (value: string) => {
    const next = checkTypes.includes(value)
      ? checkTypes.filter((item) => item !== value)
      : [...checkTypes, value];
    onCheckTypesChange(next.length > 0 ? next : [value]);
  };

  const toggleKnowledge = (value: string) => {
    const next = selectedKnowledgeIds.includes(value)
      ? selectedKnowledgeIds.filter((item) => item !== value)
      : [...selectedKnowledgeIds, value].slice(0, limits.maxSelectedKnowledgeSources);
    onKnowledgeChange(next);
  };

  return (
    <aside className={styles.generationPanel}>
      <header>
        <div>
          <h2>Параметры генерации</h2>
          <p>{selectedCount > 0 ? `Выбрано сценариев: ${selectedCount}` : 'Сбалансированный набор проверок'}</p>
        </div>
        <button className={styles.iconButton} type="button" title="Сохранить пресет" disabled={!agentId} onClick={onSavePreset}>
          <Save size={16} />
        </button>
      </header>

      <label className={styles.fieldLabel}>
        Агент
        <select value={agentId} onChange={(event) => onAgentChange(event.target.value)}>
          {workspace.agents.length === 0 && <option value="">Нет доступных агентов</option>}
          {workspace.agents.map((agent) => (
            <option key={agent.id} value={agent.id}>{agent.name}</option>
          ))}
        </select>
      </label>

      <label className={styles.fieldLabel}>
        Домен
        <select value={domainCode} onChange={(event) => onDomainChange(event.target.value)}>
          {workspace.domains.length === 0 && <option value="">Нет доступных доменов</option>}
          {workspace.domains.map((domain) => (
            <option key={domain.value} value={domain.value}>{domain.label}</option>
          ))}
        </select>
      </label>

      <label className={styles.fieldLabel}>
        Цель тестирования
        <textarea
          className={styles.feedbackTextarea}
          value={goal}
          maxLength={1000}
          placeholder="Опишите, что именно нужно проверить у выбранного ИИ-агента"
          onChange={(event) => onGoalChange(event.target.value)}
        />
      </label>

      <label className={styles.fieldLabel}>
        Пресет
        <select
          defaultValue=""
          onChange={(event) => {
            const preset = workspace.presets.find((item) => item.name === event.target.value || item.id === event.target.value);
            if (preset) {
              onPresetApply(preset);
            }
          }}
        >
          <option value="" disabled>{workspace.presets.length === 0 ? 'Нет доступных пресетов' : 'Выберите пресет'}</option>
          {workspace.presets.map((preset) => (
            <option key={preset.id ?? preset.name} value={preset.id ?? preset.name}>{preset.name}</option>
          ))}
        </select>
      </label>

      <section className={styles.panelSection}>
        <h3>Типы проверок</h3>
        <div className={styles.toggleList}>
          {workspace.checkTypes.map((type) => (
            <label key={type.value}>
              <span>
                <strong>{type.label}</strong>
                <small>{type.description}</small>
              </span>
              <input
                type="checkbox"
                checked={checkTypes.includes(type.value)}
                onChange={() => toggleCheckType(type.value)}
              />
            </label>
          ))}
          {workspace.checkTypes.length === 0 && <p>Типы проверок не настроены</p>}
        </div>
      </section>

      <section className={styles.panelSection}>
        <h3>Источники знаний</h3>
        <div className={styles.knowledgeList}>
          {workspace.knowledgeSources.slice(0, 8).map((source) => (
            <label key={source.id}>
              <input
                type="checkbox"
                checked={selectedKnowledgeIds.includes(source.id)}
                onChange={() => toggleKnowledge(source.id)}
              />
              <span>{source.name}</span>
            </label>
          ))}
          {workspace.knowledgeSources.length === 0 && <p>Нет доступных источников</p>}
        </div>
      </section>

      <label className={styles.fieldLabel}>
        Уровень генерации
        <select value={generationLevel} onChange={(event) => onGenerationLevelChange(event.target.value)}>
          {workspace.generationLevels.length === 0 && <option value="">Нет доступных уровней</option>}
          {workspace.generationLevels.map((level) => (
            <option key={level.value} value={level.value}>{level.label}</option>
          ))}
        </select>
      </label>

      <div className={styles.sliderField}>
        <div>
          <span>Количество сценариев</span>
          <strong>{scenarioCount}</strong>
        </div>
        <input
          type="range"
          min={limits.minScenarioCount}
          max={limits.maxScenarioCount}
          value={scenarioCount}
          onChange={(event) => onScenarioCountChange(Number(event.target.value))}
        />
        <input
          type="number"
          min={limits.minScenarioCount}
          max={limits.maxScenarioCount}
          value={scenarioCount}
          onChange={(event) => onScenarioCountChange(Number(event.target.value))}
        />
      </div>

      <div className={styles.sliderField}>
        <div>
          <span>Креативность</span>
          <strong>{creativity.toFixed(2)}</strong>
        </div>
        <input
          type="range"
          min="0"
          max="1"
          step="0.05"
          value={creativity}
          onChange={(event) => onCreativityChange(Number(event.target.value))}
        />
      </div>

      <label className={styles.fieldLabel}>
        Язык сценариев
        <select value={language} onChange={(event) => onLanguageChange(event.target.value)}>
          {workspace.languages.length === 0 && <option value="">Нет доступных языков</option>}
          {workspace.languages.map((option) => (
            <option key={option.value} value={option.value}>{option.label}</option>
          ))}
        </select>
      </label>

      <label className={styles.fieldLabel}>
        Обратная связь для перегенерации
        <textarea
          className={styles.feedbackTextarea}
          value={feedback}
          maxLength={700}
          placeholder="Например: добавить больше проверок безопасности и убрать дубли по возвратам"
          onChange={(event) => onFeedbackChange(event.target.value)}
        />
      </label>

      <details className={styles.additionalSettings}>
        <summary>Дополнительные настройки</summary>
        <div className={styles.settingsList}>
          <label className={styles.inlineNumberField}>
            <span>Лимит стоимости запуска, USD</span>
            <input
              type="number"
              min="0"
              step="0.1"
              value={maxCostUsd ?? ''}
              placeholder="без лимита"
              onChange={(event) => {
                const value = Number(event.target.value);
                onMaxCostUsdChange(Number.isFinite(value) && value > 0 ? value : null);
              }}
            />
          </label>
          <label>
            <input
              type="checkbox"
              checked={reviewMode}
              onChange={(event) => onReviewModeChange(event.target.checked)}
            />
            <span>Сохранять новые сценарии как черновики для ревью</span>
          </label>
          <label>
            <input
              type="checkbox"
              checked={qualityGateEnabled}
              onChange={(event) => onQualityGateEnabledChange(event.target.checked)}
            />
            <span>Включить контроль качества перед утверждением</span>
          </label>
        </div>
      </details>

      <div className={styles.generationActionGrid}>
        <button className={styles.secondaryButton} type="button" onClick={onPreview} disabled={!canGenerate || previewLoading}>
          {previewLoading ? 'Проверка...' : 'Пробная проверка'}
        </button>
      </div>

      <button className={styles.generateButton} type="button" onClick={onGenerate} disabled={!canGenerate || !agentId}>
        <Sparkles size={18} />
        {generating ? 'Генерация...' : feedback.trim() ? 'Перегенерировать с обратной связью' : 'Сгенерировать еще'}
      </button>

      <div className={styles.estimateBox}>
        <span>Будет сгенерировано ~{estimate?.estimatedScenarioCount ?? scenarioCount} сценариев</span>
        {estimateLoading && <span>Расчет стоимости и времени...</span>}
        {estimateError && !estimateLoading && <span>Оценка временно недоступна, генерация остается доступной</span>}
        {estimate && !estimateLoading && (
          <>
            <span>Оценочная стоимость: {formatCurrency(estimate.estimatedCostUsd)}</span>
            <span>Оценочное время: ≈ {estimate.estimatedDurationMinutes.toFixed(1)} мин.</span>
            {estimate.warnings.slice(0, 2).map((warning) => <small key={warning}>{warning}</small>)}
          </>
        )}
      </div>

      {(preview || previewError) && (
        <section className={styles.previewBox}>
          <h3>Пробный запуск</h3>
          {previewError && <p>Проверка временно недоступна.</p>}
          {preview && (
            <>
              <strong className={preview.readyToGenerate ? styles.readyText : styles.blockedText}>
                {preview.readyToGenerate ? 'Готово к запуску' : 'Есть блокеры запуска'}
              </strong>
              {preview.blockers.map((item) => <small key={item}>{item}</small>)}
              {preview.warnings.slice(0, 3).map((item) => <small key={item}>{item}</small>)}
              {preview.promptPreview && (
                <details>
                  <summary>Промпт без PII</summary>
                  <pre>{preview.promptPreview}</pre>
                </details>
              )}
            </>
          )}
        </section>
      )}
    </aside>
  );
}

function formatCurrency(value: number) {
  return `$${Number(value ?? 0).toFixed(2)}`;
}
