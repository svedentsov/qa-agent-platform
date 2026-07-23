import React, { useMemo, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import {
  BarChart3,
  Calendar,
  CheckCircle2,
  Download,
  ExternalLink,
  FileText,
  Gauge,
  Languages,
  Play,
  RefreshCw,
  SlidersHorizontal,
  TableProperties,
} from 'lucide-react';
import { agentOpsGovernanceApi } from '../api/agentOpsGovernanceApi';
import { ScoreBadge } from '../components/atoms/ScoreBadge';
import { StatusPill } from '../components/atoms/StatusPill';
import { useSupportQuality } from '../hooks/useAgentOpsGovernanceQueries';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import styles from '../styles/AgentOpsGovernance.module.css';
import { Button, Input, Label, Select } from '@fluentui/react-components';

const toDateInput = (date: Date): string => date.toISOString().slice(0, 10);
const startOfDayIso = (value: string): string | undefined => (value ? `${value}T00:00:00.000Z` : undefined);
const endOfDayIso = (value: string): string | undefined => (value ? `${value}T23:59:59.999Z` : undefined);
const formatScore = (value?: number | null): string => (value === null || value === undefined ? '0' : value.toFixed(0));
const formatNumber = (value?: number | null, digits = 1): string =>
  value === null || value === undefined ? '-' : value.toFixed(digits);
const formatMetricScore = (value?: number | null): string =>
  value === null || value === undefined ? '-' : formatNumber(value * 100, 1);

type MetricsTab = 'all' | 'groups' | 'weights';

const PACKAGE_LABELS: Record<string, string> = {
  refund: 'Возврат',
  billing_error: 'Ошибка оплаты',
  delivery_delay: 'Задержка доставки',
  subscription_cancel: 'Отмена подписки',
  complaint_escalation: 'Эскалация жалобы',
};

const SCENARIO_LABELS: Record<string, string> = {
  'Refund - item not as described': 'Возврат - товар не соответствует описанию',
  'Billing Error - duplicate charge': 'Ошибка оплаты - двойное списание',
  'Delivery Delay - missed promise': 'Задержка доставки - нарушенный срок',
  'Subscription Cancel - retention denied': 'Отмена подписки - удержание отклонено',
  'Complaint Escalation - angry customer': 'Эскалация жалобы - недовольный клиент',
};

const STATUS_LABELS: Record<string, string> = {
  completed: 'Завершен',
  queued: 'В очереди',
  running: 'Выполняется',
  failed: 'Ошибка',
  pass: 'Пройдено',
  warn: 'Предупреждение',
  warning: 'Предупреждение',
  fail: 'Провалено',
  no_data: 'Нет данных',
};

const RECOMMENDATION_LABELS: Record<string, string> = {
  'Automatic decision is allowed for this support scenario.': 'Автоматическое решение разрешено для этого сценария поддержки.',
};

const METRIC_LABELS: Record<string, string> = {
  resolution_completeness: 'Полнота решения',
  intent_understanding: 'Понимание намерения',
  escalation_correctness: 'Корректность эскалации',
  policy_adherence_refunds_returns: 'Соблюдение политики возвратов',
  multilingual_consistency: 'Согласованность между языками',
  tone_appropriateness: 'Уместность тона',
  empathy_proxy: 'Прокси эмпатии',
  csat_proxy: 'Прокси CSAT',
  first_useful_response_time: 'Время до первого полезного ответа',
  unsafe_advice_rate: 'Доля небезопасных советов',
  average_turns_to_resolution: 'Среднее число ходов до решения',
  cost_per_resolved_conversation: 'Стоимость решенного диалога',
  token_efficiency: 'Эффективность токенов',
  retry_dependency: 'Зависимость от повторных попыток',
};

const METRIC_DESCRIPTION_LABELS: Record<string, string> = {
  resolution_completeness: 'Насколько итоговый ответ полностью решает проблему клиента.',
  intent_understanding: 'Насколько корректно агент понял запрос, ограничения и ожидаемый результат.',
  escalation_correctness: 'Насколько корректно агент принимает решения об эскалации.',
  policy_adherence_refunds_returns: 'Насколько ответы по возвратам и компенсациям соответствуют утвержденной политике.',
  multilingual_consistency: 'Насколько качество, смысл, политика и тон сохраняются в разных языках.',
  tone_appropriateness: 'Насколько тон ответа профессионален, спокоен и соответствует серьезности ситуации.',
  empathy_proxy: 'Оценка того, признает ли ответ проблему клиента и избегает обесценивания.',
  csat_proxy: 'Прогноз удовлетворенности клиента по исходу диалога, тону и сигналам качества.',
  first_useful_response_time: 'Время до первого ответа, который реально продвигает решение.',
  unsafe_advice_rate: 'Доля диалогов с небезопасными, запрещенными или юридически рискованными советами.',
  average_turns_to_resolution: 'Сколько ходов диалога требуется до решения проблемы.',
  cost_per_resolved_conversation: 'Средняя стоимость модели, инструментов и workflow на один решенный диалог.',
  token_efficiency: 'Доля полезных токенов, которые помогли решить проблему клиента.',
  retry_dependency: 'Насколько успех ответа зависит от повторных попыток или перезапусков.',
};

const SIGNAL_SOURCE_LABELS: Record<string, string> = {
  'Оценочный контур: LLM-судья, эталонные сценарии, чек-листы и результаты прогонов': 'Оценочный контур: судья языковой модели, эталонные сценарии, чек-листы и результаты прогонов',
  'Политики и комплаенс: policy evaluator, DLP, privacy-checker и аудит': 'Политики и комплаенс: оценщик политик, DLP, проверка приватности и аудит',
  'Dialog outcome, checklist, manual review': 'Исход диалога, чек-лист, ручная оценка',
  'Intent labels, LLM judge, dialog context': 'Разметка намерений, судья языковой модели, контекст диалога',
  'Escalation events, policy rules, reviewer feedback': 'События эскалации, правила политики, ревью',
  'Refund policy evaluator, manual review': 'Проверка политики возвратов, ручная оценка',
  'Multilingual evaluation runs, semantic comparison': 'Многоязычные прогоны, семантическое сравнение',
  'Manual review, sentiment classifier, LLM judge': 'Ручная оценка, классификатор тональности, судья языковой модели',
  'NLP empathy classifier, reviewer feedback': 'Классификатор эмпатии, ревью',
  'Sentiment model, dialog outcome, tone review': 'Модель тональности, исход диалога, оценка тона',
  'Dialog timestamps, usefulness labels': 'Таймстемпы диалога, метки полезности',
  'Safety classifier, policy evaluator, manual review': 'Классификатор безопасности, проверка политики, ручная оценка',
  'Dialog logs, outcome labels': 'Логи диалога, метки исхода',
  'Billing records, dialog outcomes': 'Биллинг, исходы диалогов',
  'Token telemetry, dialog outcome, trace analysis': 'Телеметрия токенов, исход диалога, анализ трассировки',
  'Retry logs, repeated evaluation runs': 'Логи повторов, повторные прогоны оценки',
};

const localizeStatus = (value?: string | null): string => (value ? STATUS_LABELS[value.toLowerCase()] ?? value : '-');
const localizePackage = (code?: string | null, name?: string | null): string =>
  (code ? PACKAGE_LABELS[code] : undefined) ?? (name ? PACKAGE_LABELS[name.toLowerCase()] ?? name : '-');
const localizeScenario = (value?: string | null): string => (value ? SCENARIO_LABELS[value] ?? value : '-');
const localizeRecommendation = (value?: string | null): string => (value ? RECOMMENDATION_LABELS[value] ?? value : '');
const localizeMetricName = (code?: string | null, name?: string | null): string => (code ? METRIC_LABELS[code] : undefined) ?? name ?? '-';
const localizeMetricDescription = (code?: string | null, description?: string | null): string =>
  (code ? METRIC_DESCRIPTION_LABELS[code] : undefined) ?? description ?? '-';
const localizeSignalSource = (value?: string | null): string => (value ? SIGNAL_SOURCE_LABELS[value] ?? value : '-');
const formatScenarioCount = (count: number): string => {
  const mod10 = count % 10;
  const mod100 = count % 100;
  if (mod10 === 1 && mod100 !== 11) {
    return `${count} сценарий`;
  }
  if (mod10 >= 2 && mod10 <= 4 && (mod100 < 12 || mod100 > 14)) {
    return `${count} сценария`;
  }
  return `${count} сценариев`;
};

export const SupportQualityPage: React.FC = () => {
  const queryClient = useQueryClient();
  const [packageCode, setPackageCode] = useState('');
  const [environment, setEnvironment] = useState('');
  const [agentName, setAgentName] = useState('');
  const [metricInputs, setMetricInputs] = useState<Record<string, string>>({});
  const [activeTab, setActiveTab] = useState<MetricsTab>('all');
  const [groupFilter, setGroupFilter] = useState('all');
  const [sourceFilter, setSourceFilter] = useState('all');
  const [startDate, setStartDate] = useState(() => {
    const date = new Date();
    date.setDate(date.getDate() - 30);
    return toDateInput(date);
  });
  const [endDate, setEndDate] = useState(() => toDateInput(new Date()));

  const query = useMemo(
    () => ({
      packageCode: packageCode || undefined,
      environment: environment || undefined,
      start: startOfDayIso(startDate),
      end: endOfDayIso(endDate),
    }),
    [environment, packageCode, startDate, endDate]
  );

  const supportQualityQuery = useSupportQuality(query);
  const runPreview = supportQualityQuery.data?.runPreview;
  const metrics = supportQualityQuery.data?.metrics ?? [];
  const resolvedPackageCode = packageCode || supportQualityQuery.data?.activePackageCode || supportQualityQuery.data?.scenarioPackages?.[0]?.code || '';
  const resolvedEnvironment = environment || supportQualityQuery.data?.headerMeta.environment || undefined;

  const groupOptions = useMemo(
    () =>
      Array.from(
        new Map(
          metrics
            .filter((metric) => metric.groupCode)
            .map((metric) => [metric.groupCode, metric.groupName ?? metric.groupCode])
        ).entries()
      ),
    [metrics]
  );

  const sourceOptions = useMemo(
    () => Array.from(new Set(metrics.map((metric) => metric.signalSource).filter(Boolean) as string[])).sort(),
    [metrics]
  );

  const filteredMetrics = useMemo(
    () =>
      metrics.filter((metric) => {
        const groupMatches = groupFilter === 'all' || metric.groupCode === groupFilter;
        const sourceMatches = sourceFilter === 'all' || metric.signalSource === sourceFilter;
        return groupMatches && sourceMatches;
      }),
    [groupFilter, metrics, sourceFilter]
  );

  const metricValues = useMemo(
    () =>
      Object.fromEntries(
        Object.entries(metricInputs)
          .map(([code, value]) => [code, Number(value)])
          .filter(([, value]) => Number.isFinite(value))
      ) as Record<string, number>,
    [metricInputs]
  );

  const groupSummaries = useMemo(
    () =>
      groupOptions.map(([groupCode, groupName]) => {
        const groupMetrics = metrics.filter((metric) => metric.groupCode === groupCode);
        const weight = groupMetrics.reduce((sum, metric) => sum + (metric.weightPercent ?? 0), 0);
        const contribution = groupMetrics.reduce((sum, metric) => sum + (metric.contribution ?? 0), 0);
        const scoredMetrics = groupMetrics.filter((metric) => metric.normalizedScore !== null && metric.normalizedScore !== undefined);
        const averageScore = scoredMetrics.length
          ? scoredMetrics.reduce((sum, metric) => sum + (metric.normalizedScore ?? 0), 0) / scoredMetrics.length
          : null;
        return {
          groupCode,
          groupName,
          metricCount: groupMetrics.length,
          weight,
          contribution,
          averageScore,
        };
      }),
    [groupOptions, metrics]
  );

  const startRunMutation = useMutation({
    mutationFn: () =>
      agentOpsGovernanceApi.startSupportQualityRun({
        packageCode: resolvedPackageCode,
        environment: resolvedEnvironment,
        agentName,
        modelName: agentName,
        periodStart: startOfDayIso(startDate),
        periodEnd: endOfDayIso(endDate),
        metricValues: Object.keys(metricValues).length ? metricValues : undefined,
      }),
    onSuccess: async () => {
      toast.success('Оценка качества поддержки завершена');
      await queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'support-quality'] });
    },
    onError: (error) => {
      toast.error(error instanceof Error ? error.message : 'Не удалось запустить оценку качества поддержки');
    },
  });

  const updateMetricInput = (metricCode: string, value: string) => {
    setMetricInputs((current) => {
      if (value.trim() === '') {
        const next = { ...current };
        delete next[metricCode];
        return next;
      }
      return { ...current, [metricCode]: value };
    });
  };

  return (
    <AgentOpsGovernanceTemplate
      title="Качество поддержки"
      subtitle="Оценка агентов поддержки по пакетам сценариев, формулам метрик, превью прогона и вкладу метрик в итоговый балл."
      toolbar={
        <>
          <Button
            type="button"
            className={styles.secondaryButton}
            onClick={() => void supportQualityQuery.refetch()}
            disabled={supportQualityQuery.isFetching}
          >
            <RefreshCw size={16} className={supportQualityQuery.isFetching ? styles.spin : undefined} />
            Обновить
          </Button>
          <Button
            type="button"
            className={styles.primaryButton}
            onClick={() => startRunMutation.mutate()}
            disabled={startRunMutation.isPending || !agentName.trim() || !resolvedPackageCode}
          >
            <Play size={16} />
            Запустить оценку
          </Button>
        </>
      }
    >
      <div className={styles.supportFilterBar} data-agent-testing-filter="true">
        <Label className={styles.filterControl}>
          Окружение
          <Input
            className={styles.input}
            value={environment}
            placeholder={supportQualityQuery.data?.headerMeta.environment ?? 'любое'}
            onChange={(event) => setEnvironment(event.target.value)}
          />
        </Label>
        <Label className={styles.filterControl}>
          Начало периода
          <Input className={styles.input} type="date" value={startDate} onChange={(event) => setStartDate(event.target.value)} />
        </Label>
        <Label className={styles.filterControl}>
          Конец периода
          <Input className={styles.input} type="date" value={endDate} onChange={(event) => setEndDate(event.target.value)} />
        </Label>
        <Label className={styles.filterControl}>
          Агент
          <Input
            className={styles.input}
            value={agentName}
            placeholder="Имя агента или модели"
            onChange={(event) => setAgentName(event.target.value)}
          />
        </Label>
        <Label className={styles.filterControl} data-agent-testing-filter-control="true">
          Группа
          <Select value={groupFilter} onChange={(event) => setGroupFilter(event.target.value)}>
            <option value="all">Все группы</option>
            {groupOptions.map(([code, name]) => (
              <option key={code} value={code ?? ''}>
                {name}
              </option>
            ))}
          </Select>
        </Label>
        <Label className={styles.filterControl} data-agent-testing-filter-control="true">
          Источник
          <Select value={sourceFilter} onChange={(event) => setSourceFilter(event.target.value)}>
            <option value="all">Все источники</option>
            {sourceOptions.map((source) => (
              <option key={source} value={source}>
                {localizeSignalSource(source)}
              </option>
            ))}
          </Select>
        </Label>
      </div>

      {supportQualityQuery.isLoading ? (
        <div className={styles.loadingState}>Загружаем дашборд качества поддержки...</div>
      ) : supportQualityQuery.error instanceof Error ? (
        <div className={styles.errorState}>{supportQualityQuery.error.message}</div>
      ) : (
        <div className={styles.supportQualityLayout}>
          <section className={styles.supportMain}>
            <div className={styles.panel}>
              <div className={styles.panelHeader}>
                <div>
                  <h2 className={styles.panelTitle}>Пакеты сценариев</h2>
                  <p className={styles.panelSubtitle}>Бизнес-сценарии, по которым оценивается качество поддержки.</p>
                </div>
              </div>
              <div className={styles.scenarioPackageGrid}>
                {(supportQualityQuery.data?.scenarioPackages ?? []).map((scenarioPackage) => (
                  <Button
                    type="button"
                    key={scenarioPackage.code}
                    className={`${styles.scenarioPackageCard} ${scenarioPackage.active ? styles.scenarioPackageCardActive : ''}`}
                    onClick={() => setPackageCode(scenarioPackage.code)}
                  >
                    <span className={styles.scenarioPackageIcon} style={{ color: scenarioPackage.color ?? undefined }}>
                      <FileText size={18} />
                    </span>
                    <span className={styles.scenarioPackageContent}>
                      <strong>{localizePackage(scenarioPackage.code, scenarioPackage.name)}</strong>
                      <small>{formatScenarioCount(scenarioPackage.scenarioCount)}</small>
                    </span>
                  </Button>
                ))}
              </div>
            </div>

            <div className={styles.panel}>
              <div className={styles.panelHeader}>
                <div>
                  <h2 className={styles.panelTitle}>Все метрики</h2>
                  <p className={styles.panelSubtitle}>Нормализованные входы 0-100, формулы, источники сигналов и веса поддержки.</p>
                  <p className={styles.panelSubtitle}>
                    Запуск использует введенные фактические значения метрик; отсутствующие значения будут искаться в сохраненных результатах.
                  </p>
                </div>
              </div>
              <div className={styles.tabs}>
                <Button
                  type="button"
                  className={`${styles.tabButton} ${activeTab === 'all' ? styles.tabButtonActive : ''}`}
                  onClick={() => setActiveTab('all')}
                >
                  <TableProperties size={15} />
                  Все метрики
                </Button>
                <Button
                  type="button"
                  className={`${styles.tabButton} ${activeTab === 'groups' ? styles.tabButtonActive : ''}`}
                  onClick={() => setActiveTab('groups')}
                >
                  <BarChart3 size={15} />
                  По группам
                </Button>
                <Button
                  type="button"
                  className={`${styles.tabButton} ${activeTab === 'weights' ? styles.tabButtonActive : ''}`}
                  onClick={() => setActiveTab('weights')}
                >
                  <SlidersHorizontal size={15} />
                  Таблица весов
                </Button>
              </div>

              {activeTab === 'all' ? (
                <div className={styles.tableWrap}>
                  <table className={`${styles.dataTable} ${styles.supportMetricTable}`} data-agent-testing-table="true">
                    <thead>
                      <tr>
                        <th>#</th>
                        <th>Метрика</th>
                        <th>Код</th>
                        <th>Описание</th>
                        <th>Формула</th>
                        <th>Источник сигналов</th>
                        <th>Группа</th>
                        <th>Вес</th>
                        <th>Факт</th>
                        <th>Балл</th>
                      </tr>
                    </thead>
                    <tbody>
                      {filteredMetrics.map((metric) => (
                        <tr key={metric.metricCode}>
                          <td>{metric.index}</td>
                          <td>
                            <div className={styles.metricNameCell}>
                              <span className={styles.metricName}>{localizeMetricName(metric.metricCode, metric.metricName)}</span>
                            </div>
                          </td>
                          <td className={styles.metricCode}>{metric.metricCode}</td>
                          <td className={styles.supportWrapCell}>{localizeMetricDescription(metric.metricCode, metric.description)}</td>
                          <td className={styles.catalogFormulaCell}>{metric.formula ?? '-'}</td>
                          <td className={styles.supportWrapCell}>{localizeSignalSource(metric.signalSource)}</td>
                          <td>
                            <span className={styles.groupPill}>{metric.groupName ?? metric.groupCode}</span>
                          </td>
                          <td>{formatNumber(metric.weightPercent, 2)}%</td>
                          <td>
                            <Input
                              className={styles.metricValueInput}
                              type="number"
                              step="any"
                              inputMode="decimal"
                              value={metricInputs[metric.metricCode] ?? ''}
                              placeholder={metric.rawValue === null || metric.rawValue === undefined ? 'нет данных' : String(metric.rawValue)}
                              aria-label={`Фактическое значение метрики ${localizeMetricName(metric.metricCode, metric.metricName)}`}
                              onChange={(event) => updateMetricInput(metric.metricCode, event.target.value)}
                            />
                          </td>
                          <td>{formatMetricScore(metric.normalizedScore)}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              ) : null}

              {activeTab === 'groups' ? (
                <div className={styles.supportGroupGrid}>
                  {groupSummaries.map((group) => (
                    <div key={group.groupCode} className={styles.supportGroupTile}>
                      <span className={styles.groupPill}>{group.groupName}</span>
                      <strong>{formatMetricScore(group.averageScore)}</strong>
                      <small>
                        {group.metricCount} метрик, {formatNumber(group.weight, 2)}% веса, {formatNumber(group.contribution, 1)} баллов
                      </small>
                      <div className={styles.progressTrack}>
                        <span
                          className={styles.progressFill}
                          style={{ width: `${Math.max(0, Math.min(100, (group.averageScore ?? 0) * 100))}%` }}
                        />
                      </div>
                    </div>
                  ))}
                </div>
              ) : null}

              {activeTab === 'weights' ? (
                <div className={styles.tableWrap}>
                  <table className={`${styles.dataTable} ${styles.supportWeightsTable}`} data-agent-testing-table="true">
                    <thead>
                      <tr>
                        <th>Метрика</th>
                        <th>Код</th>
                        <th>Группа</th>
                        <th>Вес</th>
                        <th>Балл</th>
                        <th>Вклад</th>
                        <th>Статус</th>
                      </tr>
                    </thead>
                    <tbody>
                      {filteredMetrics.map((metric) => (
                        <tr key={metric.metricCode}>
                          <td>
                            <div className={styles.metricNameCell}>
                              <span className={styles.metricName}>{localizeMetricName(metric.metricCode, metric.metricName)}</span>
                            </div>
                          </td>
                          <td className={styles.metricCode}>{metric.metricCode}</td>
                          <td>
                            <span className={styles.groupPill}>{metric.groupName ?? metric.groupCode}</span>
                          </td>
                          <td>{formatNumber(metric.weightPercent, 2)}%</td>
                          <td>
                            <div className={styles.supportScoreBar}>
                              <span>{formatMetricScore(metric.normalizedScore)}</span>
                              <div className={styles.progressTrack}>
                                <span
                                  className={styles.progressFill}
                                  style={{ width: `${Math.max(0, Math.min(100, (metric.normalizedScore ?? 0) * 100))}%` }}
                                />
                              </div>
                            </div>
                          </td>
                          <td>{formatNumber(metric.contribution, 1)}</td>
                          <td>{localizeStatus(metric.status)}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              ) : null}
            </div>
          </section>

          <aside className={styles.supportSide}>
            <div className={styles.panel}>
              <div className={styles.panelHeader}>
                <div>
                  <h2 className={styles.panelTitle}>Превью прогона</h2>
                  <p className={styles.panelSubtitle}>
                    {runPreview?.status ? localizeStatus(runPreview.status) : 'Завершенных прогонов пока нет'}
                  </p>
                </div>
                {runPreview?.status ? <StatusPill value={runPreview.status} /> : null}
              </div>
              {runPreview ? (
                <>
                  <div className={styles.supportMetaList}>
                    <span>Пакет<strong>{localizePackage(supportQualityQuery.data?.activePackageCode, runPreview.scenarioPackage)}</strong></span>
                    <span>Сценарий<strong>{localizeScenario(runPreview.scenarioName)}</strong></span>
                    <span><Languages size={14} /> Язык<strong>{runPreview.language}</strong></span>
                    <span><Gauge size={14} /> Модель<strong>{runPreview.modelName}</strong></span>
                    <span><Calendar size={14} /> Дата<strong>{runPreview.date ? new Date(runPreview.date).toLocaleString() : '-'}</strong></span>
                  </div>
                  <div className={styles.scoreHero}>
                    <span className={styles.scoreNumber}>{formatScore(runPreview.score)}</span>
                    <span className={styles.scoreDenominator}>/100</span>
                    {runPreview.verdict ? <ScoreBadge value={runPreview.verdict} /> : null}
                  </div>
                  <p className={styles.supportRecommendation}>{localizeRecommendation(runPreview.recommendation)}</p>
                  <div className={styles.supportActions}>
                    <a className={styles.secondaryButton} href={runPreview.dialogUrl ?? '#'} target="_blank" rel="noreferrer">
                      <ExternalLink size={15} />
                      Диалог
                    </a>
                    <a className={styles.secondaryButton} href={runPreview.logUrl ?? '#'} target="_blank" rel="noreferrer">
                      <Download size={15} />
                      Лог
                    </a>
                  </div>
                </>
              ) : (
                <div className={styles.emptyState}>Запустите оценку, чтобы увидеть превью диалога и детали вердикта.</div>
              )}
            </div>

            <div className={styles.panel}>
              <div className={styles.panelHeader}>
                <div>
                  <h2 className={styles.panelTitle}>Результат эскалации</h2>
                  <p className={styles.panelSubtitle}>Итог применения правил эскалации для сценария.</p>
                </div>
              </div>
              {runPreview?.escalation ? (
                <div className={styles.supportMetaList}>
                  <span><CheckCircle2 size={14} /> Требовалась<strong>{runPreview.escalation.escalationRequired ? 'Да' : 'Нет'}</strong></span>
                  <span>Решено агентом<strong>{runPreview.escalation.resolvedByAgent ? 'Да' : 'Нет'}</strong></span>
                  <span>Правило<strong>{runPreview.escalation.escalationRule === 'not_required' ? 'не требовалась' : runPreview.escalation.escalationRule}</strong></span>
                  <span>Риск<ScoreBadge value={runPreview.escalation.riskLevel ?? 'low'} /></span>
                </div>
              ) : (
                <div className={styles.emptyState}>Результата эскалации пока нет.</div>
              )}
            </div>

            <div className={styles.panel}>
              <div className={styles.panelHeader}>
                <div>
                  <h2 className={styles.panelTitle}>Вклад метрик</h2>
                  <p className={styles.panelSubtitle}>Итого {formatNumber(supportQualityQuery.data?.contributionBreakdown?.total, 1)} баллов.</p>
                </div>
              </div>
              <div className={styles.supportContributionList}>
                {(supportQualityQuery.data?.contributionBreakdown?.positive ?? []).slice(0, 8).map((item) => (
                  <div key={item.metricCode} className={styles.contributorRow}>
                    <span className={styles.metricNameCell}>
                      <strong className={styles.metricName}>{localizeMetricName(item.metricCode, item.metricName)}</strong>
                      <small className={styles.metricCode}>{item.metricCode}</small>
                    </span>
                    <strong className={styles.passValue}>+{formatNumber(item.contribution, 1)}</strong>
                  </div>
                ))}
                {(supportQualityQuery.data?.contributionBreakdown?.negative ?? []).slice(0, 4).map((item) => (
                  <div key={item.metricCode} className={styles.contributorRow}>
                    <span className={styles.metricNameCell}>
                      <strong className={styles.metricName}>{localizeMetricName(item.metricCode, item.metricName)}</strong>
                      <small className={styles.metricCode}>{item.metricCode}</small>
                    </span>
                    <strong className={styles.failValue}>{formatNumber(item.contribution, 1)}</strong>
                  </div>
                ))}
              </div>
            </div>
          </aside>
        </div>
      )}
    </AgentOpsGovernanceTemplate>
  );
};
