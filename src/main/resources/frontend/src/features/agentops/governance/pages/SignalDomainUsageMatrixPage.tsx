import React, { useMemo, useState } from 'react';
import toast from 'react-hot-toast';
import { AlertTriangle, RefreshCw, Save } from 'lucide-react';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import { SectionPanel } from '../components/molecules/SectionPanel';
import { StatusPill } from '../components/atoms/StatusPill';
import { useSignalDomainUsageMatrix, useUpdateSignalDomainUsageCell } from '../hooks/useAgentOpsGovernanceQueries';
import {
  SignalDomainUsageCellDto,
  SignalDomainUsageDomainDto,
  SignalDomainUsageMatrixQuery,
  SignalDomainUsageRowDto,
  SignalDomainUsageStatus,
} from '../types';
import { withChangedBy } from '../utils/currentActor';
import { canonicalDomainCode, displayDomainName } from '../utils/metricDomains';
import styles from '../styles/AgentOpsGovernance.module.css';
import { Button, Checkbox, Label, SearchBox, Select, Textarea } from '../components/GovernanceControls';

const STATUS_OPTIONS: SignalDomainUsageStatus[] = [
  'REQUIRED',
  'OPTIONAL',
  'HARD_GATE_SOURCE',
  'INHERITED',
  'OVERRIDDEN',
  'NOT_USED',
];

const statusLabel = (status?: string | null): string => ({
  REQUIRED: 'Обязательный',
  OPTIONAL: 'Опциональный',
  HARD_GATE_SOURCE: 'Источник жесткого шлюза',
  INHERITED: 'Унаследован',
  OVERRIDDEN: 'Переопределен',
  NOT_USED: 'Не используется',
}[status ?? ''] ?? status ?? '-');

const cellOriginLabel = (cell: SignalDomainUsageCellDto): string => {
  if (cell.inherited) {
    return 'наследование';
  }
  if (cell.overridden) {
    return 'переопределение';
  }
  return cell.computedStatus ? 'авто' : 'вручную';
};

const signalTypeLabel = (value?: string | null): string => ({
  raw: 'Сырой',
  derived: 'Производный',
  aggregate: 'Агрегированный',
  system: 'Системный',
}[value ?? ''] ?? value ?? 'сигнал');

const sourceLabel = (value?: string | null): string => ({
  judge: 'Судья языковой модели',
  event: 'Событие',
  manual: 'Вручную',
  system: 'Система',
  trace: 'Трассировка',
  metric: 'Метрика',
}[value ?? ''] ?? value ?? '-');

const statusTone = (status?: string | null): string => {
  switch (status) {
    case 'HARD_GATE_SOURCE':
      return 'critical';
    case 'REQUIRED':
    case 'OVERRIDDEN':
      return 'warning';
    case 'OPTIONAL':
    case 'INHERITED':
      return 'success';
    default:
      return '';
  }
};

const normalizedOption = (value: string): string | undefined => (value && value !== 'all' ? value : undefined);
const normalizedDomainOption = (value: string): string | undefined => normalizedOption(canonicalDomainCode(value));

const cellClassName = (cell: SignalDomainUsageCellDto, selected: boolean): string => [
  styles.domainUsageCell,
  styles[`domainUsageCell${cell.usageStatus.replaceAll('_', '')}` as keyof typeof styles] ?? '',
  selected ? styles.domainUsageCellSelected : '',
  cell.inconsistencyCodes.length ? styles.domainUsageCellIssue : '',
].filter(Boolean).join(' ');

export const SignalDomainUsageMatrixPage: React.FC = () => {
  const [queryText, setQueryText] = useState('');
  const [signalType, setSignalType] = useState('all');
  const [status, setStatus] = useState('all');
  const [source, setSource] = useState('all');
  const [domain, setDomain] = useState('security');
  const [differencesOnly, setDifferencesOnly] = useState(false);
  const [selectedCell, setSelectedCell] = useState<SignalDomainUsageCellDto | null>(null);
  const [draftStatus, setDraftStatus] = useState<SignalDomainUsageStatus>('OPTIONAL');
  const [overrideReason, setOverrideReason] = useState('');
  const matrixQuery: SignalDomainUsageMatrixQuery = useMemo(() => ({
    query: queryText.trim() || undefined,
    signalType: normalizedOption(signalType),
    status: normalizedOption(status),
    source: normalizedOption(source),
    domain: normalizedDomainOption(domain),
    differencesOnly,
  }), [differencesOnly, domain, queryText, signalType, source, status]);
  const matrix = useSignalDomainUsageMatrix(matrixQuery);
  const mutation = useUpdateSignalDomainUsageCell();
  const summary = matrix.data?.summary;
  const panel = matrix.data?.selectedDomain;
  const domains = useMemo<SignalDomainUsageDomainDto[]>(() => {
    const byCode = new Map<string, SignalDomainUsageDomainDto>();
    (matrix.data?.domains ?? []).forEach((item) => {
      const code = canonicalDomainCode(item.code);
      if (!code || byCode.has(code)) {
        return;
      }
      byCode.set(code, {
        ...item,
        code,
        name: displayDomainName(code, item.name),
        parentDomainCode: canonicalDomainCode(item.parentDomainCode) || null,
      });
    });
    return Array.from(byCode.values());
  }, [matrix.data?.domains]);
  const rows = useMemo<SignalDomainUsageRowDto[]>(() => (matrix.data?.rows ?? []).map((row) => ({
    ...row,
    cells: row.cells.map((cell) => ({
      ...cell,
      domainCode: canonicalDomainCode(cell.domainCode),
    })),
  })), [matrix.data?.rows]);
  const selectedDomainName = selectedCell
    ? domains.find((item) => item.code === canonicalDomainCode(selectedCell.domainCode))?.name ?? displayDomainName(selectedCell.domainCode)
    : null;
  const matrixErrorMessage = matrix.error instanceof Error
    ? matrix.error.message
    : 'Не удалось загрузить матрицу использования сигналов';

  const chooseCell = (cell: SignalDomainUsageCellDto) => {
    setSelectedCell(cell);
    setDraftStatus(cell.explicitStatus || cell.usageStatus);
    setOverrideReason(cell.overrideReason ?? '');
    setDomain(canonicalDomainCode(cell.domainCode));
  };

  const saveCell = () => {
    if (!selectedCell) {
      return;
    }
    mutation.mutate(withChangedBy({
      signalCode: selectedCell.signalCode,
      domainCode: canonicalDomainCode(selectedCell.domainCode),
      usageStatus: draftStatus,
      overrideReason: overrideReason.trim() || undefined,
    }), {
      onSuccess: () => {
        toast.success('Статус ячейки сохранен');
        setSelectedCell(null);
      },
      onError: () => toast.error('Не удалось сохранить статус ячейки'),
    });
  };

  return (
    <AgentOpsGovernanceTemplate
      title="Использование сигналов по доменам"
      subtitle="Матрица сигнал x домен с источниками жестких шлюзов, наследованием, переопределениями и несоответствиями"
      toolbar={
        <Button className={styles.secondaryButton} type="button" onClick={() => void matrix.refetch()} disabled={matrix.isFetching}>
          <RefreshCw size={16} />
          Обновить
        </Button>
      }
    >
      <SectionPanel title="Фильтры">
        <div className={styles.filterBar}>
          <Label className={styles.filterControl}>
            Поиск
            <SearchBox
              className={styles.domainUsageSearch}
              size="medium"
              value={queryText}
              onChange={(event) => setQueryText(event.target.value)}
              placeholder="policy_violation_flag"
              aria-label="Поиск сигнала"
            />
          </Label>
          <Label className={styles.filterControl}>
            Тип сигнала
            <Select value={signalType} onChange={(event) => setSignalType(event.target.value)}>
              <option value="all">Все типы</option>
              {(matrix.data?.filters?.signalTypes ?? []).map((item) => <option key={item} value={item}>{signalTypeLabel(item)}</option>)}
            </Select>
          </Label>
          <Label className={styles.filterControl}>
            Статус
            <Select value={status} onChange={(event) => setStatus(event.target.value)}>
              <option value="all">Все статусы</option>
              {(matrix.data?.filters?.statuses ?? STATUS_OPTIONS).map((item) => <option key={item} value={item}>{statusLabel(item)}</option>)}
            </Select>
          </Label>
          <Label className={styles.filterControl}>
            Источник
            <Select value={source} onChange={(event) => setSource(event.target.value)}>
              <option value="all">Все источники</option>
              {(matrix.data?.filters?.sources ?? []).map((item) => <option key={item} value={item}>{sourceLabel(item)}</option>)}
            </Select>
          </Label>
          <Label className={styles.filterControl}>
            Домен
            <Select value={domain} onChange={(event) => setDomain(event.target.value)}>
              {domains.map((item) => <option key={item.code} value={item.code}>{item.name}</option>)}
            </Select>
          </Label>
          <Label className={styles.toggleLabel}>
            <Checkbox  checked={differencesOnly} onChange={(event) => setDifferencesOnly(event.target.checked)} />
            Только различия
          </Label>
        </div>
      </SectionPanel>

      <div className={styles.kpiGrid}>
        <article className={styles.kpiTile}><span className={styles.kpiTitle}>Сигналы</span><strong className={styles.kpiValue}>{summary?.totalSignals ?? 0}</strong><small className={styles.kpiMeta}>в матрице</small></article>
        <article className={styles.kpiTile}><span className={styles.kpiTitle}>Домены</span><strong className={styles.kpiValue}>{domains.length || (summary?.totalDomains ?? 0)}</strong><small className={styles.kpiMeta}>активных колонок</small></article>
        <article className={styles.kpiTile}><span className={styles.kpiTitle}>Жесткие шлюзы</span><strong className={styles.kpiValue}>{summary?.hardGateCells ?? 0}</strong><small className={styles.kpiMeta}>источников шлюзов</small></article>
        <article className={styles.kpiTile}><span className={styles.kpiTitle}>Несоответствия</span><strong className={styles.kpiValue}>{summary?.inconsistencyCount ?? 0}</strong><small className={styles.kpiMeta}>{summary?.overriddenCells ?? 0} переопределений</small></article>
      </div>

      <div className={styles.signalCoverageLayout}>
        <div className={styles.signalCoverageMain}>
          <SectionPanel title="Матрица" subtitle={`${rows.length} сигналов · ${domains.length} доменов`}>
            {matrix.isLoading ? <div className={styles.emptyState}>Загрузка матрицы...</div> : null}
            {!matrix.isLoading && matrix.error ? <div className={styles.emptyState}>Не удалось загрузить матрицу: {matrixErrorMessage}</div> : null}
            {!matrix.isLoading && !matrix.error && !rows.length ? <div className={styles.emptyState}>По выбранным фильтрам данных нет</div> : null}
            {rows.length ? (
              <div className={styles.signalCoverageTableWrap}>
                <table className={styles.domainUsageMatrix}>
                  <caption className={styles.visuallyHidden}>Использование сигналов по доменам метрик</caption>
                  <thead>
                    <tr>
                      <th scope="col">Сигнал</th>
                      {domains.map((item) => <th scope="col" key={item.code}>{item.name}</th>)}
                    </tr>
                  </thead>
                  <tbody>
                    {rows.map((row) => (
                      <tr key={row.signalCode}>
                        <th scope="row">
                          <span className={styles.domainUsageSignal}>
                            <strong>{row.displayName}</strong>
                            <small>{row.signalCode} · {signalTypeLabel(row.signalType)} · {row.metricCodes.length} метрик</small>
                          </span>
                        </th>
                        {domains.map((item) => {
                          const cell = row.cells.find((candidate) => candidate.domainCode === item.code);
                          if (!cell) {
                            return <td key={item.code}>-</td>;
                          }
                          const selected = selectedCell?.signalCode === cell.signalCode && canonicalDomainCode(selectedCell.domainCode) === cell.domainCode;
                          return (
                            <td key={item.code}>
                              <Button
                                type="button"
                                data-button-height="auto"
                                className={cellClassName(cell, selected)}
                                aria-label={`${row.displayName}, ${item.name}: ${statusLabel(cell.usageStatus)}, ${cellOriginLabel(cell)}`}
                                aria-pressed={selected}
                                onClick={() => chooseCell(cell)}
                              >
                                <strong>{statusLabel(cell.usageStatus)}</strong>
                                <span>{cellOriginLabel(cell)}</span>
                                {cell.inconsistencyCodes.length ? <AlertTriangle size={14} /> : null}
                              </Button>
                            </td>
                          );
                        })}
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            ) : null}
          </SectionPanel>
        </div>

        <aside className={styles.signalCoverageRail}>
          <SectionPanel title={displayDomainName(panel?.domain?.code, panel?.domain?.name) || 'Домен'} subtitle={panel?.domain?.description ?? undefined}>
            <div className={styles.metricRiskDetailList}>
              <div><span>Модель оценки</span><strong>{panel?.evaluationModel ?? '-'}</strong></div>
              <div><span>Жесткие шлюзы</span><strong>{panel?.hardGateSignals ?? 0}</strong></div>
              <div><span>Родитель</span><strong>{panel?.parentDomainCode ? displayDomainName(panel.parentDomainCode) : '-'}</strong></div>
              <div><span>Переопределения</span><strong>{panel?.overrideCount ?? 0}</strong></div>
            </div>
          </SectionPanel>

          <SectionPanel title="Редактирование ячейки">
            {selectedCell ? (
              <div className={styles.domainUsageEditor}>
                <div>
                  <strong>{selectedCell.signalCode}</strong>
                  <small>{selectedDomainName} · вычислено: {statusLabel(selectedCell.computedStatus)}</small>
                </div>
                <Label className={styles.filterControl}>
                  Статус
                  <Select value={draftStatus} onChange={(event) => setDraftStatus(event.target.value)}>
                    {STATUS_OPTIONS.map((item) => <option key={item} value={item}>{statusLabel(item)}</option>)}
                  </Select>
                </Label>
                <Label className={styles.filterControl}>
                  Причина переопределения
                  <Textarea className={styles.textarea} rows={3} value={overrideReason} onChange={(event) => setOverrideReason(event.target.value)} />
                </Label>
                <Button className={styles.primaryButton} type="button" onClick={saveCell} disabled={mutation.isPending}>
                  <Save size={16} />
                  Сохранить
                </Button>
              </div>
            ) : (
              <div className={styles.emptyState}>Выберите ячейку матрицы для изменения статуса.</div>
            )}
          </SectionPanel>

          <SectionPanel title="Критические сигналы">
            <div className={styles.metricRiskSignalList}>
              {(panel?.criticalSignals ?? []).slice(0, 12).map((signal) => (
                <Button key={`${signal.signalCode}-${signal.usageStatus}`} type="button">
                  <span>
                    <strong>{signal.displayName}</strong>
                    <small>{signal.signalCode} · {signal.metricCodes.join(', ') || 'без метрик'}</small>
                  </span>
                    <StatusPill value={statusTone(signal.usageStatus)} />
                </Button>
              ))}
              {!panel?.criticalSignals?.length ? <div className={styles.emptyState}>Критические сигналы не найдены</div> : null}
            </div>
          </SectionPanel>

          <SectionPanel title="Несоответствия">
            <div className={styles.metricRiskList}>
              {(panel?.inconsistencies ?? []).map((issue) => (
                <article key={`${issue.code}-${issue.signalCode}-${issue.domainCode}`}>
                  <div>
                    <strong>{issue.title}</strong>
                    <StatusPill value={issue.severity === 'critical' ? 'critical' : 'warning'} />
                  </div>
                  <small>{issue.signalCode}</small>
                  <p>{issue.recommendation}</p>
                </article>
              ))}
              {!panel?.inconsistencies?.length ? <div className={styles.emptyState}>Несоответствий для домена нет</div> : null}
            </div>
          </SectionPanel>
        </aside>
      </div>
    </AgentOpsGovernanceTemplate>
  );
};
