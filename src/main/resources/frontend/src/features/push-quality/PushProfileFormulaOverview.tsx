import {
  useId,
  useMemo,
  useState,
  type KeyboardEvent,
  type ReactNode,
} from 'react';
import type { PushProfileFormV2 } from './pushProfileScoreFormula';
import {
  buildPushProfileFormulaOverviewModel,
  type FormulaOverviewModel,
  type FormulaOverviewTerm,
  type FormulaSelection,
} from './pushProfileFormulaOverviewModel';
import styles from './PushProfileFormulaOverview.module.css';

export interface PushProfileFormulaOverviewProps {
  form: PushProfileFormV2;
  labels?: ReadonlyMap<string, string>;
  selection: FormulaSelection;
  onSelectionChange: (selection: FormulaSelection) => void;
  readOnly?: boolean;
}

const termKind = (term: FormulaOverviewTerm): FormulaOverviewTerm['kind'] => term.kind;

const termId = (term: FormulaOverviewTerm): string => term.id;

const evaluatorCode = (term: FormulaOverviewTerm): string => (
  term.selection.kind === 'EVALUATOR' ? term.selection.evaluatorCode : term.id
);

const groupId = (term: FormulaOverviewTerm): string => (
  term.selection.kind === 'GROUP' ? term.selection.groupId : term.groupId ?? term.id
);

const termLabel = (term: FormulaOverviewTerm): string => term.label;

const termWeight = (term: FormulaOverviewTerm): number => term.configuredWeight;

const termAggregation = (term: FormulaOverviewTerm): FormulaOverviewTerm['aggregation'] => term.aggregation;

const termReason = (term: FormulaOverviewTerm): string => (
  term.reasonLabel ?? 'Не участвует в числовой оценке'
);

const isInactive = (term: FormulaOverviewTerm): boolean => !term.active;

const formatWeight = (value: number): string => `${value.toLocaleString('ru-RU')}%`;

const checkCountLabel = (count: number): string => {
  const lastTwo = count % 100;
  const lastDigit = count % 10;
  if (lastTwo >= 11 && lastTwo <= 14) return `${count} проверок`;
  if (lastDigit === 1) return `${count} проверка`;
  if (lastDigit >= 2 && lastDigit <= 4) return `${count} проверки`;
  return `${count} проверок`;
};

const aggregationLabel = (term: FormulaOverviewTerm): string => term.aggregationLabel;

const aggregationFormula = (term: FormulaOverviewTerm): string => term.aggregationExpression;

const termMatchesSelection = (
  term: FormulaOverviewTerm,
  selection: FormulaSelection,
): boolean => {
  if (!selection) return false;
  return term.selection.kind === selection.kind
    && (selection.kind === 'GROUP'
      ? term.selection.kind === 'GROUP' && term.selection.groupId === selection.groupId
      : term.selection.kind === 'EVALUATOR' && term.selection.evaluatorCode === selection.evaluatorCode);
};

const selectionForTerm = (term: FormulaOverviewTerm): Exclude<FormulaSelection, null> => term.selection;

const selectedOrNull = (
  term: FormulaOverviewTerm,
  selection: FormulaSelection,
): FormulaSelection | null => {
  const next = selectionForTerm(term);
  return termMatchesSelection(term, selection) ? null : next;
};

const termChildrenForRender = (term: FormulaOverviewTerm): FormulaOverviewTerm[] => (
  term.children.filter(child => child.active)
);

const configuredShare = (term: FormulaOverviewTerm): string => (
  `${term.configuredSharePercent.toLocaleString('ru-RU', { maximumFractionDigits: 2 })}%`
);

const FormulaTermButton = ({
  term,
  selection,
  onSelect,
  compact = false,
  expanded,
}: {
  term: FormulaOverviewTerm;
  selection: FormulaSelection;
  onSelect: (term: FormulaOverviewTerm) => void;
  compact?: boolean;
  expanded?: boolean;
}) => {
  const group = termKind(term) === 'GROUP';
  const standalone = !group && term.level === 'TOP_LEVEL';
  const selected = termMatchesSelection(term, selection);
  const id = group ? groupId(term) : evaluatorCode(term);
  const weight = formatWeight(termWeight(term));
  const operation = group ? aggregationLabel(term) : '';
  const kindLabel = group
    ? `Группа (${operation.toLocaleLowerCase('ru-RU')})`
    : standalone ? 'Самостоятельная проверка' : 'Проверка';
  const childCount = group ? term.children.length : 0;
  const accessibleName = [
    `${group ? 'Группа' : standalone ? 'Самостоятельная проверка' : 'Проверка'} «${termLabel(term)}»`,
    `вес ${weight}`,
    operation,
    group && childCount > 0 ? checkCountLabel(childCount) : '',
  ].filter(Boolean).join(', ');

  return (
    <button
      type="button"
      className={`${styles.term} ${compact ? styles.termCompact : ''}`}
      data-button-height="auto"
      data-formula-term={group ? 'group' : 'evaluator'}
      data-formula-term-id={id || undefined}
      aria-pressed={selected}
      aria-expanded={group ? expanded : undefined}
      aria-label={accessibleName}
      title={accessibleName}
      onClick={() => onSelect(term)}
    >
      <span className={styles.termMain}>
        <span className={styles.termKind}>{kindLabel}</span>
        <span className={styles.termLabel}>{termLabel(term)}</span>
      </span>
      <span className={styles.termMeta}>
        <span>{weight}</span>
      </span>
    </button>
  );
};

const FormulaTermList = ({
  terms,
  selection,
  onSelect,
  labelledBy,
  compact = false,
  treeLevel = 'top',
  expandedTermId,
  renderAfterTerm,
}: {
  terms: readonly FormulaOverviewTerm[];
  selection: FormulaSelection;
  onSelect: (term: FormulaOverviewTerm) => void;
  labelledBy: string;
  compact?: boolean;
  treeLevel?: 'top' | 'nested';
  expandedTermId?: string | null;
  renderAfterTerm?: (term: FormulaOverviewTerm) => ReactNode;
}) => {
  const [showAll, setShowAll] = useState(false);
  const visibleTerms = showAll ? terms : terms.slice(0, 6);
  const hiddenCount = Math.max(0, terms.length - 6);
  const hiddenWeight = terms.slice(6).reduce((sum, term) => sum + termWeight(term), 0);

  if (terms.length === 0) {
    return <span className={styles.emptyTerms}>Нет участвующих слагаемых</span>;
  }

  return (
    <div
      className={`${styles.termList} ${compact ? styles.termListCompact : ''} ${styles.termListTree}`}
      data-formula-term-list={treeLevel}
      aria-labelledby={labelledBy}
    >
      {visibleTerms.map((term, index) => (
        <div className={styles.termWithOperator} key={`${termKind(term)}:${termId(term)}:${index}`}>
          <FormulaTermButton
            term={term}
            selection={selection}
            onSelect={onSelect}
            compact={compact}
            expanded={termKind(term) === 'GROUP' && groupId(term) === expandedTermId}
          />
          {renderAfterTerm?.(term)}
        </div>
      ))}
      {hiddenCount > 0 && !showAll && (
        <button
          type="button"
          className={styles.moreTerms}
          aria-expanded="false"
          onClick={() => setShowAll(true)}
        >
          Ещё {hiddenCount} {hiddenCount === 1 ? 'слагаемое' : 'слагаемых'} · {formatWeight(hiddenWeight)}
        </button>
      )}
    </div>
  );
};

const InfoDisclosure = ({
  title,
  children,
  className = '',
}: {
  title: string;
  children: ReactNode;
  className?: string;
}) => (
  <details
    className={`${styles.disclosure} ${className}`}
    onKeyDown={(event: KeyboardEvent<HTMLDetailsElement>) => {
        if (event.key !== 'Escape' || !event.currentTarget.open) return;
        event.preventDefault();
        event.currentTarget.open = false;
        event.currentTarget.querySelector('summary')?.focus();
    }}
  >
    <summary>{title}</summary>
    <div className={styles.disclosureBody}>{children}</div>
  </details>
);

export const PushProfileFormulaOverview = ({
  form,
  labels,
  selection,
  onSelectionChange,
  readOnly = false,
}: PushProfileFormulaOverviewProps) => {
  const titleId = useId();
  const [expandedGroupId, setExpandedGroupId] = useState<string | null>(null);
  const model = useMemo(() => {
    if (!form.scoreFormula) return null;
    return buildPushProfileFormulaOverviewModel(form, labels);
  }, [form, labels]);

  const handleSelect = (term: FormulaOverviewTerm) => {
    const next = selectedOrNull(term, selection);
    onSelectionChange(next);
  };

  if (!form.scoreFormula || !model || !model.hasFormula) {
    return (
      <section
        className={styles.overview}
        data-profile-formula-overview="true"
        data-read-only={readOnly ? 'true' : 'false'}
        aria-label="Формула расчёта"
      >
        <h3 id={titleId} className={styles.visuallyHidden}>Формула расчёта</h3>
        <div className={styles.emptyState}>
          <strong>Формула оценки не настроена</strong>
          <span>Добавьте группы или самостоятельные проверки, чтобы увидеть вклад в итог.</span>
        </div>
      </section>
    );
  }

  const groups = model.groups;
  const expandedGroup = groups.find(term => groupId(term) === expandedGroupId) ?? null;
  const selectedGroupChild = expandedGroup?.children.find(child => (
    selection?.kind === 'EVALUATOR'
    && child.evaluatorCode === selection.evaluatorCode
  )) ?? null;
  const activeTerms = model.participatingTerms;
  const inactiveTerms = model.excludedTerms;
  const expandedGroupDetail = expandedGroup && (
    <section
      className={styles.groupDetail}
      data-formula-expanded-group={groupId(expandedGroup)}
      aria-labelledby={`${titleId}-group-detail`}
    >
      <div className={styles.groupDetailHeading}>
        <div>
          <h5 id={`${titleId}-group-detail`}>Расчёт группы</h5>
          <p>{aggregationLabel(expandedGroup)} · вес {formatWeight(termWeight(expandedGroup))}</p>
        </div>
      </div>
      <div className={styles.groupFormula} aria-label={`Формула группы «${termLabel(expandedGroup)}»`}>
        <code>{aggregationFormula(expandedGroup)}</code>
      </div>
      <p className={styles.explanation}>{expandedGroup.aggregationDescription}</p>
      <div id={`${titleId}-group-terms`} className={styles.groupTerms}>
        <span className={styles.groupTermsLabel}>Проверки группы</span>
        <FormulaTermList
          terms={termChildrenForRender(expandedGroup)}
          selection={selection}
          onSelect={handleSelect}
          labelledBy={`${titleId}-group-detail`}
          compact
          treeLevel="nested"
        />
      </div>
      {expandedGroup.aggregation === 'AVERAGE' && selectedGroupChild
        && selectedGroupChild.fullCompositionShare !== null && (
        <p className={styles.explanation}>
          При полном составе настроенная доля «{termLabel(selectedGroupChild)}» в итоге:{' '}
          {configuredShare(expandedGroup)} × {configuredShare(selectedGroupChild)} ={' '}
          {formatWeight(selectedGroupChild.fullCompositionShare)}. Фактический вклад
          конкретного запуска зависит от полученных результатов.
        </p>
      )}
      {expandedGroup.aggregation !== 'AVERAGE' && selectedGroupChild && (
        <p className={styles.explanation}>
          При этом способе объединения вес проверки не задаёт фиксированную долю
          её влияния на оценку группы. Веса используются для покрытия.
        </p>
      )}
      {['P50', 'P95', 'P99'].includes(expandedGroup.aggregation) && (
        <InfoDisclosure title="Как работает перцентиль">
          Выбирается значение указанного перцентиля по допустимым оценкам
          проверок группы. Порядок и правило ближайшего ранга задаёт сервер.
        </InfoDisclosure>
      )}
    </section>
  );

  return (
    <section
      className={styles.overview}
      data-profile-formula-overview="true"
      data-read-only={readOnly ? 'true' : 'false'}
      aria-label="Формула расчёта"
    >
      <div className={styles.formulaSurface}>
        <details className={`${styles.formulaMath} ${styles.formulaDisclosure}`} data-formula-disclosure="true">
          <summary className={styles.formulaSummary}>
            <span className={styles.visuallyHidden}>Формула расчёта</span>
            {activeTerms.length > 0 ? (
              <span
                className={styles.formulaLine}
                role="math"
                aria-label="Сумма произведений весов и оценок участвующих групп и самостоятельных проверок, делённая на сумму весов участников с допустимой оценкой"
              >
                <span className={styles.equation} aria-hidden="true">S =</span>
                <span className={styles.formulaExpression} aria-hidden="true">
                  Σ(w<sub>i</sub> · x<sub>i</sub>) / Σw<sub>i</sub>
                </span>
              </span>
            ) : <span className={styles.emptyTerms}>Нет участвующих слагаемых.</span>}
          </summary>
          {activeTerms.length > 0 && (
            <div className={styles.formulaExplanation}>
              <p className={styles.mathLegend}>
                x — оценка группы или самостоятельной проверки; w — её вес.
              </p>
              <div className={styles.denominator}>
                <strong>{model.denominator.label}</strong>
                <span>{model.denominator.description}</span>
              </div>
            </div>
          )}
        </details>
        <div className={styles.formulaStructure}>
          <h4 id={`${titleId}-structure`}>Структура оценки</h4>
          <FormulaTermList
            terms={activeTerms}
            selection={selection}
            onSelect={term => {
              if (termKind(term) === 'GROUP') {
                const id = groupId(term);
                setExpandedGroupId(current => current === id ? null : id);
              }
              handleSelect(term);
            }}
            labelledBy={`${titleId}-structure`}
            treeLevel="top"
            expandedTermId={expandedGroupId}
            renderAfterTerm={term => (
              termKind(term) === 'GROUP' && groupId(term) === expandedGroupId
                ? expandedGroupDetail
                : null
            )}
          />
        </div>
      </div>

      {inactiveTerms.length > 0 && (
        <InfoDisclosure
          title={`Вне числовой оценки · ${inactiveTerms.length}`}
          className={styles.inactiveDisclosure}
        >
          <p>Эти элементы остаются в профиле и доступны для просмотра в таблицах.</p>
          <div className={styles.inactiveTerms}>
            {inactiveTerms.map((term, index) => (
              <span className={styles.termWithOperator} key={`${termKind(term)}:${termId(term)}:inactive:${index}`}>
                <FormulaTermButton
                  term={term}
                  selection={selection}
                  onSelect={handleSelect}
                  compact
                />
                <span className={styles.inactiveReason}>{termReason(term)}</span>
              </span>
            ))}
          </div>
        </InfoDisclosure>
      )}
    </section>
  );
};

export default PushProfileFormulaOverview;
