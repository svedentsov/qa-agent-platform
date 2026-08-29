import { Save, Sparkles } from 'lucide-react';
import { Button, Checkbox, Field, Input, PageState, Select, Slider, Textarea } from '../../../../components';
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
          <Button className={styles.iconButton} variant="ghost" iconOnly icon={<Save size={16} />} aria-label="Сохранить пресет" disabled />
        </header>
        <PageState kind="loading" variant="compact" title="Загружаем параметры генерации…" />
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
        <Button className={styles.iconButton} variant="ghost" iconOnly icon={<Save size={16} />} aria-label="Сохранить пресет" disabled={!agentId} onClick={onSavePreset} />
      </header>

      <Field className={styles.fieldLabel} label="Агент">
        <Select
          value={agentId}
          onChange={(event) => onAgentChange(event.currentTarget.value)}
          options={workspace.agents.length === 0
            ? [{ value: '', label: 'Нет доступных агентов', disabled: true }]
            : workspace.agents.map((agent) => ({ value: agent.id, label: agent.name }))}
        />
      </Field>

      <Field className={styles.fieldLabel} label="Домен">
        <Select
          value={domainCode}
          onChange={(event) => onDomainChange(event.currentTarget.value)}
          options={workspace.domains.length === 0
            ? [{ value: '', label: 'Нет доступных доменов', disabled: true }]
            : workspace.domains.map((domain) => ({ value: domain.value, label: domain.label }))}
        />
      </Field>

      <Field className={styles.fieldLabel} label="Цель тестирования" hint={`${goal.length} / 1000`}>
        <Textarea
          className={styles.feedbackTextarea}
          value={goal}
          maxLength={1000}
          placeholder="Опишите, что именно нужно проверить у выбранного ИИ-агента"
          onChange={(event) => onGoalChange(event.currentTarget.value)}
        />
      </Field>

      <Field className={styles.fieldLabel} label="Пресет">
        <Select
          defaultValue=""
          onChange={(event) => {
            const preset = workspace.presets.find((item) => item.name === event.currentTarget.value || item.id === event.currentTarget.value);
            if (preset) {
              onPresetApply(preset);
            }
          }}
          placeholder={workspace.presets.length === 0 ? 'Нет доступных пресетов' : 'Выберите пресет'}
          placeholderDisabled
          options={workspace.presets.map((preset) => ({ value: preset.id ?? preset.name, label: preset.name }))}
        />
      </Field>

      <section className={styles.panelSection}>
        <h3>Типы проверок</h3>
        <div className={styles.toggleList}>
          {workspace.checkTypes.map((type) => (
            <Checkbox key={type.value} checked={checkTypes.includes(type.value)} onChange={() => toggleCheckType(type.value)}>
              <span>
                <strong>{type.label}</strong>
                <small>{type.description}</small>
              </span>
            </Checkbox>
          ))}
          {workspace.checkTypes.length === 0 && <p>Типы проверок не настроены</p>}
        </div>
      </section>

      <section className={styles.panelSection}>
        <h3>Источники знаний</h3>
        <div className={styles.knowledgeList}>
          {workspace.knowledgeSources.slice(0, 8).map((source) => (
            <Checkbox key={source.id} checked={selectedKnowledgeIds.includes(source.id)} onChange={() => toggleKnowledge(source.id)}>
              {source.name}
            </Checkbox>
          ))}
          {workspace.knowledgeSources.length === 0 && <p>Нет доступных источников</p>}
        </div>
      </section>

      <Field className={styles.fieldLabel} label="Уровень генерации">
        <Select
          value={generationLevel}
          onChange={(event) => onGenerationLevelChange(event.currentTarget.value)}
          options={workspace.generationLevels.length === 0
            ? [{ value: '', label: 'Нет доступных уровней', disabled: true }]
            : workspace.generationLevels.map((level) => ({ value: level.value, label: level.label }))}
        />
      </Field>

      <div className={styles.sliderField}>
        <Slider
          label="Количество сценариев"
          min={limits.minScenarioCount}
          max={limits.maxScenarioCount}
          value={scenarioCount}
          valueText={String(scenarioCount)}
          onValueChange={onScenarioCountChange}
        />
        <Input
          aria-label="Точное количество сценариев"
          type="number"
          min={limits.minScenarioCount}
          max={limits.maxScenarioCount}
          value={scenarioCount}
          onChange={(event) => onScenarioCountChange(Number(event.currentTarget.value))}
        />
      </div>

      <div className={styles.sliderField}>
        <Slider
          label="Креативность"
          min={0}
          max={1}
          step={0.05}
          value={creativity}
          valueText={creativity.toFixed(2)}
          onValueChange={onCreativityChange}
        />
      </div>

      <Field className={styles.fieldLabel} label="Язык сценариев">
        <Select
          value={language}
          onChange={(event) => onLanguageChange(event.currentTarget.value)}
          options={workspace.languages.length === 0
            ? [{ value: '', label: 'Нет доступных языков', disabled: true }]
            : workspace.languages.map((option) => ({ value: option.value, label: option.label }))}
        />
      </Field>

      <Field className={styles.fieldLabel} label="Обратная связь для перегенерации" hint={`${feedback.length} / 700`}>
        <Textarea
          className={styles.feedbackTextarea}
          value={feedback}
          maxLength={700}
          placeholder="Например: добавить больше проверок безопасности и убрать дубли по возвратам"
          onChange={(event) => onFeedbackChange(event.currentTarget.value)}
        />
      </Field>

      <details className={styles.additionalSettings}>
        <summary>Дополнительные настройки</summary>
        <div className={styles.settingsList}>
          <Field className={styles.inlineNumberField} label="Лимит стоимости запуска, USD">
            <Input
              type="number"
              min="0"
              step="0.1"
              value={maxCostUsd ?? ''}
              placeholder="без лимита"
              onChange={(event) => {
                const value = Number(event.currentTarget.value);
                onMaxCostUsdChange(Number.isFinite(value) && value > 0 ? value : null);
              }}
            />
          </Field>
          <Checkbox checked={reviewMode} onChange={(event) => onReviewModeChange(event.currentTarget.checked)}>
            Сохранять новые сценарии как черновики для ревью
          </Checkbox>
          <Checkbox checked={qualityGateEnabled} onChange={(event) => onQualityGateEnabledChange(event.currentTarget.checked)}>
            Включить контроль качества перед утверждением
          </Checkbox>
        </div>
      </details>

      <div className={styles.generationActionGrid}>
        <Button className={styles.secondaryButton} variant="secondary" onClick={onPreview} disabled={!canGenerate || previewLoading}>
          {previewLoading ? 'Проверка...' : 'Пробная проверка'}
        </Button>
      </div>

      <Button className={styles.generateButton} variant="primary" icon={<Sparkles size={18} />} onClick={onGenerate} disabled={!canGenerate || !agentId}>
        {generating ? 'Генерация...' : feedback.trim() ? 'Перегенерировать с обратной связью' : 'Сгенерировать еще'}
      </Button>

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
