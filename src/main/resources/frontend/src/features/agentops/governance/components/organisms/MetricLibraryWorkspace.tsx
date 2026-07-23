import React from 'react';
import { Copy, GitCompareArrows, ShieldCheck } from 'lucide-react';
import { MetricLibraryTemplateComparisonResponse, MetricLibraryTemplateResponse } from '../../types';
import { StatusPill } from '../atoms/StatusPill';
import { ProgressLine } from '../atoms/ProgressLine';
import { SectionPanel } from '../molecules/SectionPanel';
import styles from '../../styles/AgentOpsGovernance.module.css';
import { Button } from '@fluentui/react-components';

interface MetricLibraryWorkspaceProps {
  templates: MetricLibraryTemplateResponse[];
  selectedTemplate?: MetricLibraryTemplateResponse | null;
  isLoading?: boolean;
  errorMessage?: string | null;
  isApplying?: boolean;
  comparison?: MetricLibraryTemplateComparisonResponse | null;
  onSelectTemplate: (template: MetricLibraryTemplateResponse) => void;
  onApplyTemplate: (template: MetricLibraryTemplateResponse) => void;
  onCloneTemplate?: (template: MetricLibraryTemplateResponse) => void;
  onCompareTemplate?: (template: MetricLibraryTemplateResponse) => void;
}

const GROUP_ORDER = [
  'quality',
  'answer_quality',
  'functional_quality',
  'safety',
  'reliability',
  'compliance',
  'performance',
  'cost_efficiency',
  'traceability',
  'coverage',
  'reproducibility',
  'drift',
  'rag_quality',
  'tool_use',
  'planning_reasoning',
  'data_quality',
  'human_feedback',
  'business_value',
];

const GROUP_LABELS: Record<string, string> = {
  quality: 'Качество ответов',
  answer_quality: 'Качество ответов',
  functional_quality: 'Функциональное качество',
  safety: 'Безопасность',
  reliability: 'Надежность',
  compliance: 'Соответствие',
  performance: 'Производительность',
  cost_efficiency: 'Стоимость',
  traceability: 'Прослеживаемость',
  coverage: 'Покрытие',
  reproducibility: 'Воспроизводимость',
  drift: 'Дрифт',
  rag_quality: 'RAG качество',
  tool_use: 'Использование инструментов',
  planning_reasoning: 'Планирование и рассуждение',
  data_quality: 'Качество данных',
  human_feedback: 'Обратная связь',
  business_value: 'Бизнес-эффект',
};

const AGENT_TYPE_LABELS: Record<string, string> = {
  chat: 'Чат-агенты',
  function_calling: 'Агенты с инструментами',
  multi_agent: 'Мультиагентные сценарии',
  rag: 'RAG-агенты',
};

const groupOrder = (code: string): number => {
  const index = GROUP_ORDER.indexOf(code);
  return index === -1 ? Number.MAX_SAFE_INTEGER : index;
};

const groupLabel = (code: string): string =>
  GROUP_LABELS[code] ?? code.replace(/_/g, ' ').replace(/\b\w/g, (letter) => letter.toUpperCase());

const formatWeight = (weight: number): string =>
  Number.isInteger(weight) ? `${weight}%` : `${Number(weight.toFixed(1))}%`;

const sortGroups = <T extends { code: string; name: string }>(groups: T[]): T[] =>
  groups.sort((left, right) => groupOrder(left.code) - groupOrder(right.code) || left.name.localeCompare(right.name));

const extractGroups = (template: MetricLibraryTemplateResponse): Array<{ code: string; name: string; weight: number }> => {
  const groupWeights = template.templateConfig?.groupWeights;
  if (groupWeights && typeof groupWeights === 'object' && !Array.isArray(groupWeights)) {
    return sortGroups(
      Object.entries(groupWeights as Record<string, unknown>).map(([code, weight]) => ({
        code,
        name: groupLabel(code),
        weight: Number(weight) || 0,
      }))
    );
  }

  const groups = template.templateConfig?.groups;
  if (!Array.isArray(groups)) {
    return [];
  }
  const mappedGroups = groups
    .map((group) => {
      if (!group || typeof group !== 'object') {
        return null;
      }
      const record = group as Record<string, unknown>;
      const code = String(record.code ?? record.groupCode ?? record.name ?? record.groupName ?? 'group');
      const name = groupLabel(code);
      const weight = Number(record.weightPercent ?? record.weight ?? 0);
      return { code, name, weight: Number.isFinite(weight) ? weight : 0 };
    })
    .filter((group): group is { code: string; name: string; weight: number } => Boolean(group));
  return sortGroups(mappedGroups);
};

export const MetricLibraryWorkspace: React.FC<MetricLibraryWorkspaceProps> = ({
  templates,
  selectedTemplate,
  isLoading = false,
  errorMessage,
  isApplying = false,
  comparison,
  onSelectTemplate,
  onApplyTemplate,
  onCloneTemplate,
  onCompareTemplate,
}) => {
  if (isLoading && templates.length === 0) {
    return <div className={styles.loadingState}>Загружаем библиотеку метрик...</div>;
  }

  if (errorMessage) {
    return <div className={styles.errorState}>Не удалось загрузить библиотеку: {errorMessage}</div>;
  }

  const selected = selectedTemplate ?? templates[0] ?? null;
  const selectedGroups = selected ? extractGroups(selected) : [];

  return (
    <div className={styles.layout}>
      <div className={styles.mainColumn}>
        <SectionPanel title="Шаблоны метрик" subtitle="Готовые наборы весов и порогов для разных типов ИИ-агентов.">
          <div className={styles.templateGrid}>
            {templates.map((template) => (
              <Button
                type="button"
                key={template.id}
                className={`${styles.selectableCard} ${selected?.id === template.id ? styles.selectableCardActive : ''}`}
                onClick={() => onSelectTemplate(template)}
              >
                <div className={styles.cardHeaderRow}>
                  <h3 className={styles.cardTitle}>{template.name}</h3>
                  <StatusPill value={template.recommended ? 'recommended' : template.status} />
                </div>
                <p className={styles.cardDescription}>{template.description}</p>
                <div className={styles.cardMeta}>
                  <span className={styles.groupPill}>v{template.version}</span>
                  <span className={styles.groupPill}>
                    {template.supportedAgentTypes.map((type) => AGENT_TYPE_LABELS[type] ?? type).join(', ') || 'Все агенты'}
                  </span>
                </div>
              </Button>
            ))}
          </div>
        </SectionPanel>
      </div>

      <aside className={styles.sideColumn}>
        <SectionPanel
          title={selected?.name ?? 'Шаблон не выбран'}
          subtitle={selected?.description ?? 'Выберите шаблон из списка.'}
          actions={
            selected ? (
              <Button
                type="button"
                className={styles.primaryButton}
                onClick={() => onApplyTemplate(selected)}
                disabled={isApplying}
              >
                <ShieldCheck size={16} />
                Применить
              </Button>
            ) : null
          }
        >
          {selected ? (
            <div className={styles.stack}>
              <div className={styles.cardMeta}>
                <StatusPill value={selected.status} />
                {selected.recommended ? <span className={styles.priorityPill}>Рекомендуемый</span> : null}
              </div>
              {selectedGroups.length ? (
                selectedGroups.map((group) => (
                  <div key={group.code} className={styles.stack}>
                    <div className={styles.metricRow}>
                      <span className={styles.insightTitle}>{group.name}</span>
                      <strong>{formatWeight(group.weight)}</strong>
                    </div>
                    <ProgressLine value={group.weight} />
                  </div>
                ))
              ) : (
                <div className={styles.formulaBox}>Конфигурация шаблона хранится в JSON и будет применена на стороне бэка.</div>
              )}
            </div>
          ) : (
            <div className={styles.emptyState}>Нет активных шаблонов.</div>
          )}
        </SectionPanel>

        <SectionPanel title="Действия">
          <div className={styles.stack}>
            <Button type="button" className={styles.secondaryButton} onClick={() => selected && onCloneTemplate?.(selected)} disabled={!selected}>
              <Copy size={16} />
              Клонировать
            </Button>
            <Button type="button" className={styles.secondaryButton} onClick={() => selected && onCompareTemplate?.(selected)} disabled={!selected}>
              <GitCompareArrows size={16} />
              Сравнить
            </Button>
            <div className={styles.formulaBox}>Применение создает модель оценки, клонирование создает новый шаблон, сравнение показывает различия весов и JSON-конфигурации.</div>
          </div>
        </SectionPanel>

        {comparison ? (
          <SectionPanel title="Сравнение шаблонов" subtitle={`${comparison.leftTemplate.name} → ${comparison.rightTemplate.name}`}>
            <div className={styles.stack}>
              {comparison.groupWeightDiffs.slice(0, 6).map((diff) => (
                <div className={styles.contributorRow} key={diff.groupCode}>
                  <span>{groupLabel(diff.groupCode)}</span>
                  <strong>{formatWeight(diff.leftWeight)} → {formatWeight(diff.rightWeight)}</strong>
                </div>
              ))}
              {comparison.configDiffKeys.length ? (
                <div className={styles.formulaBox}>Отличаются ключи: {comparison.configDiffKeys.slice(0, 6).join(', ')}</div>
              ) : null}
            </div>
          </SectionPanel>
        ) : null}
      </aside>
    </div>
  );
};
