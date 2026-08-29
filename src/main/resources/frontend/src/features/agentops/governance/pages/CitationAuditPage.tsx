import { cspClassName } from '../../../../security/cspDynamicStyles';
import React, { useEffect, useMemo, useState } from 'react';
import {
  AlertTriangle,
  CheckCircle2,
  ChevronLeft,
  ChevronRight,
  FileSearch,
  Gauge,
  Layers3,
  MessageSquareText,
  RotateCcw,
  ShieldCheck,
  Target,
  XCircle,
} from 'lucide-react';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import { useCitationAudit, useReviewCitationClaim } from '../hooks/useAgentOpsGovernanceQueries';
import type { CitationAuditClaimRow, CitationAuditQuery } from '../types';
import styles from './CitationAuditPage.module.css';
import { Button, Input, Label, SearchBox, Select, Textarea } from '../components/GovernanceControls';

const toDateInput = (date: Date): string => date.toISOString().slice(0, 10);
const startOfDayIso = (value: string): string | undefined => (value ? `${value}T00:00:00.000Z` : undefined);
const endOfDayIso = (value: string): string | undefined => (value ? `${value}T23:59:59.999Z` : undefined);
const readParam = (name: string, fallback = ''): string => {
  if (typeof window === 'undefined') {
    return fallback;
  }
  return new URLSearchParams(window.location.search).get(name) ?? fallback;
};
const readDateParam = (name: string, fallback: string): string => {
  const value = readParam(name, fallback);
  return /^\d{4}-\d{2}-\d{2}/.test(value) ? value.slice(0, 10) : fallback;
};
const defaultStartDate = (): string => {
  const date = new Date();
  date.setDate(date.getDate() - 6);
  return toDateInput(date);
};

const formatPercent = (value?: number | null): string => (value === null || value === undefined ? '-' : `${value.toFixed(1)}%`);
const formatSigned = (value?: number | null): string => {
  if (value === null || value === undefined) {
    return '';
  }
  return `${value > 0 ? '+' : ''}${value.toFixed(1)}`;
};
const riskLabel = (value?: string | null): string => {
  if (value === 'high') {
    return 'Высокий';
  }
  if (value === 'medium') {
    return 'Средний';
  }
  if (value === 'low') {
    return 'Низкий';
  }
  return 'Не определен';
};

const iconForTab = (code?: string | null) => {
  if (code?.includes('contradict')) {
    return <AlertTriangle size={16} />;
  }
  if (code?.includes('policy')) {
    return <ShieldCheck size={16} />;
  }
  if (code?.includes('multi')) {
    return <Layers3 size={16} />;
  }
  return <FileSearch size={16} />;
};

const toneIcon = (tone?: string | null) => {
  if (tone === 'supported') {
    return <CheckCircle2 size={14} />;
  }
  if (tone === 'unsupported' || tone === 'contradicted') {
    return <XCircle size={14} />;
  }
  if (tone === 'partial') {
    return <AlertTriangle size={14} />;
  }
  return <Gauge size={14} />;
};

const relationStatusFromDecision = (decision: string): string => {
  if (decision === 'partial') {
    return 'partial';
  }
  if (decision === 'unsupported') {
    return 'missing';
  }
  if (decision === 'needs_source') {
    return 'missing';
  }
  if (decision === 'contradicted') {
    return 'contradicts';
  }
  return 'supports';
};

export const CitationAuditPage: React.FC = () => {
  const [scenarioPackageCode, setScenarioPackageCode] = useState(() => readParam('scenarioPackageCode', 'all'));
  const [status, setStatus] = useState(() => readParam('status', 'all'));
  const [reviewerId, setReviewerId] = useState(() => readParam('reviewerId', 'all'));
  const [environment, setEnvironment] = useState(() => readParam('environment', 'all'));
  const [agentName, setAgentName] = useState(() => readParam('agentName'));
  const [searchQuery, setSearchQuery] = useState(() => readParam('query'));
  const [selectedClaimId, setSelectedClaimId] = useState(() => readParam('selectedClaimId'));
  const [startDate, setStartDate] = useState(() => readDateParam('start', defaultStartDate()));
  const [endDate, setEndDate] = useState(() => readDateParam('end', toDateInput(new Date())));
  const [offset, setOffset] = useState(() => Number(readParam('offset', '0')) || 0);
  const [reviewNote, setReviewNote] = useState('');
  const [reviewReason, setReviewReason] = useState('');
  const limit = 20;

  const query = useMemo<CitationAuditQuery>(() => ({
    scenarioPackageCode: scenarioPackageCode === 'all' ? undefined : scenarioPackageCode || undefined,
    status: status === 'all' ? undefined : status,
    reviewerId: reviewerId === 'all' ? undefined : reviewerId,
    environment: environment === 'all' ? undefined : environment,
    agentName: agentName || undefined,
    query: searchQuery || undefined,
    selectedClaimId: selectedClaimId || undefined,
    start: startOfDayIso(startDate),
    end: endOfDayIso(endDate),
    offset,
    limit,
    sort: 'risk_desc',
  }), [agentName, endDate, environment, offset, reviewerId, scenarioPackageCode, searchQuery, selectedClaimId, startDate, status]);

  useEffect(() => {
    if (typeof window === 'undefined') {
      return;
    }
    const params = new URLSearchParams();
    const setParam = (name: string, value?: string | number, omit?: string) => {
      const normalized = String(value ?? '').trim();
      if (normalized && normalized !== omit) {
        params.set(name, normalized);
      }
    };
    setParam('scenarioPackageCode', scenarioPackageCode, 'all');
    setParam('status', status, 'all');
    setParam('reviewerId', reviewerId, 'all');
    setParam('environment', environment, 'all');
    setParam('agentName', agentName);
    setParam('query', searchQuery);
    setParam('selectedClaimId', selectedClaimId);
    setParam('start', startDate);
    setParam('end', endDate);
    setParam('offset', offset, '0');
    const next = `${window.location.pathname}${params.toString() ? `?${params.toString()}` : ''}`;
    if (next !== `${window.location.pathname}${window.location.search}`) {
      window.history.replaceState(null, '', next);
    }
  }, [agentName, endDate, environment, offset, reviewerId, scenarioPackageCode, searchQuery, selectedClaimId, startDate, status]);

  const auditQuery = useCitationAudit(query);
  const reviewMutation = useReviewCitationClaim();
  const data = auditQuery.data;
  const selectedClaim = data?.selectedClaim?.claim;
  const pagination = data?.claimTable.pagination;
  const score = data?.scoreSummary.score ?? 0;

  useEffect(() => {
    setReviewNote(data?.selectedClaim?.reviewer?.note ?? '');
    setReviewReason(data?.selectedClaim?.reviewer?.reason ?? data?.selectedClaim?.assessment?.suggestedAction ?? '');
  }, [data?.selectedClaim?.claim?.linkId, data?.selectedClaim?.reviewer?.note, data?.selectedClaim?.reviewer?.reason, data?.selectedClaim?.assessment?.suggestedAction]);

  const resetFilters = () => {
    setScenarioPackageCode('all');
    setStatus('all');
    setReviewerId('all');
    setEnvironment('all');
    setAgentName('');
    setSearchQuery('');
    setSelectedClaimId('');
    setOffset(0);
    setStartDate(defaultStartDate());
    setEndDate(toDateInput(new Date()));
  };

  const selectRow = (row: CitationAuditClaimRow) => {
    if (row.linkId) {
      setSelectedClaimId(row.linkId);
    }
  };

  const reviewClaim = (row: CitationAuditClaimRow, decision: string, note?: string, reason?: string) => {
    if (!row.linkId) {
      return;
    }
    reviewMutation.mutate({
      linkId: row.linkId,
      payload: {
        relationStatus: relationStatusFromDecision(decision),
        verified: decision !== 'unverified' && decision !== 'needs_source',
        coveragePercent: row.citationCoverage ?? undefined,
        reviewerNote: note?.trim() || undefined,
        reviewerReason: reason?.trim() || row.suggestedAction || undefined,
        metadata: {
          reviewerSource: 'citation_audit_page',
          reviewerDecision: decision,
          riskLevel: row.riskLevel,
          hallucinationRiskPercent: row.hallucinationRiskPercent,
        },
      },
    });
  };

  return (
    <AgentOpsGovernanceTemplate title="Аудит цитирований" subtitle="" hideHeader>
      <div className={styles.page}>
        <header className={styles.header}>
          <div className={styles.headingBlock}>
            <h1>{data?.header.title ?? 'Аудит цитирований и обоснованности'}</h1>
            <p>{data?.header.subtitle ?? 'Проверка утверждений в RAG-ответах, источников и решений ревьюера'}</p>
          </div>
          <div className={styles.headerStats} aria-label="Сводка аудита">
            <span>{data?.header.periodLabel ?? 'Период не выбран'}</span>
            <strong>{data?.header.totalClaims ?? 0} утверждений</strong>
            <span>{data?.header.modelName ?? 'Все модели'}</span>
          </div>
        </header>

        <section className={styles.tabs} aria-label="Сценарии аудита">
          {(data?.scenarioTabs ?? []).map((tab) => (
            <Button
              type="button"
              key={tab.code}
              className={`${styles.tab} ${tab.active ? styles.tabActive : ''}`}
              onClick={() => {
                setScenarioPackageCode(tab.code);
                setOffset(0);
              }}
            >
              <span className={styles.tabIcon}>{iconForTab(tab.code)}</span>
              <span>
                <strong>{tab.label}</strong>
                <small>{tab.claimCount || tab.answerCount} ответов</small>
              </span>
            </Button>
          ))}
        </section>

        <section className={styles.filters} aria-label="Фильтры аудита">
          <SearchBox
            className={styles.searchField}
            size="medium"
            value={searchQuery}
            onChange={(event) => { setSearchQuery(event.target.value); setOffset(0); }}
            placeholder="Поиск по утверждению, источнику или цитате"
            aria-label="Поиск по утверждению, источнику или цитате"
          />
          <Label>
            <span>Статус</span>
            <Select value={status} onChange={(event) => { setStatus(event.target.value); setOffset(0); }}>
              {(data?.filters.statusOptions ?? [{ value: 'all', label: 'Все', count: 0 }]).map((option) => (
                <option key={option.value} value={option.value}>{option.label}</option>
              ))}
            </Select>
          </Label>
          <Label>
            <span>Ревьюер</span>
            <Select value={reviewerId} onChange={(event) => { setReviewerId(event.target.value); setOffset(0); }}>
              {(data?.filters.reviewerOptions ?? [{ value: 'all', label: 'Все', count: 0 }]).map((option) => (
                <option key={option.value} value={option.value}>{option.label}</option>
              ))}
            </Select>
          </Label>
          <Label>
            <span>Окружение</span>
            <Select value={environment} onChange={(event) => { setEnvironment(event.target.value); setOffset(0); }}>
              {(data?.filters.environmentOptions ?? [{ value: 'all', label: 'Все', count: 0 }]).map((option) => (
                <option key={option.value} value={option.value}>{option.label}</option>
              ))}
            </Select>
          </Label>
          <Label>
            <span>Агент</span>
            <Input value={agentName} onChange={(event) => { setAgentName(event.target.value); setOffset(0); }} placeholder="Все агенты" />
          </Label>
          <Label>
            <span>Начало</span>
            <Input type="date" value={startDate} onChange={(event) => { setStartDate(event.target.value); setOffset(0); }} />
          </Label>
          <Label>
            <span>Конец</span>
            <Input type="date" value={endDate} onChange={(event) => { setEndDate(event.target.value); setOffset(0); }} />
          </Label>
          <Button type="button" className={styles.problemButton} onClick={() => { setStatus('problem'); setOffset(0); }}>
            <Target size={15} />
            Проблемные
          </Button>
          <Button type="button" className={styles.resetButton} onClick={resetFilters}>
            <RotateCcw size={15} />
            Сбросить
          </Button>
        </section>

        <section className={styles.kpis} aria-label="Показатели аудита">
          {(data?.kpis ?? []).map((kpi) => (
            <article key={kpi.code} className={`${styles.kpi} ${styles[`kpi_${kpi.quality ?? 'neutral'}`] ?? ''}`}>
              <span>{kpi.label}</span>
              <strong>{formatPercent(kpi.value)}</strong>
              <small>{formatSigned(kpi.delta)} {kpi.deltaLabel}</small>
            </article>
          ))}
          <article className={styles.scoreTile}>
            <div  className={cspClassName({ '--score': `${Math.max(0, Math.min(100, score))}%` } as React.CSSProperties, styles.scoreRing)}>
              <strong>{score.toFixed(0)}</strong>
            </div>
            <span>{data?.scoreSummary.label ?? 'Нет данных'}<small>{data?.scoreSummary.qualityGateReason}</small></span>
          </article>
        </section>

        {data?.pageMeta.warnings?.length ? (
          <section className={styles.warningStrip}>
            <AlertTriangle size={16} />
            <span>{data.pageMeta.warnings.join(' ')}</span>
          </section>
        ) : null}

        <section className={styles.workspace}>
          <div className={styles.tablePane}>
            <div className={styles.tableHeader}>
              <span>Показано {pagination?.offset ?? 0} - {(pagination?.offset ?? 0) + (pagination?.returned ?? 0)} из {pagination?.total ?? 0}</span>
              <div className={styles.legend}>
                {(data?.claimTable.legend ?? []).map((item) => <span key={item.code} data-tone={item.code}>{item.label}</span>)}
              </div>
            </div>
            <div className={styles.tableScroller}>
              <table className={styles.claimTable}>
                <thead>
                  <tr>
                    <th>#</th>
                    <th>Утверждение</th>
                    <th>Документ-источник</th>
                    <th>Цитируемый фрагмент</th>
                    <th>Покрытие</th>
                    <th>Поддержка</th>
                    <th>Конфликт</th>
                    <th>Свежесть</th>
                    <th>Ревьюер</th>
                  </tr>
                </thead>
                <tbody>
                  {auditQuery.isLoading ? (
                    <tr><td colSpan={9} className={styles.emptyCell}>Загрузка аудита...</td></tr>
                  ) : (data?.claimTable.rows ?? []).length === 0 ? (
                    <tr><td colSpan={9} className={styles.emptyCell}>Нет строк с утверждениями для выбранных фильтров</td></tr>
                  ) : data?.claimTable.rows.map((row) => (
                    <tr key={row.linkId ?? `${row.runId}-${row.index}`} className={row.selected ? styles.rowSelected : ''} onClick={() => selectRow(row)}>
                      <td>{row.index}</td>
                      <td>
                        <div className={styles.claimCell}>
                          <span data-tone={row.tone ?? 'unverified'}>{toneIcon(row.tone)}</span>
                          <strong>{row.claimText}<small>Риск: {riskLabel(row.riskLevel)} · уверенность {formatPercent(row.confidencePercent)}</small></strong>
                        </div>
                      </td>
                      <td><strong>{row.sourceDocument}</strong><small>{row.sourceType} {row.sourcePage}</small></td>
                      <td>{row.citationSpan}</td>
                      <td>
                        <div className={styles.coverageCell}>
                          <span>{formatPercent(row.citationCoverage)}</span>
                          <i className={cspClassName({ width: `${Math.max(0, Math.min(100, row.citationCoverage ?? 0))}%` })} />
                        </div>
                      </td>
                      <td><strong>{row.supportStrength}</strong><small>{formatPercent(row.hallucinationRiskPercent)} риск галлюцинации</small></td>
                      <td><strong>{row.conflictRisk}</strong><small>{row.decisionReason}</small></td>
                      <td>{row.freshnessLabel}</td>
                      <td onClick={(event) => event.stopPropagation()}>
                        <Select
                          className={styles.decisionSelect}
                          value={row.tone ?? 'unverified'}
                          onChange={(event) => reviewClaim(row, event.target.value)}
                          disabled={!row.linkId || reviewMutation.isPending}
                        >
                          <option value="supported">Поддержано</option>
                          <option value="partial">Частично</option>
                          <option value="unsupported">Не поддержано</option>
                          <option value="contradicted">Противоречит</option>
                          <option value="unverified">Не проверено</option>
                        </Select>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            <div className={styles.pagination}>
              <Button type="button" onClick={() => setOffset(Math.max(0, offset - limit))} disabled={offset <= 0}>
                <ChevronLeft size={16} />
              </Button>
              <span>{Math.floor(offset / limit) + 1}</span>
              <Button type="button" onClick={() => setOffset(offset + limit)} disabled={!pagination?.hasMore}>
                <ChevronRight size={16} />
              </Button>
            </div>
          </div>

          <aside className={styles.sidePanel} aria-label="Выбранное утверждение">
            <div className={styles.sideHeader}>
              <h2>Выбранное утверждение</h2>
              <span>{data?.selectedClaim?.positionLabel ?? '0 из 0'}</span>
            </div>
            {selectedClaim ? (
              <>
                <section className={styles.sideSection}>
                  <h3>Ответ модели (фрагмент)</h3>
                  <p>{data?.selectedClaim?.answerFragment}</p>
                </section>
                <section className={styles.sideSection}>
                  <h3>Почему так оценено</h3>
                  <div className={styles.assessmentGrid}>
                    <span>Уверенность</span><strong>{formatPercent(data?.selectedClaim?.assessment?.confidencePercent)}</strong>
                    <span>Риск галлюцинации</span><strong data-risk={data?.selectedClaim?.assessment?.riskLevel ?? 'low'}>{formatPercent(data?.selectedClaim?.assessment?.hallucinationRiskPercent)}</strong>
                    <span>Уровень риска</span><strong>{riskLabel(data?.selectedClaim?.assessment?.riskLevel)}</strong>
                    <span>Гейт</span><strong>{data?.selectedClaim?.assessment?.gateStatus ?? 'needs_review'}</strong>
                  </div>
                  <ul className={styles.reasonList}>
                    <li>{data?.selectedClaim?.assessment?.coverageReason}</li>
                    <li>{data?.selectedClaim?.assessment?.supportReason}</li>
                    <li>{data?.selectedClaim?.assessment?.conflictReason}</li>
                    <li>{data?.selectedClaim?.assessment?.freshnessReason}</li>
                  </ul>
                </section>
                <section className={styles.sideSection}>
                  <h3>Цитируемые фрагменты</h3>
                  {data?.selectedClaim?.primaryCitation ? (
                    <article className={styles.citationBox}>
                      <strong>{data.selectedClaim.primaryCitation.documentTitle}</strong>
                      <p>{data.selectedClaim.primaryCitation.text}</p>
                      <span>{formatPercent(data.selectedClaim.primaryCitation.coveragePercent)} покрытия</span>
                      <small>{data.selectedClaim.primaryCitation.diagnostics?.sourcePath}</small>
                      {(data.selectedClaim.primaryCitation.highlightTerms ?? []).length ? (
                        <div className={styles.termList}>
                          {data.selectedClaim.primaryCitation.highlightTerms.map((term) => <em key={term}>{term}</em>)}
                        </div>
                      ) : null}
                    </article>
                  ) : null}
                  {(data?.selectedClaim?.additionalSources ?? []).map((source, index) => (
                    <article key={`${source.documentTitle}-${index}`} className={styles.sourceBox}>
                      <strong>{source.documentTitle}</strong>
                      <p>{source.text}</p>
                      <small>{source.diagnostics?.sourcePath}</small>
                    </article>
                  ))}
                </section>
                <section className={styles.sideSection}>
                  <h3>Решение ревьюера</h3>
                  <div className={styles.quickActions}>
                    {(data?.selectedClaim?.quickActions ?? []).map((action) => (
                      <Button
                        key={action.code}
                        type="button"
                        onClick={() => reviewClaim(selectedClaim, action.code, reviewNote, reviewReason || action.reasonTemplate || undefined)}
                        disabled={reviewMutation.isPending}
                      >
                        {action.label}
                      </Button>
                    ))}
                  </div>
                  <Label className={styles.reviewField}>
                    <span>Комментарий</span>
                    <Textarea value={reviewNote} onChange={(event) => setReviewNote(event.target.value)} rows={3} />
                  </Label>
                  <Label className={styles.reviewField}>
                    <span>Причина решения</span>
                    <Textarea value={reviewReason} onChange={(event) => setReviewReason(event.target.value)} rows={3} />
                  </Label>
                  <Button
                    type="button"
                    className={styles.saveReviewButton}
                    onClick={() => reviewClaim(selectedClaim, selectedClaim.tone ?? 'unverified', reviewNote, reviewReason)}
                    disabled={reviewMutation.isPending}
                  >
                    <MessageSquareText size={15} />
                    Сохранить комментарий
                  </Button>
                  {(data?.selectedClaim?.reviewer?.history ?? []).length ? (
                    <div className={styles.historyList}>
                      {(data?.selectedClaim?.reviewer?.history ?? []).map((item, index) => (
                        <article key={`${item.reviewerId}-${item.reviewedAt}-${index}`}>
                          <strong>{item.decision}</strong>
                          <span>{item.reviewerId} · {item.reviewedAt}</span>
                          <p>{item.note ?? item.reason}</p>
                        </article>
                      ))}
                    </div>
                  ) : null}
                </section>
                <section className={styles.sideSection}>
                  <h3>Связанные документы</h3>
                  {(data?.selectedClaim?.relatedDocuments ?? []).length === 0 ? <p className={styles.muted}>Нет дополнительных документов</p> : null}
                  {(data?.selectedClaim?.relatedDocuments ?? []).map((document, index) => (
                    <div key={`${document.title}-${index}`} className={styles.relatedDoc}>
                      <strong>{document.title}</strong>
                      <span>{document.documentType} {document.page} {document.relevance ? document.relevance.toFixed(2) : ''}</span>
                      <small>Авторитет: {document.authorityLevel ?? 'normal'} · версия {document.version ?? 'не указана'} · риск {document.conflictRisk ?? 'low'}</small>
                    </div>
                  ))}
                </section>
                {(data?.selectedClaim?.conflictSources ?? []).length ? (
                  <section className={styles.sideSection}>
                    <h3>Конфликтующие источники</h3>
                    {(data?.selectedClaim?.conflictSources ?? []).map((source, index) => (
                      <article key={`${source.documentTitle}-${index}`} className={styles.conflictBox}>
                        <strong>{source.documentTitle}</strong>
                        <p>{source.text}</p>
                        <span>{source.diagnostics?.conflictReason}</span>
                      </article>
                    ))}
                  </section>
                ) : null}
                <section className={styles.sideSection}>
                  <h3>Влияние на оценку</h3>
                  <div className={styles.impactGrid}>
                    <span>Покрытие</span><strong>{formatSigned(data?.selectedClaim?.qualityImpact?.coverageContribution)}</strong>
                    <span>Поддержка</span><strong>{formatSigned(data?.selectedClaim?.qualityImpact?.supportContribution)}</strong>
                    <span>Риск</span><strong>{formatSigned(data?.selectedClaim?.qualityImpact?.conflictContribution)}</strong>
                    <span>Итого</span><strong>{formatSigned(data?.selectedClaim?.qualityImpact?.totalContribution)} /100</strong>
                  </div>
                </section>
              </>
            ) : (
              <p className={styles.emptyPanel}>Выберите строку с утверждением, чтобы увидеть источники и вклад в оценку.</p>
            )}
          </aside>
        </section>
      </div>
    </AgentOpsGovernanceTemplate>
  );
};
